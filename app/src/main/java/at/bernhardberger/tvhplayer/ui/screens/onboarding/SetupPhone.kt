package at.bernhardberger.tvhplayer.ui.screens.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.TvSpacing8
import at.bernhardberger.tvhplayer.ui.TvSpacing16
import at.bernhardberger.tvhplayer.ui.TvTextSecondaryAlpha
import at.bernhardberger.tvhplayer.ui.components.GuidedStepAction
import at.bernhardberger.tvhplayer.ui.components.GuidedStepGuidance
import at.bernhardberger.tvhplayer.ui.components.GuidedStepLayout
import at.bernhardberger.tvhplayer.ui.components.GuidedStepPill
import at.bernhardberger.tvhplayer.ui.components.arrivalFocus
import io.nayuki.qrcodegen.QrCode
import kotlin.math.floor

@Composable
internal fun SetupPhone(state: ConnectionSetupState, code: PhoneSetupCode?) {
    val tvFocus = remember { FocusRequester() }
    val passwordOnly = state.mode == SetupMode.PASSWORD
    GuidedStepLayout(
        actionsTop = 0.dp,
        guidance = { GuidedStepGuidance(
            title = stringResource(if (passwordOnly) R.string.server_password_title else R.string.phone_setup_phone),
            body = stringResource(
                if (passwordOnly) R.string.phone_setup_password_instruction
                    else R.string.phone_setup_details_instruction,
            ),
            meta = stringResource(R.string.phone_setup_network),
        ) },
    ) {
        PhoneSetupPanel(code, state.phoneOpened, state.phoneAvailable, state.phoneStartFailed,
            modifier = Modifier.fillMaxWidth().padding(bottom = TvSpacing8), renewed = state.phoneCodeRenewed)
        GuidedStepAction(
            title = stringResource(R.string.phone_setup_tv),
            subtitle = stringResource(
                if (passwordOnly) R.string.phone_setup_tv_password else R.string.phone_setup_tv_details,
            ),
            icon = AppR.drawable.ic_keyboard,
            onClick = state::useTvSetup,
            modifier = arrivalFocus(tvFocus).testTag("setup-phone-tv"),
        )
        if (state.phoneStartFailed) GuidedStepPill(
            text = stringResource(R.string.phone_setup_retry),
            onClick = {
                tvFocus.requestFocus()
                state.retryPhoneSetup()
            },
        )
    }
}

@Composable
internal fun PhoneSetupPanel(
    code: PhoneSetupCode?,
    opened: Boolean,
    available: Boolean?,
    failed: Boolean,
    modifier: Modifier = Modifier,
    renewed: Boolean = false,
    welcome: Boolean = false,
) {
    val textAlign = if (welcome) TextAlign.Center else TextAlign.Start
    Column(modifier, horizontalAlignment = if (welcome) Alignment.CenterHorizontally else Alignment.Start) {
        if (code != null) {
            val matrix = remember(code) { QrCode.encodeText(code.url, QrCode.Ecc.MEDIUM) }
            val description = stringResource(R.string.phone_setup_qr_description, code.authority)
            Canvas(
                Modifier.size(if (welcome) 216.dp else 232.dp)
                    .testTag("setup-phone-qr").semantics { contentDescription = description },
            ) {
                drawRect(Color.White)
                // A four-module quiet zone (plus leftover whole pixels) on every side.
                val module = floor(size.minDimension / (matrix.size + 8))
                val start = floor((size.minDimension - module * matrix.size) / 2)
                for (y in 0 until matrix.size) for (x in 0 until matrix.size) {
                    if (matrix.getModule(x, y)) drawRect(
                        Color.Black, Offset(start + x * module, start + y * module), Size(module, module),
                    )
                }
            }
            Spacer(Modifier.height(TvSpacing16))
        }
        val waiting = if (welcome) R.string.phone_setup_scan else R.string.phone_setup_waiting
        val status = when {
            code != null && opened -> R.string.phone_setup_opened
            code != null && renewed -> R.string.phone_setup_new_code
            code != null -> waiting
            failed || available == false -> R.string.phone_setup_unavailable
            else -> R.string.phone_setup_starting
        }
        val statusOptions = if (code != null) {
            listOf(waiting, R.string.phone_setup_opened, R.string.phone_setup_new_code)
        } else {
            listOf(R.string.phone_setup_starting, R.string.phone_setup_unavailable)
        }
        val statusStyle = MaterialTheme.typography.titleMedium
        Box(Modifier.fillMaxWidth()) {
            // Reserve room for wrapped translations without drawing or announcing the other statuses.
            for (option in statusOptions) {
                if (option != status) Text(
                    stringResource(option), style = statusStyle,
                    modifier = Modifier.fillMaxWidth().alpha(0f).clearAndSetSemantics { hideFromAccessibility() },
                )
            }
            Text(
                stringResource(status), style = statusStyle, textAlign = textAlign,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (code != null && welcome) {
            Text(
                stringResource(R.string.phone_setup_network),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TvTextSecondaryAlpha),
                textAlign = textAlign,
                modifier = Modifier.padding(top = TvSpacing8),
            )
        }
    }
}

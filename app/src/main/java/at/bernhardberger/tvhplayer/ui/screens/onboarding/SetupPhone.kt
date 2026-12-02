package at.bernhardberger.tvhplayer.ui.screens.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.TvTextTertiaryAlpha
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
                if (passwordOnly) R.string.phone_setup_password_instruction else R.string.phone_setup_details_instruction,
            ),
        ) },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PhoneSetupPanel(code, state.phoneOpened, state.phoneAvailable, state.phoneStartFailed,
                modifier = Modifier.fillMaxWidth(), renewed = state.phoneCodeRenewed)
            GuidedStepPill(
                text = stringResource(R.string.phone_setup_tv),
                onClick = state::useTvSetup,
                modifier = arrivalFocus(tvFocus).testTag("setup-phone-tv"),
                primary = true,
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
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (code != null) {
            val matrix = remember(code) { QrCode.encodeText(code.url, QrCode.Ecc.MEDIUM) }
            val description = stringResource(R.string.phone_setup_qr_description, code.authority)
            Canvas(
                Modifier.size(216.dp).testTag("setup-phone-qr").semantics { contentDescription = description },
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
        }
        val status = when {
            code != null && opened -> R.string.phone_setup_opened
            code != null && renewed -> R.string.phone_setup_new_code
            code != null -> if (welcome) R.string.phone_setup_scan else null
            failed || available == false -> R.string.phone_setup_unavailable
            else -> R.string.phone_setup_starting
        }
        if (status != null) Text(
            stringResource(status), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (code != null) {
            if (welcome) Text(stringResource(R.string.phone_setup_network), style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center)
            Text(
                code.authority,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TvTextTertiaryAlpha),
                textAlign = TextAlign.Center,
            )
        }
    }
}

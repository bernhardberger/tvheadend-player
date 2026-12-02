package at.bernhardberger.tvhplayer.ui.screens.onboarding

import at.bernhardberger.tvheadend.sdk.core.SessionFailure
import at.bernhardberger.tvheadend.sdk.core.SessionFailureKind
import at.bernhardberger.tvheadend.sdk.playback.TvheadendFailure
import at.bernhardberger.tvhplayer.core.AppErrorCondition
import kotlin.time.Duration.Companion.seconds

/**
 * Three stages: server, account and connection test. The test's screen shows it running and its
 * outcome in place. The server stage has a second screen for the network search, opened from its
 * first. First run has an unnumbered welcome before these screens; editing skips it.
 */
enum class SetupStep {
    WELCOME,
    ADDRESS,
    FIND_SERVER,
    SIGN_IN,
    PHONE,
    CONNECTING,
    FAILED,
    DONE,
}

/**
 * The same wizard: empty on first run, prefilled from a stored server to edit it, empty to add
 * another server from Settings, or on Account alone to enter a password that can't be read.
 */
enum class SetupMode {
    FIRST_RUN,
    EDIT,
    ADD,
    PASSWORD,
    ;

    val firstStep: SetupStep
        get() = when (this) {
            FIRST_RUN -> SetupStep.WELCOME
            PASSWORD -> SetupStep.SIGN_IN
            EDIT, ADD -> SetupStep.ADDRESS
        }

    /** Every mode but first run tests on the session another server may be using. */
    val keepsSavedConnection: Boolean get() = this != FIRST_RUN
}

/** Null leaves the wizard. Only a test with a live phone session returns to the QR step. */
fun SetupStep.previous(
    mode: SetupMode = SetupMode.FIRST_RUN,
    returningToPhone: Boolean = false,
): SetupStep? = when (this) {
    SetupStep.WELCOME -> null
    SetupStep.ADDRESS -> if (mode == SetupMode.FIRST_RUN) SetupStep.WELCOME else null
    SetupStep.SIGN_IN -> if (mode == SetupMode.PASSWORD) null else SetupStep.ADDRESS
    SetupStep.FIND_SERVER -> SetupStep.ADDRESS
    SetupStep.PHONE -> phoneResumeStep(mode)
    SetupStep.CONNECTING, SetupStep.FAILED, SetupStep.DONE ->
        when {
            !returningToPhone -> SetupStep.SIGN_IN
            mode == SetupMode.FIRST_RUN -> SetupStep.WELCOME
            else -> SetupStep.PHONE
        }
}

private fun phoneResumeStep(mode: SetupMode): SetupStep = when (mode) {
    SetupMode.FIRST_RUN -> SetupStep.WELCOME
    SetupMode.ADD, SetupMode.EDIT -> SetupStep.ADDRESS
    SetupMode.PASSWORD -> SetupStep.SIGN_IN
}

/**
 * How long a search looks for announcing servers. Discovery itself never ends, and most servers
 * that announce themselves answer within a few seconds, so "No servers found" follows this.
 */
val DiscoveryWindow = 10.seconds

/**
 * The step a recreated flow resumes on. The test and its result belong to a session the saved
 * state cannot restore. TV-entered tests resume on Account; phone-origin tests go to the
 * mode's entry step without restoring the pairing or password.
 */
fun SetupStep.resumable(mode: SetupMode = SetupMode.FIRST_RUN, fromPhone: Boolean = false): SetupStep = when (this) {
    SetupStep.PHONE -> phoneResumeStep(mode)
    SetupStep.CONNECTING, SetupStep.FAILED, SetupStep.DONE ->
        if (fromPhone) phoneResumeStep(mode) else SetupStep.SIGN_IN
    else -> this
}

/** The steps the step line shows: 1 Server, 2 Account, 3 Connect. */
enum class SetupStage { SERVER, SIGN_IN, CONNECT }

val SetupStep.stage: SetupStage?
    get() = when (this) {
        SetupStep.WELCOME, SetupStep.PHONE -> null
        SetupStep.ADDRESS, SetupStep.FIND_SERVER -> SetupStage.SERVER
        SetupStep.SIGN_IN -> SetupStage.SIGN_IN
        SetupStep.CONNECTING, SetupStep.FAILED, SetupStep.DONE -> SetupStage.CONNECT
    }

enum class SetupAction {
    TRY_AGAIN,
    CHANGE_ADDRESS,
    CHANGE_SIGN_IN,
    CONTINUE_ANYWAY,

    /** The editor's [CONTINUE_ANYWAY]: saves the untested connection in place of the current one. */
    SAVE_ANYWAY,
}

/**
 * A failed connection test. Its wording is the catalog [condition]'s; [actions] are in screen
 * order and the first one takes the initial focus.
 */
enum class SetupFailure(
    val condition: AppErrorCondition,
    val actions: List<SetupAction>,
    /** False where the catalog hint sends the user to Connection settings, which this flow is. */
    val showsHint: Boolean = true,
) {
    UNREACHABLE(
        AppErrorCondition.UNREACHABLE,
        listOf(SetupAction.TRY_AGAIN, SetupAction.CHANGE_ADDRESS, SetupAction.CONTINUE_ANYWAY),
    ),
    /** This TV has no network: nothing about the server can be fixed or saved from here. */
    NETWORK(AppErrorCondition.NO_NETWORK, listOf(SetupAction.TRY_AGAIN)),
    TIMEOUT(AppErrorCondition.TIMEOUT, listOf(SetupAction.TRY_AGAIN, SetupAction.CHANGE_ADDRESS)),
    NOT_TVHEADEND(
        AppErrorCondition.NOT_TVHEADEND,
        listOf(SetupAction.CHANGE_ADDRESS, SetupAction.TRY_AGAIN),
    ),
    VERSION(AppErrorCondition.INCOMPATIBLE_SERVER, listOf(SetupAction.TRY_AGAIN, SetupAction.CHANGE_ADDRESS)),
    SIGN_IN_REJECTED(
        AppErrorCondition.AUTHENTICATION_REJECTED,
        listOf(SetupAction.CHANGE_SIGN_IN, SetupAction.TRY_AGAIN),
        showsHint = false,
    ),
    NO_PERMISSION(
        AppErrorCondition.PERMISSION_DENIED,
        listOf(SetupAction.CHANGE_SIGN_IN, SetupAction.TRY_AGAIN),
    ),
    OTHER(
        AppErrorCondition.LOAD_FAILED,
        listOf(SetupAction.TRY_AGAIN, SetupAction.CHANGE_ADDRESS),
        showsHint = false,
    ),
}

/**
 * The failure's actions in [mode]; editing a stored server saves anyway instead of continuing
 * anyway. Entering a password changes neither the address nor the account name.
 */
fun SetupFailure.actionsFor(mode: SetupMode): List<SetupAction> =
    if (mode == SetupMode.PASSWORD) {
        actions.filter { it != SetupAction.CHANGE_ADDRESS }
            .map { if (it == SetupAction.CONTINUE_ANYWAY) SetupAction.SAVE_ANYWAY else it }
    } else if (mode == SetupMode.EDIT) {
        actions.map { if (it == SetupAction.CONTINUE_ANYWAY) SetupAction.SAVE_ANYWAY else it }
    } else {
        actions
    }

fun SessionFailure.toSetupFailure(): SetupFailure = when (kind) {
    SessionFailureKind.SERVER_UNREACHABLE,
    SessionFailureKind.TRANSPORT_UNAVAILABLE -> SetupFailure.UNREACHABLE
    SessionFailureKind.NETWORK_UNAVAILABLE -> SetupFailure.NETWORK
    SessionFailureKind.AUTHENTICATION_REJECTED -> SetupFailure.SIGN_IN_REJECTED
    SessionFailureKind.INCOMPATIBLE_SERVER -> SetupFailure.NOT_TVHEADEND
    SessionFailureKind.SERVER_UPGRADE_REQUIRED -> SetupFailure.VERSION
    SessionFailureKind.SYNCHRONIZATION_FAILED -> when (operationFailure) {
        TvheadendFailure.ACCESS_DENIED -> SetupFailure.NO_PERMISSION
        TvheadendFailure.TIMEOUT -> SetupFailure.TIMEOUT
        TvheadendFailure.TRANSPORT_UNAVAILABLE -> SetupFailure.UNREACHABLE
        TvheadendFailure.NOT_SUPPORTED -> SetupFailure.VERSION
        else -> SetupFailure.OTHER
    }
    else -> SetupFailure.OTHER
}

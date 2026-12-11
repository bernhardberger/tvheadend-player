package at.bernhardberger.tvhplayer.appliance.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

class UpdateInstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION") // The typed parcelable overload is only available on API 33+.
    override fun onReceive(context: Context, intent: Intent) {
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (session == -1 || intent.action != "${context.packageName}.UPDATE_RESULT.$session") return
        synchronized(CompanionUpdater) {
            val target = UpdateTarget.entries.singleOrNull { UpdateStore(context, it).sessionId == session } ?: return
            val store = UpdateStore(context, target)
            val result = UpdatePolicy.installerResult(intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE))
            if (result == UpdateResult.PENDING_CONFIRMATION) {
                if (target == UpdateTarget.PLAYER && !store.manualCommit) {
                    store.rejectAutomaticPlayerConfirmation(session)
                    return
                }
                intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { confirmations[session] = it }
                store.setResult(result)
            } else {
                store.finishInstall(session, result, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    .orEmpty().filter { !it.isISOControl() }.take(500))
            }
        }
    }

    companion object {
        // This is a one-shot handoff, not part of the durable install result.
        private val confirmations = mutableMapOf<Int, Intent>()

        internal fun hasConfirmation(session: Int): Boolean = synchronized(CompanionUpdater) {
            session in confirmations
        }

        internal fun takeConfirmation(session: Int): Intent? = synchronized(CompanionUpdater) {
            confirmations.remove(session)
        }
    }
}

@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.playback

import at.bernhardberger.tvheadend.sdk.media3.PlaybackRecoveryReason
import at.bernhardberger.tvheadend.sdk.media3.PlaybackTargetResult
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvheadend.sdk.playback.LiveRetuneBudget
import at.bernhardberger.tvheadend.sdk.playback.LiveRetuneDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Retunes a live target may take without presenting before it fails: about a minute of
 * "Starting" (the first tune and two retunes, each bounded by the SDK's preparation timeout).
 */
internal const val UNPRESENTED_RETUNE_LIMIT = 2

/**
 * [AppPlaybackRuntime]'s live recovery bookkeeping: the dispatched recovery job, the epoch whose
 * attempt was admitted, the attempt budget and the attempt runner. The runtime decides admission
 * and retunes; each way of ending a recovery keeps its own cancel below, and they differ on purpose.
 */
@OptIn(ExperimentalTvheadendApi::class)
internal class LiveRecoveryController(
    private val scope: CoroutineScope,
    private val targetCommands: PlaybackTargetCommandSerialization,
    publishResolvedRecoveryPlayerState: (LiveRecoveryFence, PlaybackTargetResult?) -> Unit,
) {
    private var recoveryJob: Job? = null
    private var admittedRecovery: LiveRecoveryFence? = null

    /**
     * The recovery job running under the command lock. A newer recovery never cancels it there:
     * its retune may already have handed the SDK a source the app would then not own. It marks
     * the job [supersededJob] instead, waits for the lock and is admitted against whatever
     * target the job left.
     */
    private var serializedJob: Job? = null

    /** A [serializedJob] a newer recovery replaced: it ends as soon as it leaves the lock. */
    private var supersededJob: Job? = null

    /**
     * An admitted attempt an interruption pause stopped before it retuned: its target still owes
     * that retune. The attempt's budget is already spent, so resuming it claims none.
     */
    var interruptedRecovery: LiveRecoveryFence? = null
        private set

    /**
     * A recovery the SDK requested while an interruption pause or the viewer's Pause held its
     * target: never admitted, so it has claimed no attempt yet. It is admitted (and claims one)
     * once playback may continue.
     */
    var deferredRecovery: LiveRecoveryFence? = null
        private set
    private val recoveryBudget = LiveRetuneBudget()
    val recoveryAttempts = LiveRecoveryAttemptRunner(publishResolvedRecoveryPlayerState)

    /**
     * Runs one recovery in its own dispatched coroutine: [admitLocked] and [retryLocked] run
     * under the command lock, in that coroutine, so its job is the current job there.
     */
    fun dispatch(
        reason: PlaybackRecoveryReason,
        admitLocked: suspend (PlaybackRecoveryReason) -> Pair<LiveRecoveryFence, LiveRetuneDecision.Admitted>?,
        retryLocked: suspend (LiveRecoveryFence) -> PlaybackTargetResult?,
    ) {
        dispatchPlaybackRecovery(scope, reason) { dispatchedReason ->
            val currentJob = currentCoroutineContext().job
            recoveryJob?.takeUnless { it === currentJob }?.let { previous ->
                if (previous === serializedJob) supersededJob = previous else previous.cancel()
            }
            recoveryJob = currentJob
            admittedRecovery = null
            try {
                // Admit the attempt under the command lock, then wait for the backoff delay
                // without holding it so a channel change or Stop stays responsive meanwhile.
                val admitted = serialize(currentJob) {
                    admitLocked(dispatchedReason).also {
                        // Not admitted (dropped or deferred): it no longer owns the target, so a
                        // resume right after this admission must not take it for a running one.
                        if (it == null && recoveryJob === currentJob) recoveryJob = null
                    }
                }
                if (admitted != null) {
                    // Superseded during admission: the newer recovery owns the target now.
                    currentJob.ensureActive()
                    val (fence, attempt) = admitted
                    recoveryAttempts.run(fence) {
                        delay(attempt.delay)
                        serialize(currentJob) { retryLocked(fence) }
                    }
                }
            } finally {
                if (recoveryJob === currentJob) {
                    recoveryJob = null
                    admittedRecovery = null
                }
            }
        }
    }

    private suspend fun <T> serialize(job: Job, command: suspend () -> T?): T? =
        targetCommands.serialize(onClosed = { null }) {
            serializedJob = job
            try {
                command()
            } finally {
                if (serializedJob === job) serializedJob = null
                // Cancelled before the lock is released, so the newer recovery never runs beside it.
                if (supersededJob === job) {
                    supersededJob = null
                    job.cancel()
                }
            }
        }

    /**
     * Continues the [interruptedRecovery] once playback may continue: the caller has validated
     * its target. It retunes at once (the interruption already spaced it from the previous
     * attempt) and claims no attempt. A recovery that is already running owns the target instead.
     */
    fun resumeInterruptedLocked(
        retryLocked: suspend (LiveRecoveryFence) -> PlaybackTargetResult?,
        publishResumedLocked: (LiveRecoveryFence) -> Unit,
    ) {
        // A fresh identity: the stopped attempt's runner must not resolve this one when it unwinds.
        val fence = interruptedRecovery?.copy() ?: return
        interruptedRecovery = null
        // The retune serves a recovery requested meanwhile too.
        deferredRecovery = null
        if (recoveryJob?.isActive == true) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = currentCoroutineContext().job
            try {
                recoveryAttempts.run(fence) {
                    serialize(currentJob) { retryLocked(fence) }
                }
            } finally {
                if (recoveryJob === currentJob) {
                    recoveryJob = null
                    admittedRecovery = null
                }
            }
        }
        recoveryJob = job
        // Admitted again: a further interruption before it retunes keeps it owed once more.
        admittedRecovery = fence
        // It owns the presentation from here, before its job runs: the stopped attempt may still
        // be unwinding and must not republish over the Recovering state published next.
        recoveryAttempts.claim(fence)
        job.invokeOnCompletion { recoveryAttempts.releaseUnrun(fence) }
        publishResumedLocked(fence)
        job.start()
    }

    /**
     * An attempt found the viewer's own Pause holding its target: it stays owed, without
     * a new attempt, until the viewer plays again.
     */
    fun oweAgainLocked(fence: LiveRecoveryFence) {
        interruptedRecovery = fence
    }

    /** The owed retune no longer belongs to the playing target. */
    fun dropInterruptedLocked() {
        interruptedRecovery = null
    }

    fun deferLocked(fence: LiveRecoveryFence) {
        deferredRecovery = fence
    }

    /**
     * Takes the [deferredRecovery] for admission now; a recovery that is already running owns the
     * target instead, so it is dropped then.
     */
    fun takeDeferredLocked(): LiveRecoveryFence? {
        val fence = deferredRecovery ?: return null
        deferredRecovery = null
        return fence.takeUnless { recoveryJob?.isActive == true }
    }

    fun dropDeferredLocked() {
        deferredRecovery = null
    }

    /**
     * Whether the viewer's current start presented (its first frame rendered, or its audio
     * played) since the budget was last refilled ([resetBackoffLocked]). From then on, the
     * target's stalls draw on [recoveryBudget] alone, as for any playing channel.
     */
    private val presentedSinceRefill = AtomicBoolean(false)

    /**
     * Streams installed again for a start that has not presented: recovery retunes and the
     * automatic restarts (a resume, a reconnect). Only the viewer's refill clears it, so a channel
     * whose streams never present ends in its failure instead of a start that never ends. An
     * install the server refused stays on [recoveryBudget]'s backoff alone. Under the command lock.
     */
    private var unpresentedRetunes = 0

    /** The start presented: see [presentedSinceRefill]. Any thread. */
    fun notePresented() {
        presentedSinceRefill.set(true)
    }

    /**
     * Counts an automatic install of a start that has not presented, when it installed a stream.
     * Called under the command lock, so a viewer's start queued behind it refills only after.
     */
    fun noteRetuneLocked(result: PlaybackTargetResult?) {
        if (result?.isStarted == true && !presentedSinceRefill.get()) unpresentedRetunes++
    }

    /**
     * The start has taken its [UNPRESENTED_RETUNE_LIMIT] retunes without presenting: neither a
     * recovery nor an automatic restart may install it again until the viewer starts or retries.
     */
    fun unpresentedLimitReachedLocked(): Boolean =
        !presentedSinceRefill.get() && unpresentedRetunes >= UNPRESENTED_RETUNE_LIMIT

    fun nextAttemptLocked(): LiveRetuneDecision.Admitted? {
        if (unpresentedLimitReachedLocked()) return null
        return when (val decision = recoveryBudget.nextAttempt()) {
            is LiveRetuneDecision.Admitted -> decision
            LiveRetuneDecision.Exhausted -> null
        }
    }

    fun admitLocked(fence: LiveRecoveryFence) {
        admittedRecovery = fence
        // The newly admitted attempt now owns the target's recovery.
        interruptedRecovery = null
        deferredRecovery = null
    }

    /** An attempt for [targetEpoch] is waiting out its backoff or retuning, and not yet resolved. */
    fun attemptPendingFor(targetEpoch: Long): Boolean = recoveryAttempts.owns(targetEpoch)

    /** Only a viewer's start, Retry or Stop refills the budget: the viewer chose to try again. */
    fun resetBackoffLocked() {
        recoveryBudget.reset()
        unpresentedRetunes = 0
        presentedSinceRefill.set(false)
    }

    /**
     * Backgrounding ends an admitted or interrupted recovery, but not the job running this call.
     * Returns whether a recovery for [activeTargetEpoch] was still pending.
     */
    fun cancelOnBackgroundLocked(currentJob: Job, activeTargetEpoch: Long?): Boolean {
        val recoveryPending = activeTargetEpoch != null && (
            recoveryJob?.isActive == true && admittedRecovery?.targetEpoch == activeTargetEpoch ||
                interruptedRecovery?.targetEpoch == activeTargetEpoch ||
                deferredRecovery?.targetEpoch == activeTargetEpoch
            )
        interruptedRecovery = null
        deferredRecovery = null
        // A queued, un-admitted escalation must still reach admission and release
        // any target kept below. The SDK will not escalate that target again.
        if (admittedRecovery != null) {
            recoveryJob?.takeUnless { it === currentJob }?.cancel()
            if (recoveryJob !== currentJob) recoveryJob = null
            admittedRecovery = null
        }
        return recoveryPending
    }

    /** A stop ends any recovery; it never cancels the job running this stop. */
    fun cancelOnStopLocked(currentJob: Job) {
        recoveryJob?.takeUnless { it === currentJob }?.cancel()
        recoveryJob = null
        admittedRecovery = null
        interruptedRecovery = null
        deferredRecovery = null
    }

    /**
     * An interruption pause stops a live recovery, unless the interruption arrived inside that
     * recovery's own serialized attempt. An admitted attempt stays owed as [interruptedRecovery]:
     * the SDK does not escalate its target again, so only this obligation can still retune it.
     * An escalation still waiting for admission is left to reach it: admission then defers it
     * as [deferredRecovery].
     */
    fun cancelOnInterruptionLocked(currentJob: Job) {
        val job = recoveryJob
        if (job === currentJob) return
        if (job?.isActive == true && admittedRecovery == null) return
        if (job?.isActive == true) admittedRecovery?.let { interruptedRecovery = it }
        job?.cancel()
        recoveryJob = null
        admittedRecovery = null
    }

    /** Detach cancels any recovery and returns its job so detach can join it later. */
    fun cancelOnDetach(): Job? {
        val pendingRecovery = recoveryJob
        recoveryJob = null
        admittedRecovery = null
        interruptedRecovery = null
        deferredRecovery = null
        supersededJob?.cancel()
        supersededJob = null
        pendingRecovery?.cancel()
        return pendingRecovery
    }
}

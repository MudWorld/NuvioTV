package com.nuvio.tv.ui.screens.player

/**
 * Scrub / seek step sizes for remote D-pad and media keys.
 *
 * Android TV remotes fire repeated ACTION_DOWN events while a direction
 * key is held (`KeyEvent.repeatCount` increases). Mapping that count to
 * progressively larger steps makes long holds scrub faster without changing
 * the feel of a single tap.
 */
object PlayerScrubRates {
    const val STEP_SHORT_MS = 10_000L
    const val STEP_MEDIUM_MS = 20_000L
    const val STEP_LONG_MS = 30_000L
    const val STEP_VERY_LONG_MS = 60_000L

    private const val MEDIUM_REPEAT_THRESHOLD = 3
    private const val LONG_REPEAT_THRESHOLD = 8
    private const val VERY_LONG_REPEAT_THRESHOLD = 15

    /**
     * Returns the seek delta magnitude (always positive) for the given key
     * repeat count. Callers apply the sign for forward / backward.
     */
    fun stepMsForKeyRepeat(repeatCount: Int): Long {
        val count = repeatCount.coerceAtLeast(0)
        return when {
            count >= VERY_LONG_REPEAT_THRESHOLD -> STEP_VERY_LONG_MS
            count >= LONG_REPEAT_THRESHOLD -> STEP_LONG_MS
            count >= MEDIUM_REPEAT_THRESHOLD -> STEP_MEDIUM_MS
            else -> STEP_SHORT_MS
        }
    }

    // WatchParty: time-based acceleration. How long the key has been held (eventTime - downTime) picks the step,
    // so the speed no longer depends on the remote's repeat rate; longer titles get larger steps.
    private val HOLD_STAGES_MS = longArrayOf(0L, 600L, 1_500L, 3_000L, 5_000L, 8_000L)
    private val BASE_STEPS_MS = longArrayOf(10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 240_000L)
    private const val REFERENCE_DURATION_MS = 45L * 60_000L

    /** Factor for the length of the title: 22-min episode ≈ 0.5, 45 min = 1, 2-h film = 2 (clamped 0.5..2.5). */
    fun durationScale(durationMs: Long): Double {
        if (durationMs <= 0L) return 1.0
        return (durationMs.toDouble() / REFERENCE_DURATION_MS).coerceIn(0.5, 2.5)
    }

    fun stepMsForHold(heldMs: Long, durationMs: Long = 0L): Long {
        val held = heldMs.coerceAtLeast(0L)
        var stage = 0
        for (i in HOLD_STAGES_MS.indices) if (held >= HOLD_STAGES_MS[i]) stage = i
        if (stage == 0) return STEP_SHORT_MS
        val scaled = (BASE_STEPS_MS[stage] * durationScale(durationMs)).toLong()
        // round to 5 s, never below the single-tap step, never above 1/12 of the title
        var step = ((scaled + 2_500L) / 5_000L) * 5_000L
        step = step.coerceAtLeast(STEP_SHORT_MS)
        if (durationMs > 0L) step = step.coerceAtMost((durationMs / 12L).coerceAtLeast(STEP_SHORT_MS))
        return step
    }

    fun deltaMsForHold(heldMs: Long, durationMs: Long, forward: Boolean): Long {
        val step = stepMsForHold(heldMs, durationMs)
        return if (forward) step else -step
    }

    /** Key event variant: a first press (repeatCount 0) is always the short step. */
    fun deltaMsForKeyEvent(event: android.view.KeyEvent, durationMs: Long, forward: Boolean): Long {
        if (event.repeatCount <= 0) return if (forward) STEP_SHORT_MS else -STEP_SHORT_MS
        return deltaMsForHold(event.eventTime - event.downTime, durationMs, forward)
    }

    /** Signed delta for a left/rewind (negative) or right/forward (positive) scrub. */
    fun deltaMsForKeyRepeat(repeatCount: Int, forward: Boolean): Long {
        val step = stepMsForKeyRepeat(repeatCount)
        return if (forward) step else -step
    }
}

package com.example.fslapp

import kotlin.math.min

/**
 * Turns noisy per-frame predictions into stable letters for the word builder.
 * Pure Kotlin (no Android imports) so it can be unit-tested on the JVM.
 *
 * Rules:
 *  - A frame counts as a vote only if the hand is present, confidence >= minConfidence and the
 *    best guess beats the second best by at least minMargin.
 *  - A frame with a hand but a too-close top two is "ambiguous": it casts no vote, and it
 *    pauses the release timer, so holding a borderline sign does not commit the letter twice.
 *  - A letter is "stable" when it has at least minVotes of the last windowSize frames.
 *  - A stable letter is committed once, after it has stayed stable for holdMs.
 *  - The same letter can be committed again only after the sign was lost for releaseMs
 *    (hand removed / no stable letter) or a different letter became stable.
 *    This is how you type double letters: lower your hand briefly between them.
 */
class LetterStabilizer(
    private val letters: List<Char>,
    private val windowSize: Int = 10,
    private val minConfidence: Float = 0.60f,
    private val minMargin: Float = 0.15f,
    private val minVotes: Int = 6,
    private val holdMs: Long = 700L,
    private val releaseMs: Long = 400L,
) {
    data class Output(
        val letter: Char?,       // letter currently considered stable, or null
        val confidence: Float,   // mean confidence of the frames voting for it
        val holdProgress: Float, // 0..1 progress toward committing it
        val committed: Char?,    // non-null only on the frame the letter is added to the word
    )

    private val labels = ArrayDeque<Int>()   // -1 = no hand or low confidence
    private val confs = ArrayDeque<Float>()
    private var stableLabel = -1
    private var stableSince = 0L
    private var lostSince = -1L
    private var committed = false

    init {
        require(minVotes in 1..windowSize) { "minVotes must be between 1 and windowSize" }
    }

    /** labelIdx = -1 when no hand was found in the frame. margin = best minus second-best probability. */
    fun update(labelIdx: Int, conf: Float, nowMs: Long, margin: Float = 1f): Output {
        // -1 = no hand / low confidence, -2 = hand present but the top two guesses are too close
        val vote = when {
            labelIdx < 0 || conf < minConfidence -> -1
            margin < minMargin -> -2
            else -> labelIdx
        }
        labels.addLast(vote)
        confs.addLast(if (vote >= 0) conf else 0f)
        while (labels.size > windowSize) {
            labels.removeFirst()
            confs.removeFirst()
        }

        val counts = HashMap<Int, Int>()
        for (l in labels) if (l >= 0) counts[l] = (counts[l] ?: 0) + 1
        val top = counts.maxByOrNull { it.value }
        val candidate = if (top != null && top.value >= minVotes) top.key else -1

        if (candidate == stableLabel) {
            lostSince = -1L
        } else if (candidate == -1) {
            // Brief dropouts are tolerated so a held letter is not committed twice.
            // An ambiguous frame (hand present, top two too close) pauses the timer instead.
            if (vote != -2) {
                if (lostSince < 0) lostSince = nowMs
                if (nowMs - lostSince >= releaseMs) {
                    stableLabel = -1
                    committed = false
                    lostSince = -1L
                }
            }
        } else {
            stableLabel = candidate
            stableSince = nowMs
            committed = false
            lostSince = -1L
        }

        var commit: Char? = null
        var progress = 0f
        var meanConf = 0f
        if (stableLabel >= 0) {
            var sum = 0f
            var n = 0
            for (i in labels.indices) {
                if (labels[i] == stableLabel) { sum += confs[i]; n++ }
            }
            meanConf = if (n > 0) sum / n else 0f
            val held = nowMs - stableSince
            progress = min(1f, held.toFloat() / holdMs)
            if (!committed && held >= holdMs) {
                committed = true
                commit = letters[stableLabel]
            }
            if (committed) progress = 1f
        }
        return Output(if (stableLabel >= 0) letters[stableLabel] else null, meanConf, progress, commit)
    }

    fun reset() {
        labels.clear(); confs.clear()
        stableLabel = -1; stableSince = 0L; lostSince = -1L; committed = false
    }
}

package com.example.fslapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterStabilizerTest {
    private val letters = "ABCDEFGHIKLMNOPQRSTUVWXY".toList()
    private val a = letters.indexOf('A')
    private val b = letters.indexOf('B')
    private val m = letters.indexOf('M')
    private val n = letters.indexOf('N')

    private fun onehot(i: Int, c: Float): FloatArray {
        val p = FloatArray(letters.size) { (1f - c) / (letters.size - 1) }
        p[i] = c
        return p
    }

    private fun two(i: Int, pi: Float, j: Int, pj: Float): FloatArray {
        val rest = (1f - pi - pj) / (letters.size - 2)
        val p = FloatArray(letters.size) { rest }
        p[i] = pi
        p[j] = pj
        return p
    }

    /** Feeds frames at about 30 fps and records every letter that gets typed. */
    private class Run(val stab: LetterStabilizer) {
        var nowMs = 0L
        val typed = StringBuilder()
        fun feed(frame: FloatArray?, count: Int) {
            repeat(count) {
                stab.update(frame, nowMs).committed?.let { typed.append(it) }
                nowMs += 33
            }
        }
    }

    private fun framesToType(stab: LetterStabilizer): Int {
        val run = Run(stab)
        var frames = 0
        while (run.typed.isEmpty() && frames < 300) {
            run.feed(onehot(a, 0.9f), 1)
            frames++
        }
        return frames
    }

    @Test fun steadySignIsTypedOnce() {
        val r = Run(LetterStabilizer(letters)); r.feed(onehot(a, 0.9f), 150)
        assertEquals("A", r.typed.toString())
    }

    @Test fun changingLetterNeedsNoPause() {
        val r = Run(LetterStabilizer(letters)); r.feed(onehot(a, 0.9f), 30); r.feed(onehot(b, 0.9f), 30)
        assertEquals("AB", r.typed.toString())
    }

    @Test fun shortDropoutDoesNotDoubleTheLetter() {
        val r = Run(LetterStabilizer(letters)); r.feed(onehot(a, 0.9f), 30); r.feed(null, 3); r.feed(onehot(a, 0.9f), 30)
        assertEquals("A", r.typed.toString())
    }

    @Test fun loweringTheHandTypesADoubleLetter() {
        val r = Run(LetterStabilizer(letters)); r.feed(onehot(a, 0.9f), 30); r.feed(null, 15); r.feed(onehot(a, 0.9f), 30)
        assertEquals("AA", r.typed.toString())
    }

    @Test fun ambiguousPairIsNeverTyped() {
        val r = Run(LetterStabilizer(letters)); r.feed(two(m, 0.5f, n, 0.4f), 90)
        assertEquals("", r.typed.toString())
    }

    @Test fun clearLetterIsTypedEvenWithARunnerUp() {
        val r = Run(LetterStabilizer(letters)); r.feed(two(m, 0.7f, n, 0.2f), 60)
        assertEquals("M", r.typed.toString())
    }

    @Test fun lowConfidenceFramesAreIgnored() {
        val r = Run(LetterStabilizer(letters)); r.feed(onehot(a, 0.3f), 90)
        assertEquals("", r.typed.toString())
    }

    @Test fun singleFrameGlitchIsIgnored() {
        val r = Run(LetterStabilizer(letters))
        r.feed(onehot(a, 0.9f), 20); r.feed(onehot(b, 0.95f), 1); r.feed(onehot(a, 0.9f), 20)
        assertEquals("A", r.typed.toString())
    }

    @Test fun fasterPresetTypesSooner() {
        val fast = framesToType(LetterStabilizer(letters, 250L, 0.50f))
        val balanced = framesToType(LetterStabilizer(letters))
        val careful = framesToType(LetterStabilizer(letters, 450L, 0.60f))
        assertTrue(fast < balanced && balanced < careful)
    }
}

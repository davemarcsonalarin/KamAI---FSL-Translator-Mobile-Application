package com.example.fslapp

import android.content.Context

/** User-adjustable options. Saved on the phone, so they survive restarting the app. */
data class AppSettings(
    val holdMs: Int = 350,        // time a clear, steady sign needs before its letter is typed
    val strictness: Int = 55,     // percent of evidence needed to type a letter
    val showTop3: Boolean = true, // show the three best guesses instead of one
    val showCrop: Boolean = true, // show the hand crop the model sees
    val showStats: Boolean = true,// show hand / model / fps timing
    val haptics: Boolean = true,  // short vibration tick when a letter is typed
) {
    val threshold: Float get() = strictness / 100f

    data class Preset(val name: String, val holdMs: Int, val strictness: Int)

    companion object {
        const val HOLD_MIN = 150
        const val HOLD_MAX = 800
        const val STRICT_MIN = 45
        const val STRICT_MAX = 65

        val PRESETS = listOf(
            Preset("Fast", 250, 50),
            Preset("Balanced", 350, 55),
            Preset("Careful", 450, 60),
        )

        private const val PREFS = "fsl_settings"

        fun load(ctx: Context): AppSettings {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val d = AppSettings()
            return AppSettings(
                holdMs = p.getInt("holdMs", d.holdMs).coerceIn(HOLD_MIN, HOLD_MAX),
                strictness = p.getInt("strictness", d.strictness).coerceIn(STRICT_MIN, STRICT_MAX),
                showTop3 = p.getBoolean("showTop3", d.showTop3),
                showCrop = p.getBoolean("showCrop", d.showCrop),
                showStats = p.getBoolean("showStats", d.showStats),
                haptics = p.getBoolean("haptics", d.haptics),
            )
        }

        fun save(ctx: Context, s: AppSettings) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("holdMs", s.holdMs)
                .putInt("strictness", s.strictness)
                .putBoolean("showTop3", s.showTop3)
                .putBoolean("showCrop", s.showCrop)
                .putBoolean("showStats", s.showStats)
                .putBoolean("haptics", s.haptics)
                .apply()
        }
    }
}

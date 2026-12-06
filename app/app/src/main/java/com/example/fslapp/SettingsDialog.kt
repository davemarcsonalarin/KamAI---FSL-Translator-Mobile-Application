package com.example.fslapp

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

private class SliderRow(
    val view: View,
    private val bar: SeekBar,
    private val label: TextView,
    private val title: String,
    private val lo: Int,
    private val fmt: (Int) -> String,
) {
    /** Moves the slider from code (used by the preset buttons). */
    fun set(value: Int) {
        bar.progress = value - lo
        label.text = "$title: ${fmt(value)}"
    }
}

private fun makeSlider(
    ctx: Context, title: String, hint: String, lo: Int, hi: Int, start: Int,
    fmt: (Int) -> String, onValue: (Int) -> Unit,
): SliderRow {
    val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(ctx, 10), 0, 0)
    }
    val label = TextView(ctx).apply { textSize = 16f }
    val bar = SeekBar(ctx).apply { this.max = hi - lo }
    val hintView = TextView(ctx).apply { text = hint; textSize = 12f; alpha = 0.7f }
    box.addView(label)
    box.addView(bar)
    box.addView(hintView)
    val row = SliderRow(box, bar, label, title, lo, fmt)
    row.set(start)
    bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
            val v = lo + progress
            label.text = "$title: ${fmt(v)}"
            if (fromUser) onValue(v)
        }
        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) {}
    })
    return row
}

/** Shows the settings dialog. [onChange] is called on every change so it applies live. */
fun showSettingsDialog(activity: AppCompatActivity, initial: AppSettings, onChange: (AppSettings) -> Unit) {
    var s = initial
    fun change(next: AppSettings) { s = next; onChange(next) }

    val builder = AlertDialog.Builder(activity)
    val ctx = builder.context
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), dp(ctx, 4))
    }

    fun section(text: String) = TextView(ctx).apply {
        this.text = text
        textSize = 14f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(ctx, 14), 0, 0)
    }

    val hold = makeSlider(
        ctx, "Hold time", "How long a clear sign must be held before its letter is typed. Lower is faster.",
        AppSettings.HOLD_MIN, AppSettings.HOLD_MAX, s.holdMs, { "$it ms" }
    ) { change(s.copy(holdMs = it)) }

    val strict = makeSlider(
        ctx, "Strictness", "How sure the app must be. Higher gives fewer wrong letters but slower typing.",
        AppSettings.STRICT_MIN, AppSettings.STRICT_MAX, s.strictness, { "$it%" }
    ) { change(s.copy(strictness = it)) }

    val presetRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    for (p in AppSettings.PRESETS) {
        val b = Button(ctx).apply {
            text = p.name
            setOnClickListener {
                hold.set(p.holdMs)
                strict.set(p.strictness)
                change(s.copy(holdMs = p.holdMs, strictness = p.strictness))
            }
        }
        presetRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    fun toggle(text: String, checked: Boolean, onToggle: (Boolean) -> Unit) = SwitchCompat(ctx).apply {
        this.text = text
        isChecked = checked
        setPadding(0, dp(ctx, 10), 0, dp(ctx, 10))
        setOnCheckedChangeListener { _, c -> onToggle(c) }
    }

    root.addView(section("Typing speed"))
    root.addView(presetRow)
    root.addView(hold.view)
    root.addView(strict.view)
    root.addView(section("Display and feedback"))
    root.addView(toggle("Show top 3 guesses", s.showTop3) { change(s.copy(showTop3 = it)) })
    root.addView(toggle("Show hand crop", s.showCrop) { change(s.copy(showCrop = it)) })
    root.addView(toggle("Show timing stats", s.showStats) { change(s.copy(showStats = it)) })
    root.addView(toggle("Vibrate when a letter is typed", s.haptics) { change(s.copy(haptics = it)) })

    builder.setTitle("Settings")
        .setView(ScrollView(ctx).apply { addView(root) })
        .setPositiveButton("Done", null)
        .setNeutralButton("Reset") { _, _ -> change(AppSettings()) }
        .show()
}

package com.example.fslapp

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.method.ScrollingMovementMethod
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.slider.Slider
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Camera frame -> MediaPipe hand tracking -> square hand crop -> TFLite classifier
 * -> temporal stabilizer -> word builder. Everything runs on the phone; no network is used.
 */
class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS = "fsl_settings"
        const val KEY_DEBUG = "debug"
        const val KEY_HAPTICS = "haptics"
        const val KEY_TEXT_SIZE = "text_size"
        const val DEFAULT_TEXT_SIZE = 28f
    }

    // views
    private lateinit var previewView: PreviewView
    private lateinit var cropPreview: ImageView
    private lateinit var debugCard: LinearLayout
    private lateinit var debugText: TextView
    private lateinit var statusDot: View
    private lateinit var statusLabel: TextView
    private lateinit var letterText: TextView
    private lateinit var confText: TextView
    private lateinit var holdBar: LinearProgressIndicator
    private lateinit var wordText: TextView
    private lateinit var messageCard: LinearLayout
    private lateinit var messageTitle: TextView
    private lateinit var messageBody: TextView
    private lateinit var messagePrimary: MaterialButton
    private lateinit var messageSecondary: MaterialButton

    // pipeline
    private var classifier: FslClassifier? = null
    private var tracker: HandTracker? = null
    private var stabilizer: LetterStabilizer? = null
    private lateinit var analysisExecutor: ExecutorService
    private var lastTimestampMs = 0L
    private var lastFrameNs = 0L
    private var avgHandMs = 0f
    private var avgModelMs = 0f
    private var avgFps = 0f

    // state
    private val word = StringBuilder()
    private var cameraStarted = false
    private var handVisible: Boolean? = null

    // settings
    private lateinit var prefs: SharedPreferences
    @Volatile private var debugMode = false
    private var hapticsOn = true
    private var wordSizeSp = DEFAULT_TEXT_SIZE

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                messageCard.visibility = View.GONE
                startCamera()
            } else {
                showPermissionMessage()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        cropPreview = findViewById(R.id.cropPreview)
        debugCard = findViewById(R.id.debugCard)
        debugText = findViewById(R.id.debugText)
        statusDot = findViewById(R.id.statusDot)
        statusLabel = findViewById(R.id.statusLabel)
        letterText = findViewById(R.id.letterText)
        confText = findViewById(R.id.confText)
        holdBar = findViewById(R.id.holdBar)
        wordText = findViewById(R.id.wordText)
        messageCard = findViewById(R.id.messageCard)
        messageTitle = findViewById(R.id.messageTitle)
        messageBody = findViewById(R.id.messageBody)
        messagePrimary = findViewById(R.id.messagePrimary)
        messageSecondary = findViewById(R.id.messageSecondary)

        // saved settings
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        debugMode = prefs.getBoolean(KEY_DEBUG, false)
        hapticsOn = prefs.getBoolean(KEY_HAPTICS, true)
        wordSizeSp = prefs.getFloat(KEY_TEXT_SIZE, DEFAULT_TEXT_SIZE)
        wordText.textSize = wordSizeSp
        wordText.movementMethod = ScrollingMovementMethod()
        debugCard.visibility = if (debugMode) View.VISIBLE else View.GONE
        setHandState(false)

        applyInsets()

        // buttons
        findViewById<ImageButton>(R.id.settingsButton).setOnClickListener { showSettings() }
        findViewById<ImageButton>(R.id.copyButton).setOnClickListener { copyWord() }
        findViewById<MaterialButton>(R.id.spaceButton).setOnClickListener {
            if (word.isNotEmpty() && word.last() != ' ') {
                word.append(' ')
                refreshWord()
            }
        }
        findViewById<MaterialButton>(R.id.backButton).setOnClickListener {
            if (word.isNotEmpty()) word.deleteCharAt(word.length - 1)
            refreshWord()
        }
        findViewById<MaterialButton>(R.id.clearButton).setOnClickListener {
            word.clear()
            refreshWord()
        }

        analysisExecutor = Executors.newSingleThreadExecutor()

        try {
            val c = FslClassifier(this)
            classifier = c
            tracker = HandTracker(this)
            stabilizer = LetterStabilizer(c.letters)
        } catch (e: Exception) {
            // Most likely cause on first run: a file is missing from app/src/main/assets.
            showSetupError(e.message ?: "A model file could not be loaded.")
            return
        }

        if (hasCameraPermission()) startCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    override fun onResume() {
        super.onResume()
        // coming back from the system settings screen after granting the camera
        if (classifier != null && !cameraStarted && hasCameraPermission()) {
            messageCard.visibility = View.GONE
            startCamera()
        }
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        cameraStarted = true
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST) // drop frames when busy
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { image -> analyze(image) }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                cameraStarted = false
                showSetupError("Could not start the camera: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(image: ImageProxy) {
        val trk = tracker
        val cls = classifier
        val stab = stabilizer
        if (trk == null || cls == null || stab == null) { image.close(); return }
        try {
            val upright = rotate(image.toBitmap(), image.imageInfo.rotationDegrees)

            var ts = SystemClock.uptimeMillis()
            if (ts <= lastTimestampMs) ts = lastTimestampMs + 1   // MediaPipe needs increasing timestamps
            lastTimestampMs = ts

            val t0 = System.nanoTime()
            val box = trk.detect(upright, ts)
            val t1 = System.nanoTime()

            var crop: Bitmap? = null
            var idx = -1
            var conf = 0f
            var margin = 1f
            var top: List<Pair<Int, Float>> = emptyList()
            if (box != null) {
                val cropBmp = cropSquare(upright, box)
                crop = cropBmp
                val r = cls.classify(cropBmp)
                idx = r.index
                conf = r.confidence
                margin = r.margin
                top = r.top
            }
            val t2 = System.nanoTime()

            val out = stab.update(idx, conf, SystemClock.uptimeMillis(), margin)

            // running averages for the debug readout
            val handMs = (t1 - t0) / 1e6f
            val modelMs = (t2 - t1) / 1e6f
            val now = System.nanoTime()
            val fps = if (lastFrameNs == 0L) 0f else 1e9f / (now - lastFrameNs)
            lastFrameNs = now
            avgHandMs = ema(avgHandMs, handMs)
            avgFps = ema(avgFps, fps)
            if (box != null) avgModelMs = ema(avgModelMs, modelMs)

            val showDebug = debugMode
            val rawText = if (!showDebug) "" else if (box == null) "No hand detected"
                          else "Raw: " + top.joinToString("  ") { "${cls.letters[it.first]} ${(it.second * 100).toInt()}%" }

            runOnUiThread {
                val hand = box != null
                setHandState(hand)

                if (showDebug) {
                    cropPreview.setImageBitmap(crop)
                    debugText.text = "hand %.0f ms | model %.0f ms | %.0f fps\n%s"
                        .format(avgHandMs, avgModelMs, avgFps, rawText)
                }

                if (out.letter != null) {
                    letterText.text = out.letter.toString()
                    letterText.alpha = 1f
                    confText.text = "${(out.confidence * 100).toInt()}% confident"
                } else {
                    letterText.text = "–"
                    letterText.alpha = 0.4f
                    confText.text = if (hand) "Hold the sign steady" else "Show your hand to the camera"
                }
                holdBar.progress = (out.holdProgress * 100).toInt()

                out.committed?.let {
                    word.append(it)
                    refreshWord()
                    onLetterAdded()
                }
            }
        } catch (e: Exception) {
            runOnUiThread { Toast.makeText(this, "Frame error: ${e.message}", Toast.LENGTH_SHORT).show() }
        } finally {
            image.close()
        }
    }

    // ------------------------------------------------------------------
    // UI helpers
    // ------------------------------------------------------------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun applyInsets() {
        val topArea = findViewById<View>(R.id.topArea)
        val bottomPanel = findViewById<View>(R.id.bottomPanel)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topArea.setPadding(bars.left + dp(12), bars.top + dp(8), bars.right + dp(12), 0)
            bottomPanel.setPadding(bars.left + dp(16), dp(16), bars.right + dp(16), bars.bottom + dp(12))
            insets
        }
        ViewCompat.requestApplyInsets(findViewById(R.id.root))
    }

    private fun setHandState(visible: Boolean) {
        if (handVisible == visible) return
        handVisible = visible
        statusLabel.text = if (visible) "Hand detected" else "No hand"
        val color = ContextCompat.getColor(this, if (visible) R.color.hand_on else R.color.hand_off)
        statusDot.backgroundTintList = ColorStateList.valueOf(color)
    }

    private fun refreshWord() {
        wordText.text = word
        wordText.post {
            val layout = wordText.layout ?: return@post
            val visibleH = wordText.height - wordText.compoundPaddingTop - wordText.compoundPaddingBottom
            val y = layout.getLineTop(wordText.lineCount) - visibleH
            wordText.scrollTo(0, if (y > 0) y else 0)
        }
    }

    private fun onLetterAdded() {
        if (hapticsOn) letterText.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        letterText.animate().cancel()
        letterText.animate().scaleX(1.15f).scaleY(1.15f).setDuration(90).withEndAction {
            letterText.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
        }.start()
    }

    private fun copyWord() {
        if (word.isEmpty()) {
            Toast.makeText(this, "Nothing to copy yet", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("FSL text", word.toString()))
        // Android 13+ shows its own "copied" confirmation
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------
    // Error / permission states
    // ------------------------------------------------------------------

    private fun showPermissionMessage() {
        messageTitle.text = "Camera access needed"
        messageBody.text = "The app reads your hand signs through the camera. Nothing is recorded or sent anywhere."
        messagePrimary.visibility = View.VISIBLE
        messagePrimary.text = "Allow camera"
        messagePrimary.setOnClickListener { permissionLauncher.launch(Manifest.permission.CAMERA) }
        messageSecondary.visibility = View.VISIBLE
        messageSecondary.text = "Open app settings"
        messageSecondary.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        }
        messageCard.visibility = View.VISIBLE
        confText.text = "Camera is off"
    }

    private fun showSetupError(detail: String) {
        messageTitle.text = "Something went wrong"
        messageBody.text = detail
        messagePrimary.visibility = View.GONE
        messageSecondary.visibility = View.GONE
        messageCard.visibility = View.VISIBLE
        confText.text = "Not running"
    }

    // ------------------------------------------------------------------
    // Settings sheet
    // ------------------------------------------------------------------

    private fun showSettings() {
        val dialog = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_settings, null)

        val debugSwitch = v.findViewById<MaterialSwitch>(R.id.debugSwitch)
        val hapticsSwitch = v.findViewById<MaterialSwitch>(R.id.hapticsSwitch)
        val slider = v.findViewById<Slider>(R.id.textSizeSlider)

        debugSwitch.isChecked = debugMode
        hapticsSwitch.isChecked = hapticsOn
        slider.value = wordSizeSp.coerceIn(20f, 40f)

        debugSwitch.setOnCheckedChangeListener { _, on ->
            debugMode = on
            prefs.edit().putBoolean(KEY_DEBUG, on).apply()
            debugCard.visibility = if (on) View.VISIBLE else View.GONE
        }
        hapticsSwitch.setOnCheckedChangeListener { _, on ->
            hapticsOn = on
            prefs.edit().putBoolean(KEY_HAPTICS, on).apply()
        }
        slider.addOnChangeListener { _, value, _ ->
            wordSizeSp = value
            wordText.textSize = value
            prefs.edit().putFloat(KEY_TEXT_SIZE, value).apply()
        }

        // tapping anywhere on a row toggles its switch
        v.findViewById<View>(R.id.rowDebug).setOnClickListener { debugSwitch.toggle() }
        v.findViewById<View>(R.id.rowHaptics).setOnClickListener { hapticsSwitch.toggle() }

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            null
        }
        v.findViewById<TextView>(R.id.versionText).text = "Version ${version ?: "1.0"}"

        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
    }

    // ------------------------------------------------------------------

    private fun ema(prev: Float, x: Float) = if (prev == 0f) x else 0.9f * prev + 0.1f * x

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return src
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor.shutdown()
        tracker?.close()
        classifier?.close()
    }
}
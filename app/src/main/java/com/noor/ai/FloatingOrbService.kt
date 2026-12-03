package com.noor.ai

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import java.util.Locale
import kotlin.math.abs

class FloatingOrbService : Service(), TextToSpeech.OnInitListener {

    private var windowManager: WindowManager? = null
    private var orbContainer: FrameLayout? = null
    private var orbLabel: TextView? = null
    private var pulseAnimator: ValueAnimator? = null
    private var floatAnimator: ValueAnimator? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isLiveActive = true
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        const val CHANNEL_ID = "noor_floating_orb_channel"
        const val NOTIF_ID = 2002
        const val ACTION_VOL_UP_DOUBLE = "com.noor.ai.ACTION_VOL_UP_DOUBLE"
        const val ACTION_VOL_DOWN_DOUBLE = "com.noor.ai.ACTION_VOL_DOWN_DOUBLE"
        const val ACTION_STOP_ORB = "com.noor.ai.ACTION_STOP_ORB"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIF_ID, buildNotification("NOOR live active hai (Volume - 2x se OFF)"))
        tts = TextToSpeech(this, this)
        showFloatingOrb()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_VOL_UP_DOUBLE -> {
                showFloatingOrb()
                setLiveState(true, "Ji jaan, main live aa gayi hoon. Boliye, main aapki kya madad karoon?", startListenAfter = true)
            }
            ACTION_VOL_DOWN_DOUBLE, ACTION_STOP_ORB -> {
                isLiveActive = false
                stopListening()
                speakNow("Theek hai, NOOR band kar di gayi hai. Zaroorat par Volume plus do dafa dabayein.")
                mainHandler.postDelayed({ stopSelf() }, 550L)
                return START_NOT_STICKY
            }
            else -> {
                showFloatingOrb()
                setLiveState(true, null, startListenAfter = false)
            }
        }
        return START_STICKY
    }

    private fun setLiveState(active: Boolean, announcement: String?, startListenAfter: Boolean) {
        isLiveActive = active
        if (!announcement.isNullOrBlank()) {
            speakNow(announcement)
            if (startListenAfter) {
                mainHandler.postDelayed({
                    if (isLiveActive) startVoiceListening()
                }, 1500L)
            }
        } else if (startListenAfter && isLiveActive) {
            startVoiceListening()
        }
    }

    private fun showFloatingOrb() {
        if (orbContainer != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val sizePx = (80 * density).toInt()

        val circleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#101A36"))
            setStroke((3 * density).toInt(), Color.parseColor("#00E5FF"))
        }

        val labelView = TextView(this).apply {
            text = "NOOR"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
        }
        orbLabel = labelView

        val container = FrameLayout(this).apply {
            background = circleBg
            elevation = 14f
            addView(
                labelView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (150 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        container.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                    }
                    params.x = (initialX + dx).coerceAtLeast(0)
                    params.y = (initialY + dy).coerceAtLeast(0)
                    try {
                        windowManager?.updateViewLayout(container, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        v.performClick()
                        setLiveState(true, "Ji boliye, main dhyan se sun rahi hoon.", startListenAfter = true)
                    }
                    true
                }
                else -> false
            }
        }

        pulseAnimator = ValueAnimator.ofFloat(0.95f, 1.08f).apply {
            duration = 1100L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val scale = anim.animatedValue as Float
                container.scaleX = scale
                container.scaleY = scale
            }
            start()
        }

        floatAnimator = ValueAnimator.ofFloat(-7f * density, 7f * density).apply {
            duration = 1550L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                container.translationY = anim.animatedValue as Float
            }
            start()
        }

        try {
            windowManager?.addView(container, params)
            orbContainer = container
        } catch (_: Exception) {
        }
    }

    private fun startVoiceListening() {
        if (!isLiveActive || isListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speakNow("Aapke phone mein voice recognition dastiyab nahi hai.")
            return
        }

        mainHandler.post {
            try {
                speechRecognizer?.destroy()
                val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer = recognizer

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        orbLabel?.text = "SUNO"
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        isListening = false
                        orbLabel?.text = "NOOR"
                    }
                    override fun onError(error: Int) {
                        isListening = false
                        orbLabel?.text = "NOOR"
                    }
                    override fun onResults(results: Bundle?) {
                        isListening = false
                        orbLabel?.text = "NOOR"
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        if (spoken.isNotEmpty()) {
                            handleSpokenCommand(spoken)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                recognizer.startListening(intent)
            } catch (_: Exception) {
                isListening = false
                orbLabel?.text = "NOOR"
            }
        }
    }

    private fun stopListening() {
        isListening = false
        orbLabel?.text = "NOOR"
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.destroy()
                speechRecognizer = null
            } catch (_: Exception) {
            }
        }
    }

    private fun handleSpokenCommand(spoken: String) {
        val lower = spoken.lowercase(Locale.ROOT)
        when {
            lower.contains("band") || lower.contains("off") || lower.contains("ruk") || lower.contains("khamosh") -> {
                isLiveActive = false
                stopListening()
                speakNow("Acha ji, main khamosh ho gayi hoon. Jab zaroorat ho to Volume plus do dafa dabayein.")
                mainHandler.postDelayed({ stopSelf() }, 600L)
            }
            lower.contains("rasta") || lower.contains("raasta") || lower.contains("camera") || lower.contains("chalo") -> {
                speakNow("Rasta mode tayar hai. Aage aaram se barhein, main har rukawat par aapko aagah karoon gi.")
            }
            lower.contains("naam") -> {
                val savedName = getSharedPreferences("noor_ai_prefs", Context.MODE_PRIVATE)
                    .getString("permanent_user_name", "")
                    .orEmpty()
                    .trim()
                if (savedName.isNotEmpty()) {
                    speakNow("Aapka naam $savedName hai, aur main aapke saath hoon.")
                } else {
                    speakNow("Main NOOR hoon, aapki madad ke liye hazir hoon.")
                }
            }
            else -> {
                speakNow("Aapne kaha: $spoken. Main aapki poori madad ke liye tayar hoon.")
            }
        }
    }

    private fun configureVoice() {
        val engine = tts ?: return
        val candidates = listOf(
            Locale("ur", "PK"),
            Locale("hi", "IN"),
            Locale.US
        )
        for (loc in candidates) {
            val status = engine.isLanguageAvailable(loc)
            if (status == TextToSpeech.LANG_AVAILABLE ||
                status == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                status == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
            ) {
                engine.language = loc
                break
            }
        }
        engine.setPitch(1.02f)
        engine.setSpeechRate(0.86f)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            configureVoice()
            ttsReady = true
            pendingSpeech?.let {
                pendingSpeech = null
                speakNow(it)
            }
        }
    }

    private fun speakNow(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "noor_orb_tts")
        } else {
            pendingSpeech = text
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "NOOR Live Floating Orb",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NOOR AI")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        stopListening()
        pulseAnimator?.cancel()
        floatAnimator?.cancel()
        orbContainer?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        orbContainer = null
        orbLabel = null
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

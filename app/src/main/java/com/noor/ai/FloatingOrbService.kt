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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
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
    private var pulseAnimator: ValueAnimator? = null
    private var floatAnimator: ValueAnimator? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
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
        startForeground(NOTIF_ID, buildNotification("NOOR live gol button chal raha hai (Volume - 2x se OFF)"))
        tts = TextToSpeech(this, this)
        showFloatingOrb()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_VOL_UP_DOUBLE -> {
                showFloatingOrb()
                setLiveState(true, "NOOR live active ho gayi hai.")
            }
            ACTION_VOL_DOWN_DOUBLE, ACTION_STOP_ORB -> {
                isLiveActive = false
                speakNow("NOOR off kar di gayi hai.")
                mainHandler.postDelayed({ stopSelf() }, 450L)
                return START_NOT_STICKY
            }
            else -> {
                showFloatingOrb()
                setLiveState(true, null)
            }
        }
        return START_STICKY
    }

    private fun setLiveState(active: Boolean, announcement: String?) {
        isLiveActive = active
        if (!announcement.isNullOrBlank()) {
            speakNow(announcement)
        }
    }

    private fun showFloatingOrb() {
        if (orbContainer != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val sizePx = (78 * density).toInt()

        val circleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#16213E"))
            setStroke((3 * density).toInt(), Color.parseColor("#00E5FF"))
        }

        val labelView = TextView(this).apply {
            text = "NOOR"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
        }

        val container = FrameLayout(this).apply {
            background = circleBg
            elevation = 12f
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
            y = (140 * density).toInt()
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
                        setLiveState(true, "Ji boliye, main sun rahi hoon.")
                    }
                    true
                }
                else -> false
            }
        }

        pulseAnimator = ValueAnimator.ofFloat(0.95f, 1.07f).apply {
            duration = 1150L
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

        floatAnimator = ValueAnimator.ofFloat(-6f * density, 6f * density).apply {
            duration = 1600L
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

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("ur", "PK"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.US
            }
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
        pulseAnimator?.cancel()
        floatAnimator?.cancel()
        orbContainer?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        orbContainer = null
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

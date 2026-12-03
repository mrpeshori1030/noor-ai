package com.noor.ai

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs

class FloatingOrbService : Service(), TextToSpeech.OnInitListener {

    private var windowManager: WindowManager? = null
    private var orbView: View? = null
    private var tts: TextToSpeech? = null
    private var isSpeaking = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        showFloatingOrb()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("ur", "PK"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.US
            }
        }
    }

    private fun showFloatingOrb() {
        if (orbView != null) return

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val orbSizePx = (68 * resources.displayMetrics.density).toInt()
        val orb = TextView(this).apply {
            text = "NOOR"
            setTextColor(Color.parseColor("#04101C"))
            textSize = 13f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                colors = intArrayOf(
                    Color.parseColor("#E0F2FE"),
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#0284C7")
                )
            }
            elevation = 16f
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            orbSizePx,
            orbSizePx,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 30
            y = 320
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        orb.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager?.updateViewLayout(v, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onOrbTapped(orb)
                    }
                    true
                }
                else -> false
            }
        }

        windowManager?.addView(orb, params)
        orbView = orb
    }

    private fun onOrbTapped(orb: TextView) {
        isSpeaking = !isSpeaking
        orb.setBackgroundColor(Color.TRANSPARENT)
        orb.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            colors = if (isSpeaking) {
                intArrayOf(
                    Color.parseColor("#FFFFFF"),
                    Color.parseColor("#7DD3FC"),
                    Color.parseColor("#0EA5E9")
                )
            } else {
                intArrayOf(
                    Color.parseColor("#E0F2FE"),
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#0284C7")
                )
            }
        }

        tts?.speak("NOOR AI on hai, bolen kya karna hai.", TextToSpeech.QUEUE_FLUSH, null, "orb_tap")

        val voiceIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "NOOR AI sun rahi hai...")
        }
        try {
            startActivity(voiceIntent)
        } catch (_: Exception) {
            val openApp = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(openApp)
        }
    }

    override fun onDestroy() {
        orbView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        orbView = null
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

package com.noor.ai

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isNoorActive by mutableStateOf(false)
    private var statusText by mutableStateOf("Locked (Volume + Ko 2 Dafa Dabayein)")
    private var selectedLangTag by mutableStateOf("ur-PK")
    private var lastVolumeUpTime = 0L

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                handleDirectCommand(spoken)
            }
        }
    }

    @Suppress("DEPRECATION")
    private val cameraPreviewLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val bitmap = result.data?.extras?.get("data") as? Bitmap
            if (bitmap != null) {
                statusText = "Camera Se Scan Aur Read Ho Raha Hai..."
                CameraVisionReader.readTextFromBitmap(this, bitmap) { readText ->
                    statusText = readText
                    speakNatural(readText)
                }
            } else {
                speakNatural("Photo clear nahi aayi, dobara camera se koshish karein.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        ensureFloatingOrbRunning()

        setContent {
            NoorOrbScreen(
                isActive = isNoorActive,
                statusMessage = statusText,
                onActivateClick = {
                    ensureFloatingOrbRunning()
                    activateNoorWithVolumePlus()
                }
            )
        }
    }

    private fun ensureFloatingOrbRunning() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            statusText = "Floating Gol Orb Ke Liye Overlay Permission On Karein"
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (_: Exception) {
            }
            return
        }
        try {
            startService(Intent(this, FloatingOrbService::class.java))
        } catch (_: Exception) {
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            applyLanguage(selectedLangTag)
        }
    }

    private fun applyLanguage(tag: String) {
        selectedLangTag = tag
        val locale = when (tag) {
            "en-US" -> Locale.US
            "ps-AF" -> Locale("ps", "AF")
            else -> Locale("ur", "PK")
        }
        val res = tts?.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.language = Locale.US
        }
    }

    private fun speakNatural(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "noor_speech")
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            val now = System.currentTimeMillis()
            if (now - lastVolumeUpTime <= 700L) {
                lastVolumeUpTime = 0L
                ensureFloatingOrbRunning()
                activateNoorWithVolumePlus()
                return true
            } else {
                lastVolumeUpTime = now
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun activateNoorWithVolumePlus() {
        isNoorActive = true
        statusText = "NOOR AI ON — Bolen Kya Karna Hai"
        speakNatural("NOOR AI on hai, bolen kya karna hai.")
        launchVoiceListener()
    }

    private fun launchVoiceListener() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, selectedLangTag)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "NOOR AI sun rahi hai...")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            statusText = "Voice input shuru nahi ho saka"
        }
    }

    private fun handleDirectCommand(command: String) {
        val lower = command.lowercase(Locale.ROOT)
        statusText = command

        when {
            lower.contains("english") -> {
                applyLanguage("en-US")
                speakNatural("Okay, I am speaking in English now.")
            }
            lower.contains("pashto") || lower.contains("pushto") -> {
                applyLanguage("ps-AF")
                speakNatural("Sama da, os pa Pashto khabare kawam.")
            }
            lower.contains("urdu") -> {
                applyLanguage("ur-PK")
                speakNatural("Ji bilkul, ab main Urdu mein baat kar rahi hoon.")
            }
            lower.contains("quran") -> {
                speakNatural("NOOR AI shuru ho rahi hai, Quran Pak parhne ke liye camera khol rahi hoon.")
                openCameraForReading()
            }
            lower.contains("medicine") || lower.contains("dawai") -> {
                speakNatural("Dawai ka naam aur details parhne ke liye camera khol rahi hoon.")
                openCameraForReading()
            }
            lower.contains("camera") || lower.contains("kaghaz") || lower.contains("parho") || lower.contains("read") -> {
                speakNatural("Camera se text parhne ke liye camera khol rahi hoon.")
                openCameraForReading()
            }
            lower.contains("rasta") || lower.contains("raasta") || lower.contains("location") || lower.contains("jagah") || lower.contains("map") -> {
                speakNatural("Jagah aur raaste ke liye location aur map khol rahi hoon.")
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=current+location")))
                } catch (_: Exception) {
                    speakNatural("Map nahi khul saka.")
                }
            }
            lower.contains("whatsapp") -> {
                speakNatural("WhatsApp khol rahi hoon.")
                openAppPackage("com.whatsapp")
            }
            lower.contains("noor") || lower.contains("application") || lower.contains("app") -> {
                speakNatural("NOOR AI tayyar hai, aap kya karna chahte hain?")
            }
            else -> {
                speakNatural("Aapne kaha: $command. Main tayyar hoon.")
            }
        }
    }

    private fun openCameraForReading() {
        try {
            cameraPreviewLauncher.launch(Intent("android.media.action.IMAGE_CAPTURE"))
        } catch (_: Exception) {
            speakNatural("Camera kholne mein masla aaya.")
        }
    }

    private fun openAppPackage(packageName: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            startActivity(intent)
        } else {
            speakNatural("Yeh application is phone mein nahi mili.")
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
fun NoorOrbScreen(
    isActive: Boolean,
    statusMessage: String,
    onActivateClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "noor_orb_anim")
    val orbScale by transition.animateFloat(
        initialValue = if (isActive) 1.03f else 0.96f,
        targetValue = if (isActive) 1.12f else 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive) 850 else 1800,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_scale"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF050B14),
                        Color(0xFF0A192F),
                        Color(0xFF050B14)
                    )
                )
            )
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "NOOR AI",
            color = Color(0xFF38BDF8),
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Box(
            modifier = Modifier
                .size(165.dp)
                .scale(orbScale)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = if (isActive) {
                            listOf(
                                Color(0xFFFFFFFF),
                                Color(0xFF7DD3FC),
                                Color(0xFF0EA5E9),
                                Color(0xFF0369A1)
                            )
                        } else {
                            listOf(
                                Color(0xFFE0F2FE),
                                Color(0xFF38BDF8),
                                Color(0xFF0284C7),
                                Color(0xFF0C4A6E)
                            )
                        }
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "NOOR",
                color = Color(0xFF04101C),
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = statusMessage,
                color = Color(0xFFE2E8F0),
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onActivateClick,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
            ) {
                Text(
                    text = "NOOR AI ON / TEST",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

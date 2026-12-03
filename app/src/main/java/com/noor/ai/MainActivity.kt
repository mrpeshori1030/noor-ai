package com.noor.ai

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val prefsName = "noor_ai_prefs"
    private val keyPermanentName = "permanent_user_name"

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var lastVolumeUpTime = 0L
    private var lastVolumeDownTime = 0L
    private val doubleTapWindowMs = 650L

    private var savedNameState = mutableStateOf("")
    private var isActiveState = mutableStateOf(true)
    private var statusTextState = mutableStateOf("Taiyar hoon. Bolen ya Volume + do dafa dabayein.")
    private var lastReplyState = mutableStateOf("")

    private val voiceInputLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                val spoken = matches?.firstOrNull().orEmpty().trim()
                if (spoken.isNotEmpty()) {
                    handleVoiceCommand(spoken)
                }
            }
        }

    private val cameraPreviewLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                @Suppress("DEPRECATION")
                val bitmap = result.data?.extras?.get("data") as? Bitmap
                if (bitmap != null) {
                    statusTextState.value = "Tasveer ka text parh rahi hoon..."
                    CameraVisionReader.readTextFromBitmap(this, bitmap) { extractedText ->
                        lastReplyState.value = extractedText
                        statusTextState.value = "Text parh kar suna rahi hoon"
                        speakOut(extractedText)
                    }
                } else {
                    openCameraApp()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val existingName = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getString(keyPermanentName, "")
            .orEmpty()
            .trim()
        savedNameState.value = existingName

        ensureOverlayPermissionAndStartOrb()

        setContent {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xFF050D1A)
            ) {
                NoorAiScreen(
                    savedName = savedNameState.value,
                    isActive = isActiveState.value,
                    statusText = statusTextState.value,
                    lastReply = lastReplyState.value,
                    onSavePermanentName = { entered ->
                        val clean = entered.trim()
                        if (clean.isNotEmpty() && savedNameState.value.isEmpty()) {
                            getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                                .edit()
                                .putString(keyPermanentName, clean)
                                .apply()
                            savedNameState.value = clean
                            isActiveState.value = true
                            val msg = "$clean, aapka naam mehfooz ho gaya hai. Main aapke saath hoon."
                            lastReplyState.value = msg
                            statusTextState.value = "Active — Volume + (2x) ON | Volume - (2x) OFF"
                            speakOut(msg)
                        }
                    },
                    onActivateSpeak = { activateNoorWithVoice() },
                    onDeactivateMute = { deactivateNoorWithVoice() },
                    onOpenCamera = { openCameraApp() },
                    onOpenLocation = { openLocationMaps() }
                )
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langResult = tts?.setLanguage(Locale("ur", "PK"))
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.US
            }
            ttsReady = true
        }
    }

    private fun activeName(): String {
        val n = savedNameState.value.trim()
        return if (n.isNotEmpty()) n else "Aap"
    }

    private fun activateNoorWithVoice() {
        val name = activeName()
        isActiveState.value = true
        statusTextState.value = "Active — Sun rahi hoon..."
        val greeting = "$name, main aapke saath hoon. Batayein kya karoon?"
        lastReplyState.value = greeting
        speakOut(greeting)
        startSpeechRecognition()
    }

    private fun deactivateNoorWithVoice() {
        isActiveState.value = false
        tts?.stop()
        val offMsg = "${activeName()}, NOOR AI abhi band kar di gayi hai."
        statusTextState.value = "OFF — Dobara ON ke liye Volume + ko 2 dafa dabayein."
        lastReplyState.value = offMsg
        speakOut(offMsg)
    }

    private fun startSpeechRecognition() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "${activeName()}, bolein kya karna hai...")
            }
            voiceInputLauncher.launch(intent)
        } catch (_: Exception) {
            statusTextState.value = "Voice input shuru nahi ho saka."
        }
    }

    private fun handleVoiceCommand(command: String) {
        val lower = command.lowercase(Locale.ROOT)
        val name = activeName()

        when {
            lower.contains("band") || lower.contains("off") || lower.contains("khamosh") || lower.contains("stop") -> {
                deactivateNoorWithVoice()
            }
            lower.contains("ja raha") || lower.contains("ja rahi") || lower.contains("raasta") ||
                lower.contains("camera") || lower.contains("parchi") || lower.contains("dawai") ||
                lower.contains("quran") || lower.contains("kaghaz") || lower.contains("dekho") -> {
                val msg = "$name, camera on kar rahi hoon."
                lastReplyState.value = msg
                statusTextState.value = "Camera khul raha hai..."
                speakOut(msg)
                openCameraApp()
            }
            lower.contains("location") || lower.contains("jagah") || lower.contains("map") || lower.contains("kidhar") -> {
                val msg = "$name, location aur map khol rahi hoon."
                lastReplyState.value = msg
                statusTextState.value = "Map khul raha hai..."
                speakOut(msg)
                openLocationMaps()
            }
            else -> {
                val reply = "$name, aapne kaha: $command. Main is par kaam kar rahi hoon."
                lastReplyState.value = reply
                statusTextState.value = "Command suna gaya"
                speakOut(reply)
            }
        }
    }

    private fun openCameraApp() {
        try {
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            cameraPreviewLauncher.launch(intent)
        } catch (_: Exception) {
            statusTextState.value = "Camera kholne mein masla aaya."
        }
    }

    private fun openLocationMaps() {
        try {
            val uri = Uri.parse("geo:0,0?q=current+location")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            startActivity(intent)
        } catch (_: Exception) {
            statusTextState.value = "Map kholne mein masla aaya."
        }
    }

    private fun speakOut(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "noor_tts_id")
        }
    }

    private fun ensureOverlayPermissionAndStartOrb() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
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
        }
        try {
            startService(Intent(this, FloatingOrbService::class.java))
        } catch (_: Exception) {
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val now = System.currentTimeMillis()
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (now - lastVolumeUpTime <= doubleTapWindowMs) {
                        lastVolumeUpTime = 0L
                        activateNoorWithVoice()
                    } else {
                        lastVolumeUpTime = now
                    }
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (now - lastVolumeDownTime <= doubleTapWindowMs) {
                        lastVolumeDownTime = 0L
                        deactivateNoorWithVoice()
                    } else {
                        lastVolumeDownTime = now
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun NoorAiScreen(
    savedName: String,
    isActive: Boolean,
    statusText: String,
    lastReply: String,
    onSavePermanentName: (String) -> Unit,
    onActivateSpeak: () -> Unit,
    onDeactivateMute: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenLocation: () -> Unit
) {
    var nameInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = if (isActive) {
                                listOf(Color(0xFFE0F2FE), Color(0xFF38BDF8), Color(0xFF0369A1))
                            } else {
                                listOf(Color(0xFF475569), Color(0xFF1E293B), Color(0xFF0F172A))
                            }
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "NOOR",
                    color = Color(0xFF04101C),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = if (savedName.isNotEmpty()) "NOOR AI — $savedName" else "NOOR AI",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = statusText,
                color = if (isActive) Color(0xFF7DD3FC) else Color(0xFFFCA5A5),
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )

            if (savedName.isEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    label = { Text("Apna permanent naam likhein", color = Color(0xFFCBD5E1)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { onSavePermanentName(nameInput) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                ) {
                    Text("Naam Hamesha Ke Liye Mehfooz Karein", color = Color.White)
                }
            }

            if (lastReply.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    color = Color(0xFF0F1E33),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = lastReply,
                        color = Color(0xFFE2E8F0),
                        fontSize = 15.sp,
                        modifier = Modifier.padding(14.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onActivateSpeak,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                ) {
                    Text("Volume + (2x) ON", color = Color.White, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onDeactivateMute,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Volume - (2x) OFF", color = Color(0xFFFCA5A5), fontSize = 13.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpenCamera,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0369A1))
                ) {
                    Text("Camera / OCR", color = Color.White, fontSize = 13.sp)
                }
                Button(
                    onClick = onOpenLocation,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF075985))
                ) {
                    Text("Location / Map", color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

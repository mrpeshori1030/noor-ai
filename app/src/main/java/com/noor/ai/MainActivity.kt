package com.noor.ai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import androidx.compose.material3.OutlinedTextField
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

    private val prefsName = "noor_ai_prefs"
    private val keyPermanentName = "permanent_user_name"

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingStartupGreeting = true
    private var isNoorActive by mutableStateOf(false)
    private var savedUserName by mutableStateOf("")
    private var nameInputText by mutableStateOf("")
    private var statusText by mutableStateOf("")
    private var selectedLangTag by mutableStateOf("ur-PK")
    private var lastVolumeUpTime = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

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
            val activeName = currentUserLabel()
            if (bitmap != null) {
                statusText = "$activeName, camera se scan aur read ho raha hai..."
                CameraVisionReader.readTextFromBitmap(this, bitmap) { readText ->
                    statusText = readText
                    speakNatural(readText)
                }
            } else {
                val msg = "$activeName, photo saaf nahi aayi, dobara camera ke aage pakrein."
                statusText = msg
                speakNatural(msg)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        savedUserName = prefs.getString(keyPermanentName, "").orEmpty().trim()
        statusText = if (savedUserName.isNotEmpty()) {
            "$savedUserName, main aapke saath hoon."
        } else {
            "Shuru karne se pehle apna naam darj karein (yeh naam permanent save hoga)."
        }

        tts = TextToSpeech(this, this)
        ensureFloatingOrbRunning()

        setContent {
            NoorOrbScreen(
                isActive = isNoorActive,
                savedName = savedUserName,
                nameInput = nameInputText,
                onNameInputChange = { nameInputText = it },
                onSavePermanentName = { savePermanentName() },
                statusMessage = statusText,
                onActivateClick = {
                    ensureFloatingOrbRunning()
                    activateNoorWithVolumePlus()
                }
            )
        }

        val incomingMode = intent?.getStringExtra("noor_mode").orEmpty()
        if (incomingMode.isNotEmpty()) {
            pendingStartupGreeting = false
            mainHandler.postDelayed({
                runRequestedMode(incomingMode)
            }, 600L)
        }
    }

    private fun currentUserLabel(): String {
        return if (savedUserName.isNotEmpty()) savedUserName else "Aap"
    }

    private fun savePermanentName() {
        val cleanName = nameInputText.trim()
        if (cleanName.isEmpty()) {
            val warn = "Pehle apna naam likhein."
            statusText = warn
            speakNatural(warn)
            return
        }
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().putString(keyPermanentName, cleanName).apply()
        savedUserName = cleanName
        nameInputText = ""
        isNoorActive = true
        val msg = "$cleanName, aapka naam permanent save ho gaya hai. Main aapke saath hoon, bolen kya karna hai?"
        statusText = msg
        speakNatural(msg)
    }

    private fun ensureFloatingOrbRunning() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val activeName = currentUserLabel()
            statusText = "$activeName, floating gol Orb ke liye overlay permission on karein."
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
            ttsReady = true
            applyLanguage(selectedLangTag)
            if (pendingStartupGreeting) {
                pendingStartupGreeting = false
                isNoorActive = true
                val greeting = if (savedUserName.isNotEmpty()) {
                    "$savedUserName, main aapke saath hoon. Kya aap Quran Pak parhna chahte hain, dawai ki parchi dekhni hai, ya raaste mein ja rahe hain?"
                } else {
                    "NOOR AI mein khushamdeed. Shuru karne se pehle apna naam darj karein taake woh permanent save ho jaye."
                }
                statusText = greeting
                speakNatural(greeting)
            }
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
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "noor_speech")
        }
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
        val activeName = currentUserLabel()
        isNoorActive = true
        val msg = "$activeName, main aapke saath hoon. Bolen kya karna hai."
        statusText = msg
        speakNatural(msg)
        mainHandler.postDelayed({
            launchVoiceListener()
        }, 1000L)
    }

    private fun launchVoiceListener() {
        val activeName = currentUserLabel()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, selectedLangTag)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "$activeName, NOOR AI sun rahi hai...")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            statusText = "Voice input shuru nahi ho saka"
        }
    }

    private fun handleDirectCommand(command: String) {
        val lower = command.lowercase(Locale.ROOT)
        val activeName = currentUserLabel()
        statusText = command

        when {
            lower.contains("english") -> {
                applyLanguage("en-US")
                speakNatural("$activeName, I am with you. Speaking in English now.")
            }
            lower.contains("pashto") || lower.contains("pushto") -> {
                applyLanguage("ps-AF")
                speakNatural("$activeName, za sta sara yam. Os pa Pashto khabare kawam.")
            }
            lower.contains("urdu") -> {
                applyLanguage("ur-PK")
                speakNatural("$activeName, main aapke saath hoon. Ab Urdu mein baat kar rahi hoon.")
            }
            lower.contains("quran") -> {
                runRequestedMode("quran")
            }
            lower.contains("parchi") || lower.contains("dawai") || lower.contains("medicine") -> {
                runRequestedMode("medicine")
            }
            lower.contains("rasta") || lower.contains("raasta") || lower.contains("location") || lower.contains("jagah") || lower.contains("map") -> {
                runRequestedMode("route")
            }
            lower.contains("kaghaz") || lower.contains("parho") || lower.contains("read") || lower.contains("camera") -> {
                runRequestedMode("camera")
            }
            lower.contains("whatsapp") -> {
                val reply = "$activeName, main aapke saath hoon. WhatsApp khol rahi hoon."
                statusText = reply
                speakNatural(reply)
                mainHandler.postDelayed({ openAppPackage("com.whatsapp") }, 1000L)
            }
            else -> {
                val reply = "$activeName, main aapke saath hoon. Aapne kaha: $command."
                statusText = reply
                speakNatural(reply)
            }
        }
    }

    private fun runRequestedMode(mode: String) {
        val activeName = currentUserLabel()
        isNoorActive = true
        when (mode) {
            "quran" -> {
                val reply = "$activeName, main aapke saath hoon. NOOR AI on ho gayi hai, camera ke aage Quran Pak pakrein."
                statusText = reply
                speakNatural(reply)
                mainHandler.postDelayed({ openCameraForReading() }, 1500L)
            }
            "medicine" -> {
                val reply = "$activeName, main aapke saath hoon. NOOR AI on ho gayi hai, dawai ki parchi ya bottle camera ke aage pakrein."
                statusText = reply
                speakNatural(reply)
                mainHandler.postDelayed({ openCameraForReading() }, 1500L)
            }
            "route" -> {
                val reply = "$activeName, main aapke saath hoon. NOOR AI on ho gayi hai, aapke raaste aur jagah ki location khol rahi hoon."
                statusText = reply
                speakNatural(reply)
                mainHandler.postDelayed({
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=current+location")))
                    } catch (_: Exception) {
                        speakNatural("$activeName, map nahi khul saka.")
                    }
                }, 1500L)
            }
            else -> {
                val reply = "$activeName, main aapke saath hoon. NOOR AI on ho gayi hai, camera ke aage text pakrein."
                statusText = reply
                speakNatural(reply)
                mainHandler.postDelayed({ openCameraForReading() }, 1500L)
            }
        }
    }

    private fun openCameraForReading() {
        val activeName = currentUserLabel()
        try {
            cameraPreviewLauncher.launch(Intent("android.media.action.IMAGE_CAPTURE"))
        } catch (_: Exception) {
            speakNatural("$activeName, camera kholne mein masla aaya.")
        }
    }

    private fun openAppPackage(packageName: String) {
        val activeName = currentUserLabel()
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            startActivity(intent)
        } else {
            speakNatural("$activeName, yeh application is phone mein nahi mili.")
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
fun NoorOrbScreen(
    isActive: Boolean,
    savedName: String,
    nameInput: String,
    onNameInputChange: (String) -> Unit,
    onSavePermanentName: () -> Unit,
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
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "NOOR AI",
                color = Color(0xFF38BDF8),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            if (savedName.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "User: $savedName",
                    color = Color(0xFF7DD3FC),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Box(
            modifier = Modifier
                .size(150.dp)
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
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            if (savedName.isEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = onNameInputChange,
                    singleLine = true,
                    placeholder = { Text("Apna naam likhein", color = Color(0xFF94A3B8)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onSavePermanentName,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0EA5E9)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Text(
                        text = "NAAM SAVE KAREIN (PERMANENT)",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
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
}

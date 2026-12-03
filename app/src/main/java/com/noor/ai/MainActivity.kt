package com.noor.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private val prefsName = "noor_ai_prefs"
    private val keyPermanentName = "permanent_user_name"
    private val keyGeminiApiKey = "gemini_api_key"
    private val raastaStartReply =
        "Ji bilkul, bas main ne camera on kar diya hai, aap chalna shuru kar dein, agar aage kuch hua to main aapko aagah karoon gi."

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var sensorBridge: NoorSensorBridge? = null

    private var isListeningNow = mutableStateOf(false)
    private var isTorchOn = false

    private var lastVolumeUpTime = 0L
    private var lastVolumeDownTime = 0L
    private val doubleTapWindowMs = 700L

    private var savedNameState = mutableStateOf("")
    private var savedGeminiKeyState = mutableStateOf("")
    private var isActiveState = mutableStateOf(true)
    private var statusTextState = mutableStateOf("Active — Gol button ya Volume + (2x) dabayein")
    private var lastReplyState = mutableStateOf("")

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            startPersistentService()
            ensureOverlayPermissionAndStartOrb(moveToBackground = false)
        }

    private val cameraPreviewLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                @Suppress("DEPRECATION")
                val bitmap = result.data?.extras?.get("data") as? Bitmap
                if (bitmap != null) {
                    statusTextState.value = "Gemini aur OCR se aage ka manzar dekh rahi hoon..."
                    CameraVisionReader.readTextFromBitmap(this, bitmap) { ocrText ->
                        val apiKey = savedGeminiKeyState.value
                        if (apiKey.isNotBlank()) {
                            val visionPrompt = if (ocrText.isNotBlank()) {
                                "Camera mein yeh text dikha hai: '$ocrText'. Blind user ko aage ke raste aur cheezon ke baray mein saaf aur aasan Urdu mein batayein."
                            } else {
                                "Blind user aage chal raha hai. Camera view ke mutabiq raste aur aas-paas ki cheezon ka aasan Urdu mein jaiza dein."
                            }
                            NoorGeminiClient.askGemini(apiKey, visionPrompt, bitmap) { geminiAnswer ->
                                runOnUiThread {
                                    lastReplyState.value = geminiAnswer
                                    statusTextState.value = "Gemini report suna rahi hoon"
                                    speakOut(geminiAnswer)
                                }
                            }
                        } else {
                            val spoken = if (ocrText.isNotBlank()) {
                                ocrText
                            } else {
                                "Aage koi naya text nahi mila, aap aaram aur ehtiyat se chalte rahein."
                            }
                            lastReplyState.value = spoken
                            statusTextState.value = "Text suna rahi hoon"
                            speakOut(spoken)
                        }
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        savedNameState.value = prefs.getString(keyPermanentName, "").orEmpty().trim()
        savedGeminiKeyState.value = prefs.getString(keyGeminiApiKey, "").orEmpty().trim()

        sensorBridge = NoorSensorBridge(this) { alert ->
            if (isActiveState.value && NoorForegroundService.keepActiveUntilVolumeDown) {
                vibrateShort()
                lastReplyState.value = alert
                speakOut(alert)
            }
        }
        sensorBridge?.startMonitoring()

        requestEssentialPermissionsIfNeeded()
        setupInAppRecognizer()

        setContent {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xFF050D1A)
            ) {
                NoorAiScreen(
                    savedName = savedNameState.value,
                    savedGeminiKey = savedGeminiKeyState.value,
                    isActive = isActiveState.value,
                    isListening = isListeningNow.value,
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
                            val msg = "Ji $clean, aapka naam hamesha ke liye mehfooz ho gaya hai. Main aapke saath hoon."
                            lastReplyState.value = msg
                            statusTextState.value = "Active — Volume - (2x) dabane tak on rahegi"
                            speakOut(msg)
                        }
                    },
                    onSaveGeminiKey = { keyInput ->
                        val cleanKey = keyInput.trim()
                        if (cleanKey.isNotEmpty()) {
                            getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                                .edit()
                                .putString(keyGeminiApiKey, cleanKey)
                                .apply()
                            savedGeminiKeyState.value = cleanKey
                            val msg = "Gemini option mehfooz ho gaya hai. Ab aap bol kar ya likh kar kuch bhi pooch sakte hain."
                            lastReplyState.value = msg
                            statusTextState.value = "Gemini Ready — Gol button ya Volume + (2x) dabayein"
                            speakOut(msg)
                        }
                    },
                    onOrbTapListen = { forceRestartAndListen() },
                    onAskGeminiNow = { promptText -> askGeminiQuestion(promptText) },
                    onVolumePlusActivate = { activateLiveOrbAndHideActivity() },
                    onVolumeMinusDeactivate = { stopUntilVolumePlus() },
                    onOpenCamera = { openCameraForRaasta() },
                    onOpenLocation = { openLocationMaps() }
                )
            }
        }
    }

    private fun requestEssentialPermissionsIfNeeded() {
        val needed = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            startPersistentService()
            ensureOverlayPermissionAndStartOrb(moveToBackground = false)
        }
    }

    private fun startPersistentService() {
        NoorForegroundService.keepActiveUntilVolumeDown = true
        val intent = Intent(this, NoorForegroundService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (_: Exception) {
        }
    }

    private fun activateLiveOrbAndHideActivity() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        startPersistentService()
        isActiveState.value = true
        vibrateShort()
        ensureOverlayPermissionAndStartOrb(moveToBackground = true)
    }

    private fun ensureOverlayPermissionAndStartOrb(moveToBackground: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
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

        val orbIntent = Intent(this, FloatingOrbService::class.java).apply {
            action = FloatingOrbService.ACTION_VOL_UP_DOUBLE
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(orbIntent)
            } else {
                startService(orbIntent)
            }
            if (moveToBackground) {
                moveTaskToBack(true)
            }
        } catch (_: Exception) {
            statusTextState.value = "Live gol button shuru karne mein masla aaya"
        }
    }

    private fun setupInAppRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusTextState.value = "Speech engine available nahi hai"
            return
        }
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListeningNow.value = true
                    statusTextState.value = "Gol button sun raha hai... ab bolein"
                }

                override fun onBeginningOfSpeech() {
                    statusTextState.value = "Gol button ne sunna shuru kiya..."
                }

                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    isListeningNow.value = false
                    statusTextState.value = "Aapki baat par amal kar raha hoon..."
                }

                override fun onError(error: Int) {
                    isListeningNow.value = false
                    if (NoorForegroundService.keepActiveUntilVolumeDown) {
                        statusTextState.value = "Kisi bhi waqt Volume + (2x) ya gol button dabayein"
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListeningNow.value = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull().orEmpty().trim()
                    if (spoken.isNotEmpty()) {
                        executeCommandDirectly(spoken)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun forceRestartAndListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        startPersistentService()
        setupInAppRecognizer()
        isActiveState.value = true
        vibrateShort()

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            statusTextState.value = "Sunne ka mode dobara shuru nahi ho saka"
        }
    }

    private fun stopUntilVolumePlus() {
        isActiveState.value = false
        isListeningNow.value = false
        NoorForegroundService.keepActiveUntilVolumeDown = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (_: Exception) {
        }
        try {
            val stopOrbIntent = Intent(this, FloatingOrbService::class.java).apply {
                action = FloatingOrbService.ACTION_STOP_ORB
            }
            startService(stopOrbIntent)
        } catch (_: Exception) {
        }
        tts?.stop()
        val msg = "Theek hai, NOOR band kar di gayi hai. Dobara chalane ke liye Volume plus do dafa dabayein."
        lastReplyState.value = msg
        statusTextState.value = "OFF — Jab tak Volume + (2x) na dabayein band rahegi"
        speakOut(msg)
    }

    private fun executeCommandDirectly(command: String) {
        val lower = command.lowercase(Locale.ROOT)
        val name = activeName()

        val isRaastaVoiceTrigger =
            (lower.contains("noor") || lower.contains("nor")) &&
                (lower.contains("raasta") || lower.contains("rasta") || lower.contains("jaana") || lower.contains("jana") || lower.contains("camera"))

        when {
            lower.contains("band") || lower.contains("off") || lower.contains("stop") || lower.contains("khamosh") -> {
                stopUntilVolumePlus()
            }
            isRaastaVoiceTrigger || lower.contains("camera") || lower.contains("tasveer") || lower.contains("raasta") || lower.contains("rasta") -> {
                openCameraForRaasta()
            }
            lower.contains("location") || lower.contains("map") || lower.contains("jagah") || lower.contains("kidhar") -> {
                val msg = "Location map khol rahi hoon"
                lastReplyState.value = msg
                statusTextState.value = msg
                speakOut(msg)
                openLocationMaps()
            }
            lower.contains("torch") || lower.contains("light") || lower.contains("flash") -> {
                toggleFlashlight()
            }
            lower.startsWith("call ") -> {
                val target = command.substringAfter("call ").replace("[^0-9+]".toRegex(), "")
                if (target.isNotEmpty()) {
                    makeDirectCall(target)
                } else {
                    val msg = "$name, kis number par call karni hai?"
                    lastReplyState.value = msg
                    speakOut(msg)
                }
            }
            else -> {
                askGeminiQuestion(command)
            }
        }
    }

    private fun askGeminiQuestion(question: String) {
        val cleanQuestion = question.trim().ifEmpty { "Aap kya madad kar sakti hain?" }
        statusTextState.value = "Gemini jawab tayyar kar raha hai..."
        NoorGeminiClient.askGemini(savedGeminiKeyState.value, cleanQuestion, null) { answer ->
            runOnUiThread {
                lastReplyState.value = answer
                statusTextState.value = "Jawab suna rahi hoon"
                speakOut(answer)
            }
        }
    }

    private fun openCameraForRaasta() {
        lastReplyState.value = raastaStartReply
        statusTextState.value = "Camera on — Rasta mode active"
        speakOut(raastaStartReply)
        try {
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            cameraPreviewLauncher.launch(intent)
        } catch (_: Exception) {
            statusTextState.value = "Camera kholne mein masla aaya"
        }
    }

    private fun toggleFlashlight() {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull() ?: return
            isTorchOn = !isTorchOn
            cm.setTorchMode(cameraId, isTorchOn)
            val msg = if (isTorchOn) "Flashlight on kar di gayi hai" else "Flashlight band kar di gayi hai"
            lastReplyState.value = msg
            statusTextState.value = msg
            speakOut(msg)
        } catch (_: Exception) {
            speakOut("Flashlight control nahi ho saka")
        }
    }

    private fun makeDirectCall(number: String) {
        try {
            val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number"))
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                startActivity(intent)
            } else {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
            }
        } catch (_: Exception) {
            speakOut("Call nahi ho saki")
        }
    }

    private fun activeName(): String {
        val n = savedNameState.value.trim()
        return if (n.isNotEmpty()) n else "Aap"
    }

    private fun openLocationMaps() {
        try {
            val uri = Uri.parse("geo:0,0?q=current+location")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            startActivity(intent)
        } catch (_: Exception) {
            statusTextState.value = "Map kholne mein masla aaya"
        }
    }

    private fun vibrateShort() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(140, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(140, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(140)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun speakOut(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "noor_main_tts")
        } else {
            pendingSpeech = text
        }
    }

    private fun configureMainVoice() {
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
        engine.setSpeechRate(0.88f)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            configureMainVoice()
            ttsReady = true
            pendingSpeech?.let {
                pendingSpeech = null
                speakOut(it)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val now = System.currentTimeMillis()
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (now - lastVolumeUpTime <= doubleTapWindowMs) {
                        lastVolumeUpTime = 0L
                        activateLiveOrbAndHideActivity()
                    } else {
                        lastVolumeUpTime = now
                    }
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (now - lastVolumeDownTime <= doubleTapWindowMs) {
                        lastVolumeDownTime = 0L
                        stopUntilVolumePlus()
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
        sensorBridge?.stopMonitoring()
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun NoorAiScreen(
    savedName: String,
    savedGeminiKey: String,
    isActive: Boolean,
    isListening: Boolean,
    statusText: String,
    lastReply: String,
    onSavePermanentName: (String) -> Unit,
    onSaveGeminiKey: (String) -> Unit,
    onOrbTapListen: () -> Unit,
    onAskGeminiNow: (String) -> Unit,
    onVolumePlusActivate: () -> Unit,
    onVolumeMinusDeactivate: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenLocation: () -> Unit
) {
    var nameInput by remember { mutableStateOf("") }
    var geminiKeyInput by remember { mutableStateOf(savedGeminiKey) }
    var questionInput by remember { mutableStateOf("") }

    val pulseTransition = rememberInfiniteTransition(label = "slow_low_battery_pulse")
    val slowScale by pulseTransition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "slow_scale"
    )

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
            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .size(122.dp)
                    .scale(if (isActive) slowScale else 1f)
                    .clip(CircleShape)
                    .clickable { onOrbTapListen() }
                    .background(
                        Brush.radialGradient(
                            colors = when {
                                isListening -> listOf(Color(0xFFFEF08A), Color(0xFFF59E0B), Color(0xFFB45309))
                                isActive -> listOf(Color(0xFFE0F2FE), Color(0xFF38BDF8), Color(0xFF0369A1))
                                else -> listOf(Color(0xFF475569), Color(0xFF1E293B), Color(0xFF0F172A))
                            }
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isListening) "SUN RAHI" else "NOOR",
                    color = Color(0xFF04101C),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = if (savedName.isNotEmpty()) "NOOR AI — $savedName" else "NOOR AI",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = statusText,
                color = if (isActive) Color(0xFF7DD3FC) else Color(0xFFFCA5A5),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )

            if (savedName.isEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    label = { Text("Apna permanent naam likhein", color = Color(0xFFCBD5E1)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = { onSavePermanentName(nameInput) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                ) {
                    Text("Naam Hamesha Ke Liye Mehfooz Karein", color = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = geminiKeyInput,
                onValueChange = { geminiKeyInput = it },
                singleLine = true,
                label = { Text("Gemini API Key (Optional)", color = Color(0xFFCBD5E1)) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = { onSaveGeminiKey(geminiKeyInput) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0369A1))
            ) {
                Text("Gemini Option Mehfooz Karein", color = Color.White, fontSize = 13.sp)
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = questionInput,
                    onValueChange = { questionInput = it },
                    singleLine = true,
                    label = { Text("Golay se sawaal poochein", color = Color(0xFFCBD5E1)) },
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onAskGeminiNow(questionInput) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF075985))
                ) {
                    Text("Poocho", color = Color.White, fontSize = 13.sp)
                }
            }

            if (lastReply.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = Color(0xFF0F1E33),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = lastReply,
                        color = Color(0xFFE2E8F0),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(12.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onVolumePlusActivate,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                ) {
                    Text("Volume + (2x) ON", color = Color.White, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onVolumeMinusDeactivate,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Volume - (2x) OFF", color = Color(0xFFFCA5A5), fontSize = 13.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenCamera,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0369A1))
                ) {
                    Text("Camera / Raasta", color = Color.White, fontSize = 13.sp)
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

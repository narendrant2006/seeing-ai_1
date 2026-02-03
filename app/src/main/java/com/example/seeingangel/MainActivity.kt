package com.example.seeingangel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var tts: TextToSpeech
    private lateinit var speechRecognizer: SpeechRecognizer
    private lateinit var speechIntent: Intent
    private var lastCapturedBitmap: Bitmap? = null
    private var isAssistantActive = false

    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            lastCapturedBitmap = bitmap
            playTone(ToneGenerator.TONE_PROP_BEEP)
            isAssistantActive = true
            speak("Image captured. Would you like me to read the text or describe the scene?")
        } else {
            isAssistantActive = false
            startListening()
        }
    }

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.all { it.value }) {
            speak("Systems ready. Say Listen to wake me up.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSpeechRecognizer()

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts.language = Locale.US
                tts.setSpeechRate(0.8f) // Moderate speed
                tts.setOnUtteranceProgressListener(TtsDelegate())
                checkPermissions()
            }
        }

        setContent {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("SeeingAngel AI", fontSize = 32.sp, modifier = Modifier.padding(bottom = 40.dp))

                    val btnMod = Modifier.fillMaxWidth().padding(vertical = 10.dp).height(70.dp)

                    Button(onClick = { cameraLauncher.launch() }, modifier = btnMod) {
                        Icon(Icons.Default.CameraAlt, null)
                        Spacer(Modifier.width(12.dp))
                        Text("Capture Photo", fontSize = 18.sp)
                    }
                    Button(onClick = { recognizeText() }, modifier = btnMod) {
                        Icon(Icons.Default.Description, null)
                        Spacer(Modifier.width(12.dp))
                        Text("Read Text", fontSize = 18.sp)
                    }
                    Button(onClick = { detectObjects() }, modifier = btnMod) {
                        Icon(Icons.Default.Visibility, null)
                        Spacer(Modifier.width(12.dp))
                        Text("Identify Objects", fontSize = 18.sp)
                    }
                    Button(onClick = { startListening(forceActive = true) }, modifier = btnMod,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)) {
                        Icon(Icons.Default.Mic, null)
                        Spacer(Modifier.width(12.dp))
                        Text("Voice Assistant", fontSize = 18.sp)
                    }
                }
            }
        }
    }

    private fun checkPermissions() {
        val permissions = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        if (permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            speak("Welcome back. I am ready.")
        } else {
            permissionLauncher.launch(permissions)
        }
    }

    private fun setupSpeechRecognizer() {
        if (::speechRecognizer.isInitialized) speechRecognizer.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }

        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.get(0)?.lowercase() ?: ""

                if (!isAssistantActive) {
                    if (text.contains("listen")) {
                        isAssistantActive = true
                        playTone(ToneGenerator.TONE_DTMF_S)
                        speak("I'm listening.")
                    } else {
                        startListening()
                    }
                } else {
                    when {
                        text.contains("photo") || text.contains("capture") || text.contains("take") -> {
                            isAssistantActive = false
                            cameraLauncher.launch()
                        }
                        text.contains("read") || text.contains("text") -> {
                            isAssistantActive = false
                            recognizeText()
                        }
                        text.contains("describe") || text.contains("see") || text.contains("object") -> {
                            isAssistantActive = false
                            detectObjects()
                        }
                        else -> {
                            speak("I didn't understand. Say photo, read, or describe.")
                        }
                    }
                }
            }

            override fun onError(error: Int) {
                Handler(Looper.getMainLooper()).postDelayed({ startListening() }, 1000)
            }

            override fun onReadyForSpeech(p0: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(p0: Float) {}
            override fun onBufferReceived(p0: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p0: Bundle?) {}
            override fun onEvent(p0: Int, p1: Bundle?) {}
        })
    }

    private fun recognizeText() {
        val bitmap = lastCapturedBitmap ?: run { speak("Please take a photo first."); return }
        val image = InputImage.fromBitmap(bitmap, 0)
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(image)
            .addOnSuccessListener { visionText ->
                speak(if (visionText.text.isBlank()) "No text found." else "The text says: ${visionText.text}")
            }
    }

    private fun detectObjects() {
        val bitmap = lastCapturedBitmap ?: run { speak("Please take a photo first."); return }
        val image = InputImage.fromBitmap(bitmap, 0)
        ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS).process(image)
            .addOnSuccessListener { labels ->
                val desc = if (labels.isEmpty()) "Nothing found." else "I see: " + labels.take(3).joinToString(", ") { it.text }
                speak(desc)
            }
    }

    private fun startListening(forceActive: Boolean = false) {
        if (forceActive) isAssistantActive = true
        runOnUiThread {
            try {
                speechRecognizer.cancel()
                speechRecognizer.startListening(speechIntent)
            } catch (_: Exception) {}
        }
    }

    private fun speak(text: String) {
        val params = Bundle()
        params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "ID")
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "ID")
    }

    private fun playTone(toneType: Int) {
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            toneGen.startTone(toneType, 150)
        } catch (_: Exception) {}
    }

    inner class TtsDelegate : UtteranceProgressListener() {
        override fun onStart(p0: String?) {}
        override fun onDone(id: String?) {
            runOnUiThread { startListening() }
        }
        @Deprecated("Deprecated in Java")
        override fun onError(p0: String?) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        tts.shutdown()
        speechRecognizer.destroy()
    }
}
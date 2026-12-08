package io.loopyluci.keyforge.voice

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import io.loopyluci.keyforge.ui.KeyForgeTheme
import io.loopyluci.keyforge.ui.voice.VoiceHomeScreen

class RecognizeSpeechActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KeyForgeTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    VoiceHomeScreen(onInsert = { text ->
                        val data = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text))
                        setResult(Activity.RESULT_OK, data)
                        finish()
                    })
                }
            }
        }
    }
}

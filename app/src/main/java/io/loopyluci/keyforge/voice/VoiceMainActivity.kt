package io.loopyluci.keyforge.voice

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.ResultReceiver
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.os.bundleOf
import io.loopyluci.keyforge.ui.KeyForgeTheme
import io.loopyluci.keyforge.ui.voice.VoiceHomeScreen

class VoiceMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 43)
        }
        val fromKeyboard = intent?.getBooleanExtra("from_keyboard", false) ?: false
        // The Keyboard passes a ResultReceiver so the finished dictation is
        // delivered back reliably (works across apps on all Android versions).
        val resultReceiver: ResultReceiver? = if (fromKeyboard) {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("result_receiver")
        } else null

        setContent {
            KeyForgeTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    VoiceHomeScreen(onInsert = { text ->
                        if (fromKeyboard) {
                            // Hand the result back to the Keyboard that launched us.
                            if (resultReceiver != null) {
                                resultReceiver.send(android.app.Activity.RESULT_OK, bundleOf("text" to text))
                            } else {
                                val broadcast = Intent("io.loopyluci.keyforge.VOICE_RESULT").apply {
                                    setPackage("io.loopyluci.keyforge")
                                    putExtra("text", text)
                                }
                                runCatching { sendBroadcast(broadcast) }
                            }
                        }
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("KeyForge Voice", text))
                        Toast.makeText(this, if (fromKeyboard) "Sent to the keyboard" else "Copied — ready to paste", Toast.LENGTH_LONG).show()
                        if (fromKeyboard) finish()
                    })
                }
            }
        }
        // Warm the speech models in the background so the first listen is fast.
        val draft = ModelPacks.catalog.firstOrNull {
            it.kind == PackKind.DRAFT_ZIPFORMER && ModelPacks.isInstalled(applicationContext, it)
        }
        if (draft != null) {
            val finalizerId = listOf("moonshine-base-en-int8", "moonshine-tiny-en-int8").firstOrNull { id ->
                ModelPacks.catalog.any { it.id == id && ModelPacks.isInstalled(applicationContext, it) }
            }
            val finalizer = finalizerId?.let { id -> ModelPacks.catalog.first { it.id == id } }
            DictationModels.prewarm(
                ModelPacks.packDir(applicationContext, draft.id),
                finalizer?.let { ModelPacks.packDir(applicationContext, it.id) },
            )
        }
    }
}
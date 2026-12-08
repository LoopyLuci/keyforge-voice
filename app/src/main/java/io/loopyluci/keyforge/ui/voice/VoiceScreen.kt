package io.loopyluci.keyforge.ui.voice

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.loopyluci.keyforge.voice.DictationEngine
import io.loopyluci.keyforge.voice.ModelPacks
import io.loopyluci.keyforge.voice.PackKind
import io.loopyluci.keyforge.voice.SherpaDictationEngine
import java.io.File

@Composable
fun VoiceScreen(onInsert: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var segments by remember { mutableStateOf(listOf<String>()) }
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var engine by remember { mutableStateOf<SherpaDictationEngine?>(null) }
    val draftPack = ModelPacks.catalog.firstOrNull { it.kind == PackKind.DRAFT_ZIPFORMER }
    val draftInstalled = draftPack != null && ModelPacks.isInstalled(context, draftPack)
    val finalizerPack = listOf("moonshine-base-en-int8", "moonshine-tiny-en-int8").firstNotNullOfOrNull { id -> ModelPacks.catalog.firstOrNull { it.id == id && ModelPacks.isInstalled(context, it) } }

    fun startListening() {
        if (draftPack == null || !draftInstalled) { errorText = "Download a voice model in KeyForge Settings → Voice input first."; return }
        val eng = SherpaDictationEngine(context, ModelPacks.packDir(context, draftPack.id), finalizerPack?.let { ModelPacks.packDir(context, it.id) })
        engine = eng
        eng.start { segment ->
            if (segment.isNotBlank()) segments = segments + segment.trim()
        }
        listening = true
        errorText = null
    }
    fun stopListening() {
        engine?.stop()
        listening = false
    }
    DisposableEffect(Unit) { onDispose { engine?.release() } }
    LaunchedEffect(engine) {
        engine?.state?.collect { st ->
            partial = st.partialText
            if (st.error != null) errorText = st.error
            if (!st.isListening && listening && st.error != null) listening = false
        }
    }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("KeyForge Voice", style = MaterialTheme.typography.headlineMedium)
        val allText = (segments + listOf(partial).filter { it.isNotBlank() }).joinToString(" ")
        Button(
            onClick = { if (listening) stopListening() else startListening() },
            modifier = Modifier.size(150.dp).clip(CircleShape),
            colors = ButtonDefaults.buttonColors(containerColor = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        ) { Text(if (listening) "■" else "🎙", fontSize = 40.sp) }
        Text(if (listening) "Listening… tap to stop" else "Tap to talk", style = MaterialTheme.typography.bodyLarge)
        if (errorText != null) Text(errorText!!, color = MaterialTheme.colorScheme.error)
        if (!draftInstalled) Text("No voice model downloaded yet. Open KeyForge → Voice input to download one.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(Modifier.padding(16.dp)) {
                Text("Transcript", style = MaterialTheme.typography.titleSmall)
                Text(allText.ifEmpty { "Your words will appear here…" })
            }
        }
        Button(
            onClick = { val text = allText.trim(); if (text.isNotEmpty()) onInsert(text) },
            enabled = allText.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Insert text") }
        OutlinedButton(
            onClick = { segments = emptyList(); partial = "" },
            enabled = segments.isNotEmpty() || partial.isNotBlank()
        ) { Text("Clear") }
    }
}

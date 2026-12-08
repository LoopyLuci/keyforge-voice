package io.loopyluci.keyforge.ui.voice

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.loopyluci.keyforge.data.VoicePrefs
import io.loopyluci.keyforge.voice.DictationState
import io.loopyluci.keyforge.voice.HistoryStore
import io.loopyluci.keyforge.voice.DictationModels
import io.loopyluci.keyforge.voice.ModelPacks
import io.loopyluci.keyforge.voice.PackKind
import io.loopyluci.keyforge.voice.SherpaDictationEngine
import io.loopyluci.keyforge.update.UpdateCard
import io.loopyluci.keyforge.voice.StressResult
import io.loopyluci.keyforge.voice.StressTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.io.File

@Composable
fun VoiceHomeScreen(onInsert: (String) -> Unit, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val prefs = remember { VoicePrefs(context) }
  var tab by remember { mutableIntStateOf(0) }
  Column(
    modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    Text("KeyForge Voice", style = MaterialTheme.typography.headlineSmall)
    Row(
      Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      listOf("Dictate", "Models", "Settings", "History").forEachIndexed { i, label ->
        val selected = tab == i
        Button(
          onClick = { tab = i },
          modifier = Modifier.weight(1f),
          colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors()
        ) {
          Text(label, maxLines = 1)
        }
      }
    }
    when (tab) {
      0 -> DictateTab(prefs, onInsert, Modifier.weight(1f))
      1 -> ModelsTab(prefs, Modifier.weight(1f))
      2 -> VoiceSettingsTab(prefs, Modifier.weight(1f))
      else -> HistoryTab(prefs, Modifier.weight(1f))
    }
  }
}

@Composable
private fun DictateTab(prefs: VoicePrefs, onInsert: (String) -> Unit, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var segments by remember { mutableStateOf(listOf<String>()) }
  var partial by remember { mutableStateOf("") }
  var level by remember { mutableFloatStateOf(0f) }
  var listening by remember { mutableStateOf(false) }
  var preparing by remember { mutableStateOf(false) }
  var prepareStage by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }
  var engine by remember { mutableStateOf<SherpaDictationEngine?>(null) }
  val draftPack = ModelPacks.catalog.firstOrNull { it.kind == PackKind.DRAFT_ZIPFORMER }
  val draftInstalled = draftPack != null && ModelPacks.isInstalled(context, draftPack)
  val finalizerPack = listOf(prefs.finalizerPackId, "moonshine-base-en-int8", "moonshine-tiny-en-int8").distinct().firstNotNullOfOrNull { id ->
    ModelPacks.catalog.firstOrNull { it.id == id && ModelPacks.isInstalled(context, it) }
  }

  // Pre-warm the shared models in the background when this tab opens so the
  // first listen is usually instant; the engine falls back to a staged load.
  LaunchedEffect(draftPack?.id, finalizerPack?.id) {
    if (draftInstalled && draftPack != null) {
      DictationModels.prewarm(
        ModelPacks.packDir(context, draftPack.id),
        finalizerPack?.let { ModelPacks.packDir(context, it.id) },
      )
    }
  }

  fun startListening() {
    if (draftPack == null || !draftInstalled) {
      errorText = "Download a voice model in the Models tab first."
      return
    }
    val eng = SherpaDictationEngine(
      context,
      ModelPacks.packDir(context, draftPack.id),
      finalizerPack?.let { ModelPacks.packDir(context, it.id) }
    )
    engine = eng
    // The engine delivers segments on its audio worker thread; hop to the
    // main thread before touching Compose state or disk.
    eng.start { segment ->
      scope.launch {
        if (segment.isNotBlank()) {
          segments = segments + segment.trim()
          if (prefs.saveHistory) HistoryStore.append(context, segment.trim())
          if (!prefs.continuousMode) {
            eng.stop()
            listening = false
          }
        }
      }
    }
    listening = true
    errorText = null
  }

  fun stopListening() {
    engine?.stop()
    listening = false
  }

  DisposableEffect(Unit) {
    onDispose { engine?.release() }
  }

  LaunchedEffect(engine) {
    engine?.state?.collect { st ->
      if (prefs.livePartials) partial = st.partialText
      level = st.level
      preparing = st.isPreparing
      prepareStage = st.prepareStage
      if (st.error != null) {
        errorText = st.error
        listening = false
        preparing = false
      } else {
        // Track the engine's truth directly so we never sit on a stale
        // "Listening"/"Tap to talk": listening follows isListening, and
        // preparing is the brief model-loading window before it.
        listening = st.isListening
        preparing = st.isPreparing && !st.isListening
      }
    }
  }

  Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Box(
      Modifier.size(150.dp).clip(CircleShape).background(
        when {
          listening -> MaterialTheme.colorScheme.errorContainer
          preparing -> MaterialTheme.colorScheme.tertiaryContainer
          else -> MaterialTheme.colorScheme.primaryContainer
        }
      ).clickable {
        if (listening) stopListening() else startListening()
      },
      contentAlignment = Alignment.Center
    ) {
      when {
        listening -> Text("■", fontSize = 44.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
        preparing -> CircularProgressIndicator(
            modifier = Modifier.size(48.dp),
            strokeWidth = 4.dp,
            color = MaterialTheme.colorScheme.onTertiaryContainer
        )
        else -> Text("🎙", fontSize = 44.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
      }
    }
    Text(
      when {
        listening -> "Listening… tap to stop"
        preparing -> "Preparing speech model…"
        else -> "Tap to talk"
      },
      style = MaterialTheme.typography.bodyLarge
    )
    if (preparing && prepareStage.isNotEmpty()) {
      Text(
        prepareStage,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }

    // level meter
    Box(
      Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
      Box(
        Modifier.fillMaxHeight().fillMaxWidth((level * 3f).coerceIn(0f, 1f)).background(MaterialTheme.colorScheme.primary)
      )
    }

    if (errorText != null) Text(errorText!!, color = MaterialTheme.colorScheme.error)
    if (!draftInstalled) Text("No voice model downloaded yet. Open the Models tab to download one.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    finalizerPack?.let { Text("Finalizer: ${it.title}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }

    Surface(
      color = MaterialTheme.colorScheme.surfaceVariant,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.fillMaxWidth().weight(1f)
    ) {
      Column(Modifier.padding(16.dp)) {
        Text("Transcript", style = MaterialTheme.typography.titleSmall)
        val all = (segments + listOf(partial).filter { it.isNotBlank() }).joinToString(" ")
        Text(all.ifEmpty { "Your words will appear here…" }, modifier = Modifier.padding(top = 8.dp))
      }
    }

    val allText = (segments + listOf(partial).filter { it.isNotBlank() }).joinToString(" ").trim()
    Button(
      onClick = { if (allText.isNotEmpty()) onInsert(allText) },
      enabled = allText.isNotEmpty(),
      modifier = Modifier.fillMaxWidth()
    ) {
      Text("Insert text")
    }
    OutlinedButton(
      onClick = { segments = emptyList(); partial = "" },
      enabled = segments.isNotEmpty() || partial.isNotBlank()
    ) {
      Text("Clear")
    }
  }
}

@Composable
private fun ModelsTab(prefs: VoicePrefs, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var refresh by remember { mutableIntStateOf(0) }
  val progressMap = remember { mutableStateMapOf<String, Float>() }
  val phaseMap = remember { mutableStateMapOf<String, String>() }
  val errorMap = remember { mutableStateMapOf<String, String>() }

  LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
      item {
          Text(
              "Voice models download once, then run fully offline on this device. Typing never uses the network.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant
          )
      }
      items(ModelPacks.catalog) { pack ->
          val installed = remember(pack.id, refresh) { ModelPacks.isInstalled(context, pack) }
          val progress = progressMap[pack.id]
          val phase = phaseMap[pack.id] ?: "idle"
          val cancelRequested = remember(pack.id) { mutableStateOf(false) }
          val isWorking = phase != "idle"
          val downloading = phase == "downloading"

          fun startDownload() {
              cancelRequested.value = false
              phaseMap[pack.id] = "downloading"
              scope.launch(Dispatchers.IO) {
                  val r = ModelPacks.download(
                      context, pack,
                      onProgress = { p -> progressMap[pack.id] = p },
                      isCancelled = { cancelRequested.value },
                      onPhase = { ph -> phaseMap[pack.id] = ph })
                  withContext(Dispatchers.Main) {
                      phaseMap.remove(pack.id); progressMap.remove(pack.id)
                      if (r.isSuccess) refresh++ else errorMap[pack.id] = r.exceptionOrNull()?.message ?: "Download failed"
                  }
              }
          }

          Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(pack.title, style = MaterialTheme.typography.titleMedium)
                Text(String.format(Locale.US, "%.0f MB download", pack.downloadBytes / (1024.0 * 1024.0)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(pack.accuracyNote)
                if (installed) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Installed", modifier = Modifier.weight(1f))
                        if (pack.kind == io.loopyluci.keyforge.voice.PackKind.FINALIZER_MOONSHINE) {
                            if (prefs.finalizerPackId == pack.id) {
                                Text("Active finalizer", color = MaterialTheme.colorScheme.primary)
                            } else {
                                TextButton(onClick = { prefs.finalizerPackId = pack.id; refresh++ }) {
                                    Text("Use as finalizer")
                                }
                            }
                        }
                        TextButton(onClick = { ModelPacks.delete(context, pack); refresh++ }) {
                            Text("Delete")
                        }
                    }
                } else if (isWorking) {
                    val p = progress ?: 0f
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    Text(
                        if (phase == "verifying") "Extracting & verifying model…"
                        else String.format(Locale.US, "Downloading %.0f%%", p * 100f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (downloading) {
                            TextButton(
                                onClick = { cancelRequested.value = true },
                                enabled = (progress ?: 0f) < 0.999f
                            ) { Text("Cancel") }
                        } else {
                            TextButton(onClick = { startDownload() }) { Text("Retry") }
                        }
                    }
                } else {
                    Button(onClick = { startDownload() }) { Text("Download") }
                }
                errorMap[pack.id]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
      }
  }
}

@Composable
private fun VoiceSettingsTab(prefs: VoicePrefs, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var continuous by remember { mutableStateOf(prefs.continuousMode) }
  var saveHist by remember { mutableStateOf(prefs.saveHistory) }
  var partials by remember { mutableStateOf(prefs.livePartials) }
  var stressResult by remember { mutableStateOf<StressResult?>(null) }
  var stressRunning by remember { mutableStateOf(false) }

  Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Settings", style = MaterialTheme.typography.titleMedium)
    SwitchRow("Continuous dictation", continuous) { continuous = it; prefs.continuousMode = it }
    Text("When off, dictation stops after each phrase. When on, it keeps listening until you tap stop.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    SwitchRow("Save dictation history", saveHist) { saveHist = it; prefs.saveHistory = it }
    SwitchRow("Show live partials", partials) { partials = it; prefs.livePartials = it }
    val installedMb = ModelPacks.catalog.filter { ModelPacks.isInstalled(context, it) }.sumOf { it.files.sumOf { f -> f.sizeBytes } } / (1024 * 1024)
    Text(String.format(Locale.US, "Model storage used: %d MB", installedMb))

    Card {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Device stress test", style = MaterialTheme.typography.titleMedium)
        Text("Benchmarks this device and recommends the best voice model for it.")
        Button(
          onClick = {
            scope.launch(Dispatchers.IO) {
              val r = StressTest.run(context)
              withContext(Dispatchers.Main) { stressResult = r; stressRunning = false }
            }
            stressRunning = true
          },
          enabled = !stressRunning
        ) {
          Text(if (stressRunning) "Running…" else "Run device stress test")
        }
        stressResult?.let { r ->
          Text(r.recommendation.headline, style = MaterialTheme.typography.titleSmall)
          r.recommendation.reasons.forEach { reason -> Text("• $reason") }
          if (r.rtf != null) {
            Text(String.format(Locale.US, "Decode speed: %.2fx realtime", r.rtf))
          } else {
            Text("Download the live draft model to benchmark speed.")
          }
          r.transcript?.let { Text("Heard: \"$it\"") }
        }
      }
    }
    Card {
      Column(Modifier.padding(16.dp)) {
        Text("Updates", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        UpdateCard(repo = "keyforge-voice", appLabel = "KeyForge Voice")
      }
    }
  }
}

@Composable
private fun HistoryTab(prefs: VoicePrefs, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  var entries by remember { mutableStateOf(HistoryStore.load(context)) }
  var tick by remember { mutableIntStateOf(0) }
  LaunchedEffect(tick) { entries = HistoryStore.load(context) }

  Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text("History", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
      TextButton(
        onClick = { HistoryStore.clear(context); tick++ },
        enabled = entries.isNotEmpty()
      ) {
        Text("Clear all")
      }
    }
    if (entries.isEmpty()) {
      Text("No dictations yet. Tap a history entry later to copy it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
      LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
              items(entries) { e ->
                  Card(
                      Modifier.clickable {
                          val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                          cm.setPrimaryClip(ClipData.newPlainText("KeyForge Voice", e.text))
                          Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                      }
                  ) {
                      Row(verticalAlignment = Alignment.CenterVertically) {
                          Column(Modifier.weight(1f).padding(12.dp)) {
                              Text(e.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                              Text(SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(e.timestampMs)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                          }
                          TextButton(onClick = { HistoryStore.delete(context, e.id); tick++ }) {
                              Text("Delete", color = MaterialTheme.colorScheme.error)
                          }
                      }
                  }
              }
          }
    }
  }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  Row(
    Modifier.fillMaxWidth().padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium)
    Switch(checked = checked, onCheckedChange = { onCheckedChange(it) })
  }
}

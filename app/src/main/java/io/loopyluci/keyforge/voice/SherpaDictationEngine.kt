package io.loopyluci.keyforge.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.Vad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Two-pass dictation engine:
 *  - live partials from streaming Zipformer (draft pack),
 *  - per-segment finals from offline Moonshine (finalizer pack) when present,
 *    otherwise the Zipformer partial for that segment.
 * Segment boundaries come from Silero VAD.
 *
 * The heavy models are NOT built here. They come from [DictationModels], a
 * process-wide cache, so a session only pays for a Vad + an audio stream. The
 * first listen after process start may still need to load the models; in that
 * case the engine reports isPreparing with a stage so the UI can show honest
 * progress instead of a frozen "Listening…".
 */
class SherpaDictationEngine(
    context: Context,
    private val draftPackDir: File,
    private val finalizerPackDir: File?,
    private val numThreads: Int = 2,
) : DictationEngine {

    private val appContext: Context = context.applicationContext

    private val _state = MutableStateFlow(DictationState())
    override val state: StateFlow<DictationState> = _state.asStateFlow()

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var audioRecord: AudioRecord? = null
    @Volatile private var recorderStarted = false
    @Volatile private var recorderReleased = false
    private var onFinal: (String) -> Unit = {}

    override fun start(onFinalSegment: (String) -> Unit) {
        if (running) return
        onFinal = onFinalSegment
        running = true

        // Fast path: models already cached (prewarmed or a prior session).
        val cached = DictationModels.get()
        if (cached != null) {
            _state.value = DictationState(isListening = true)
            thread = Thread { captureLoop(cached) }.apply {
                name = "sherpa-dictation"
                start()
            }
        } else {
            // Slow path: load the shared models first (once, in parallel across
            // callers), reporting a stage. Still not "listening" until the
            // recorder is live, so the UI never lies.
            _state.value = DictationState(isPreparing = true, prepareStage = "Loading speech models…")
            thread = Thread {
                try {
                    val models = DictationModels.ensureLoaded(draftPackDir, finalizerPackDir, numThreads) { stage ->
                        _state.update { it.copy(prepareStage = stage) }
                    }
                    if (!running) return@Thread
                    _state.value = DictationState(isListening = true)
                    captureLoop(models)
                } catch (e: Exception) {
                    _state.update { it.copy(isPreparing = false, isListening = false, error = e.message) }
                }
            }.apply {
                name = "sherpa-dictation"
                start()
            }
        }
    }

    private fun captureLoop(models: DictationModels.Models) {
        var vad: Vad? = null
        var stream: OnlineStream? = null
        try {
            val vadModelFile = File(appContext.filesDir, "silero_vad.onnx")
            if (!vadModelFile.exists()) {
                appContext.assets.open("silero_vad.onnx").use { input ->
                    vadModelFile.outputStream().use { input.copyTo(it) }
                }
            }
            vad = Vad(
                null,
                com.k2fsa.sherpa.onnx.VadModelConfig(
                    sileroVadModelConfig = com.k2fsa.sherpa.onnx.SileroVadModelConfig(
                        model = vadModelFile.absolutePath,
                        threshold = 0.5f,
                        minSilenceDuration = 0.8f,
                        minSpeechDuration = 0.25f,
                        windowSize = 512,
                        maxSpeechDuration = 20f,
                    ),
                    sampleRate = 16000,
                    numThreads = 1,
                    provider = "cpu",
                ),
            )

            val offline: OfflineRecognizer? = models.offline
            stream = models.online.createStream()

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                512 * 4,
            )
            audioRecord = recorder
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("AudioRecord failed to initialize (state=${recorder.state})")
            }
            recorder.startRecording()
            recorderStarted = true
            val shorts = ShortArray(512)
            while (running) {
                val n = recorder.read(shorts, 0, shorts.size)
                if (n <= 0) continue
                val floats = FloatArray(n) { shorts[it] / 32768f }
                stream.acceptWaveform(floats, 16000)
                vad.acceptWaveform(floats)
                val rms = kotlin.math.sqrt(floats.fold(0.0) { acc, f -> acc + f * f } / floats.size).toFloat()
                _state.update { it.copy(level = rms) }
                while (models.online.isReady(stream)) {
                    models.online.decode(stream)
                    val partial = models.online.getResult(stream).text.trim()
                    if (partial.isNotEmpty()) {
                        _state.update { it.copy(partialText = partial) }
                    }
                }
                while (!vad.empty()) {
                    val segment = vad.front()
                    vad.pop()
                    val finalText = finalizeSegment(segment.samples, offline, models.online, stream)
                    if (finalText.isNotBlank()) {
                        onFinal(finalText)
                    }
                    models.online.reset(stream)
                    _state.update { it.copy(partialText = "") }
                }
            }
            if (recorderStarted) {
                try { recorder.stop() } catch (e: Exception) { }
                recorderStarted = false
            }
            releaseRecorderOnce(recorder)
        } catch (e: Exception) {
            _state.update { it.copy(isListening = false, isPreparing = false, error = e.message) }
        } finally {
            releaseRecorderOnce(audioRecord)
            audioRecord = null
            stream?.let { runCatching { it.release() } }
            runCatching { vad?.release() }
            running = false
        }
    }

    private fun finalizeSegment(
        samples: FloatArray,
        offline: OfflineRecognizer?,
        online: OnlineRecognizer,
        onlineStream: OnlineStream,
    ): String {
        if (offline != null) {
            try {
                val stream = offline.createStream()
                stream.acceptWaveform(samples, 16000)
                offline.decode(stream)
                val text = offline.getResult(stream).text.trim()
                stream.release()
                if (text.isNotEmpty()) return text
            } catch (e: Exception) {
                // fall through to the streaming result
            }
        }
        return online.getResult(onlineStream).text.trim()
    }

    private fun releaseRecorderOnce(rec: AudioRecord?) {
        if (rec == null) return
        val first = synchronized(this) {
            if (recorderReleased) null
            else { recorderReleased = true; rec }
        } ?: return
        try { first.release() } catch (e: Exception) { }
    }

    override fun stop() {
        running = false
        thread?.interrupt()
        thread = null
        val rec = audioRecord
        if (rec != null) {
            try { if (recorderStarted) rec.stop() } catch (e: Exception) { }
        }
        recorderStarted = false
        audioRecord = null
        _state.update { it.copy(isListening = false, isPreparing = false) }
    }

    override fun release() {
        stop()
    }
}

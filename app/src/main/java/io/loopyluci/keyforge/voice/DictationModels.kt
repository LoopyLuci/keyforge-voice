package io.loopyluci.keyforge.voice

import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.FeatureConfig
import java.io.File

/**
 * Process-wide cache of the heavy sherpa-onnx models.
 *
 * The streaming Zipformer (draft) and offline Moonshine (finalizer) recognizers
 * are expensive to build (~170 MB of int8 graphs). The old code built a fresh
 * set on every dictation start, so each tap re-loaded them (~10s, frozen UI).
 *
 * Here they are loaded ONCE and reused for every session in the process. The
 * two independent graphs load in parallel to cut first-load wall time, and the
 * UI is told stage-by-stage so the wait is visible instead of looking frozen.
 * A session only adds a Vad + an audio stream, which is cheap.
 *
 * The recognizers are owned here and live for the process lifetime (that is the
 * point: instant repeat dictation). The per-session Vad/audio stream belong to
 * the engine and are released as usual.
 */
object DictationModels {
    class Models(val online: OnlineRecognizer, val offline: OfflineRecognizer?)

    @Volatile private var cached: Models? = null
    private val lock = Any()

    val isLoaded: Boolean get() = cached != null

    /** The cached models, or null if [ensureLoaded] has not completed. */
    fun get(): Models? = cached

    /**
     * Blocking. Call OFF the main thread. Returns the cached/loaded models and
     * reports [onStage] labels while loading. Safe to call from many threads;
     * only the first does the work and the rest wait and reuse the result.
     */
    fun ensureLoaded(
        draftDir: File,
        finalizerDir: File?,
        numThreads: Int = 2,
        onStage: (String) -> Unit = {},
    ): Models {
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            onStage("Loading speech models…")

            val onlineRef = arrayOfNulls<OnlineRecognizer>(1)
            val offlineRef = arrayOfNulls<OfflineRecognizer>(1)
            val remaining = java.util.concurrent.atomic.AtomicInteger(if (finalizerDir != null) 2 else 1)

            val done = {
                if (remaining.decrementAndGet() == 0) onStage("Ready")
            }

            val offlineThread = if (finalizerDir != null) Thread({
                try {
                    offlineRef[0] = OfflineRecognizer(
                        null,
                        OfflineRecognizerConfig(
                            modelConfig = OfflineModelConfig(
                                moonshine = OfflineMoonshineModelConfig(
                                    preprocessor = File(finalizerDir, "preprocess.onnx").absolutePath,
                                    encoder = File(finalizerDir, "encode.int8.onnx").absolutePath,
                                    uncachedDecoder = File(finalizerDir, "uncached_decode.int8.onnx").absolutePath,
                                    cachedDecoder = File(finalizerDir, "cached_decode.int8.onnx").absolutePath,
                                    mergedDecoder = "",
                                ),
                                tokens = File(finalizerDir, "tokens.txt").absolutePath,
                                numThreads = numThreads,
                            ),
                            decodingMethod = "greedy_search",
                        ),
                    )
                } finally { done() }
            }, "dictation-offline") else null

            val onlineThread = Thread({
                try {
                    onlineRef[0] = OnlineRecognizer(
                        null,
                        OnlineRecognizerConfig(
                            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                            modelConfig = OnlineModelConfig(
                                transducer = OnlineTransducerModelConfig(
                                    encoder = File(draftDir, "encoder-epoch-99-avg-1.int8.onnx").absolutePath,
                                    decoder = File(draftDir, "decoder-epoch-99-avg-1.int8.onnx").absolutePath,
                                    joiner = File(draftDir, "joiner-epoch-99-avg-1.int8.onnx").absolutePath,
                                ),
                                tokens = File(draftDir, "tokens.txt").absolutePath,
                                numThreads = numThreads,
                                provider = "cpu",
                            ),
                            decodingMethod = "greedy_search",
                            enableEndpoint = false,
                        ),
                    )
                } finally { done() }
            }, "dictation-online")
            onlineThread.start()
            offlineThread?.start()

            onlineThread.join()
            offlineThread?.join()

            val online = onlineRef[0] ?: error("failed to load streaming model")
            val models = Models(online, offlineRef[0])
            cached = models
            return models
        }
    }

    /** Kick off a background load so the next listen is instant. Non-blocking. */
    fun prewarm(
        draftDir: File,
        finalizerDir: File?,
        numThreads: Int = 2,
        onStage: (String) -> Unit = {},
    ) {
        if (isLoaded) return
        Thread({
            runCatching { ensureLoaded(draftDir, finalizerDir, numThreads, onStage) }
        }, "dictation-prewarm").apply { isDaemon = true; start() }
    }

    /** Release the cached models. Rarely needed (process lifetime otherwise). */
    fun release() {
        val m = synchronized(lock) { cached }.also { cached = null }
        m?.let {
            runCatching { it.online.release() }
            runCatching { it.offline?.release() }
        }
    }
}

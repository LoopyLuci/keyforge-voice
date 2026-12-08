package io.loopyluci.keyforge.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

data class StressResult(val profile: DeviceProfile, val recommendation: Recommendation, val rtf: Double?, val transcript: String?)

object StressTest {
    fun run(context: Context): StressResult {
        val profile = DeviceProfiler.probe(context)
        val recommendation = DeviceProfiler.recommend(profile)
        var rtf: Double? = null
        var transcript: String? = null
        val zipformerDir = File(context.filesDir, "packs/zipformer-en-20m-int8")
        val enc = File(zipformerDir, "encoder-epoch-99-avg-1.int8.onnx")
        if (enc.isFile) {
            try {
                val recognizer = OnlineRecognizer(null, OnlineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                    modelConfig = OnlineModelConfig(
                        transducer = OnlineTransducerModelConfig(
                            encoder = enc.absolutePath,
                            decoder = File(zipformerDir, "decoder-epoch-99-avg-1.int8.onnx").absolutePath,
                            joiner = File(zipformerDir, "joiner-epoch-99-avg-1.int8.onnx").absolutePath),
                        tokens = File(zipformerDir, "tokens.txt").absolutePath,
                        numThreads = 2, provider = "cpu"),
                    decodingMethod = "greedy_search", enableEndpoint = false))
                val samples = readWavAsset(context)
                val stream = recognizer.createStream()
                val t0 = System.nanoTime()
                var i = 0
                while (i < samples.size) {
                    val end = minOf(i + 1600, samples.size)
                    stream.acceptWaveform(samples.copyOfRange(i, end), 16000)
                    while (recognizer.isReady(stream)) recognizer.decode(stream)
                    i = end
                }
                stream.acceptWaveform(FloatArray(8000), 16000)
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                val wallSec = (System.nanoTime() - t0) / 1e9
                val audioSec = samples.size / 16000.0
                if (audioSec > 0) rtf = wallSec / audioSec
                transcript = recognizer.getResult(stream).text.trim().ifEmpty { null }
                recognizer.release()
            } catch (e: Exception) {
                rtf = null
                transcript = null
            }
        }
        return StressResult(profile, recommendation, rtf, transcript)
    }
    private fun readWavAsset(context: Context): FloatArray {
        val bytes = context.assets.open("test_speech.wav").readBytes()
        var offset = 12
        var dataOffset = -1
        var dataLen = 0
        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = (bytes[offset + 4].toInt() and 0xFF) or ((bytes[offset + 5].toInt() and 0xFF) shl 8) or ((bytes[offset + 6].toInt() and 0xFF) shl 16) or ((bytes[offset + 7].toInt() and 0xFF) shl 24)
            if (chunkId == "data") { dataOffset = offset + 8; dataLen = chunkSize; break }
            offset += 8 + chunkSize + (chunkSize % 2)
        }
        if (dataOffset < 0) return FloatArray(0)
        val n = minOf(dataLen / 2, bytes.size - dataOffset)
        val out = FloatArray(n / 2)
        var idx = 0
        var p = dataOffset
        while (idx < out.size && p + 1 < bytes.size) {
            val lo = bytes[p].toInt() and 0xFF
            val hi = bytes[p + 1].toInt()
            val sample = (hi shl 8) or lo
            out[idx] = sample / 32768f
            idx++; p += 2
        }
        return out
    }
}

package io.loopyluci.keyforge.voice

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs

data class DeviceProfile(
    val totalRamMb: Long, val availRamMb: Long, val cores: Int,
    val cpuAbi: String, val is64Bit: Boolean, val freeStorageMb: Long
)
data class Recommendation(
    val draftPackId: String, val finalizerPackId: String,
    val headline: String, val reasons: List<String>
)
object DeviceProfiler {
    fun probe(context: Context): DeviceProfile {
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo(); am?.getMemoryInfo(mi)
        val stat = StatFs(context.filesDir.path)
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        return DeviceProfile(
            totalRamMb = (mi?.totalMem ?: 0) / (1024 * 1024),
            availRamMb = (mi?.availMem ?: 0) / (1024 * 1024),
            cores = Runtime.getRuntime().availableProcessors(),
            cpuAbi = abi,
            is64Bit = abi.contains("64"),
            freeStorageMb = stat.availableBytes / (1024 * 1024)
        )
    }
    fun recommend(p: DeviceProfile): Recommendation {
        val reasons = mutableListOf<String>()
        reasons += "RAM ${p.totalRamMb} MB total, ~${p.availRamMb} MB free right now"
        reasons += "${p.cores} CPU cores, ${p.cpuAbi} (${if (p.is64Bit) "64-bit" else "32-bit"})"
        reasons += "Free storage ${p.freeStorageMb} MB"
        val tinyOk = p.totalRamMb >= 2500 && p.availRamMb >= 900
        val baseOk = p.totalRamMb >= 6000 && p.cores >= 6 && p.availRamMb >= 2200 && p.freeStorageMb >= 900
        return when {
            baseOk -> Recommendation("zipformer-en-20m-int8", "moonshine-base-en-int8",
                "This device can run the most accurate model",
                reasons + "Moonshine Base gives about 30% fewer word errors than Tiny (LibriSpeech-clean 3.2% vs 4.5%).")
            tinyOk -> Recommendation("zipformer-en-20m-int8", "moonshine-tiny-en-int8",
                "Recommended: balanced accuracy and speed",
                reasons + "Moonshine Tiny finalizes phrases with punctuation at low latency.")
            else -> Recommendation("zipformer-en-20m-int8", "moonshine-tiny-en-int8",
                "Recommended: lightweight setup for this device",
                reasons + "Smaller engines keep dictation responsive and storage-free.")
        }
    }
}

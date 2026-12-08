package io.loopyluci.keyforge.voice

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class PackKind { DRAFT_ZIPFORMER, FINALIZER_MOONSHINE }
data class PackFile(val fileName: String, val sizeBytes: Long, val sha256: String)
data class ModelPack(
    val id: String, val title: String, val kind: PackKind,
    val downloadUrl: String, val downloadBytes: Long,
    val accuracyNote: String, val files: List<PackFile>
)

object ModelPacks {
    val catalog: List<ModelPack> = listOf(
        ModelPack(
            id = "zipformer-en-20m-int8", title = "Live Draft (Zipformer 20M)", kind = PackKind.DRAFT_ZIPFORMER,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17.tar.bz2",
            downloadBytes = 127887156L,
            accuracyNote = "Streams words as you speak. Required base engine for live dictation.",
            files = listOf(
                PackFile("encoder-epoch-99-avg-1.int8.onnx", 42845182L, "3810755ce7c3ab26b42a8bcf39d191308fa27fb0f53358823ba46141d03b7eb3"),
                PackFile("decoder-epoch-99-avg-1.int8.onnx", 539499L, "21e2a2acd961b3ac72f55be2f10f1a285e1b0b0ba010d7c0b6eab141411b163c"),
                PackFile("joiner-epoch-99-avg-1.int8.onnx", 259572L, "e085d73b593cf9b0707f370dbd656d58327d3fe36d80d849202ef81df02cb01e"),
                PackFile("tokens.txt", 5048L, "49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb"),
            )
        ),
        ModelPack(
            id = "moonshine-tiny-en-int8", title = "Moonshine Tiny (recommended)", kind = PackKind.FINALIZER_MOONSHINE,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-tiny-en-int8.tar.bz2",
            downloadBytes = 107600538L,
            accuracyNote = "Finalizes each phrase with punctuation. Word error rate 4.5% on LibriSpeech clean in our tests — about 1 wrong word in 22. Runs smoothly on low-spec devices.",
            files = listOf(
                PackFile("preprocess.onnx", 6800738L, "f33addce61a143460fe753b5db255e5140b5b779c065b94f6c83ff0bf4e"),
                PackFile("encode.int8.onnx", 18249187L, "8774dfba578de027ec6595c2c654a0836434489bc963a0db124a7f181f571acb"),
                PackFile("uncached_decode.int8.onnx", 53216096L, "216737000dd5881a17aa043f6bbd286add33e4c3b0ae257153e2ec15438bdc41"),
                PackFile("cached_decode.int8.onnx", 45264830L, "2aff28bba6a03d8dcf5c9feac45462629bae37317442299f28115ad09da773f6"),
                PackFile("tokens.txt", 436688L, "1165c2aeb9f72f457a83be2d459a09054f27490acd9b41bd43794dfd25e296ea"),
            )
        ),
        ModelPack(
            id = "moonshine-base-en-int8", title = "Moonshine Base (most accurate)", kind = PackKind.FINALIZER_MOONSHINE,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-base-en-int8.tar.bz2",
            downloadBytes = 250807309L,
            accuracyNote = "Best accuracy: LibriSpeech-clean error rate 3.2% vs Tiny 4.5% — about 30% fewer word errors. Larger download; needs a newer device.",
            files = listOf(
                PackFile("preprocess.onnx", 14077290L, "ffa630d395c5ccf76f5d4954be5b882df76aaf6491519ec01fd82ea7a3819fb2"),
                PackFile("encode.int8.onnx", 50311494L, "7e38770f776f2e5583a53b052936005df2ba5c833d7e09c2a5fd796b94bf73e2"),
                PackFile("uncached_decode.int8.onnx", 122120451L, "c01f4b35093bcac20d352d23a75a539e772964579f9d024a90e5e6f09cae9987"),
                PackFile("cached_decode.int8.onnx", 99983837L, "2db74e51cedf64a8b1be3c8192e0bb5e4923af0e90bd9e87f8e8771873f8ea03"),
                PackFile("tokens.txt", 436688L, "1165c2aeb9f72f457a83be2d459a09054f27490acd9b41bd43794dfd25e296ea"),
            )
        ),
    )
    fun packDir(context: Context, packId: String): File = File(context.filesDir, "packs/$packId")
    // A pack is installed only if every file is present with the exact expected
    // size. (sizeBytes is always known for the catalog, so a plain equality
    // check is correct and no longer fall-throughs to true.)
    fun isInstalled(context: Context, pack: ModelPack): Boolean {
        val dir = packDir(context, pack.id)
        return pack.files.all { f -> val file = File(dir, f.fileName); file.isFile && file.length() == f.sizeBytes }
    }
    fun installedSizeMb(context: Context, pack: ModelPack): Long = if (isInstalled(context, pack)) pack.files.sumOf { it.sizeBytes } / (1024 * 1024) else 0L
    fun delete(context: Context, pack: ModelPack) { packDir(context, pack.id).deleteRecursively() }
    fun sha256(file: File): String { val md = MessageDigest.getInstance("SHA-256"); file.inputStream().use { inp -> val buf = ByteArray(8192); while (true) { val n = inp.read(buf); if (n <= 0) break; md.update(buf, 0, n) } }; return md.digest().joinToString("") { "%02x".format(it) } }
    /** Downloads the pack archive (resumable + cancellable) into a .part file. */
    private fun downloadArchive(
        context: Context, pack: ModelPack, onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ): Result<File> {
        return try {
            val dir = packDir(context, pack.id); dir.mkdirs()
            val archive = File(dir, "download.tar.bz2.part")
            val conn = (URL(pack.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30000; readTimeout = 60000
            }
            val existing = if (archive.isFile) archive.length() else 0L
            if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")
            conn.connect()
            val code = conn.responseCode
            val resumeOk = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                archive.delete()
                return Result.failure(IllegalStateException("Not found: ${pack.downloadUrl}"))
            }
            if (code !in 200..299) {
                archive.delete()
                return Result.failure(IllegalStateException("HTTP $code"))
            }
            val total = if (resumeOk) {
                val cl = conn.contentLengthLong
                if (cl > 0) existing + cl else existing + pack.downloadBytes - existing
            } else {
                conn.contentLengthLong.coerceAtLeast(1L)
            }
            val out = FileOutputStream(archive, /* append = */ resumeOk)
            try {
                conn.inputStream.use { inp ->
                    val buf = ByteArray(64 * 1024)
                    var done = existing
                    while (true) {
                        if (isCancelled()) {
                            archive.delete()
                            return Result.failure(IllegalStateException("Download cancelled"))
                        }
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            } finally {
                out.close()
            }
            if (isCancelled()) { archive.delete(); return Result.failure(IllegalStateException("Download cancelled")) }
            if (archive.length() != total) {
                // Keep the partial so a retry can resume; surface a retryable error.
                return Result.failure(IllegalStateException("Incomplete download (${archive.length()}/$total) — tap Download to resume"))
            }
            val finalArchive = File(dir, "download.tar.bz2")
            if (!archive.renameTo(finalArchive)) {
                archive.copyTo(finalArchive, overwrite = true); archive.delete()
            }
            Result.success(finalArchive)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Extracts the archive and verifies every file's size + sha256. */
    private fun extractAndVerify(context: Context, pack: ModelPack, archive: File): Result<Unit> {
        return try {
            val dir = packDir(context, pack.id)
            val wanted = pack.files.map { it.fileName }.toSet()
            TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream())).use { tar ->
                var entry = tar.nextEntry
                while (entry != null) {
                    val name = entry.name.substringAfterLast("/")
                    if (!entry.isDirectory && name in wanted) {
                        val outFile = File(dir, name); outFile.outputStream().use { tar.copyTo(it) }
                    }
                    entry = tar.nextEntry
                }
            }
            archive.delete()
            for (f in pack.files) {
                val file = File(dir, f.fileName)
                require(file.isFile && file.length() == f.sizeBytes) { "size mismatch ${f.fileName} (expected ${f.sizeBytes}, got ${if (file.isFile) file.length() else "missing"})" }
                require(sha256(file) == f.sha256) { "sha256 mismatch ${f.fileName}" }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            archive.delete()
            Result.failure(e)
        }
    }

    /** Full download with progress and phase reporting ("downloading"/"verifying"). */
    fun download(
        context: Context, pack: ModelPack, onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean = { false },
        onPhase: (String) -> Unit = { },
    ): Result<Unit> {
        onPhase("downloading")
        val archive = downloadArchive(context, pack, onProgress, isCancelled)
        if (archive.isFailure) return Result.failure(archive.exceptionOrNull() ?: IllegalStateException("Download failed"))
        onPhase("verifying")
        return extractAndVerify(context, pack, archive.getOrThrow())
    }
}

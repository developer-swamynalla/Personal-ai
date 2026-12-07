package dev.personalai.agent.core.ai

import java.io.InputStream
import javax.inject.Inject

/** Validates model files by their header before they are accepted into storage. */
class ModelFileInspector @Inject constructor() {

    sealed interface Result {
        data class Accepted(val format: ModelFormat, val headerVerified: Boolean) : Result
        data class Rejected(val reason: String) : Result
    }

    /** Inspects [fileName] and the first bytes of [header]. Does not close the stream. */
    fun inspect(fileName: String, header: InputStream): Result {
        val format = ModelFormat.fromFileName(fileName)
            ?: return Result.Rejected("Unsupported file type. Use a .gguf, .task or .litertlm model.")
        val bytes = ByteArray(8)
        val read = header.readNBytesCompat(bytes)
        if (read < 4) return Result.Rejected("The file is too small to be a model.")

        return when (format) {
            ModelFormat.GGUF ->
                if (bytes.startsWith(GGUF_MAGIC)) Result.Accepted(format, headerVerified = true)
                else Result.Rejected("The file does not have a GGUF header.")
            // MediaPipe .task bundles are zip archives.
            ModelFormat.MEDIAPIPE_TASK ->
                if (bytes.startsWith(ZIP_MAGIC)) Result.Accepted(format, headerVerified = true)
                else Result.Rejected("The file is not a valid MediaPipe task bundle.")
            // The LiteRT-LM container header is not publicly specified; accept by extension only.
            ModelFormat.LITERT_LM -> Result.Accepted(format, headerVerified = false)
        }
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private fun InputStream.readNBytesCompat(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    companion object {
        val GGUF_MAGIC = byteArrayOf(0x47, 0x47, 0x55, 0x46) // "GGUF"
        val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04) // "PK\u0003\u0004"
    }
}

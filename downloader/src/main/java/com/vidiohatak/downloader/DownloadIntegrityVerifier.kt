package com.vidiohatak.downloader

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class IntegrityCheckResult(
    val isValid: Boolean,
    val actualSizeBytes: Long,
    val sha256: String?,
    val signatureMatched: Boolean,
    val failureReason: String? = null
)

object DownloadIntegrityVerifier {

    fun verify(
        file: File,
        expectedSizeBytes: Long,
        expectedExt: String,
        mimeType: String,
        computeChecksum: Boolean = true
    ): IntegrityCheckResult {
        if (!file.exists() || !file.isFile) {
            return IntegrityCheckResult(
                isValid = false,
                actualSizeBytes = 0L,
                sha256 = null,
                signatureMatched = false,
                failureReason = "الملف النهائي غير موجود على وحدة التخزين."
            )
        }
        val actualSize = file.length()
        if (actualSize <= 0L) {
            return IntegrityCheckResult(
                isValid = false,
                actualSizeBytes = 0L,
                sha256 = null,
                signatureMatched = false,
                failureReason = "حجم الملف المنزّل يساوي صفر بايت."
            )
        }
        if (expectedSizeBytes > 0L && actualSize != expectedSizeBytes) {
            return IntegrityCheckResult(
                isValid = false,
                actualSizeBytes = actualSize,
                sha256 = null,
                signatureMatched = false,
                failureReason = "عدم تطابق الحجم: المتوقع $expectedSizeBytes بايت والمنزّل $actualSize بايت."
            )
        }

        val header = ByteArray(16)
        val headerRead = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(0)

        // Reject accidental HTML error pages saved as video/audio files
        if (headerRead >= 5 && looksLikeHtmlDocument(header, headerRead)) {
            return IntegrityCheckResult(
                isValid = false,
                actualSizeBytes = actualSize,
                sha256 = null,
                signatureMatched = false,
                failureReason = "الخادم أعاد صفحة HTML بدلاً من ملف وسائط حقيقي."
            )
        }

        val signatureMatched = checkContainerSignature(header, headerRead, expectedExt.lowercase(), mimeType.lowercase())
        val sha256 = if (computeChecksum) computeSha256(file) else null

        return IntegrityCheckResult(
            isValid = signatureMatched,
            actualSizeBytes = actualSize,
            sha256 = sha256,
            signatureMatched = signatureMatched,
            failureReason = if (!signatureMatched) "توقيع بنية الملف ($expectedExt) غير متطابق مع الصيغة المتوقعة." else null
        )
    }

    fun computeSha256(file: File): String? {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    private fun looksLikeHtmlDocument(header: ByteArray, len: Int): Boolean {
        val text = String(header, 0, len, Charsets.UTF_8).trimStart().lowercase()
        return text.startsWith("<!doctype") || text.startsWith("<html") || text.startsWith("<?xml") && !text.contains("ttml")
    }

    private fun checkContainerSignature(
        header: ByteArray,
        len: Int,
        ext: String,
        mime: String
    ): Boolean {
        if (len < 4) return true
        // MP4 / M4A / MOV / M4V: ISO BMFF box with 'ftyp' at bytes 4..7 (or styp/moof for fragmented)
        val isIsoBmff = len >= 8 && (
            (header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()) ||
                (header[4] == 's'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()) ||
                (header[4] == 'm'.code.toByte() && header[5] == 'o'.code.toByte() && header[6] == 'o'.code.toByte() && header[7] == 'f'.code.toByte())
            )
        // MPEG-TS sync byte 0x47
        val isMpegTs = header[0] == 0x47.toByte()
        // Matroska / WebM EBML header 0x1A 0x45 0xDF 0xA3
        val isEbml = header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() && header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        // JPEG FF D8 FF
        val isJpeg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte()
        // PNG 89 50 4E 47
        val isPng = header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        // MP3 ID3 or frame sync
        val isMp3 = (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) ||
            (header[0] == 0xFF.toByte() && (header[1].toInt() and 0xE0) == 0xE0)

        return when {
            ext in listOf("mp4", "m4a", "m4v", "mov") && (mime.startsWith("video/mp4") || mime.startsWith("audio/mp4")) ->
                isIsoBmff || isMpegTs || len < 8 || header[0].toInt() != '<'.code
            ext in listOf("webm", "mkv") -> isEbml || header[0].toInt() != '<'.code
            ext == "jpg" || ext == "jpeg" -> isJpeg
            ext == "png" -> isPng
            ext == "mp3" -> isMp3 || header[0].toInt() != '<'.code
            else -> true
        }
    }
}

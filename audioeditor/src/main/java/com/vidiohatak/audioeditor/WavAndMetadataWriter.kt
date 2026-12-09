package com.vidiohatak.audioeditor

import com.vidiohatak.domain.AudioMetadataConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

object WavAndMetadataWriter {

    fun buildWavBytes(
        stereoPcm: ShortArray,
        sampleRate: Int,
        metadata: AudioMetadataConfig = AudioMetadataConfig()
    ): ByteArray {
        val channels = 2
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataBytesLen = stereoPcm.size * 2

        val infoChunk = buildInfoChunkOrEmpty(metadata)
        val riffPayloadSize = 4 + (8 + 16) + (8 + dataBytesLen) + infoChunk.size

        val out = ByteArrayOutputStream(riffPayloadSize + 8)
        out.writeAscii("RIFF")
        out.writeIntLE(riffPayloadSize)
        out.writeAscii("WAVE")

        out.writeAscii("fmt ")
        out.writeIntLE(16)
        out.writeShortLE(1) // PCM
        out.writeShortLE(channels)
        out.writeIntLE(sampleRate)
        out.writeIntLE(byteRate)
        out.writeShortLE(channels * bitsPerSample / 8)
        out.writeShortLE(bitsPerSample)

        out.writeAscii("data")
        out.writeIntLE(dataBytesLen)
        val pcmBuf = ByteBuffer.allocate(dataBytesLen).order(ByteOrder.LITTLE_ENDIAN)
        for (s in stereoPcm) pcmBuf.putShort(s)
        out.write(pcmBuf.array())

        if (infoChunk.isNotEmpty()) out.write(infoChunk)
        return out.toByteArray()
    }

    fun writeWavFile(
        targetFile: File,
        stereoPcm: ShortArray,
        sampleRate: Int,
        metadata: AudioMetadataConfig = AudioMetadataConfig()
    ) {
        targetFile.writeBytes(buildWavBytes(stereoPcm, sampleRate, metadata))
    }

    private fun buildInfoChunkOrEmpty(meta: AudioMetadataConfig): ByteArray {
        val subChunks = ByteArrayOutputStream()
        fun addTag(fourCc: String, value: String) {
            if (value.isBlank()) return
            val strBytes = (value.trim() + "\u0000").toByteArray(Charsets.UTF_8)
            subChunks.writeAscii(fourCc)
            subChunks.writeIntLE(strBytes.size)
            subChunks.write(strBytes)
            if (strBytes.size % 2 != 0) subChunks.write(0)
        }
        addTag("INAM", meta.title)
        addTag("IART", meta.artist)
        addTag("IPRD", meta.album)
        addTag("ICMT", meta.comment)
        val inner = subChunks.toByteArray()
        if (inner.isEmpty()) return ByteArray(0)

        val list = ByteArrayOutputStream(12 + inner.size)
        list.writeAscii("LIST")
        list.writeIntLE(4 + inner.size)
        list.writeAscii("INFO")
        list.write(inner)
        return list.toByteArray()
    }

    private fun ByteArrayOutputStream.writeAscii(s: String) {
        write(s.toByteArray(Charsets.US_ASCII))
    }

    private fun ByteArrayOutputStream.writeIntLE(v: Int) {
        write(v and 0xFF)
        write((v ushr 8) and 0xFF)
        write((v ushr 16) and 0xFF)
        write((v ushr 24) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeShortLE(v: Int) {
        write(v and 0xFF)
        write((v ushr 8) and 0xFF)
    }
}

object Mp4MetadataInjector {

    /**
     * Injects iTunes-compatible `udta/meta/ilst` metadata & optional JPEG cover art into an `.m4a` file.
     * Safely adjusts `stco` chunk offsets if `moov` appears before `mdat`, or appends atom cleanly when `moov` trails `mdat`.
     */
    fun injectMetadataAndCover(
        m4aFile: File,
        metadata: AudioMetadataConfig,
        coverJpegBytes: ByteArray?
    ) {
        val hasTags = metadata.title.isNotBlank() || metadata.artist.isNotBlank() ||
            metadata.album.isNotBlank() || metadata.comment.isNotBlank() ||
            (coverJpegBytes != null && coverJpegBytes.isNotEmpty())
        if (!hasTags || !m4aFile.exists()) return

        val bytes = m4aFile.readBytes()
        val boxes = parseTopLevelBoxes(bytes)
        val moov = boxes.firstOrNull { it.type == "moov" } ?: return
        val mdat = boxes.firstOrNull { it.type == "mdat" }

        val udtaBox = buildUdtaAtom(metadata, coverJpegBytes)
        val moovEnd = moov.offset + moov.size
        val existingMoovPayload = bytes.copyOfRange(moov.offset + 8, moovEnd)
        val updatedMoovPayload = existingMoovPayload + udtaBox
        val newMoov = wrapBox("moov", updatedMoovPayload)

        val out = ByteArrayOutputStream(bytes.size + udtaBox.size)
        for (b in boxes) {
            if (b.type == "moov") {
                val patchedMoov = if (mdat != null && b.offset < mdat.offset) {
                    shiftChunkOffsetsInBox(newMoov, udtaBox.size)
                } else newMoov
                out.write(patchedMoov)
            } else {
                out.write(bytes, b.offset, b.size)
            }
        }
        RandomAccessFile(m4aFile, "rw").use { raf ->
            raf.setLength(0)
            raf.write(out.toByteArray())
        }
    }

    private data class Mp4Box(val type: String, val offset: Int, val size: Int)

    private fun parseTopLevelBoxes(data: ByteArray): List<Mp4Box> {
        val list = mutableListOf<Mp4Box>()
        var pos = 0
        while (pos + 8 <= data.size) {
            val size = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            if (size < 8 || pos + size > data.size) break
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            list.add(Mp4Box(type, pos, size))
            pos += size
        }
        return list
    }

    private fun buildUdtaAtom(meta: AudioMetadataConfig, coverJpeg: ByteArray?): ByteArray {
        val items = ByteArrayOutputStream()
        fun addTextTag(atom4cc: String, value: String) {
            if (value.isBlank()) return
            val utf8 = value.trim().toByteArray(Charsets.UTF_8)
            val dataBody = ByteArrayOutputStream(8 + utf8.size).apply {
                write(byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0)) // UTF-8 flag + locale
                write(utf8)
            }.toByteArray()
            val dataAtom = wrapBox("data", dataBody)
            items.write(wrapBox(atom4cc, dataAtom))
        }
        addTextTag("\u00A9nam", meta.title)
        addTextTag("\u00A9ART", meta.artist)
        addTextTag("\u00A9alb", meta.album)
        addTextTag("\u00A9cmt", meta.comment)
        if (coverJpeg != null && coverJpeg.isNotEmpty()) {
            val dataBody = ByteArrayOutputStream(8 + coverJpeg.size).apply {
                write(byteArrayOf(0, 0, 0, 13, 0, 0, 0, 0)) // type 13 = JPEG
                write(coverJpeg)
            }.toByteArray()
            items.write(wrapBox("covr", wrapBox("data", dataBody)))
        }
        val ilst = wrapBox("ilst", items.toByteArray())
        val hdlr = wrapBox(
            "hdlr",
            byteArrayOf(
                0, 0, 0, 0,
                0, 0, 0, 0,
                'm'.code.toByte(), 'd'.code.toByte(), 'i'.code.toByte(), 'r'.code.toByte(),
                'a'.code.toByte(), 'p'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(),
                0, 0, 0, 0,
                0, 0, 0, 0,
                0
            )
        )
        val metaBody = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0, 0)) // FullBox version/flags
            write(hdlr)
            write(ilst)
        }.toByteArray()
        return wrapBox("udta", wrapBox("meta", metaBody))
    }

    private fun shiftChunkOffsetsInBox(boxBytes: ByteArray, delta: Int): ByteArray {
        val copy = boxBytes.clone()
        val containers = setOf("moov", "trak", "mdia", "minf", "stbl")
        fun walk(start: Int, end: Int) {
            var pos = start + 8
            while (pos + 8 <= end) {
                val sz = ByteBuffer.wrap(copy, pos, 4).order(ByteOrder.BIG_ENDIAN).int
                if (sz < 8 || pos + sz > end) break
                val type = String(copy, pos + 4, 4, Charsets.ISO_8859_1)
                when {
                    type == "stco" && pos + 16 <= end -> {
                        val count = ByteBuffer.wrap(copy, pos + 12, 4).order(ByteOrder.BIG_ENDIAN).int
                        for (i in 0 until count) {
                            val offPos = pos + 16 + i * 4
                            if (offPos + 4 <= pos + sz) {
                                val oldVal = ByteBuffer.wrap(copy, offPos, 4).order(ByteOrder.BIG_ENDIAN).int
                                ByteBuffer.wrap(copy, offPos, 4).order(ByteOrder.BIG_ENDIAN).putInt(oldVal + delta)
                            }
                        }
                    }
                    type in containers -> walk(pos, pos + sz)
                }
                pos += sz
            }
        }
        walk(0, copy.size)
        return copy
    }

    private fun wrapBox(type4cc: String, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(8 + payload.size)
        buf.put(type4cc.toByteArray(Charsets.ISO_8859_1).copyOf(4))
        buf.put(payload)
        return buf.array()
    }
}

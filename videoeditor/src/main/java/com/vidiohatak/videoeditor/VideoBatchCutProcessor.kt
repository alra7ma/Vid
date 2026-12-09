package com.vidiohatak.videoeditor

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.MultiTrimRange
import com.vidiohatak.domain.SplitMode
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

@OptIn(UnstableApi::class)
class VideoBatchCutProcessor(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    suspend fun multiTrimBatch(
        sourceUri: Uri,
        ranges: List<MultiTrimRange>,
        prefix: String = "multitrim",
        onProgress: (completed: Int, total: Int, currentFraction: Float) -> Unit = { _, _, _ -> }
    ): AppResult<List<File>> = withContext(Dispatchers.Main) {
        if (ranges.isEmpty()) {
            return@withContext AppResult.Error("أضف نطاق قص واحد على الأقل.")
        }
        val outputs = mutableListOf<File>()
        val total = ranges.size
        for ((index, range) in ranges.withIndex()) {
            if (!isActive) return@withContext AppResult.Error("تم إلغاء عملية القص المتعدد.")
            if (range.endMs <= range.startMs) continue
            val outFile = storageManager.createExportFile("${prefix}_${index + 1}", "mp4")
            val res = exportClipRange(sourceUri, range.startMs, range.endMs, outFile) { p ->
                onProgress(index, total, p)
            }
            when (res) {
                is AppResult.Success -> {
                    outputs.add(res.data)
                    onProgress(index + 1, total, 1f)
                }
                is AppResult.Error -> {
                    runCatching { outFile.delete() }
                    return@withContext AppResult.Error("فشل تصدير المقطع ${index + 1}: ${res.message}", res.cause)
                }
            }
        }
        if (outputs.isEmpty()) {
            AppResult.Error("لم ينتج أي مقطع صالح من النطاقات المحددة.")
        } else {
            AppResult.Success(outputs)
        }
    }

    suspend fun splitVideo(
        sourceUri: Uri,
        totalDurationMs: Long,
        mode: SplitMode,
        splitPointMs: Long = totalDurationMs / 2L,
        segmentDurationMs: Long = 15_000L,
        partCount: Int = 2,
        customTimestampsRaw: String = "",
        onProgress: (completed: Int, total: Int, currentFraction: Float) -> Unit = { _, _, _ -> }
    ): AppResult<List<File>> {
        val planned = VideoSplitAndMultiTrimPlanner.planSplit(
            totalDurationMs = totalDurationMs,
            mode = mode,
            splitPointMs = splitPointMs,
            segmentDurationMs = segmentDurationMs,
            partCount = partCount,
            customTimestampsRaw = customTimestampsRaw
        )
        if (planned.isEmpty()) {
            return AppResult.Error("معايير التقسيم غير صالحة أو مدة الفيديو قصيرة جداً.")
        }
        return multiTrimBatch(
            sourceUri = sourceUri,
            ranges = planned,
            prefix = "split",
            onProgress = onProgress
        )
    }

    private suspend fun exportClipRange(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        outFile: File,
        onSegmentProgress: (Float) -> Unit
    ): AppResult<File> = withContext(Dispatchers.Main) {
        var finished = false
        val resultHolder = arrayOfNulls<AppResult<File>>(1)
        var transformer: Transformer? = null

        try {
            val mediaItem = MediaItem.Builder()
                .setUri(sourceUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs.coerceAtLeast(0L))
                        .setEndPositionMs(endMs.coerceAtLeast(startMs + 250L))
                        .build()
                )
                .build()

            val edited = EditedMediaItem.Builder(mediaItem).build()
            val sequence = EditedMediaItemSequence.Builder(listOf(edited)).build()
            val composition = Composition.Builder(listOf(sequence)).build()

            val created = Transformer.Builder(context)
                .setLooper(Looper.getMainLooper())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finished = true
                        resultHolder[0] = AppResult.Success(outFile)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        finished = true
                        runCatching { outFile.delete() }
                        resultHolder[0] = AppResult.Error(
                            exportException.localizedMessage ?: "تعذر معالجة المقطع",
                            exportException
                        )
                    }
                })
                .build()
            transformer = created
            created.start(composition, outFile.absolutePath)
            val progressHolder = ProgressHolder()

            while (!finished && isActive) {
                val state = created.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onSegmentProgress((progressHolder.progress / 100f).coerceIn(0f, 1f))
                }
                delay(120L)
            }
            if (!isActive && !finished) {
                runCatching { created.cancel() }
                runCatching { outFile.delete() }
                return@withContext AppResult.Error("تم إلغاء المعالجة")
            }
            resultHolder[0] ?: AppResult.Error("تعذر إتمام تصدير المقطع")
        } catch (t: Throwable) {
            runCatching { transformer?.cancel() }
            runCatching { outFile.delete() }
            AppResult.Error(t.localizedMessage ?: "خطأ في تقسيم الفيديو", t)
        }
    }
}

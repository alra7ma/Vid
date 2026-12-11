package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.ExifCleanResult
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Privacy Media Cleaner:
 * 1. Strips GPS coordinates & unnecessary device EXIF metadata when exporting photos (never modifies original).
 * 2. Detects local on-device candidates for Faces, License Plates, and Phone/Text strips.
 * 3. Renders live interactive preview bitmaps of privacy masks BEFORE export.
 * 4. Tracks user-selected or detected regions across video scenes using NCC motion tracking
 *    and exports cleaned video via GPU GL privacy shaders (no cloud upload of sensitive media).
 */
object PrivacyMediaCleanerEngine {

    private val sensitiveExifTags = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_IMAGE_UNIQUE_ID
    )

    fun decodeBitmapRespectingExif(context: Context, uri: Uri, maxDimPx: Int = 2048): Bitmap? {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
        var sampleSize = 1
        while (maxSide / sampleSize > maxDimPx) sampleSize *= 2

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return raw
        }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    suspend fun inspectExifSensitiveTags(context: Context, uri: Uri): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                sensitiveExifTags.filter { !exif.getAttribute(it).isNullOrBlank() }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /**
     * Produces a fresh cleaned JPEG copy with all GPS & non-essential EXIF metadata scrubbed,
     * preserving pixel data and orientation safely without mutating the source file.
     */
    suspend fun exportCleanPhotoWithStrippedExif(
        context: Context,
        sourceUri: Uri,
        regions: List<PrivacyRegionTrack>,
        stripMetadata: Boolean,
        storageManager: StorageWorkspaceManager
    ): AppResult<ExifCleanResult> = withContext(Dispatchers.IO) {
        try {
            val detectedTagsBefore = inspectExifSensitiveTags(context, sourceUri)
            val decoded = decodeBitmapRespectingExif(context, sourceUri)
                ?: return@withContext AppResult.Error("تعذر قراءة الصورة المختارة لتنظيفها.")

            val masked = if (regions.isNotEmpty()) {
                renderPrivacyPreviewBitmap(decoded, regions, timeMs = 0L)
            } else decoded

            val outFile = storageManager.createExportFile("privacy_clean", "jpg")
            FileOutputStream(outFile).use { fos ->
                masked.compress(Bitmap.CompressFormat.JPEG, 94, fos)
            }
            val dims = "${masked.width}x${masked.height}"
            if (masked !== decoded) masked.recycle()
            decoded.recycle()

            if (stripMetadata) {
                scrubExifTagsOnFile(outFile)
            }

            val verifyExif = ExifInterface(outFile.absolutePath)
            val remainingGps = verifyExif.latLong != null
            AppResult.Success(
                ExifCleanResult(
                    originalPathOrUri = sourceUri.toString(),
                    cleanedFilePath = outFile.absolutePath,
                    strippedTagNames = if (stripMetadata) detectedTagsBefore else emptyList(),
                    gpsRemoved = stripMetadata && !remainingGps,
                    sanitizedDimensions = dims
                )
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("فشل تنظيف الصورة: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    fun scrubExifTagsOnFile(file: File): List<String> {
        val exif = ExifInterface(file.absolutePath)
        val removed = mutableListOf<String>()
        for (tag in sensitiveExifTags) {
            if (!exif.getAttribute(tag).isNullOrBlank()) {
                removed.add(tag)
            }
            exif.setAttribute(tag, null)
        }
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        exif.saveAttributes()
        return removed
    }

    /**
     * Runs on-device face, plate, and high-density digit/phone-banner strip candidate detection.
     */
    fun detectAllPrivacyCandidates(
        context: Context,
        bitmap: Bitmap
    ): List<Pair<PrivacyRegionType, NormalizedBoundingBox>> {
        val analyzer = VideoMotionAndStabilizationAnalyzer(context)
        val base = analyzer.detectPrivacyCandidates(bitmap).toMutableList()

        // Additional upper/lower horizontal text/phone banner scan (for overlaid numbers/contacts)
        val scanW = 160
        val scanH = 90
        val tiny = Bitmap.createScaledBitmap(bitmap, scanW, scanH, true)
        val luma = MotionAndStabilizationMath.extractLumaArray(tiny)
        tiny.recycle()

        var bestPhoneScore = 0f
        var bestX = 0.5f
        var bestY = 0.86f
        val winW = 42
        val winH = 9
        for (y in listOf(4, scanH - winH - 4)) {
            for (x in 4 until (scanW - winW - 4) step 8) {
                var edges = 0f
                for (yy in y until (y + winH) step 2) {
                    val row = yy * scanW
                    for (xx in x until (x + winW - 1)) {
                        edges += abs(luma[row + xx + 1] - luma[row + xx])
                    }
                }
                val density = edges / (winW * (winH / 2))
                if (density > bestPhoneScore) {
                    bestPhoneScore = density
                    bestX = (x + winW / 2f) / scanW
                    bestY = (y + winH / 2f) / scanH
                }
            }
        }
        if (bestPhoneScore > 0.16f) {
            base.add(
                PrivacyRegionType.PHONE_NUMBER to NormalizedBoundingBox(
                    centerX = bestX.coerceIn(0.12f, 0.88f),
                    centerY = bestY.coerceIn(0.08f, 0.92f),
                    widthFrac = 0.30f,
                    heightFrac = 0.11f,
                    confidence = (bestPhoneScore * 2.2f).coerceIn(0.35f, 0.85f)
                )
            )
        }
        return base
    }

    /**
     * Renders an accurate live preview Bitmap showing blurred, pixelated, or solid privacy regions
     * BEFORE exporting, sampled cleanly at [timeMs].
     */
    fun renderPrivacyPreviewBitmap(
        source: Bitmap,
        regions: List<PrivacyRegionTrack>,
        timeMs: Long = 0L
    ): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        if (regions.isEmpty()) return out
        val w = out.width.coerceAtLeast(1)
        val h = out.height.coerceAtLeast(1)
        val canvas = Canvas(out)

        for (reg in regions) {
            val kf = if (reg.followMotion) reg.trackPath.sampleAt(timeMs) else reg.trackPath.keyframes.firstOrNull()
            if (kf == null) continue

            val cx = kf.centerX * w
            val cy = kf.centerY * h
            val bw = max(16f, kf.widthFrac * w)
            val bh = max(16f, kf.heightFrac * h)
            val left = (cx - bw / 2f).roundToInt().coerceIn(0, w - 2)
            val top = (cy - bh / 2f).roundToInt().coerceIn(0, h - 2)
            val right = (cx + bw / 2f).roundToInt().coerceIn(left + 2, w)
            val bottom = (cy + bh / 2f).roundToInt().coerceIn(top + 2, h)
            val rect = Rect(left, top, right, bottom)
            val rw = rect.width().coerceAtLeast(2)
            val rh = rect.height().coerceAtLeast(2)

            when (reg.style) {
                PrivacyBlurStyle.SOLID_MASK -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = reg.maskColorArgb.toInt()
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(rect, p)
                }
                PrivacyBlurStyle.PIXELATE -> {
                    val crop = Bitmap.createBitmap(out, left, top, rw, rh)
                    val blocksX = (rw / (10f + reg.strength * 20f)).roundToInt().coerceIn(3, 18)
                    val blocksY = (rh / (10f + reg.strength * 20f)).roundToInt().coerceIn(3, 18)
                    val tiny = Bitmap.createScaledBitmap(crop, blocksX, blocksY, false)
                    val pixelated = Bitmap.createScaledBitmap(tiny, rw, rh, false)
                    canvas.drawBitmap(pixelated, left.toFloat(), top.toFloat(), null)
                    crop.recycle()
                    tiny.recycle()
                    pixelated.recycle()
                }
                PrivacyBlurStyle.GAUSSIAN_BLUR -> {
                    val crop = Bitmap.createBitmap(out, left, top, rw, rh)
                    val downW = (rw / (6f + reg.strength * 14f)).roundToInt().coerceIn(3, 28)
                    val downH = (rh / (6f + reg.strength * 14f)).roundToInt().coerceIn(3, 28)
                    val down = Bitmap.createScaledBitmap(crop, downW, downH, true)
                    val blurred = Bitmap.createScaledBitmap(down, rw, rh, true)
                    canvas.drawBitmap(blurred, left.toFloat(), top.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
                    crop.recycle()
                    down.recycle()
                    blurred.recycle()
                }
            }
        }
        return out
    }

    suspend fun extractVideoPreviewFrame(
        context: Context,
        videoUri: Uri,
        timeMs: Long
    ): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, videoUri)
            val raw = retriever.getFrameAtTime(timeMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext null
            val maxSide = max(raw.width, raw.height)
            if (maxSide <= 960) return@withContext raw
            val scale = 960f / maxSide.toFloat()
            val scaled = Bitmap.createScaledBitmap(raw, (raw.width * scale).roundToInt(), (raw.height * scale).roundToInt(), true)
            if (scaled !== raw) raw.recycle()
            scaled
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun exportCleanedVideo(
        context: Context,
        sourceUri: Uri,
        regions: List<PrivacyRegionTrack>,
        onProgress: (Float) -> Unit = {},
        storageManager: StorageWorkspaceManager
    ): AppResult<File> = withContext(Dispatchers.Main) {
        if (regions.isEmpty()) {
            return@withContext AppResult.Error("أضف منطقة خصوصية واحدة على الأقل (وجه / لوحة / هاتف / منطقة مخصصة) قبل التصدير.")
        }
        val outFile = storageManager.createExportFile("privacy_clean", "mp4")
        var transformer: androidx.media3.transformer.Transformer? = null
        try {
            val effects = listOf<androidx.media3.common.Effect>(
                VisualPrivacyAndTrackGlEffect(regions)
            )
            val edited = androidx.media3.transformer.EditedMediaItem.Builder(
                androidx.media3.common.MediaItem.fromUri(sourceUri)
            )
                .setEffects(androidx.media3.transformer.Effects(emptyList(), effects))
                .build()
            val seq = androidx.media3.transformer.EditedMediaItemSequence.Builder(listOf(edited)).build()
            val composition = androidx.media3.transformer.Composition.Builder(listOf(seq)).build()

            var finished = false
            var exportError: String? = null
            val created = androidx.media3.transformer.Transformer.Builder(context)
                .setLooper(android.os.Looper.getMainLooper())
                .addListener(object : androidx.media3.transformer.Transformer.Listener {
                    override fun onCompleted(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: androidx.media3.transformer.ExportResult
                    ) {
                        finished = true
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: androidx.media3.transformer.ExportResult,
                        exportException: androidx.media3.transformer.ExportException
                    ) {
                        finished = true
                        exportError = exportException.localizedMessage ?: "فشل تصدير الفيديو المنظّف"
                    }
                })
                .build()
            transformer = created
            created.start(composition, outFile.absolutePath)
            val holder = androidx.media3.transformer.ProgressHolder()
            while (!finished && isActive) {
                if (created.getProgress(holder) == androidx.media3.transformer.Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress((holder.progress / 100f).coerceIn(0f, 0.98f))
                }
                delay(150L)
            }
            if (!isActive && !finished) {
                runCatching { created.cancel() }
                runCatching { outFile.delete() }
                return@withContext AppResult.Error("تم إلغاء تصدير الفيديو.")
            }
            if (exportError != null) {
                runCatching { outFile.delete() }
                return@withContext AppResult.Error(exportError!!)
            }
            onProgress(1f)
            AppResult.Success(outFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            runCatching { transformer?.cancel() }
            runCatching { outFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { transformer?.cancel() }
            runCatching { outFile.delete() }
            AppResult.Error("فشل تصدير الفيديو المنظّف: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }
}

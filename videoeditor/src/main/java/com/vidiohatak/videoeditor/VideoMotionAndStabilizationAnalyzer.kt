package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.media.FaceDetector
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.vidiohatak.domain.MotionTrackPath
import com.vidiohatak.domain.MotionTrackTargetType
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.domain.StabilizationAnalysisResult
import com.vidiohatak.domain.StabilizationSample
import com.vidiohatak.domain.TrackedKeyframe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class NormalizedBoundingBox(
    val centerX: Float,
    val centerY: Float,
    val widthFrac: Float,
    val heightFrac: Float,
    val confidence: Float = 1.0f
)

/**
 * Pure stabilization & template-matching math separated from Android MediaMetadataRetriever
 * so trajectories and NCC tracking can be thoroughly verified in JVM unit tests.
 */
object MotionAndStabilizationMath {

    fun estimateTranslationLuma(
        prevLuma: FloatArray,
        currLuma: FloatArray,
        width: Int,
        height: Int,
        maxSearchPx: Int = 10
    ): Pair<Float, Float> {
        if (prevLuma.size != currLuma.size || width < 16 || height < 16) return 0f to 0f
        val margin = maxSearchPx + 2
        if (width <= margin * 2 || height <= margin * 2) return 0f to 0f

        var bestDx = 0
        var bestDy = 0
        var bestSad = Float.MAX_VALUE
        for (dy in -maxSearchPx..maxSearchPx step 2) {
            for (dx in -maxSearchPx..maxSearchPx step 2) {
                var sad = 0f
                var count = 0
                for (y in margin until (height - margin) step 2) {
                    val py = y + dy
                    val rowCurr = y * width
                    val rowPrev = py * width
                    for (x in margin until (width - margin) step 2) {
                        sad += abs(currLuma[rowCurr + x] - prevLuma[rowPrev + (x + dx)])
                        count++
                    }
                }
                val normSad = sad / count.coerceAtLeast(1)
                if (normSad < bestSad) {
                    bestSad = normSad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        // Fine 1px refinement around coarse winner
        var fineDx = bestDx
        var fineDy = bestDy
        var fineBest = bestSad
        for (dy in (bestDy - 1)..(bestDy + 1)) {
            for (dx in (bestDx - 1)..(bestDx + 1)) {
                if (abs(dx) > maxSearchPx || abs(dy) > maxSearchPx) continue
                var sad = 0f
                var count = 0
                for (y in margin until (height - margin) step 2) {
                    val rowCurr = y * width
                    val rowPrev = (y + dy) * width
                    for (x in margin until (width - margin) step 2) {
                        sad += abs(currLuma[rowCurr + x] - prevLuma[rowPrev + (x + dx)])
                        count++
                    }
                }
                val normSad = sad / count.coerceAtLeast(1)
                if (normSad < fineBest) {
                    fineBest = normSad
                    fineDx = dx
                    fineDy = dy
                }
            }
        }
        return fineDx.toFloat() to fineDy.toFloat()
    }

    /**
     * Smooths cumulative camera trajectory with temporal Gaussian filtering and outputs
     * bounded corrective UV shifts plus safe auto-zoom to avoid black borders.
     */
    fun smoothTrajectory(
        timestampsUs: List<Long>,
        rawFrameDeltasNorm: List<Pair<Float, Float>>,
        strength: Float
    ): StabilizationAnalysisResult {
        if (timestampsUs.isEmpty() || rawFrameDeltasNorm.isEmpty()) {
            return StabilizationAnalysisResult(0, 0f, 1.0f, emptyList())
        }
        val n = min(timestampsUs.size, rawFrameDeltasNorm.size)
        val cumX = FloatArray(n)
        val cumY = FloatArray(n)
        for (i in 1 until n) {
            cumX[i] = cumX[i - 1] + rawFrameDeltasNorm[i].first
            cumY[i] = cumY[i - 1] + rawFrameDeltasNorm[i].second
        }

        val radius = 5
        val s = strength.coerceIn(0f, 1f)
        val maxCorrection = 0.08f * s
        val samples = ArrayList<StabilizationSample>(n)
        var maxShiftMag = 0f
        var sumShake = 0f

        for (i in 0 until n) {
            var smoothX = 0f
            var smoothY = 0f
            var wSum = 0f
            for (k in -radius..radius) {
                val idx = (i + k).coerceIn(0, n - 1)
                val w = kotlin.math.exp(-(k * k) / 10f)
                smoothX += cumX[idx] * w
                smoothY += cumY[idx] * w
                wSum += w
            }
            smoothX /= wSum
            smoothY /= wSum
            val corrX = ((smoothX - cumX[i]) * s).coerceIn(-maxCorrection, maxCorrection)
            val corrY = ((smoothY - cumY[i]) * s).coerceIn(-maxCorrection, maxCorrection)
            val mag = max(abs(corrX), abs(corrY))
            if (mag > maxShiftMag) maxShiftMag = mag
            sumShake += abs(rawFrameDeltasNorm[i].first) + abs(rawFrameDeltasNorm[i].second)
            samples.add(StabilizationSample(timestampsUs[i], corrX, corrY))
        }

        val zoom = (1.0f + maxShiftMag * 2.15f).coerceIn(1.04f, 1.22f)
        val avgShakePx = (sumShake / n.coerceAtLeast(1)) * 480f
        return StabilizationAnalysisResult(
            sampleCount = samples.size,
            averageShakePx = avgShakePx,
            recommendedZoom = zoom,
            samples = samples
        )
    }

    /**
     * Normalized Cross-Correlation (NCC) template tracker in luma domain.
     */
    fun trackTemplateNcc(
        templateLuma: FloatArray,
        tplW: Int,
        tplH: Int,
        frameLuma: FloatArray,
        frameW: Int,
        frameH: Int,
        predictedCenterX: Float,
        predictedCenterY: Float,
        searchRadiusNorm: Float = 0.16f
    ): NormalizedBoundingBox {
        if (tplW < 4 || tplH < 4 || frameW < tplW || frameH < tplH) {
            return NormalizedBoundingBox(predictedCenterX, predictedCenterY, 0.18f, 0.18f, 0.2f)
        }
        var tplMean = 0f
        for (v in templateLuma) tplMean += v
        tplMean /= templateLuma.size
        var tplDenom = 0f
        for (v in templateLuma) {
            val d = v - tplMean
            tplDenom += d * d
        }
        if (tplDenom < 1e-4f) {
            return NormalizedBoundingBox(
                predictedCenterX,
                predictedCenterY,
                tplW.toFloat() / frameW,
                tplH.toFloat() / frameH,
                0.25f
            )
        }

        val halfW = tplW / 2
        val halfH = tplH / 2
        val cxPx = (predictedCenterX.coerceIn(0f, 1f) * frameW).roundToInt()
        val cyPx = (predictedCenterY.coerceIn(0f, 1f) * frameH).roundToInt()
        val radX = (searchRadiusNorm * frameW).roundToInt().coerceAtLeast(8)
        val radY = (searchRadiusNorm * frameH).roundToInt().coerceAtLeast(8)

        val minLeft = (cxPx - halfW - radX).coerceIn(0, frameW - tplW)
        val maxLeft = (cxPx - halfW + radX).coerceIn(0, frameW - tplW)
        val minTop = (cyPx - halfH - radY).coerceIn(0, frameH - tplH)
        val maxTop = (cyPx - halfH + radY).coerceIn(0, frameH - tplH)

        var bestNcc = -1f
        var bestLeft = (cxPx - halfW).coerceIn(0, frameW - tplW)
        var bestTop = (cyPx - halfH).coerceIn(0, frameH - tplH)

        val step = if (maxLeft - minLeft > 24 || maxTop - minTop > 24) 2 else 1
        for (top in minTop..maxTop step step) {
            for (left in minLeft..maxLeft step step) {
                val score = computeNccAt(templateLuma, tplMean, tplDenom, tplW, tplH, frameLuma, frameW, left, top)
                if (score > bestNcc) {
                    bestNcc = score
                    bestLeft = left
                    bestTop = top
                }
            }
        }
        if (step > 1) {
            for (top in (bestTop - 1).coerceAtLeast(minTop)..(bestTop + 1).coerceAtMost(maxTop)) {
                for (left in (bestLeft - 1).coerceAtLeast(minLeft)..(bestLeft + 1).coerceAtMost(maxLeft)) {
                    val score = computeNccAt(templateLuma, tplMean, tplDenom, tplW, tplH, frameLuma, frameW, left, top)
                    if (score > bestNcc) {
                        bestNcc = score
                        bestLeft = left
                        bestTop = top
                    }
                }
            }
        }

        val outCx = ((bestLeft + halfW).toFloat() / frameW.toFloat()).coerceIn(0.05f, 0.95f)
        val outCy = ((bestTop + halfH).toFloat() / frameH.toFloat()).coerceIn(0.05f, 0.95f)
        return NormalizedBoundingBox(
            centerX = outCx,
            centerY = outCy,
            widthFrac = (tplW.toFloat() / frameW.toFloat()).coerceIn(0.06f, 0.85f),
            heightFrac = (tplH.toFloat() / frameH.toFloat()).coerceIn(0.06f, 0.85f),
            confidence = ((bestNcc + 1f) * 0.5f).coerceIn(0f, 1f)
        )
    }

    private fun computeNccAt(
        tpl: FloatArray,
        tplMean: Float,
        tplDenom: Float,
        tplW: Int,
        tplH: Int,
        frame: FloatArray,
        frameW: Int,
        left: Int,
        top: Int
    ): Float {
        var fMean = 0f
        val count = tplW * tplH
        for (y in 0 until tplH) {
            val row = (top + y) * frameW + left
            for (x in 0 until tplW) {
                fMean += frame[row + x]
            }
        }
        fMean /= count
        var num = 0f
        var fDenom = 0f
        for (y in 0 until tplH) {
            val fRow = (top + y) * frameW + left
            val tRow = y * tplW
            for (x in 0 until tplW) {
                val fd = frame[fRow + x] - fMean
                val td = tpl[tRow + x] - tplMean
                num += fd * td
                fDenom += fd * fd
            }
        }
        val denom = sqrt(tplDenom * fDenom)
        return if (denom < 1e-5f) 0f else (num / denom).coerceIn(-1f, 1f)
    }

    fun extractLumaArray(bitmap: Bitmap): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        return FloatArray(w * h) { i ->
            val c = px[i]
            (Color.red(c) * 0.299f + Color.green(c) * 0.587f + Color.blue(c) * 0.114f) / 255f
        }
    }

    fun cropPatchLuma(frameLuma: FloatArray, frameW: Int, frameH: Int, box: NormalizedBoundingBox): Triple<FloatArray, Int, Int> {
        val w = (box.widthFrac.coerceIn(0.06f, 0.65f) * frameW).roundToInt().coerceAtLeast(6)
        val h = (box.heightFrac.coerceIn(0.06f, 0.65f) * frameH).roundToInt().coerceAtLeast(6)
        val left = ((box.centerX * frameW).roundToInt() - w / 2).coerceIn(0, frameW - w)
        val top = ((box.centerY * frameH).roundToInt() - h / 2).coerceIn(0, frameH - h)
        val patch = FloatArray(w * h)
        for (y in 0 until h) {
            val srcRow = (top + y) * frameW + left
            val dstRow = y * w
            System.arraycopy(frameLuma, srcRow, patch, dstRow, w)
        }
        return Triple(patch, w, h)
    }
}

class VideoMotionAndStabilizationAnalyzer(private val context: Context) {

    suspend fun analyzeStabilization(
        uri: Uri,
        strength: Float,
        maxSamples: Int = 60
    ): StabilizationAnalysisResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (durationMs <= 200L) {
                return@withContext StabilizationAnalysisResult(0, 0f, 1.0f, emptyList())
            }
            val count = min(maxSamples, (durationMs / 160L).toInt().coerceIn(8, maxSamples))
            val analysisW = 160
            val analysisH = 90
            val timestampsUs = ArrayList<Long>(count)
            val deltas = ArrayList<Pair<Float, Float>>(count)
            var prevLuma: FloatArray? = null

            for (i in 0 until count) {
                coroutineContext.ensureActive()
                val timeUs = (durationMs * 1000L * i) / (count - 1).coerceAtLeast(1)
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: continue
                val scaled = Bitmap.createScaledBitmap(frame, analysisW, analysisH, true)
                if (scaled !== frame) frame.recycle()
                val luma = MotionAndStabilizationMath.extractLumaArray(scaled)
                scaled.recycle()

                timestampsUs.add(timeUs)
                if (prevLuma == null) {
                    deltas.add(0f to 0f)
                } else {
                    val (dx, dy) = MotionAndStabilizationMath.estimateTranslationLuma(prevLuma, luma, analysisW, analysisH)
                    deltas.add((dx / analysisW) to (dy / analysisH))
                }
                prevLuma = luma
            }
            MotionAndStabilizationMath.smoothTrajectory(timestampsUs, deltas, strength)
        } catch (t: Throwable) {
            StabilizationAnalysisResult(0, 0f, 1.0f, emptyList())
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun trackTargetAcrossVideo(
        uri: Uri,
        label: String,
        targetType: MotionTrackTargetType,
        seedBox: NormalizedBoundingBox,
        sampleCount: Int = 36
    ): MotionTrackPath = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val keyframes = mutableListOf<TrackedKeyframe>()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 3000L
            val n = sampleCount.coerceIn(6, 72)
            val frameW = 224
            val frameH = 126

            var currentBox = seedBox
            var templateData: Triple<FloatArray, Int, Int>? = null
            var prevCx = seedBox.centerX
            var prevCy = seedBox.centerY
            var velX = 0f
            var velY = 0f

            for (i in 0 until n) {
                coroutineContext.ensureActive()
                val timeMs = ((durationMs * i) / (n - 1).coerceAtLeast(1)).coerceAtLeast(0L)
                val frame = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
                val scaled = Bitmap.createScaledBitmap(frame, frameW, frameH, true)
                if (scaled !== frame) frame.recycle()
                val luma = MotionAndStabilizationMath.extractLumaArray(scaled)
                scaled.recycle()

                if (templateData == null) {
                    templateData = MotionAndStabilizationMath.cropPatchLuma(luma, frameW, frameH, seedBox)
                    keyframes.add(
                        TrackedKeyframe(
                            timeMs = timeMs,
                            centerX = seedBox.centerX,
                            centerY = seedBox.centerY,
                            widthFrac = seedBox.widthFrac,
                            heightFrac = seedBox.heightFrac,
                            confidence = 1.0f,
                            isManualOverride = true
                        )
                    )
                } else {
                    val (tpl, tw, th) = templateData
                    val predX = (currentBox.centerX + velX * 0.7f).coerceIn(0.05f, 0.95f)
                    val predY = (currentBox.centerY + velY * 0.7f).coerceIn(0.05f, 0.95f)
                    val match = MotionAndStabilizationMath.trackTemplateNcc(
                        templateLuma = tpl,
                        tplW = tw,
                        tplH = th,
                        frameLuma = luma,
                        frameW = frameW,
                        frameH = frameH,
                        predictedCenterX = predX,
                        predictedCenterY = predY
                    )
                    velX = match.centerX - prevCx
                    velY = match.centerY - prevCy
                    prevCx = match.centerX
                    prevCy = match.centerY
                    currentBox = match
                    if (match.confidence > 0.72f) {
                        // Gentle template refresh when match is high-confidence
                        templateData = MotionAndStabilizationMath.cropPatchLuma(luma, frameW, frameH, match)
                    }
                    keyframes.add(
                        TrackedKeyframe(
                            timeMs = timeMs,
                            centerX = match.centerX,
                            centerY = match.centerY,
                            widthFrac = match.widthFrac,
                            heightFrac = match.heightFrac,
                            confidence = match.confidence,
                            isManualOverride = false
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            if (keyframes.isEmpty()) {
                keyframes.add(
                    TrackedKeyframe(0L, seedBox.centerX, seedBox.centerY, seedBox.widthFrac, seedBox.heightFrac, 1.0f, true)
                )
            }
        } finally {
            runCatching { retriever.release() }
        }

        if (keyframes.isEmpty()) {
            keyframes.add(
                TrackedKeyframe(0L, seedBox.centerX, seedBox.centerY, seedBox.widthFrac, seedBox.heightFrac, 1.0f, true)
            )
        }
        MotionTrackPath(
            id = UUID.randomUUID().toString(),
            label = label,
            targetType = targetType,
            keyframes = keyframes
        )
    }

    /**
     * Real on-device Android FaceDetector + high-contrast plate/text horizontal strip candidate finder.
     */
    fun detectPrivacyCandidates(bitmap: Bitmap): List<Pair<PrivacyRegionType, NormalizedBoundingBox>> {
        val results = mutableListOf<Pair<PrivacyRegionType, NormalizedBoundingBox>>()
        val w = bitmap.width.coerceAtLeast(16)
        val h = bitmap.height.coerceAtLeast(16)
        // Android FaceDetector requires even width and RGB_565
        val detW = (min(w, 640)).let { if (it % 2 == 0) it else it - 1 }.coerceAtLeast(32)
        val detH = ((detW * h.toFloat() / w.toFloat()).roundToInt()).coerceAtLeast(32)
        val rgb565 = Bitmap.createScaledBitmap(bitmap, detW, detH, true).copy(Bitmap.Config.RGB_565, false)
        try {
            val faces = arrayOfNulls<FaceDetector.Face>(6)
            val detector = FaceDetector(detW, detH, 6)
            val found = detector.findFaces(rgb565, faces)
            val mid = PointF()
            for (i in 0 until found) {
                val f = faces[i] ?: continue
                f.getMidPoint(mid)
                val eyeDist = f.eyesDistance().coerceAtLeast(detW * 0.04f)
                val boxW = ((eyeDist * 2.8f) / detW).coerceIn(0.08f, 0.55f)
                val boxH = ((eyeDist * 3.4f) / detH).coerceIn(0.10f, 0.65f)
                results.add(
                    PrivacyRegionType.FACE to NormalizedBoundingBox(
                        centerX = (mid.x / detW).coerceIn(0.06f, 0.94f),
                        centerY = ((mid.y + eyeDist * 0.25f) / detH).coerceIn(0.06f, 0.94f),
                        widthFrac = boxW,
                        heightFrac = boxH,
                        confidence = f.confidence()
                    )
                )
            }
        } catch (_: Throwable) {
        } finally {
            rgb565.recycle()
        }

        // Heuristic horizontal high-contrast band detector for license plates / phone banners
        val scanW = 160
        val scanH = 90
        val tiny = Bitmap.createScaledBitmap(bitmap, scanW, scanH, true)
        val luma = MotionAndStabilizationMath.extractLumaArray(tiny)
        tiny.recycle()

        var bestPlateScore = 0f
        var bestPx = 0.5f
        var bestPy = 0.72f
        val winW = 28
        val winH = 10
        for (y in (scanH / 3) until (scanH - winH - 2) step 4) {
            for (x in 4 until (scanW - winW - 4) step 6) {
                var edgeSum = 0f
                for (yy in y until (y + winH) step 2) {
                    val row = yy * scanW
                    for (xx in x until (x + winW - 1)) {
                        edgeSum += abs(luma[row + xx + 1] - luma[row + xx])
                    }
                }
                val density = edgeSum / (winW * (winH / 2))
                if (density > bestPlateScore) {
                    bestPlateScore = density
                    bestPx = (x + winW / 2f) / scanW
                    bestPy = (y + winH / 2f) / scanH
                }
            }
        }
        if (bestPlateScore > 0.14f) {
            results.add(
                PrivacyRegionType.LICENSE_PLATE to NormalizedBoundingBox(
                    centerX = bestPx.coerceIn(0.10f, 0.90f),
                    centerY = bestPy.coerceIn(0.10f, 0.90f),
                    widthFrac = 0.22f,
                    heightFrac = 0.10f,
                    confidence = (bestPlateScore * 2.5f).coerceIn(0.35f, 0.85f)
                )
            )
        }
        return results
    }

    fun buildPrivacyTrackFromBox(
        type: PrivacyRegionType,
        style: PrivacyBlurStyle,
        box: NormalizedBoundingBox,
        followMotion: Boolean
    ): PrivacyRegionTrack {
        return PrivacyRegionTrack(
            id = UUID.randomUUID().toString(),
            regionType = type,
            style = style,
            followMotion = followMotion,
            trackPath = MotionTrackPath(
                id = UUID.randomUUID().toString(),
                label = type.labelAr,
                targetType = when (type) {
                    PrivacyRegionType.FACE -> MotionTrackTargetType.FACE_PRIVACY
                    PrivacyRegionType.LICENSE_PLATE -> MotionTrackTargetType.PLATE_PRIVACY
                    else -> MotionTrackTargetType.CUSTOM_REGION
                },
                keyframes = listOf(
                    TrackedKeyframe(
                        timeMs = 0L,
                        centerX = box.centerX,
                        centerY = box.centerY,
                        widthFrac = box.widthFrac,
                        heightFrac = box.heightFrac,
                        confidence = box.confidence,
                        isManualOverride = true
                    )
                )
            )
        )
    }
}

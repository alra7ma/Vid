package com.example

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.vidiohatak.ai.VidiohatakAiService
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.ColorGradingConfig
import com.vidiohatak.domain.IsolationBackgroundMode
import com.vidiohatak.domain.ManualMaskStroke
import com.vidiohatak.domain.MotionTrackPath
import com.vidiohatak.domain.MotionTrackTargetType
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.domain.TrackedKeyframe
import com.vidiohatak.domain.VideoEnhancementConfig
import com.vidiohatak.domain.VisualIsolationConfig
import com.vidiohatak.domain.VisualIsolationMode
import com.vidiohatak.domain.WhiteBalanceConfig
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.network.OkHttpClientProvider
import com.vidiohatak.photostudio.ImageAiEnhancementEngine
import com.vidiohatak.photostudio.PhotoProcessor
import com.vidiohatak.photostudio.VisionOnnxModelManager
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.ui.viewmodel.VisualLabViewModel
import com.vidiohatak.videoeditor.CubeLutParserAndStore
import com.vidiohatak.videoeditor.FrameInterpolationMath
import com.vidiohatak.videoeditor.MotionAndStabilizationMath
import com.vidiohatak.videoeditor.VideoEnhancementLabExporter
import com.vidiohatak.videoeditor.VideoMotionAndStabilizationAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VisualLabAndIsolationTest {

    @Test
    fun cubeLutStore_savesParsesSamplesTrilinearAndBuilds2dAtlas() {
        val app = RuntimeEnvironment.getApplication()
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))

        val warmConfig = VideoEnhancementConfig(
            contrast = 1.15f,
            saturation = 1.2f,
            whiteBalance = WhiteBalanceConfig(temperature = 0.45f, tint = 0.0f),
            grading = ColorGradingConfig(presetId = "warm_test", shadowsLift = 0.05f)
        )

        val saveResult = CubeLutParserAndStore.saveConfigAsCubeLut(
            storageManager = storage,
            presetName = "اختبار دافئ",
            config = warmConfig,
            lutSize = 17
        )
        assertTrue(saveResult is AppResult.Success)
        val preset = (saveResult as AppResult.Success).data
        val cubePath = preset.cubeFilePath
        assertNotNull(cubePath)
        val cubeFile = File(cubePath!!)
        assertTrue(cubeFile.exists() && cubeFile.length() > 1000L)

        val savedList = CubeLutParserAndStore.listSavedCubePresets(storage)
        assertTrue(savedList.any { it.cubeFilePath == cubeFile.absolutePath })

        val parsed = CubeLutParserAndStore.parseCubeText(cubeFile.readText(), "اختبار")
        assertEquals(17, parsed.size)
        assertEquals(17 * 17 * 17 * 3, parsed.rgbTable.size)

        val (rOut, _, bOut) = CubeLutParserAndStore.sampleTrilinear(parsed, 0.5f, 0.5f, 0.5f)
        assertTrue("Expected warm LUT to boost red above blue", rOut > bOut)

        val atlas = CubeLutParserAndStore.lutTo2dAtlasBitmap(parsed)
        assertEquals(17 * 17, atlas.width)
        assertEquals(17, atlas.height)
        atlas.recycle()
        cubeFile.delete()
    }

    @Test
    fun motionAndStabilizationMath_estimatesTranslationSmoothsTrajectoryAndTracksNcc() {
        val w = 80
        val h = 80
        val prev = FloatArray(w * h)
        val curr = FloatArray(w * h)

        fun pattern(x: Int, y: Int): Float {
            val dx = x - 40
            val dy = y - 40
            return if (dx * dx + dy * dy <= 144) 0.9f else ((x * 7 + y * 13) % 17) / 40f
        }

        for (y in 0 until h) {
            for (x in 0 until w) {
                prev[y * w + x] = pattern(x, y)
                // Shifted by (-4, +2) so curr(x,y) matches prev(x+4, y-2)
                curr[y * w + x] = pattern(x + 4, y - 2)
            }
        }

        val (dx, dy) = MotionAndStabilizationMath.estimateTranslationLuma(prev, curr, w, h, maxSearchPx = 10)
        assertEquals(4f, dx, 1.0f)
        assertEquals(-2f, dy, 1.0f)

        val times = (0 until 15).map { it * 100_000L }
        val deltas = times.mapIndexed { idx, _ ->
            if (idx % 2 == 0) 0.03f to -0.025f else -0.025f to 0.02f
        }
        val stab = MotionAndStabilizationMath.smoothTrajectory(times, deltas, strength = 0.8f)
        assertEquals(15, stab.sampleCount)
        assertTrue(stab.recommendedZoom in 1.04f..1.22f)
        assertTrue(stab.averageShakePx > 1f)

        // Test NCC template tracking on a 16x16 unique textured block moved to (cx=0.65, cy=0.35)
        val tplW = 16
        val tplH = 16
        val tpl = FloatArray(tplW * tplH)
        for (ty in 0 until tplH) {
            for (tx in 0 until tplW) {
                tpl[ty * tplW + tx] = if ((tx - 8) * (tx - 8) + (ty - 8) * (ty - 8) <= 25) 0.95f else 0.1f
            }
        }
        val frame = FloatArray(w * h) { 0.25f }
        val targetCx = 52 // 52/80 = 0.65
        val targetCy = 28 // 28/80 = 0.35
        val startLeft = targetCx - tplW / 2
        val startTop = targetCy - tplH / 2
        for (ty in 0 until tplH) {
            for (tx in 0 until tplW) {
                frame[(startTop + ty) * w + (startLeft + tx)] = tpl[ty * tplW + tx]
            }
        }
        val tracked = MotionAndStabilizationMath.trackTemplateNcc(
            templateLuma = tpl,
            tplW = tplW,
            tplH = tplH,
            frameLuma = frame,
            frameW = w,
            frameH = h,
            predictedCenterX = 0.60f,
            predictedCenterY = 0.38f,
            searchRadiusNorm = 0.22f
        )
        assertTrue("Expected high NCC confidence >= 0.85, got ${tracked.confidence}", tracked.confidence >= 0.85f)
        assertTrue("Expected X near 0.65, got ${tracked.centerX}", abs(tracked.centerX - 0.65f) < 0.05f)
        assertTrue("Expected Y near 0.35, got ${tracked.centerY}", abs(tracked.centerY - 0.35f) < 0.05f)

        // Manual override keyframe interpolation
        val path = MotionTrackPath(
            id = "track1",
            label = "شعار",
            targetType = MotionTrackTargetType.LOGO,
            keyframes = listOf(
                TrackedKeyframe(0L, 0.2f, 0.2f, 0.1f, 0.1f, 1.0f, false),
                TrackedKeyframe(1000L, 0.8f, 0.6f, 0.1f, 0.1f, 1.0f, true)
            )
        )
        val mid = path.sampleAt(500L)!!
        assertEquals(0.5f, mid.centerX, 0.001f)
        assertEquals(0.4f, mid.centerY, 0.001f)
        assertTrue(mid.isManualOverride)
    }

    @Test
    fun frameInterpolationMath_synthesizesIntermediateFrameAndBuildsMaskBitmap() {
        val frameA = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(20, 40, 200))
        }
        val frameB = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(220, 40, 20))
        }

        val mid = FrameInterpolationMath.synthesizeIntermediateFrame(frameA, frameB, alpha = 0.5f)
        assertEquals(40, mid.width)
        assertEquals(40, mid.height)
        val pixel = mid.getPixel(20, 20)
        assertTrue(Color.red(pixel) in 110..130)
        assertTrue(Color.blue(pixel) in 100..120)

        val maskBmp = FrameInterpolationMath.buildManualMaskBitmap(
            width = 128,
            height = 128,
            strokes = listOf(
                ManualMaskStroke(0.25f, 0.25f, 0.1f, keepForeground = true),
                ManualMaskStroke(0.75f, 0.75f, 0.1f, keepForeground = false)
            )
        )
        assertNotNull(maskBmp)
        val keepPx = maskBmp!!.getPixel(32, 32)
        val erasePx = maskBmp.getPixel(96, 96)
        assertTrue(Color.red(keepPx) > 200)
        assertTrue(Color.green(erasePx) > 200)

        frameA.recycle()
        frameB.recycle()
        mid.recycle()
        maskBmp.recycle()
    }

    @Test
    fun imageAiEngine_chromaKeyStickerPngExportPrivacyBlurAndLutWorkOnBitmaps() {
        val app = RuntimeEnvironment.getApplication()
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))
        val photoProcessor = PhotoProcessor(app, storage)

        // 1. Chroma Key Green Screen removal + red center circle subject
        val sceneW = 120
        val sceneH = 120
        val scenePx = IntArray(sceneW * sceneH)
        val greenBg = Color.rgb(0, 220, 40)
        val redFg = Color.rgb(220, 40, 30)
        for (y in 0 until sceneH) {
            val dy = y - 60
            for (x in 0 until sceneW) {
                val dx = x - 60
                scenePx[y * sceneW + x] = if (dx * dx + dy * dy <= 28 * 28) redFg else greenBg
            }
        }
        val scene = Bitmap.createBitmap(scenePx, sceneW, sceneH, Bitmap.Config.ARGB_8888)

        val isolated = ImageAiEnhancementEngine.applyVisualIsolationToBitmap(
            source = scene,
            config = VisualIsolationConfig(
                mode = VisualIsolationMode.CHROMA_KEY_GREEN,
                backgroundMode = IsolationBackgroundMode.TRANSPARENT_CHECKER,
                keyColorArgb = 0xFF00DC28L,
                keySimilarity = 0.24f,
                keySmoothness = 0.10f
            )
        )
        val cornerAlpha = Color.alpha(isolated.getPixel(5, 5))
        val centerAlpha = Color.alpha(isolated.getPixel(60, 60))
        assertTrue("Expected green corner removed (alpha < 30), got $cornerAlpha", cornerAlpha < 30)
        assertTrue("Expected red foreground kept (alpha > 220), got $centerAlpha", centerAlpha > 220)

        // 2. Sticker Maker PNG export with die-cut white contour
        val sticker = ImageAiEnhancementEngine.createStickerBitmap(
            source = scene,
            contourColorArgb = Color.WHITE,
            contourWidthPx = 10
        )
        assertTrue(sticker.width > scene.width && sticker.height > scene.height)
        assertEquals(0, Color.alpha(sticker.getPixel(0, 0)))

        val exportedSticker = runBlocking { photoProcessor.exportBitmapFile(sticker, "test_sticker", asPng = true) }
        assertTrue(exportedSticker is AppResult.Success)
        val stickerFile = (exportedSticker as AppResult.Success).data
        assertTrue(stickerFile.exists() && stickerFile.length() > 200L)
        val decoded = BitmapFactory.decodeFile(stickerFile.absolutePath)
        assertNotNull(decoded)
        assertEquals(sticker.width, decoded!!.width)
        decoded.recycle()
        stickerFile.delete()

        // 3. Visual Privacy Region masking modifies inside box and leaves outside unchanged
        val patterned = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) {
            for (x in 0 until 100) {
                patterned.setPixel(x, y, Color.rgb((x * 5) % 255, (y * 7) % 255, 180))
            }
        }
        val privacyTrack = PrivacyRegionTrack(
            id = "priv_1",
            regionType = PrivacyRegionType.LICENSE_PLATE,
            style = PrivacyBlurStyle.SOLID_MASK,
            maskColorArgb = 0xFF101010L,
            trackPath = MotionTrackPath(
                id = "priv_p1",
                label = "لوحة",
                targetType = MotionTrackTargetType.PLATE_PRIVACY,
                keyframes = listOf(TrackedKeyframe(0L, 0.5f, 0.5f, 0.3f, 0.2f))
            )
        )
        val masked = ImageAiEnhancementEngine.applyPrivacyRegionsToBitmap(patterned, listOf(privacyTrack), 0L)
        assertEquals(0xFF101010.toInt(), masked.getPixel(50, 50))
        assertEquals(patterned.getPixel(5, 5), masked.getPixel(5, 5))

        // 4. Noir LUT preset desaturates color image
        val noirConfig = VideoEnhancementConfig(saturation = 0f, contrast = 1.25f)
        val enhanced = ImageAiEnhancementEngine.applyEnhancementAndLutToBitmap(scene, noirConfig, null)
        val cPx = enhanced.getPixel(60, 60)
        assertEquals(Color.red(cPx), Color.green(cPx))
        assertEquals(Color.green(cPx), Color.blue(cPx))

        scene.recycle()
        isolated.recycle()
        sticker.recycle()
        patterned.recycle()
        masked.recycle()
        enhanced.recycle()
    }

    @Test
    fun visualLabViewModel_initializesCleanlyAndUpdatesAllLabStates() {
        val app = RuntimeEnvironment.getApplication()
        val container = (app as VidiohatakApplication).container
        val vm = VisualLabViewModel(
            appContext = app,
            storageManager = container.storageManager,
            mediaInspector = MediaInspector(app),
            projectManager = ProjectManager(container.projectRepository),
            photoProcessor = container.photoProcessor,
            motionAnalyzer = VideoMotionAndStabilizationAnalyzer(app),
            labExporter = VideoEnhancementLabExporter(app, container.storageManager),
            visionModelManager = VisionOnnxModelManager(app, OkHttpClientProvider.sharedClient),
            aiService = VidiohatakAiService()
        )

        assertTrue(vm.lutPresets.value.isNotEmpty())
        assertTrue(vm.visionCatalog.isNotEmpty())

        vm.updateEnhancement { it.copy(denoiseStrength = 0.4f, stabilizeVideo = true) }
        assertEquals(0.4f, vm.enhancementConfig.value.denoiseStrength, 0.001f)
        assertTrue(vm.enhancementConfig.value.stabilizeVideo)

        vm.updateIsolation { it.copy(mode = VisualIsolationMode.CHROMA_KEY_GREEN) }
        assertEquals(VisualIsolationMode.CHROMA_KEY_GREEN, vm.isolationConfig.value.mode)

        vm.addManualPrivacyRegion(
            type = PrivacyRegionType.PHONE_NUMBER,
            style = PrivacyBlurStyle.PIXELATE,
            followMotion = false
        )
        assertEquals(1, vm.privacyRegions.value.size)
        assertNotEquals("", vm.privacyRegions.value.first().id)
    }
}

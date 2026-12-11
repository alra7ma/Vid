package com.example

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.vidiohatak.camera.CameraCapabilitiesProbe
import com.vidiohatak.camera.ProCameraSessionController
import com.vidiohatak.camera.ScreenRecorderManager
import com.vidiohatak.core.AppResult
import com.vidiohatak.data.RoomProjectRepository
import com.vidiohatak.data.VidiohatakDatabase
import com.vidiohatak.domain.CameraStudioTab
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.CompositingBlendMode
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.MotionTrackPath
import com.vidiohatak.domain.MotionTrackTargetType
import com.vidiohatak.domain.MultiCameraAngleClip
import com.vidiohatak.domain.MultiCameraLayoutMode
import com.vidiohatak.domain.MultiCameraProjectConfig
import com.vidiohatak.domain.MultiCameraSwitchEvent
import com.vidiohatak.domain.PrivacyBlurStyle
import com.vidiohatak.domain.PrivacyRegionTrack
import com.vidiohatak.domain.PrivacyRegionType
import com.vidiohatak.domain.ScreenRecordAudioSource
import com.vidiohatak.domain.ScreenRecordResolution
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.TrackedKeyframe
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.ui.viewmodel.ProCameraViewModel
import com.vidiohatak.videoeditor.MultiCameraEngine
import com.vidiohatak.videoeditor.MultiTrackFrameCompositor
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.PrivacyMediaCleanerEngine
import com.vidiohatak.videoeditor.VideoMotionAndStabilizationAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProCameraAndRecorderTest {

    private fun createStorage(): StorageWorkspaceManager {
        val ctx = RuntimeEnvironment.getApplication()
        return StorageWorkspaceManager(ctx, StorageStatsHelper(ctx))
    }

    @Test
    fun cameraCapabilitiesProbe_normalizesFpsAndFiltersInvalid() {
        val parsed = CameraCapabilitiesProbe.parseSupportedFpsRanges(
            listOf(30 to 30, 15 to 30, 60 to 60, 30 to 30, 5 to 120, 24 to 24)
        )
        assertEquals(4, parsed.size)
        assertEquals(24, parsed.first().maxFps)
        assertEquals(60, parsed.last().maxFps)

        val fallback = CameraCapabilitiesProbe.parseSupportedFpsRanges(emptyList())
        assertEquals(1, fallback.size)
        assertEquals(30, fallback.first().maxFps)
    }

    @Test
    fun screenRecorderManager_probesSupportedAudioSourcesFpsAndEvenSize() {
        val ctx = RuntimeEnvironment.getApplication()
        val mgr = ScreenRecorderManager(ctx, createStorage())

        val sources = mgr.resolveSupportedAudioSources()
        assertTrue(sources.contains(ScreenRecordAudioSource.NONE))
        assertTrue(sources.contains(ScreenRecordAudioSource.MICROPHONE))
        // SDK 36 >= Q
        assertTrue(sources.contains(ScreenRecordAudioSource.INTERNAL_SYSTEM))
        assertTrue(sources.contains(ScreenRecordAudioSource.MIC_AND_INTERNAL))

        val fps = mgr.probeSupportedFps()
        assertTrue(fps.isNotEmpty())

        val (w, h, dpi) = mgr.computeTargetDisplaySize(ScreenRecordResolution.HD_720P)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        assertTrue(w >= 360 && h >= 360)
        assertTrue(dpi > 0)
    }

    @Test
    fun multiCameraEngine_audioCrossCorrelationDetectsPositiveAndNegativeOffsets() {
        val stepMs = 25
        val len = 240 // 6 seconds
        val ref = FloatArray(len) { 0.02f }
        // Acoustic clap transient around index 40 (1000ms) & index 120 (3000ms)
        ref[40] = 0.95f; ref[41] = 0.72f
        ref[120] = 0.88f; ref[121] = 0.65f

        // Candidate A started 750ms EARLIER (events appear +30 steps later in candidate = 750ms later => offsetMs = -750)
        val candLate = FloatArray(len) { 0.02f }
        candLate[70] = 0.95f; candLate[71] = 0.72f
        candLate[150] = 0.88f; candLate[151] = 0.65f
        val (offsetLate, confLate) = MultiCameraEngine.computeEnvelopeCrossCorrelationOffsetMs(ref, candLate, stepMs = stepMs)
        assertTrue("Expected approx -750ms, got $offsetLate", abs(offsetLate - (-750L)) <= 50L)
        assertTrue(confLate > 0.75f)

        // Candidate B events appear 500ms EARLIER in candidate (-20 steps => offsetMs = +500)
        val candEarly = FloatArray(len) { 0.02f }
        candEarly[20] = 0.95f; candEarly[21] = 0.72f
        candEarly[100] = 0.88f; candEarly[101] = 0.65f
        val (offsetEarly, confEarly) = MultiCameraEngine.computeEnvelopeCrossCorrelationOffsetMs(ref, candEarly, stepMs = stepMs)
        assertTrue("Expected approx +500ms, got $offsetEarly", abs(offsetEarly - 500L) <= 50L)
        assertTrue(confEarly > 0.75f)
    }

    @Test
    fun multiCameraEngine_buildsSwitcherSplitGridPipAndCustomLayerProjects() {
        val a1 = MultiCameraAngleClip(
            id = "cam1",
            angleLabel = "زاوية 1",
            uriString = "file:///tmp/c1.mp4",
            title = "cam1.mp4",
            durationMs = 10_000L,
            layerOrder = 0,
            compositing = ClipCompositingConfig(
                maskShape = CompositingMaskShape.CIRCLE,
                opacity = 0.9f,
                blendMode = CompositingBlendMode.SCREEN,
                chromaKeyEnabled = true
            )
        )
        val a2 = MultiCameraAngleClip(
            id = "cam2",
            angleLabel = "زاوية 2",
            uriString = "file:///tmp/c2.mp4",
            title = "cam2.mp4",
            durationMs = 10_000L,
            syncOffsetMs = 500L,
            layerOrder = 1,
            compositing = ClipCompositingConfig(maskShape = CompositingMaskShape.ROUNDED_CARD)
        )

        val switcherCfg = MultiCameraProjectConfig(
            layoutMode = MultiCameraLayoutMode.SINGLE_SWITCHER,
            angles = listOf(a1, a2),
            switchEvents = listOf(
                MultiCameraSwitchEvent("e1", 0L, "cam1"),
                MultiCameraSwitchEvent("e2", 4_000L, "cam2")
            )
        )
        val switcherProj = MultiCameraEngine.buildMultiCameraProject(switcherCfg)
        val mainClips = switcherProj.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips
        assertEquals(2, mainClips.size)
        assertEquals(0L, mainClips[0].startTimeMs)
        assertEquals(4_000L, mainClips[1].startTimeMs)

        val gridProj = MultiCameraEngine.buildMultiCameraProject(
            switcherCfg.copy(layoutMode = MultiCameraLayoutMode.GRID_2X2)
        )
        val gridOverlays = gridProj.tracks.first { it.kind == TimelineTrackKind.OVERLAY_VIDEO }.clips
        assertEquals(2, gridOverlays.size)
        assertEquals(0.25f, gridOverlays[0].compositing.posX, 0.01f)
        assertEquals(0.75f, gridOverlays[1].compositing.posX, 0.01f)

        val customProj = MultiCameraEngine.buildMultiCameraProject(
            switcherCfg.copy(layoutMode = MultiCameraLayoutMode.CUSTOM_LAYERS)
        )
        val customOverlays = customProj.tracks.first { it.kind == TimelineTrackKind.OVERLAY_VIDEO }.clips
        assertEquals(2, customOverlays.size)
        assertTrue(customOverlays[0].compositing.chromaKeyEnabled)
        assertEquals(CompositingBlendMode.SCREEN, customOverlays[0].compositing.blendMode)
    }

    @Test
    fun chromaKeyCompositor_keysOutGreenBackgroundAndKeepsSubjectOpaque() {
        val src = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        for (y in 0 until 40) {
            for (x in 0 until 40) {
                // Center 12x12 bright red foreground on pure green chroma screen
                val isSubject = x in 14..25 && y in 14..25
                src.setPixel(x, y, if (isSubject) Color.rgb(220, 30, 30) else Color.rgb(0, 177, 64))
            }
        }
        val keyed = MultiTrackFrameCompositor.applyChromaKeyIfNeeded(
            source = src,
            comp = ClipCompositingConfig(
                chromaKeyEnabled = true,
                chromaKeyColorArgb = 0xFF00B140L,
                chromaKeySimilarity = 0.25f,
                chromaKeySmoothness = 0.08f
            )
        )
        assertEquals(0, Color.alpha(keyed.getPixel(2, 2)))
        assertEquals(255, Color.alpha(keyed.getPixel(20, 20)))
        src.recycle()
        keyed.recycle()
    }

    @Test
    fun privacyCleaner_stripsGpsAndExifAndRendersLiveMaskPreviewWithoutTouchingOriginal() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val storage = createStorage()
        val origFile = File(storage.tempDir, "test_exif_orig_${System.currentTimeMillis()}.jpg")
        val bmp = Bitmap.createBitmap(240, 180, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(60, 120, 190))
            // Distinct colored square inside region (120,90)
            for (y in 70 until 110) {
                for (x in 90 until 150) {
                    setPixel(x, y, Color.rgb(240, 210, 40))
                }
            }
        }
        FileOutputStream(origFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }

        val origExif = ExifInterface(origFile.absolutePath)
        origExif.setLatLong(24.7136, 46.6753)
        origExif.setAttribute(ExifInterface.TAG_MAKE, "TestCamVendor")
        origExif.setAttribute(ExifInterface.TAG_MODEL, "ProSensorX1")
        origExif.saveAttributes()

        val region = PrivacyRegionTrack(
            id = "reg1",
            regionType = PrivacyRegionType.CUSTOM,
            style = PrivacyBlurStyle.SOLID_MASK,
            strength = 1.0f,
            maskColorArgb = 0xFF050505L,
            followMotion = false,
            trackPath = MotionTrackPath(
                id = "p1",
                label = "منطقة",
                targetType = MotionTrackTargetType.CUSTOM_REGION,
                keyframes = listOf(TrackedKeyframe(0L, 0.5f, 0.5f, 0.25f, 0.25f))
            )
        )

        // 1. Live preview BEFORE export masks the center while keeping corner intact
        val preview = PrivacyMediaCleanerEngine.renderPrivacyPreviewBitmap(bmp, listOf(region), 0L)
        val centerAfter = preview.getPixel(120, 90)
        assertTrue(Color.red(centerAfter) < 20 && Color.green(centerAfter) < 20)
        val cornerAfter = preview.getPixel(5, 5)
        assertEquals(Color.rgb(60, 120, 190), cornerAfter)

        // 2. Export clean photo & verify GPS + Make/Model scrubbed from new file while original stays intact
        val result = PrivacyMediaCleanerEngine.exportCleanPhotoWithStrippedExif(
            context = ctx,
            sourceUri = Uri.fromFile(origFile),
            regions = listOf(region),
            stripMetadata = true,
            storageManager = storage
        )
        assertTrue(result is AppResult.Success)
        val cleanInfo = (result as AppResult.Success).data
        assertTrue(cleanInfo.gpsRemoved)
        assertTrue(cleanInfo.strippedTagNames.contains(ExifInterface.TAG_MAKE))

        val cleanExif = ExifInterface(cleanInfo.cleanedFilePath)
        assertNull(cleanExif.latLong)
        assertNull(cleanExif.getAttribute(ExifInterface.TAG_MAKE))
        assertNull(cleanExif.getAttribute(ExifInterface.TAG_MODEL))

        // Original remained completely untouched
        val verifyOrig = ExifInterface(origFile.absolutePath)
        assertNotNull(verifyOrig.latLong)
        assertEquals("TestCamVendor", verifyOrig.getAttribute(ExifInterface.TAG_MAKE))

        preview.recycle()
        bmp.recycle()
        origFile.delete()
        File(cleanInfo.cleanedFilePath).delete()
        Unit
    }

    @Test
    fun proCameraViewModel_teleprompterScriptAndMultiCamAndPrivacyStateWorkCleanly() {
        val ctx = RuntimeEnvironment.getApplication()
        val storage = createStorage()
        val db = VidiohatakDatabase.getInstance(ctx)
        val vm = ProCameraViewModel(
            appContext = ctx,
            storageManager = storage,
            mediaInspector = MediaInspector(ctx),
            projectManager = ProjectManager(RoomProjectRepository(db.studioProjectDao())),
            multiTrackExporter = MultiTrackVideoExporter(ctx, storage),
            motionAnalyzer = VideoMotionAndStabilizationAnalyzer(ctx),
            cameraController = ProCameraSessionController(ctx, storage),
            screenRecorderManager = ScreenRecorderManager(ctx, storage)
        )

        vm.selectTab(CameraStudioTab.TELEPROMPTER)
        assertEquals(CameraStudioTab.TELEPROMPTER, vm.activeTab.value)
        vm.updateTeleprompterConfig { it.copy(scriptText = "نص الملقن التجريبي العربي", mirrorText = true, fontSizeSp = 32f) }
        val savedScript = vm.saveTeleprompterScriptFile()
        assertNotNull(savedScript)
        assertTrue(savedScript!!.exists())
        assertEquals("نص الملقن التجريبي العربي", savedScript.readText())
        savedScript.delete()

        vm.selectTab(CameraStudioTab.PRIVACY_CLEANER)
        vm.toggleStripExifMetadata(false)
        assertFalse(vm.privacyState.value.stripLocationAndMetadata)
        vm.toggleStripExifMetadata(true)
        assertTrue(vm.privacyState.value.stripLocationAndMetadata)

        vm.setMultiCamLayoutMode(MultiCameraLayoutMode.SPLIT_HORIZONTAL)
        assertEquals(MultiCameraLayoutMode.SPLIT_HORIZONTAL, vm.multiCamConfig.value.layoutMode)
        assertNotEquals(0, vm.supportedScreenFps.size)
    }
}

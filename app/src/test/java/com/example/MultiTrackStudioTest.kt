package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.vidiohatak.data.RoomProjectRepository
import com.vidiohatak.data.VidiohatakDatabase
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.ClipKeyframe
import com.vidiohatak.domain.ColorMasterConfig
import com.vidiohatak.domain.ColorWheelAdjustment
import com.vidiohatak.domain.CompositingBlendMode
import com.vidiohatak.domain.CompositingLayoutPreset
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.EasingCurveType
import com.vidiohatak.domain.HdrProcessingMode
import com.vidiohatak.domain.KeyframeProperty
import com.vidiohatak.domain.MotionEnterExitStyle
import com.vidiohatak.domain.MotionGraphicCategory
import com.vidiohatak.domain.MotionGraphicConfig
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.ui.viewmodel.MultiTrackStudioViewModel
import com.vidiohatak.videoeditor.ColorMasterMath
import com.vidiohatak.videoeditor.KeyframeEvaluator
import com.vidiohatak.videoeditor.MotionGraphicEvaluator
import com.vidiohatak.videoeditor.MultiTrackFrameCompositor
import com.vidiohatak.videoeditor.MultiTrackProjectStore
import com.vidiohatak.videoeditor.MultiTrackTimelinePlanner
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.TimelineHistoryStack
import com.vidiohatak.videoeditor.VideoScopesAnalyzer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiTrackStudioTest {

    private fun solidBitmap(w: Int, h: Int, color: Int): Bitmap {
        val px = IntArray(w * h) { color }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    @Test
    fun timelinePlanner_supportsAll9Tracks_editOperationsLockAndLayouts() {
        val base = MultiTrackTimelinePlanner.createDefaultProject("مشروع تجريبي")
        assertEquals(TimelineTrackKind.entries.size, base.tracks.size)
        assertEquals(9, base.tracks.size)

        val clipA = MultiTrackClip(
            id = "clip_a",
            trackId = "track_main_video",
            title = "مشهد رئيسي",
            startTimeMs = 0L,
            durationMs = 4000L,
            sourceDurationMs = 8000L,
            keyframes = listOf(
                ClipKeyframe("kf1", KeyframeProperty.SCALE, 500L, 1.0f, EasingCurveType.LINEAR),
                ClipKeyframe("kf2", KeyframeProperty.SCALE, 3000L, 1.8f, EasingCurveType.EASE_IN_OUT)
            )
        )
        var state = MultiTrackTimelinePlanner.addClipToTrack(base, TimelineTrackKind.MAIN_VIDEO, clipA)
        assertEquals(1, state.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips.size)

        // Move with snap to playhead 1000ms
        state = MultiTrackTimelinePlanner.moveClip(state, "clip_a", newStartMs = 1120L, snapThresholdMs = 200L, playheadMs = 1000L)
        assertEquals(1000L, state.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips.first().startTimeMs)

        // Split at 2500ms -> left 1500ms, right 2500ms with kf2 shifted to 1500ms
        state = MultiTrackTimelinePlanner.splitClipAtPlayhead(state, "clip_a", playheadMs = 2500L)
        val mainClips = state.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips
        assertEquals(2, mainClips.size)
        assertEquals(1500L, mainClips[0].durationMs)
        assertEquals(2500L, mainClips[1].durationMs)
        assertEquals(1500L, mainClips[1].keyframes.first().localTimeMs)

        // Trim second clip
        val secondId = mainClips[1].id
        state = MultiTrackTimelinePlanner.trimClip(state, secondId, newStartDeltaMs = 100L, newDurationMs = 1800L)
        assertEquals(1800L, state.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips[1].durationMs)

        // Lock protection prevents clip move/delete
        val locked = state.copy(
            tracks = state.tracks.map {
                if (it.kind == TimelineTrackKind.MAIN_VIDEO) it.copy(isLocked = true) else it
            }
        )
        val afterLockedDelete = MultiTrackTimelinePlanner.deleteClip(locked, "clip_a")
        assertEquals(2, afterLockedDelete.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips.size)

        // Reorder track
        val overlayTrack = state.tracks.first { it.kind == TimelineTrackKind.OVERLAY_VIDEO }
        val reordered = MultiTrackTimelinePlanner.reorderTrack(state, overlayTrack.id, moveUp = true)
        val newOrder = reordered.tracks.first { it.id == overlayTrack.id }.orderIndex
        assertEquals(overlayTrack.orderIndex - 1, newOrder)

        // Layout preset: PiP + Multi-Window
        val pipClip = MultiTrackClip(id = "overlay_1", trackId = overlayTrack.id, title = "طبقة", durationMs = 3000L)
        val withOverlay = MultiTrackTimelinePlanner.addClipToTrack(state, TimelineTrackKind.OVERLAY_VIDEO, pipClip)
        val pipState = MultiTrackTimelinePlanner.applyLayoutPreset(withOverlay, CompositingLayoutPreset.PICTURE_IN_PICTURE)
        val pipComp = pipState.tracks.first { it.kind == TimelineTrackKind.OVERLAY_VIDEO }.clips.first().compositing
        assertEquals(CompositingMaskShape.ROUNDED_CARD, pipComp.maskShape)
        assertTrue(pipComp.scale < 0.5f)
    }

    @Test
    fun historyStack_undoAndRedoRestoreExactStates() {
        val stack = TimelineHistoryStack(maxHistory = 10)
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)

        val s1 = stack.currentState.copy(projectName = "تعديل 1")
        stack.commit(s1)
        val s2 = s1.copy(projectName = "تعديل 2")
        stack.commit(s2)

        assertTrue(stack.canUndo)
        val undone = stack.undo()
        assertEquals("تعديل 1", undone?.projectName)
        assertTrue(stack.canRedo)

        val redone = stack.redo()
        assertEquals("تعديل 2", redone?.projectName)
    }

    @Test
    fun keyframesAndMotionGraphics_evaluateAllCurvesPropertiesAnd9Categories() {
        for (curve in EasingCurveType.entries) {
            val mid = KeyframeEvaluator.applyEasing(0.5f, curve)
            assertTrue("Curve $curve produced out-of-range mid value $mid", mid in -0.2f..1.2f)
            assertEquals(0f, KeyframeEvaluator.applyEasing(0f, curve), 0.15f)
            assertEquals(1f, KeyframeEvaluator.applyEasing(1f, curve), 0.15f)
        }

        val kfs = KeyframeProperty.entries.flatMap { prop ->
            listOf(
                ClipKeyframe("a_${prop.name}", prop, 0L, prop.minValue, EasingCurveType.LINEAR),
                ClipKeyframe("b_${prop.name}", prop, 1000L, prop.maxValue, EasingCurveType.EASE_IN_OUT)
            )
        }
        val clip = MultiTrackClip(
            id = "kf_clip",
            trackId = "track_texts",
            title = "اختبار",
            durationMs = 2000L,
            keyframes = kfs,
            motionGraphic = MotionGraphicConfig(
                templateId = "mg_intro_cinema",
                category = MotionGraphicCategory.INTROS,
                enterStyle = MotionEnterExitStyle.KINETIC_SWEEP,
                exitStyle = MotionEnterExitStyle.FADE,
                animDurationMs = 500L,
                pulseLoopIntensity = 0.8f
            )
        )
        val evalStart = KeyframeEvaluator.evaluateClipAt(clip, 100L)
        val evalMid = KeyframeEvaluator.evaluateClipAt(clip, 1000L)
        assertTrue(evalStart.opacity < evalMid.opacity)
        assertTrue(evalMid.audioVolume >= 1.5f)
        assertTrue(evalMid.zoom >= 2.0f)

        val library = MotionGraphicEvaluator.libraryTemplates()
        val categories = library.map { it.category }.toSet()
        assertEquals(MotionGraphicCategory.entries.toSet(), categories)
    }

    @Test
    fun compositor_blendsLayersAppliesCircularMaskAndRendersTextAndShapes() {
        val base = MultiTrackTimelinePlanner.createDefaultProject()
        val redClip = MultiTrackClip(
            id = "bg_red",
            trackId = "track_main_video",
            title = "خلفية",
            mediaUri = "mem://red",
            isImage = true,
            durationMs = 3000L,
            compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.5f, scale = 1.0f)
        )
        val overlayBlueClip = MultiTrackClip(
            id = "ov_blue",
            trackId = "track_overlay_video",
            title = "طبقة زرقاء",
            mediaUri = "mem://blue",
            isImage = true,
            durationMs = 3000L,
            compositing = ClipCompositingConfig(
                posX = 0.5f,
                posY = 0.5f,
                scale = 0.8f,
                opacity = 0.85f,
                blendMode = CompositingBlendMode.SCREEN,
                maskShape = CompositingMaskShape.CIRCLE,
                feathering = 0.2f
            )
        )
        val badgeClip = MultiTrackClip(
            id = "txt_badge",
            trackId = "track_texts",
            title = "شارة",
            durationMs = 3000L,
            textContent = "عنوان عربي",
            compositing = ClipCompositingConfig(
                posX = 0.5f,
                posY = 0.2f,
                shapeKind = CompositingShapeKind.PILL_BADGE
            )
        )

        var state = MultiTrackTimelinePlanner.addClipToTrack(base, TimelineTrackKind.MAIN_VIDEO, redClip)
        state = MultiTrackTimelinePlanner.addClipToTrack(state, TimelineTrackKind.OVERLAY_VIDEO, overlayBlueClip)
        state = MultiTrackTimelinePlanner.addClipToTrack(state, TimelineTrackKind.TEXTS, badgeClip)

        val redBmp = solidBitmap(160, 90, Color.rgb(180, 40, 40))
        val blueBmp = solidBitmap(160, 90, Color.rgb(30, 80, 210))

        val rendered = MultiTrackFrameCompositor.renderFrameAt(
            project = state,
            playheadMs = 1000L,
            outWidth = 320,
            outHeight = 180,
            includeMainTrackMedia = true,
            applyColorMaster = false
        ) { clip, _ ->
            when (clip.mediaUri) {
                "mem://red" -> redBmp
                "mem://blue" -> blueBmp
                else -> null
            }
        }

        // Center pixel should be brightened by SCREEN blend (red + blue > original)
        val center = rendered.getPixel(160, 90)
        assertTrue(Color.blue(center) > 100)
        assertTrue(Color.red(center) >= 120)

        // Corner pixel inside red clip but outside circular overlay mask remains reddish
        val corner = rendered.getPixel(45, 25)
        assertTrue(Color.red(corner) > Color.blue(corner))

        redBmp.recycle()
        blueBmp.recycle()
        rendered.recycle()
    }

    @Test
    fun colorMasterAndVideoScopes_computeCurvesWheelsHueBandsAcesAndScopes() {
        val lumaLut = ColorMasterMath.buildCurveLut256(listOf(0f, 0.4f, 0.7f, 0.9f, 1f))
        assertEquals(256, lumaLut.size)
        assertTrue(lumaLut[128] > 0.55f)

        val (rOff, gOff, bOff) = ColorMasterMath.wheelToRgbOffset(
            ColorWheelAdjustment(hueAngleDeg = 0f, strength = 0.8f, luminanceOffset = 0.05f)
        )
        assertTrue(rOff > gOff && rOff > bOff)

        val hdrMapped = ColorMasterMath.acesToneMapChannel(3.5f)
        assertTrue(hdrMapped in 0.8f..1.0f)

        val cm = ColorMasterConfig(
            exposureEv = 0.4f,
            saturation = 1.3f,
            vibrance = 0.35f,
            temperature = 0.25f,
            lumaCurve = listOf(0f, 0.3f, 0.6f, 0.85f, 1f),
            hueVsSaturation = listOf(0.5f, 0f, 0f, 0f, 0f, 0f),
            shadowsWheel = ColorWheelAdjustment(0f, 0.5f, 0.02f),
            hdrMode = HdrProcessingMode.TONE_MAP_TO_SDR
        )
        val atlas = ColorMasterMath.buildCurveAndHueAtlasBitmap(cm)
        assertEquals(256, atlas.width)
        assertEquals(4, atlas.height)
        atlas.recycle()

        val src = solidBitmap(64, 48, Color.rgb(120, 90, 70))
        val graded = ColorMasterMath.applyColorMasterToBitmap(src, cm, applyToneMapping = true)
        assertNotEquals(src.getPixel(10, 10), graded.getPixel(10, 10))

        val scopes = VideoScopesAnalyzer.analyzeBitmap(graded)
        assertEquals(64, scopes.lumaHistogram.size)
        assertTrue(scopes.lumaHistogram.max() > 0.9f)
        assertTrue(scopes.waveformDensity.any { it > 0f })
        assertTrue(scopes.paradeR.any { it > 0f })
        assertTrue(scopes.vectorscopeDensity.any { it > 0f })

        src.recycle()
        graded.recycle()
    }

    @Test
    fun projectStore_savesAutosavesAndRestoresFullMultiTrackState() {
        val app = RuntimeEnvironment.getApplication()
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))
        val store = MultiTrackProjectStore(storage)

        var project = MultiTrackTimelinePlanner.createDefaultProject("مشروع محفوظ")
        val clip = MultiTrackClip(
            id = "saved_clip_1",
            trackId = "track_texts",
            title = "عنوان محفوظ",
            startTimeMs = 1200L,
            durationMs = 3500L,
            transitionIn = VideoTransitionType.entries.last(),
            textContent = "نص عربي محفوظ",
            keyframes = listOf(
                ClipKeyframe("k1", KeyframeProperty.OPACITY, 0L, 0f, EasingCurveType.EASE_IN),
                ClipKeyframe("k2", KeyframeProperty.OPACITY, 1000L, 1f, EasingCurveType.EASE_OUT)
            ),
            motionGraphic = MotionGraphicConfig(
                templateId = "mg_lower_third_pro",
                category = MotionGraphicCategory.LOWER_THIRD,
                enterStyle = MotionEnterExitStyle.SLIDE_HORIZONTAL,
                exitStyle = MotionEnterExitStyle.FADE
            ),
            compositing = ClipCompositingConfig(
                posX = 0.4f,
                posY = 0.7f,
                scale = 0.8f,
                blendMode = CompositingBlendMode.OVERLAY,
                maskShape = CompositingMaskShape.ROUNDED_CARD,
                feathering = 0.15f
            )
        )
        project = MultiTrackTimelinePlanner.addClipToTrack(project, TimelineTrackKind.TEXTS, clip)
            .copy(
                colorMaster = ColorMasterConfig(
                    exposureEv = 0.6f,
                    saturation = 1.25f,
                    hdrMode = HdrProcessingMode.TONE_MAP_TO_SDR
                )
            )

        val file = store.saveProject(project, isAutosave = false)
        assertTrue(file.exists())
        store.saveProject(project, isAutosave = true)

        val restored = store.loadProjectFromFile(file.absolutePath)
        assertNotNull(restored)
        assertEquals("مشروع محفوظ", restored!!.projectName)
        assertEquals(9, restored.tracks.size)
        val restoredClip = restored.tracks.first { it.kind == TimelineTrackKind.TEXTS }.clips.first()
        assertEquals("نص عربي محفوظ", restoredClip.textContent)
        assertEquals(2, restoredClip.keyframes.size)
        assertEquals(CompositingBlendMode.OVERLAY, restoredClip.compositing.blendMode)
        assertEquals(0.6f, restored.colorMaster.exposureEv, 0.01f)
        assertEquals(HdrProcessingMode.TONE_MAP_TO_SDR, restored.colorMaster.hdrMode)

        val autosaved = store.loadAutosaveIfExists()
        assertNotNull(autosaved)
        assertTrue(store.listSavedProjects().any { it.projectId == project.projectId })

        file.delete()
    }

    @Test
    fun viewModel_executesMotionTemplateColorEditUndoSaveAndRestore() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val storage = StorageWorkspaceManager(app, StorageStatsHelper(app))
        val db = VidiohatakDatabase.getInstance(app)
        val projectManager = ProjectManager(RoomProjectRepository(db.studioProjectDao()))
        val vm = MultiTrackStudioViewModel(
            appContext = app,
            storageManager = storage,
            mediaInspector = MediaInspector(app),
            projectManager = projectManager,
            exporter = MultiTrackVideoExporter(app, storage)
        )

        suspend fun pumpUntil(timeoutMs: Long = 3000L, predicate: () -> Boolean) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!predicate() && System.currentTimeMillis() < deadline) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                delay(40)
            }
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }

        pumpUntil(500L) { vm.previewBitmap.value != null }
        vm.createNewProject("اختبار الهاتف")
        val tmpl = vm.motionLibrary.first()
        vm.addMotionGraphicFromTemplate(tmpl, "تجربة نص متحرك")
        assertTrue(vm.project.value.tracks.flatMap { it.clips }.isNotEmpty())
        assertTrue(vm.canUndo.value)

        vm.updateColorMaster { it.copy(exposureEv = 0.3f, saturation = 1.2f) }
        pumpUntil { vm.previewBitmap.value != null }
        assertNotNull(vm.previewBitmap.value)

        vm.saveProjectExplicitly()
        pumpUntil { vm.savedProjects.value.isNotEmpty() }
        assertTrue(vm.savedProjects.value.isNotEmpty())
        val saved = vm.savedProjects.value.first()

        vm.undo()
        assertTrue(vm.canRedo.value)
        vm.redo()

        vm.createNewProject("مشروع فارغ مؤقت")
        assertTrue(vm.project.value.tracks.flatMap { it.clips }.isEmpty())

        vm.restoreSavedProject(saved)
        pumpUntil { vm.project.value.tracks.flatMap { it.clips }.isNotEmpty() }
        assertEquals("اختبار الهاتف", vm.project.value.projectName)
    }
}

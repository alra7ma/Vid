package com.example

import com.vidiohatak.domain.CinematicLookPreset
import com.vidiohatak.domain.SpeedCurvePreset
import com.vidiohatak.domain.SplitMode
import com.vidiohatak.domain.StudioTimelineClip
import com.vidiohatak.domain.TextOverlayAnimation
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.domain.VideoAspectPreset
import com.vidiohatak.domain.VideoFitMode
import com.vidiohatak.domain.VideoSpeedConfig
import com.vidiohatak.domain.VideoStudioProjectState
import com.vidiohatak.domain.VideoTransformConfig
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.domain.VideoVisualEffectsConfig
import com.vidiohatak.domain.WatermarkConfig
import com.vidiohatak.videoeditor.OverlayAnimationMath
import com.vidiohatak.videoeditor.SpeedCurveEvaluator
import com.vidiohatak.videoeditor.StudioHistoryStack
import com.vidiohatak.videoeditor.TransformMath
import com.vidiohatak.videoeditor.TransitionMath
import com.vidiohatak.videoeditor.VideoSplitAndMultiTrimPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoStudioEngineTest {

    private fun sampleClip(
        id: String = "c1",
        durationMs: Long = 10_000L,
        trimStartMs: Long = 0L,
        trimEndMs: Long = durationMs,
        speedConfig: VideoSpeedConfig = VideoSpeedConfig()
    ) = StudioTimelineClip(
        id = id,
        sourceUri = "file:///tmp/$id.mp4",
        title = "مقطع $id",
        isImage = false,
        sourceDurationMs = durationMs,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        width = 1920,
        height = 1080,
        fps = 30f,
        hasAudio = true,
        speedConfig = speedConfig
    )

    @Test
    fun undoRedoHistory_commitsRestoresAndClearsRedoOnNewEdit() {
        val stack = StudioHistoryStack(maxHistory = 5)
        val initial = VideoStudioProjectState(projectName = "بدائي")
        stack.reset(initial)
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)

        val step1 = initial.copy(clips = listOf(sampleClip("a")))
        val step2 = step1.copy(clips = listOf(sampleClip("a"), sampleClip("b")))
        stack.commit(step1)
        stack.commit(step2)

        assertTrue(stack.canUndo)
        assertFalse(stack.canRedo)

        val undone = stack.undo()
        assertEquals(1, undone?.clips?.size)
        assertTrue(stack.canRedo)

        val redone = stack.redo()
        assertEquals(2, redone?.clips?.size)

        stack.undo()
        val branched = step1.copy(projectName = "تعديل جديد")
        stack.commit(branched)
        assertFalse(stack.canRedo)
        assertEquals("تعديل جديد", stack.currentState.projectName)
    }

    @Test
    fun splitPlanner_supportsAllFourSplitModesAndValidatesTimestamps() {
        val twoParts = VideoSplitAndMultiTrimPlanner.planSplit(
            totalDurationMs = 20_000L,
            mode = SplitMode.TWO_PARTS,
            splitPointMs = 7_500L
        )
        assertEquals(2, twoParts.size)
        assertEquals(0L, twoParts[0].startMs)
        assertEquals(7_500L, twoParts[0].endMs)
        assertEquals(7_500L, twoParts[1].startMs)
        assertEquals(20_000L, twoParts[1].endMs)

        val equalParts = VideoSplitAndMultiTrimPlanner.planSplit(
            totalDurationMs = 25_000L,
            mode = SplitMode.EQUAL_PARTS,
            segmentDurationMs = 10_000L
        )
        assertEquals(3, equalParts.size)
        assertEquals(5_000L, equalParts[2].endMs - equalParts[2].startMs)

        val userCount = VideoSplitAndMultiTrimPlanner.planSplit(
            totalDurationMs = 12_000L,
            mode = SplitMode.USER_COUNT,
            partCount = 4
        )
        assertEquals(4, userCount.size)
        assertEquals(0L, userCount.first().startMs)
        assertEquals(12_000L, userCount.last().endMs)

        val exactTs = VideoSplitAndMultiTrimPlanner.planSplit(
            totalDurationMs = 60_000L,
            mode = SplitMode.EXACT_TIMESTAMPS,
            customTimestampsRaw = "00:10، 00:25, 45, 01:50"
        )
        assertEquals(4, exactTs.size)
        assertEquals(10_000L, exactTs[0].endMs)
        assertEquals(25_000L, exactTs[1].endMs)
        assertEquals(45_000L, exactTs[2].endMs)
        assertEquals(60_000L, exactTs[3].endMs)
    }

    @Test
    fun speedCurves_andFreezeFrame_calculateAccurateMultipliersAndDurations() {
        val slow = SpeedCurveEvaluator.computeSpeedAtFraction(
            VideoSpeedConfig(speedMultiplier = 0.5f, curvePreset = SpeedCurvePreset.CONSTANT),
            0.5f
        )
        assertEquals(0.5f, slow, 0.01f)

        val rampStart = SpeedCurveEvaluator.computeSpeedAtFraction(
            VideoSpeedConfig(speedMultiplier = 3.0f, curvePreset = SpeedCurvePreset.RAMP_UP),
            0f
        )
        val rampEnd = SpeedCurveEvaluator.computeSpeedAtFraction(
            VideoSpeedConfig(speedMultiplier = 3.0f, curvePreset = SpeedCurvePreset.RAMP_UP),
            1f
        )
        assertTrue(rampEnd > rampStart)

        val customMid = SpeedCurveEvaluator.computeSpeedAtFraction(
            VideoSpeedConfig(
                curvePreset = SpeedCurvePreset.CUSTOM_CURVE,
                startSpeed = 1.0f,
                midSpeed = 3.0f,
                endSpeed = 0.5f
            ),
            0.5f
        )
        assertEquals(3.0f, customMid, 0.05f)

        val clipWithFreeze = sampleClip(
            durationMs = 10_000L,
            speedConfig = VideoSpeedConfig(speedMultiplier = 2.0f, freezeAtLocalMs = 4_000L, freezeDurationMs = 2_000L)
        )
        assertEquals(7_000L, clipWithFreeze.outputDurationMs)
    }

    @Test
    fun transitions_coverAllTenTypesAndSmoothProgress() {
        assertEquals(11, VideoTransitionType.entries.size) // NONE + 10 transitions
        assertEquals(0f, TransitionMath.computeInProgress(0L, 1_000_000L), 0.001f)
        assertEquals(0.5f, TransitionMath.computeInProgress(500_000L, 1_000_000L), 0.001f)
        assertEquals(1f, TransitionMath.computeInProgress(1_500_000L, 1_000_000L), 0.001f)
        assertEquals(0.5f, TransitionMath.computeOutProgress(4_500_000L, 5_000_000L, 1_000_000L), 0.001f)
        assertEquals(0.5f, TransitionMath.easeInOut(0.5f), 0.01f)
    }

    @Test
    fun transformMath_handlesAllSixAspectPresetsFitModesAndFocalCrop() {
        assertEquals(16f / 9f, TransformMath.resolveTargetAspectRatio(VideoTransformConfig(aspectPreset = VideoAspectPreset.RATIO_16_9))!!, 0.01f)
        assertEquals(9f / 16f, TransformMath.resolveTargetAspectRatio(VideoTransformConfig(aspectPreset = VideoAspectPreset.RATIO_9_16))!!, 0.01f)
        assertEquals(1f, TransformMath.resolveTargetAspectRatio(VideoTransformConfig(aspectPreset = VideoAspectPreset.RATIO_1_1))!!, 0.01f)
        assertEquals(4f / 5f, TransformMath.resolveTargetAspectRatio(VideoTransformConfig(aspectPreset = VideoAspectPreset.RATIO_4_5))!!, 0.01f)
        assertEquals(3f / 4f, TransformMath.resolveTargetAspectRatio(VideoTransformConfig(aspectPreset = VideoAspectPreset.RATIO_3_4))!!, 0.01f)

        val customDims = TransformMath.computeOutputDimensions(
            VideoTransformConfig(aspectPreset = VideoAspectPreset.CUSTOM, customWidth = 1081, customHeight = 1351)
        )
        assertEquals(0, customDims.first % 2)
        assertEquals(0, customDims.second % 2)

        val rightFocused = TransformMath.computeFocalCropBounds(
            sourceRatio = 16f / 9f,
            targetRatio = 1f,
            focusX = 0.9f,
            focusY = 0.5f
        )
        assertTrue(rightFocused[1] <= 1f && rightFocused[0] > -0.5f)
        assertEquals(4, VideoFitMode.entries.size)
    }

    @Test
    fun visualEffects16_detectsEachEffectFlagAccurately() {
        assertFalse(VideoVisualEffectsConfig().hasActiveEffects)
        val cases = listOf(
            VideoVisualEffectsConfig(brightness = 0.2f),
            VideoVisualEffectsConfig(contrast = 1.4f),
            VideoVisualEffectsConfig(saturation = 0.5f),
            VideoVisualEffectsConfig(temperature = -0.3f),
            VideoVisualEffectsConfig(shadows = 0.4f),
            VideoVisualEffectsConfig(sharpness = 0.5f),
            VideoVisualEffectsConfig(opacity = 0.8f),
            VideoVisualEffectsConfig(filmGrain = 0.3f),
            VideoVisualEffectsConfig(vignette = 0.4f),
            VideoVisualEffectsConfig(glow = 0.3f),
            VideoVisualEffectsConfig(lensBlur = 0.3f),
            VideoVisualEffectsConfig(lensFlare = 0.4f),
            VideoVisualEffectsConfig(motionBlur = 0.3f),
            VideoVisualEffectsConfig(vintage = 0.4f),
            VideoVisualEffectsConfig(blackAndWhite = true),
            VideoVisualEffectsConfig(cinematicLook = CinematicLookPreset.TEAL_ORANGE)
        )
        assertEquals(16, cases.size)
        cases.forEach { assertTrue(it.hasActiveEffects) }
    }

    @Test
    fun textOverlaysAndWatermark_respectTimingsRtlAndStrictOptInDefault() {
        val defaultWatermark = WatermarkConfig()
        assertFalse(defaultWatermark.enabled)

        val overlay = TextOverlayItem(
            id = "t1",
            text = "مرحباً بكم في فيديوهاتك",
            startMs = 1000L,
            endMs = 4000L,
            enterAnimation = TextOverlayAnimation.TYPEWRITER,
            exitAnimation = TextOverlayAnimation.FADE,
            animationDurationMs = 500L,
            isRtl = true
        )
        assertNull(OverlayAnimationMath.evaluate(overlay, 500L, 1080))
        val entering = OverlayAnimationMath.evaluate(overlay, 1250L, 1080)
        assertNotNull(entering)
        assertTrue(entering!!.visibleCharCount < overlay.text.length)

        val steady = OverlayAnimationMath.evaluate(overlay, 2500L, 1080)
        assertEquals(1f, steady!!.alpha, 0.01f)
        assertEquals(overlay.text.length, steady.visibleCharCount)

        val exiting = OverlayAnimationMath.evaluate(overlay, 3850L, 1080)
        assertTrue(exiting!!.alpha < 0.6f)
        assertNull(OverlayAnimationMath.evaluate(overlay, 4100L, 1080))
    }

    @Test
    fun timelineDuration_aggregatesTrimAndMergedClipsCorrectly() {
        val project = VideoStudioProjectState(
            clips = listOf(
                sampleClip("intro", durationMs = 3000L),
                sampleClip("main", durationMs = 15_000L, trimStartMs = 2000L, trimEndMs = 12_000L),
                sampleClip("outro", durationMs = 2000L)
            )
        )
        assertEquals(15_000L, project.totalDurationMs)
    }
}

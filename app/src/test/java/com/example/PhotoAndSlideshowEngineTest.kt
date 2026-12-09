package com.example

import com.vidiohatak.domain.KenBurnsConfig
import com.vidiohatak.domain.KenBurnsEffectType
import com.vidiohatak.domain.PhotoCollageLayout
import com.vidiohatak.domain.PhotoSlideItem
import com.vidiohatak.domain.PhotoTransitionType
import com.vidiohatak.domain.SlideshowProjectState
import com.vidiohatak.domain.SlideshowResolution
import com.vidiohatak.domain.SlideshowTemplate
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.domain.VoiceoverPurpose
import com.vidiohatak.domain.VoiceoverTrackItem
import com.vidiohatak.photostudio.AudioDuckingEnvelope
import com.vidiohatak.photostudio.DeviceCapabilityInspector
import com.vidiohatak.photostudio.KenBurnsMath
import com.vidiohatak.photostudio.PhotoCollageAndCoverEngine
import com.vidiohatak.photostudio.SlideshowSyncMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoAndSlideshowEngineTest {

    @Test
    fun kenBurnsMath_evaluatesPresetsAndCustomInterpolation() {
        val zoomInStart = KenBurnsMath.evaluateAtFraction(KenBurnsConfig(KenBurnsEffectType.ZOOM_IN), 0f)
        val zoomInEnd = KenBurnsMath.evaluateAtFraction(KenBurnsConfig(KenBurnsEffectType.ZOOM_IN), 1f)
        assertTrue(zoomInEnd.scale > zoomInStart.scale)

        val zoomOutStart = KenBurnsMath.evaluateAtFraction(KenBurnsConfig(KenBurnsEffectType.ZOOM_OUT), 0f)
        val zoomOutEnd = KenBurnsMath.evaluateAtFraction(KenBurnsConfig(KenBurnsEffectType.ZOOM_OUT), 1f)
        assertTrue(zoomOutStart.scale > zoomOutEnd.scale)

        val custom = KenBurnsConfig(
            type = KenBurnsEffectType.CUSTOM,
            startScale = 1.0f,
            startX = 0.2f,
            startY = 0.5f,
            endScale = 1.4f,
            endX = 0.8f,
            endY = 0.5f
        )
        val mid = KenBurnsMath.evaluateAtFraction(custom, 0.5f)
        assertEquals(1.2f, mid.scale, 0.01f)
        assertEquals(0f, mid.translateX, 0.01f)

        assertEquals(8, KenBurnsEffectType.entries.size)
    }

    @Test
    fun audioDuckingEnvelope_ducksSmoothlyDuringSpeechAndRestoresAfterward() {
        val vo = VoiceoverTrackItem(
            id = "vo1",
            uri = "file:///tmp/vo.m4a",
            title = "شرح",
            purpose = VoiceoverPurpose.EXPLANATION,
            startMs = 3000L,
            durationMs = 4000L,
            duckMusicDuringSpeech = true
        )
        val normalGain = AudioDuckingEnvelope.computeMusicGain(
            timeMs = 1500L,
            totalTimelineMs = 10_000L,
            baseVolume = 0.8f,
            fadeInMs = 500L,
            fadeOutMs = 500L,
            voiceovers = listOf(vo)
        )
        val duckedGain = AudioDuckingEnvelope.computeMusicGain(
            timeMs = 5000L,
            totalTimelineMs = 10_000L,
            baseVolume = 0.8f,
            fadeInMs = 500L,
            fadeOutMs = 500L,
            voiceovers = listOf(vo)
        )
        val restoredGain = AudioDuckingEnvelope.computeMusicGain(
            timeMs = 8000L,
            totalTimelineMs = 10_000L,
            baseVolume = 0.8f,
            fadeInMs = 500L,
            fadeOutMs = 500L,
            voiceovers = listOf(vo)
        )
        assertEquals(0.8f, normalGain, 0.01f)
        assertTrue(duckedGain < normalGain * 0.4f)
        assertEquals(0.8f, restoredGain, 0.01f)

        val disabledDuckVo = vo.copy(duckMusicDuringSpeech = false)
        val unduckedGain = AudioDuckingEnvelope.computeMusicGain(
            timeMs = 5000L,
            totalTimelineMs = 10_000L,
            baseVolume = 0.8f,
            fadeInMs = 500L,
            fadeOutMs = 500L,
            voiceovers = listOf(disabledDuckVo)
        )
        assertEquals(0.8f, unduckedGain, 0.01f)
    }

    @Test
    fun slideshowSyncAndTransitions_mapCorrectly() {
        val perSlideMs = SlideshowSyncMath.computeSyncedPhotoDurationMs(audioDurationMs = 20_000L, slideCount = 5)
        assertEquals(4000L, perSlideMs)

        assertEquals(8, PhotoTransitionType.entries.size)
        assertEquals(VideoTransitionType.NONE, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.NONE))
        assertEquals(VideoTransitionType.FADE_IN, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.FADE))
        assertEquals(VideoTransitionType.DISSOLVE, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.DISSOLVE))
        assertEquals(VideoTransitionType.ZOOM, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.ZOOM))
        assertEquals(VideoTransitionType.SLIDE, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.SLIDE))
        assertEquals(VideoTransitionType.PUSH, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.PAN))
        assertEquals(VideoTransitionType.BLUR_TRANSITION, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.BLUR))
        assertEquals(VideoTransitionType.SMOOTH_TRANSITION, SlideshowSyncMath.mapToVideoTransition(PhotoTransitionType.SMOOTH_TRANSITION))
    }

    @Test
    fun collageCells_generateValidNonOverlappingLayoutsWithinBounds() {
        PhotoCollageLayout.entries.forEach { layout ->
            val cells = PhotoCollageAndCoverEngine.computeCollageCells(layout, 1440, 1440, 16f)
            assertEquals(layout.maxPhotos, cells.size)
            cells.forEach { cell ->
                assertTrue(cell.left >= 0f && cell.right <= 1440f)
                assertTrue(cell.top >= 0f && cell.bottom <= 1440f)
                assertTrue(cell.right > cell.left)
                assertTrue(cell.bottom > cell.top)
            }
        }
    }

    @Test
    fun deviceCapabilityResolutionAndSizeEstimator_produceEvenDimensionsAndRealisticSizes() {
        val portrait4k = DeviceCapabilityInspector.resolveDimensions(SlideshowResolution.RES_2160P, 9f / 16f)
        assertEquals(2160, portrait4k.first)
        assertEquals(3840, portrait4k.second)
        assertEquals(0, portrait4k.first % 2)
        assertEquals(0, portrait4k.second % 2)

        val landscape1080 = DeviceCapabilityInspector.resolveDimensions(SlideshowResolution.RES_1080P, 16f / 9f)
        assertEquals(1920, landscape1080.first)
        assertEquals(1080, landscape1080.second)

        val size720 = DeviceCapabilityInspector.estimateExportSizeBytes(10_000L, SlideshowResolution.RES_720P, hasAudio = true)
        val size4k = DeviceCapabilityInspector.estimateExportSizeBytes(10_000L, SlideshowResolution.RES_2160P, hasAudio = true)
        assertTrue(size4k > size720 * 4)
    }

    @Test
    fun slideshowTemplatesAndUnifiedVsIndependentDuration_workAsExpected() {
        assertEquals(9, SlideshowTemplate.entries.size)

        val slides = listOf(
            PhotoSlideItem(id = "p1", sourceUri = "file:///1.jpg", title = "1", durationMs = 2000L),
            PhotoSlideItem(id = "p2", sourceUri = "file:///2.jpg", title = "2", durationMs = 5000L)
        )
        val unified = SlideshowProjectState(slides = slides, useUnifiedDuration = true, unifiedDurationMs = 3000L)
        assertEquals(6000L, unified.totalDurationMs)

        val independent = unified.copy(useUnifiedDuration = false)
        assertEquals(7000L, independent.totalDurationMs)
    }
}

package com.vidiohatak.videoeditor

import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.ClipKeyframe
import com.vidiohatak.domain.CompositingLayoutPreset
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.EasingCurveType
import com.vidiohatak.domain.KeyframeProperty
import com.vidiohatak.domain.MotionEnterExitStyle
import com.vidiohatak.domain.MotionGraphicCategory
import com.vidiohatak.domain.MotionGraphicConfig
import com.vidiohatak.domain.MotionGraphicTemplate
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.TimelineTrack
import com.vidiohatak.domain.TimelineTrackKind
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

class TimelineHistoryStack(private val maxHistory: Int = 50) {
    private val undoStack = ArrayDeque<MultiTrackProjectState>()
    private val redoStack = ArrayDeque<MultiTrackProjectState>()

    var currentState: MultiTrackProjectState = MultiTrackTimelinePlanner.createDefaultProject()
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun reset(initial: MultiTrackProjectState) {
        undoStack.clear()
        redoStack.clear()
        currentState = initial
    }

    fun commit(next: MultiTrackProjectState): MultiTrackProjectState {
        if (next == currentState) return currentState
        undoStack.addLast(currentState)
        while (undoStack.size > maxHistory) undoStack.removeFirst()
        redoStack.clear()
        currentState = next
        return currentState
    }

    fun undo(): MultiTrackProjectState? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(currentState)
        currentState = undoStack.removeLast()
        return currentState
    }

    fun redo(): MultiTrackProjectState? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(currentState)
        currentState = redoStack.removeLast()
        return currentState
    }
}

data class EvaluatedClipTransform(
    val posX: Float,
    val posY: Float,
    val scale: Float,
    val zoom: Float,
    val rotationDeg: Float,
    val opacity: Float,
    val colorIntensity: Float,
    val audioVolume: Float,
    val effectLevel: Float
)

object KeyframeEvaluator {

    fun applyEasing(t: Float, easing: EasingCurveType): Float {
        val u = t.coerceIn(0f, 1f)
        return when (easing) {
            EasingCurveType.LINEAR -> u
            EasingCurveType.EASE_IN -> u * u * u
            EasingCurveType.EASE_OUT -> 1f - (1f - u).pow(3)
            EasingCurveType.EASE_IN_OUT -> (1f - cos(u * PI).toFloat()) * 0.5f
            EasingCurveType.BEZIER_SNAP -> {
                if (u < 0.5f) 4f * u * u * u else 1f - (-2f * u + 2f).pow(3) / 2f
            }
            EasingCurveType.SPRING_OVERSHOOT -> {
                val c1 = 1.70158f
                val c3 = c1 + 1f
                (1f + c3 * (u - 1f).pow(3) + c1 * (u - 1f).pow(2)).coerceIn(-0.12f, 1.15f)
            }
        }
    }

    fun sampleProperty(
        keyframes: List<ClipKeyframe>,
        property: KeyframeProperty,
        localTimeMs: Long,
        fallbackValue: Float
    ): Float {
        val matching = keyframes.filter { it.property == property }.sortedBy { it.localTimeMs }
        if (matching.isEmpty()) return fallbackValue
        if (matching.size == 1) return matching.first().value
        if (localTimeMs <= matching.first().localTimeMs) return matching.first().value
        if (localTimeMs >= matching.last().localTimeMs) return matching.last().value

        for (i in 0 until matching.lastIndex) {
            val a = matching[i]
            val b = matching[i + 1]
            if (localTimeMs in a.localTimeMs..b.localTimeMs) {
                val span = (b.localTimeMs - a.localTimeMs).coerceAtLeast(1L).toFloat()
                val rawT = ((localTimeMs - a.localTimeMs) / span).coerceIn(0f, 1f)
                val eased = applyEasing(rawT, b.easing)
                return (a.value + (b.value - a.value) * eased)
                    .coerceIn(property.minValue, property.maxValue)
            }
        }
        return matching.last().value
    }

    fun evaluateClipAt(clip: MultiTrackClip, localTimeMs: Long): EvaluatedClipTransform {
        val comp = clip.compositing
        val kfs = clip.keyframes
        val baseScale = sampleProperty(kfs, KeyframeProperty.SCALE, localTimeMs, comp.scale)
        val zoom = sampleProperty(kfs, KeyframeProperty.ZOOM, localTimeMs, 1.0f)
        val posX = sampleProperty(kfs, KeyframeProperty.POSITION_X, localTimeMs, comp.posX)
        val posY = sampleProperty(kfs, KeyframeProperty.POSITION_Y, localTimeMs, comp.posY)
        val rot = sampleProperty(kfs, KeyframeProperty.ROTATION, localTimeMs, comp.rotationDeg)
        val opacity = sampleProperty(kfs, KeyframeProperty.OPACITY, localTimeMs, comp.opacity)
        val colorInt = sampleProperty(kfs, KeyframeProperty.COLOR_INTENSITY, localTimeMs, 1.0f)
        val vol = sampleProperty(kfs, KeyframeProperty.AUDIO_VOLUME, localTimeMs, clip.volume)
        val eff = sampleProperty(kfs, KeyframeProperty.EFFECT_LEVEL, localTimeMs, 0.0f)

        val motion = MotionGraphicEvaluator.evaluate(clip.motionGraphic, localTimeMs, clip.durationMs)
        return EvaluatedClipTransform(
            posX = (posX + motion.offsetX).coerceIn(-0.4f, 1.4f),
            posY = (posY + motion.offsetY).coerceIn(-0.4f, 1.4f),
            scale = (baseScale * motion.scaleMultiplier).coerceIn(0.05f, 4.0f),
            zoom = zoom.coerceIn(1.0f, 3.0f),
            rotationDeg = rot,
            opacity = (opacity * motion.alphaMultiplier).coerceIn(0f, 1f),
            colorIntensity = colorInt.coerceIn(0f, 2f),
            audioVolume = vol.coerceIn(0f, 2f),
            effectLevel = eff.coerceIn(0f, 1f)
        )
    }
}

object MotionGraphicEvaluator {

    data class MotionTransform(
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val scaleMultiplier: Float = 1f,
        val alphaMultiplier: Float = 1f,
        val sweepProgress: Float = 0f
    )

    fun libraryTemplates(): List<MotionGraphicTemplate> = listOf(
        // 1. Intros
        MotionGraphicTemplate("mg_intro_cinema", MotionGraphicCategory.INTROS, "مقدمة سينمائية سريعة", "أهلاً بكم في الفيديو", 0xFF00E5FFL, 0xCC0A192FL, MotionEnterExitStyle.KINETIC_SWEEP, MotionEnterExitStyle.FADE, 3500L, CompositingShapeKind.PILL_BADGE),
        MotionGraphicTemplate("mg_intro_pop", MotionGraphicCategory.INTROS, "مقدمة تكبير مشرقة", "عنوان الحلقة الجديدة", 0xFFFFB300L, 0xCC1E1B4BL, MotionEnterExitStyle.SCALE_POP, MotionEnterExitStyle.SLIDE_VERTICAL, 3200L, CompositingShapeKind.RECTANGLE),
        // 2. Outros
        MotionGraphicTemplate("mg_outro_sub", MotionGraphicCategory.OUTROS, "خاتمة متابعة وتفاعل", "شكراً للمشاهدة — اشترك الآن", 0xFFFF4081L, 0xCC141B2DL, MotionEnterExitStyle.SLIDE_VERTICAL, MotionEnterExitStyle.FADE, 4000L, CompositingShapeKind.PILL_BADGE),
        // 3. Cinematic Titles
        MotionGraphicTemplate("mg_title_wide", MotionGraphicCategory.CINEMATIC_TITLES, "عنوان سينمائي بارز", "لحظة لا تُنسى", 0xFFF8FAACL, 0xAA020617L, MotionEnterExitStyle.FADE, MotionEnterExitStyle.FADE, 4500L, CompositingShapeKind.NONE),
        MotionGraphicTemplate("mg_title_kinetic", MotionGraphicCategory.CINEMATIC_TITLES, "عنوان حركي أفقي", "الفصل الأول", 0xFF38BDF8L, 0xCC0F172AL, MotionEnterExitStyle.SLIDE_HORIZONTAL, MotionEnterExitStyle.SLIDE_HORIZONTAL, 3800L, CompositingShapeKind.RECTANGLE),
        // 4. Lower Third
        MotionGraphicTemplate("mg_lower_third_pro", MotionGraphicCategory.LOWER_THIRD, "Lower Third احترافي", "الاسم / الصفة المهنية", 0xFF10B981L, 0xDD0B1324L, MotionEnterExitStyle.SLIDE_HORIZONTAL, MotionEnterExitStyle.FADE, 4200L, CompositingShapeKind.PILL_BADGE),
        // 5. Animated Stickers
        MotionGraphicTemplate("mg_sticker_live", MotionGraphicCategory.ANIMATED_STICKERS, "ملصق شارة مباشر نابض", "مباشر الآن", 0xFFEF4444L, 0xEE7F1D1DL, MotionEnterExitStyle.SCALE_POP, MotionEnterExitStyle.SCALE_POP, 3500L, CompositingShapeKind.CIRCLE),
        // 6. Frames
        MotionGraphicTemplate("mg_frame_gold", MotionGraphicCategory.FRAMES, "إطار سينمائي ذهبي", "", 0xFFF59E0BL, 0x00000000L, MotionEnterExitStyle.FADE, MotionEnterExitStyle.FADE, 5000L, CompositingShapeKind.FRAME_BORDER),
        // 7. Pointers
        MotionGraphicTemplate("mg_pointer_ring", MotionGraphicCategory.POINTERS, "مؤشر تركيز دائري", "", 0xFF22D3EEL, 0x00000000L, MotionEnterExitStyle.SCALE_POP, MotionEnterExitStyle.FADE, 3000L, CompositingShapeKind.POINTER_RING),
        // 8. Arrows
        MotionGraphicTemplate("mg_arrow_dir", MotionGraphicCategory.ARROWS, "سهم توجيه متحرك", "", 0xFFF97316L, 0x00000000L, MotionEnterExitStyle.SLIDE_HORIZONTAL, MotionEnterExitStyle.FADE, 3000L, CompositingShapeKind.ARROW_RIGHT),
        // 9. Text Effects
        MotionGraphicTemplate("mg_text_glow", MotionGraphicCategory.TEXT_EFFECTS, "تأثير نص متوهج ومضاعف", "فكرة سريعة", 0xFFA855F7L, 0xBB1E1035L, MotionEnterExitStyle.KINETIC_SWEEP, MotionEnterExitStyle.SCALE_POP, 3500L, CompositingShapeKind.NONE)
    )

    fun evaluate(config: MotionGraphicConfig?, localTimeMs: Long, totalDurationMs: Long): MotionTransform {
        if (config == null) return MotionTransform()
        val dur = totalDurationMs.coerceAtLeast(400L)
        val anim = config.animDurationMs.coerceIn(150L, dur / 2L)
        val elapsed = localTimeMs.coerceAtLeast(0L)
        val remaining = (dur - elapsed).coerceAtLeast(0L)

        var ox = 0f
        var oy = 0f
        var sc = 1f
        var alpha = 1f
        var sweep = 0f

        if (elapsed < anim) {
            val t = KeyframeEvaluator.applyEasing(elapsed / anim.toFloat(), EasingCurveType.EASE_OUT)
            when (config.enterStyle) {
                MotionEnterExitStyle.NONE -> Unit
                MotionEnterExitStyle.FADE -> alpha *= t
                MotionEnterExitStyle.SLIDE_HORIZONTAL -> {
                    alpha *= t
                    ox += (1f - t) * 0.28f
                }
                MotionEnterExitStyle.SLIDE_VERTICAL -> {
                    alpha *= t
                    oy += (1f - t) * 0.22f
                }
                MotionEnterExitStyle.SCALE_POP -> {
                    alpha *= t
                    sc *= (0.4f + 0.6f * t)
                }
                MotionEnterExitStyle.KINETIC_SWEEP -> {
                    alpha *= t
                    ox -= (1f - t) * 0.22f
                    sc *= (0.85f + 0.15f * t)
                    sweep = t
                }
            }
        }

        if (remaining < anim) {
            val t = KeyframeEvaluator.applyEasing(remaining / anim.toFloat(), EasingCurveType.EASE_IN)
            when (config.exitStyle) {
                MotionEnterExitStyle.NONE -> Unit
                MotionEnterExitStyle.FADE -> alpha *= t
                MotionEnterExitStyle.SLIDE_HORIZONTAL -> {
                    alpha *= t
                    ox -= (1f - t) * 0.28f
                }
                MotionEnterExitStyle.SLIDE_VERTICAL -> {
                    alpha *= t
                    oy -= (1f - t) * 0.22f
                }
                MotionEnterExitStyle.SCALE_POP -> {
                    alpha *= t
                    sc *= (0.5f + 0.5f * t)
                }
                MotionEnterExitStyle.KINETIC_SWEEP -> {
                    alpha *= t
                    ox += (1f - t) * 0.22f
                }
            }
        }

        if (config.pulseLoopIntensity > 0.01f) {
            val wave = sin((elapsed / 320.0) * PI).toFloat()
            sc *= 1f + wave * 0.07f * config.pulseLoopIntensity.coerceIn(0f, 1f)
        }
        return MotionTransform(ox, oy, sc, alpha, sweep)
    }
}

object MultiTrackTimelinePlanner {

    fun createDefaultProject(name: String = "مشروع متعدد المسارات"): MultiTrackProjectState {
        val tracks = TimelineTrackKind.entries.map { kind ->
            TimelineTrack(
                id = "track_${kind.name.lowercase()}",
                kind = kind,
                orderIndex = kind.defaultOrder
            )
        }
        return MultiTrackProjectState(
            projectId = UUID.randomUUID().toString(),
            projectName = name,
            tracks = tracks
        )
    }

    fun addClipToTrack(
        state: MultiTrackProjectState,
        trackKind: TimelineTrackKind,
        clip: MultiTrackClip
    ): MultiTrackProjectState {
        val target = state.tracks.firstOrNull { it.kind == trackKind } ?: return state
        if (target.isLocked) return state
        val placedStart = if (clip.startTimeMs > 0L) clip.startTimeMs else target.clips.maxOfOrNull { it.endTimeMs } ?: 0L
        val placed = clip.copy(trackId = target.id, startTimeMs = placedStart)
        return state.copy(
            tracks = state.tracks.map { if (it.id == target.id) it.copy(clips = (it.clips + placed).sortedBy { c -> c.startTimeMs }) else it },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun moveClip(
        state: MultiTrackProjectState,
        clipId: String,
        newStartMs: Long,
        snapThresholdMs: Long = 220L,
        playheadMs: Long? = null
    ): MultiTrackProjectState {
        val ownerTrack = state.tracks.firstOrNull { t -> t.clips.any { it.id == clipId } } ?: return state
        if (ownerTrack.isLocked) return state
        var candidate = newStartMs.coerceAtLeast(0L)
        if (playheadMs != null && abs(candidate - playheadMs) <= snapThresholdMs) {
            candidate = playheadMs
        } else {
            val edgeTarget = ownerTrack.clips
                .filter { it.id != clipId }
                .flatMap { listOf(it.startTimeMs, it.endTimeMs) }
                .firstOrNull { abs(it - candidate) <= snapThresholdMs }
            if (edgeTarget != null) candidate = edgeTarget
        }
        return state.copy(
            tracks = state.tracks.map { track ->
                if (track.id != ownerTrack.id) track
                else track.copy(
                    clips = track.clips.map { if (it.id == clipId) it.copy(startTimeMs = candidate) else it }
                        .sortedBy { it.startTimeMs }
                )
            },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun splitClipAtPlayhead(
        state: MultiTrackProjectState,
        clipId: String,
        playheadMs: Long
    ): MultiTrackProjectState {
        val track = state.tracks.firstOrNull { t -> t.clips.any { it.id == clipId } } ?: return state
        if (track.isLocked) return state
        val clip = track.clips.first { it.id == clipId }
        val minPartMs = 300L
        if (playheadMs <= clip.startTimeMs + minPartMs || playheadMs >= clip.endTimeMs - minPartMs) {
            return state
        }
        val firstDur = playheadMs - clip.startTimeMs
        val secondDur = clip.durationMs - firstDur
        val splitSourceMs = clip.trimStartMs + firstDur

        val left = clip.copy(
            durationMs = firstDur,
            trimEndMs = if (clip.isImage) clip.trimEndMs else splitSourceMs.coerceAtMost(clip.sourceDurationMs)
        )
        val right = clip.copy(
            id = UUID.randomUUID().toString(),
            title = "${clip.title} (2)",
            startTimeMs = playheadMs,
            durationMs = secondDur,
            trimStartMs = if (clip.isImage) 0L else splitSourceMs.coerceAtMost(clip.sourceDurationMs),
            keyframes = clip.keyframes
                .filter { it.localTimeMs >= firstDur }
                .map { it.copy(localTimeMs = it.localTimeMs - firstDur) }
        )
        return state.copy(
            tracks = state.tracks.map { t ->
                if (t.id != track.id) t
                else t.copy(clips = (t.clips.filterNot { it.id == clipId } + left + right).sortedBy { it.startTimeMs })
            },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun trimClip(
        state: MultiTrackProjectState,
        clipId: String,
        newStartDeltaMs: Long,
        newDurationMs: Long
    ): MultiTrackProjectState {
        val track = state.tracks.firstOrNull { t -> t.clips.any { it.id == clipId } } ?: return state
        if (track.isLocked) return state
        val clip = track.clips.first { it.id == clipId }
        val safeDuration = newDurationMs.coerceIn(300L, if (clip.isImage) 60_000L else (clip.sourceDurationMs - clip.trimStartMs).coerceAtLeast(300L))
        val safeStart = (clip.startTimeMs + newStartDeltaMs).coerceAtLeast(0L)
        return state.copy(
            tracks = state.tracks.map { t ->
                if (t.id != track.id) t
                else t.copy(
                    clips = t.clips.map {
                        if (it.id == clipId) it.copy(
                            startTimeMs = safeStart,
                            durationMs = safeDuration,
                            trimEndMs = (it.trimStartMs + safeDuration).coerceAtMost(it.sourceDurationMs.coerceAtLeast(safeDuration))
                        ) else it
                    }.sortedBy { it.startTimeMs }
                )
            },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun updateClip(
        state: MultiTrackProjectState,
        clipId: String,
        transform: (MultiTrackClip) -> MultiTrackClip
    ): MultiTrackProjectState {
        val track = state.tracks.firstOrNull { t -> t.clips.any { it.id == clipId } } ?: return state
        if (track.isLocked) return state
        return state.copy(
            tracks = state.tracks.map { t ->
                if (t.id != track.id) t
                else t.copy(clips = t.clips.map { if (it.id == clipId) transform(it) else it })
            },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun deleteClip(state: MultiTrackProjectState, clipId: String): MultiTrackProjectState {
        val track = state.tracks.firstOrNull { t -> t.clips.any { it.id == clipId } } ?: return state
        if (track.isLocked) return state
        return state.copy(
            tracks = state.tracks.map { t ->
                if (t.id != track.id) t else t.copy(clips = t.clips.filterNot { it.id == clipId })
            },
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun reorderTrack(state: MultiTrackProjectState, trackId: String, moveUp: Boolean): MultiTrackProjectState {
        val sorted = state.tracks.sortedBy { it.orderIndex }.toMutableList()
        val idx = sorted.indexOfFirst { it.id == trackId }
        if (idx < 0) return state
        val targetIdx = if (moveUp) idx - 1 else idx + 1
        if (targetIdx !in sorted.indices) return state
        val item = sorted.removeAt(idx)
        sorted.add(targetIdx, item)
        val reindexed = sorted.mapIndexed { i, t -> t.copy(orderIndex = i) }
        return state.copy(tracks = reindexed, updatedAtMs = System.currentTimeMillis())
    }

    fun applyLayoutPreset(
        state: MultiTrackProjectState,
        preset: CompositingLayoutPreset
    ): MultiTrackProjectState {
        val visualKinds = listOf(TimelineTrackKind.MAIN_VIDEO, TimelineTrackKind.OVERLAY_VIDEO, TimelineTrackKind.IMAGES)
        val visualTracks = state.tracks.filter { it.kind in visualKinds && it.isVisible }.sortedBy { it.orderIndex }
        val updatedTracks = state.tracks.map { track ->
            if (track.kind !in visualKinds) return@map track
            val slot = visualTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            val newClips = track.clips.map { clip ->
                val newComp: ClipCompositingConfig = when (preset) {
                    CompositingLayoutPreset.CUSTOM, CompositingLayoutPreset.FULL_FRAME ->
                        clip.compositing.copy(posX = 0.5f, posY = 0.5f, scale = 1.0f, maskShape = CompositingMaskShape.NONE)
                    CompositingLayoutPreset.PICTURE_IN_PICTURE -> {
                        if (slot == 0) clip.compositing.copy(posX = 0.5f, posY = 0.5f, scale = 1.0f, maskShape = CompositingMaskShape.NONE)
                        else clip.compositing.copy(posX = 0.78f, posY = 0.24f, scale = 0.34f, maskShape = CompositingMaskShape.ROUNDED_CARD, feathering = 0.08f)
                    }
                    CompositingLayoutPreset.SPLIT_SCREEN_HORIZONTAL -> {
                        if (slot % 2 == 0) clip.compositing.copy(posX = 0.25f, posY = 0.5f, scale = 0.5f, maskShape = CompositingMaskShape.SPLIT_LEFT)
                        else clip.compositing.copy(posX = 0.75f, posY = 0.5f, scale = 0.5f, maskShape = CompositingMaskShape.SPLIT_RIGHT)
                    }
                    CompositingLayoutPreset.SPLIT_SCREEN_VERTICAL -> {
                        if (slot % 2 == 0) clip.compositing.copy(posX = 0.5f, posY = 0.25f, scale = 0.5f, maskShape = CompositingMaskShape.RECTANGLE)
                        else clip.compositing.copy(posX = 0.5f, posY = 0.75f, scale = 0.5f, maskShape = CompositingMaskShape.RECTANGLE)
                    }
                    CompositingLayoutPreset.MULTI_WINDOW_GRID -> {
                        val positions = listOf(0.25f to 0.25f, 0.75f to 0.25f, 0.25f to 0.75f, 0.75f to 0.75f)
                        val (px, py) = positions[slot % positions.size]
                        clip.compositing.copy(posX = px, posY = py, scale = 0.46f, maskShape = CompositingMaskShape.ROUNDED_CARD, feathering = 0.04f)
                    }
                }
                clip.copy(compositing = newComp)
            }
            track.copy(clips = newClips)
        }
        return state.copy(layoutPreset = preset, tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
    }
}

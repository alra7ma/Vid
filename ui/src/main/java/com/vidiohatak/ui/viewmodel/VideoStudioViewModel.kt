package com.vidiohatak.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.MultiTrimRange
import com.vidiohatak.domain.ProjectType
import com.vidiohatak.domain.SplitMode
import com.vidiohatak.domain.StudioTimelineClip
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.domain.TimelineAudioTrack
import com.vidiohatak.domain.VideoSpeedConfig
import com.vidiohatak.domain.VideoStudioProjectState
import com.vidiohatak.domain.VideoTransformConfig
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.domain.VideoVisualEffectsConfig
import com.vidiohatak.domain.WatermarkConfig
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.videoeditor.StudioHistoryStack
import com.vidiohatak.videoeditor.VideoBatchCutProcessor
import com.vidiohatak.videoeditor.VideoReverseAndFreezeProcessor
import com.vidiohatak.videoeditor.VideoStudioEngine
import com.vidiohatak.videoeditor.VoiceoverRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class StudioExportState(
    val isProcessing: Boolean = false,
    val label: String = "",
    val progress: Float = 0f,
    val lastExportedFiles: List<File> = emptyList()
)

@OptIn(UnstableApi::class)
class VideoStudioViewModel(
    private val appContext: Context,
    private val mediaInspector: MediaInspector,
    private val storageManager: StorageWorkspaceManager,
    private val projectManager: ProjectManager,
    private val batchCutProcessor: VideoBatchCutProcessor,
    private val reverseAndFreezeProcessor: VideoReverseAndFreezeProcessor,
    private val studioEngine: VideoStudioEngine,
    private val voiceoverRecorder: VoiceoverRecorder
) : ViewModel() {

    private val historyStack = StudioHistoryStack()
    private var loadedInitialUri: String? = null
    private var activeJob: Job? = null

    private val _project = MutableStateFlow(historyStack.currentState)
    val project: StateFlow<VideoStudioProjectState> = _project.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    private val _multiTrimRanges = MutableStateFlow<List<MultiTrimRange>>(emptyList())
    val multiTrimRanges: StateFlow<List<MultiTrimRange>> = _multiTrimRanges.asStateFlow()

    private val _exportState = MutableStateFlow(StudioExportState())
    val exportState: StateFlow<StudioExportState> = _exportState.asStateFlow()

    private val _isRecordingVoiceover = MutableStateFlow(false)
    val isRecordingVoiceover: StateFlow<Boolean> = _isRecordingVoiceover.asStateFlow()

    private val _previewRevision = MutableStateFlow(0)
    val previewRevision: StateFlow<Int> = _previewRevision.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        _exportState.value = StudioExportState()
        _events.tryEmit("حدث خطأ أثناء العملية: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}")
    }

    private fun launchSafely(
        resetExportOnFinish: Boolean = false,
        block: suspend CoroutineScope.() -> Unit
    ): Job = viewModelScope.launch(exceptionHandler) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            _events.tryEmit("تعذر تنفيذ العملية: ${t.localizedMessage ?: t.javaClass.simpleName}")
        } finally {
            if (resetExportOnFinish) {
                _exportState.value = StudioExportState()
            }
        }
    }

    fun loadInitialUriIfNeeded(uriStr: String?) {
        if (uriStr.isNullOrBlank() || uriStr == loadedInitialUri) return
        loadedInitialUri = uriStr
        addMediaUris(listOf(Uri.parse(uriStr)))
    }

    fun selectClip(clipId: String) {
        _selectedClipId.value = clipId
        syncMultiTrimDefaultsForClip(clipId)
    }

    fun updateProjectName(name: String) {
        commitChange(recordHistory = false) { it.copy(projectName = name) }
    }

    fun undo() {
        historyStack.undo()?.let { restored ->
            _project.value = restored
            refreshUndoFlags()
            ensureValidSelection()
            bumpPreview()
        }
    }

    fun redo() {
        historyStack.redo()?.let { restored ->
            _project.value = restored
            refreshUndoFlags()
            ensureValidSelection()
            bumpPreview()
        }
    }

    fun addMediaUris(
        uris: List<Uri>,
        insertAtStart: Boolean = false,
        isIntroOrOutro: Boolean = false
    ) {
        if (uris.isEmpty()) return
        launchSafely {
            val newClips = mutableListOf<StudioTimelineClip>()
            for (uri in uris) {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val clip = buildClipFromUri(uri, isIntroOrOutro)
                if (clip != null) newClips.add(clip)
            }
            if (newClips.isEmpty()) {
                _events.tryEmit("تعذر قراءة الملفات المختارة.")
                return@launchSafely
            }
            commitChange { state ->
                val updated = if (insertAtStart) newClips + state.clips else state.clips + newClips
                state.copy(clips = updated)
            }
            val firstId = newClips.first().id
            if (_selectedClipId.value == null || newClips.size == 1) {
                _selectedClipId.value = firstId
                syncMultiTrimDefaultsForClip(firstId)
            }
            _events.tryEmit("تمت إضافة ${newClips.size} عنصر إلى الخط الزمني")
        }
    }

    private suspend fun buildClipFromUri(uri: Uri, isIntroOrOutro: Boolean): StudioTimelineClip? =
        withContext(Dispatchers.IO) {
            val mime = runCatching { appContext.contentResolver.getType(uri) }.getOrNull().orEmpty()
            val pathLower = uri.toString().lowercase()
            val isImage = mime.startsWith("image/") ||
                pathLower.endsWith(".png") || pathLower.endsWith(".jpg") ||
                pathLower.endsWith(".jpeg") || pathLower.endsWith(".webp")
            val displayName = storageManager.resolveDisplayName(uri)
                ?: if (isImage) "صورة_${System.currentTimeMillis() % 10000}" else "فيديو_${System.currentTimeMillis() % 10000}"

            if (isImage) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, bounds)
                    }
                }
                val w = bounds.outWidth.takeIf { it > 0 } ?: 1280
                val h = bounds.outHeight.takeIf { it > 0 } ?: 720
                StudioTimelineClip(
                    id = UUID.randomUUID().toString(),
                    sourceUri = uri.toString(),
                    title = displayName,
                    isImage = true,
                    sourceDurationMs = 3000L,
                    trimStartMs = 0L,
                    trimEndMs = 3000L,
                    width = w,
                    height = h,
                    fps = 30f,
                    hasAudio = false,
                    isIntroOrOutro = isIntroOrOutro
                )
            } else {
                when (val report = mediaInspector.inspectMedia(uri)) {
                    is AppResult.Success -> {
                        val r = report.data
                        val dur = r.durationMs.coerceAtLeast(500L)
                        StudioTimelineClip(
                            id = UUID.randomUUID().toString(),
                            sourceUri = uri.toString(),
                            title = displayName,
                            isImage = false,
                            sourceDurationMs = dur,
                            trimStartMs = 0L,
                            trimEndMs = dur,
                            width = r.width,
                            height = r.height,
                            fps = r.frameRate ?: 30f,
                            hasAudio = r.audioMime != null,
                            isIntroOrOutro = isIntroOrOutro
                        )
                    }
                    is AppResult.Error -> null
                }
            }
        }

    fun moveClip(clipId: String, delta: Int) {
        commitChange { state ->
            val list = state.clips.toMutableList()
            val idx = list.indexOfFirst { it.id == clipId }
            val target = idx + delta
            if (idx !in list.indices || target !in list.indices) return@commitChange state
            val moved = list.removeAt(idx)
            list.add(target, moved)
            state.copy(clips = list)
        }
    }

    fun duplicateClip(clipId: String) {
        commitChange { state ->
            val idx = state.clips.indexOfFirst { it.id == clipId }
            if (idx < 0) return@commitChange state
            val original = state.clips[idx]
            val copy = original.copy(
                id = UUID.randomUUID().toString(),
                title = "${original.title} (نسخة)"
            )
            val list = state.clips.toMutableList().apply { add(idx + 1, copy) }
            state.copy(clips = list)
        }
        _events.tryEmit("تم تكرار المقطع")
    }

    fun deleteClip(clipId: String) {
        commitChange { state ->
            state.copy(clips = state.clips.filterNot { it.id == clipId })
        }
        ensureValidSelection()
    }

    fun splitActiveClipAt(localOffsetMs: Long) {
        val clipId = _selectedClipId.value ?: return
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        if (clip.isImage) {
            val half = clip.outputDurationMs / 2L
            if (half < 400L) return
            commitChange { state ->
                val idx = state.clips.indexOfFirst { it.id == clipId }
                if (idx < 0) return@commitChange state
                val first = clip.copy(id = UUID.randomUUID().toString(), sourceDurationMs = half, trimEndMs = half)
                val second = clip.copy(id = UUID.randomUUID().toString(), sourceDurationMs = half, trimEndMs = half, title = "${clip.title} (2)")
                val list = state.clips.toMutableList().apply {
                    removeAt(idx)
                    add(idx, second)
                    add(idx, first)
                }
                state.copy(clips = list)
            }
            ensureValidSelection()
            return
        }

        val span = clip.trimmedSourceDurationMs
        if (span < 600L) {
            _events.tryEmit("مدة المقطع قصيرة جداً للتقسيم.")
            return
        }
        val cutAbsMs = (clip.trimStartMs + localOffsetMs).coerceIn(clip.trimStartMs + 250L, clip.trimEndMs - 250L)
        commitChange { state ->
            val idx = state.clips.indexOfFirst { it.id == clipId }
            if (idx < 0) return@commitChange state
            val first = clip.copy(
                id = UUID.randomUUID().toString(),
                trimEndMs = cutAbsMs,
                transitionOut = VideoTransitionType.NONE
            )
            val second = clip.copy(
                id = UUID.randomUUID().toString(),
                title = "${clip.title} (جزء 2)",
                trimStartMs = cutAbsMs,
                transitionIn = VideoTransitionType.NONE
            )
            val list = state.clips.toMutableList().apply {
                removeAt(idx)
                add(idx, second)
                add(idx, first)
            }
            state.copy(clips = list)
        }
        ensureValidSelection()
        _events.tryEmit("تم تقسيم المقطع عند ${Formatters.formatDuration(cutAbsMs)}")
    }

    fun insertIntroOrOutroCard(
        isIntro: Boolean,
        title: String,
        subtitle: String,
        durationMs: Long,
        bgArgb: Int
    ) {
        launchSafely {
            when (val res = reverseAndFreezeProcessor.renderIntroOutroCard(title, subtitle, bgArgb)) {
                is AppResult.Success -> {
                    val clip = StudioTimelineClip(
                        id = UUID.randomUUID().toString(),
                        sourceUri = Uri.fromFile(res.data).toString(),
                        title = if (isIntro) "مقدمة: $title" else "خاتمة: $title",
                        isImage = true,
                        sourceDurationMs = durationMs.coerceIn(1000L, 12_000L),
                        trimStartMs = 0L,
                        trimEndMs = durationMs.coerceIn(1000L, 12_000L),
                        width = 1280,
                        height = 720,
                        fps = 30f,
                        hasAudio = false,
                        transitionIn = if (isIntro) VideoTransitionType.FADE_IN else VideoTransitionType.SMOOTH_TRANSITION,
                        transitionOut = if (!isIntro) VideoTransitionType.FADE_OUT else VideoTransitionType.NONE,
                        isIntroOrOutro = true
                    )
                    commitChange { state ->
                        val updated = if (isIntro) listOf(clip) + state.clips else state.clips + clip
                        state.copy(clips = updated)
                    }
                    _selectedClipId.value = clip.id
                    _events.tryEmit(if (isIntro) "تمت إضافة المقدمة" else "تمت إضافة الخاتمة")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun insertFreezeFrameAt(localOffsetMs: Long, freezeDurationMs: Long = 2000L) {
        val clipId = _selectedClipId.value ?: return
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        if (clip.isImage) {
            _events.tryEmit("تجميد الإطار متاح لمقاطع الفيديو فقط.")
            return
        }
        val absAtMs = (clip.trimStartMs + localOffsetMs).coerceIn(clip.trimStartMs + 100L, clip.trimEndMs - 100L)
        launchSafely {
            when (val res = reverseAndFreezeProcessor.extractFreezeFrameImage(Uri.parse(clip.sourceUri), absAtMs)) {
                is AppResult.Success -> {
                    val safeFreezeDur = freezeDurationMs.coerceIn(500L, 8000L)
                    val freezeClip = StudioTimelineClip(
                        id = UUID.randomUUID().toString(),
                        sourceUri = Uri.fromFile(res.data).toString(),
                        title = "إطار مجمد (${Formatters.formatDuration(absAtMs)})",
                        isImage = true,
                        sourceDurationMs = safeFreezeDur,
                        trimStartMs = 0L,
                        trimEndMs = safeFreezeDur,
                        width = clip.width.takeIf { it > 0 } ?: 1280,
                        height = clip.height.takeIf { it > 0 } ?: 720,
                        fps = clip.fps,
                        hasAudio = false
                    )
                    commitChange { state ->
                        val idx = state.clips.indexOfFirst { it.id == clipId }
                        if (idx < 0) return@commitChange state
                        val list = state.clips.toMutableList()
                        list.removeAt(idx)
                        val before = clip.copy(id = UUID.randomUUID().toString(), trimEndMs = absAtMs)
                        val after = clip.copy(id = UUID.randomUUID().toString(), title = "${clip.title} (تكملة)", trimStartMs = absAtMs)
                        if (before.trimmedSourceDurationMs >= 250L) list.add(idx, before)
                        list.add(if (before.trimmedSourceDurationMs >= 250L) idx + 1 else idx, freezeClip)
                        if (after.trimmedSourceDurationMs >= 250L) {
                            list.add(if (before.trimmedSourceDurationMs >= 250L) idx + 2 else idx + 1, after)
                        }
                        state.copy(clips = list)
                    }
                    _selectedClipId.value = freezeClip.id
                    _events.tryEmit("تم إدراج إطار مجمد (Freeze Frame)")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun reverseSelectedClip() {
        val clipId = _selectedClipId.value ?: return
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        if (clip.isImage) {
            _events.tryEmit("عكس الفيديو متاح لمقاطع الفيديو فقط.")
            return
        }
        activeJob?.cancel()
        activeJob = launchSafely {
            _exportState.value = StudioExportState(isProcessing = true, label = "جارٍ عكس الفيديو...", progress = 0f)
            try {
                when (
                    val res = reverseAndFreezeProcessor.reverseVideoSegment(
                        sourceUri = Uri.parse(clip.sourceUri),
                        startMs = clip.trimStartMs,
                        endMs = clip.trimEndMs
                    ) { p -> _exportState.value = _exportState.value.copy(progress = p) }
                ) {
                    is AppResult.Success -> {
                        val reversedReport = mediaInspector.inspectMedia(Uri.fromFile(res.data))
                        val dur = (reversedReport as? AppResult.Success)?.data?.durationMs?.coerceAtLeast(500L)
                            ?: clip.trimmedSourceDurationMs
                        val reversedClip = clip.copy(
                            id = UUID.randomUUID().toString(),
                            sourceUri = Uri.fromFile(res.data).toString(),
                            title = "${clip.title} (معكوس)",
                            sourceDurationMs = dur,
                            trimStartMs = 0L,
                            trimEndMs = dur,
                            hasAudio = false,
                            speedConfig = clip.speedConfig.copy(isReversed = true)
                        )
                        commitChange { state ->
                            state.copy(clips = state.clips.map { if (it.id == clipId) reversedClip else it })
                        }
                        _selectedClipId.value = reversedClip.id
                        _exportState.value = StudioExportState()
                        _events.tryEmit("تم إنشاء المقطع المعكوس وإضافته للخط الزمني")
                    }
                    is AppResult.Error -> {
                        _exportState.value = StudioExportState()
                        _events.tryEmit(res.message)
                    }
                }
            } catch (_: CancellationException) {
                _exportState.value = StudioExportState()
            } catch (t: Throwable) {
                _exportState.value = StudioExportState()
                _events.tryEmit("تعذر عكس الفيديو: ${t.localizedMessage ?: t.javaClass.simpleName}")
            }
        }
    }

    fun updateClipTrim(clipId: String, startMs: Long, endMs: Long, recordHistory: Boolean = true) {
        commitChange(recordHistory = recordHistory) { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id != clipId) clip
                    else if (clip.isImage) {
                        val dur = (endMs - startMs).coerceIn(500L, 60_000L)
                        clip.copy(sourceDurationMs = dur, trimStartMs = 0L, trimEndMs = dur)
                    } else {
                        val safeStart = startMs.coerceIn(0L, (clip.sourceDurationMs - 250L).coerceAtLeast(0L))
                        val safeEnd = endMs.coerceIn(safeStart + 250L, clip.sourceDurationMs.coerceAtLeast(safeStart + 250L))
                        clip.copy(trimStartMs = safeStart, trimEndMs = safeEnd)
                    }
                }
            )
        }
    }

    fun updateClipTransition(
        clipId: String,
        inType: VideoTransitionType,
        inDurationMs: Long,
        outType: VideoTransitionType,
        outDurationMs: Long
    ) {
        commitChange { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == clipId) {
                        clip.copy(
                            transitionIn = inType,
                            transitionInDurationMs = inDurationMs.coerceIn(200L, 3000L),
                            transitionOut = outType,
                            transitionOutDurationMs = outDurationMs.coerceIn(200L, 3000L)
                        )
                    } else clip
                }
            )
        }
    }

    fun updateClipSpeed(clipId: String, speedConfig: VideoSpeedConfig) {
        commitChange { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == clipId) clip.copy(speedConfig = speedConfig) else clip
                }
            )
        }
    }

    fun updateTransform(updater: (VideoTransformConfig) -> VideoTransformConfig) {
        commitChange { state -> state.copy(transform = updater(state.transform)) }
    }

    fun updateVisualEffects(updater: (VideoVisualEffectsConfig) -> VideoVisualEffectsConfig) {
        commitChange { state -> state.copy(visualEffects = updater(state.visualEffects)) }
    }

    fun upsertTextOverlay(item: TextOverlayItem) {
        commitChange { state ->
            val exists = state.textOverlays.any { it.id == item.id }
            val updated = if (exists) {
                state.textOverlays.map { if (it.id == item.id) item else it }
            } else {
                state.textOverlays + item
            }
            state.copy(textOverlays = updated)
        }
    }

    fun deleteTextOverlay(id: String) {
        commitChange { state ->
            state.copy(textOverlays = state.textOverlays.filterNot { it.id == id })
        }
    }

    fun updateWatermark(updater: (WatermarkConfig) -> WatermarkConfig) {
        commitChange { state -> state.copy(watermark = updater(state.watermark)) }
    }

    fun updateAudio(updater: (TimelineAudioTrack) -> TimelineAudioTrack) {
        commitChange { state -> state.copy(audio = updater(state.audio)) }
    }

    fun addMultiTrimRange(startMs: Long, endMs: Long) {
        if (endMs <= startMs + 200L) return
        val current = _multiTrimRanges.value
        _multiTrimRanges.value = current + MultiTrimRange(
            id = UUID.randomUUID().toString(),
            label = "مقطع ${current.size + 1}",
            startMs = startMs,
            endMs = endMs
        )
    }

    fun removeMultiTrimRange(id: String) {
        _multiTrimRanges.value = _multiTrimRanges.value.filterNot { it.id == id }
    }

    fun exportMultiTrimBatch() {
        val clip = selectedClipOrFirst() ?: return
        if (clip.isImage) {
            _events.tryEmit("القص المتعدد يعمل على مقاطع الفيديو.")
            return
        }
        val ranges = _multiTrimRanges.value
        if (ranges.isEmpty()) {
            _events.tryEmit("أضف جزءاً واحداً على الأقل للقائمة.")
            return
        }
        runBatchExport("جارٍ تصدير القص المتعدد...", clip.sourceUri) { onProgress ->
            batchCutProcessor.multiTrimBatch(
                sourceUri = Uri.parse(clip.sourceUri),
                ranges = ranges,
                prefix = "multitrim"
            ) { done, total, cur -> onProgress(((done + cur) / total.toFloat()).coerceIn(0f, 1f)) }
        }
    }

    fun exportSplitVideo(
        mode: SplitMode,
        splitPointMs: Long,
        segmentDurationMs: Long,
        partCount: Int,
        customTimestampsRaw: String
    ) {
        val clip = selectedClipOrFirst() ?: return
        if (clip.isImage) {
            _events.tryEmit("تقسيم الفيديو يعمل على مقاطع الفيديو.")
            return
        }
        runBatchExport("جارٍ تقسيم الفيديو...", clip.sourceUri) { onProgress ->
            batchCutProcessor.splitVideo(
                sourceUri = Uri.parse(clip.sourceUri),
                totalDurationMs = clip.sourceDurationMs,
                mode = mode,
                splitPointMs = splitPointMs,
                segmentDurationMs = segmentDurationMs,
                partCount = partCount,
                customTimestampsRaw = customTimestampsRaw
            ) { done, total, cur -> onProgress(((done + cur) / total.toFloat()).coerceIn(0f, 1f)) }
        }
    }

    private fun runBatchExport(
        label: String,
        sourceUriStr: String,
        block: suspend (onProgress: (Float) -> Unit) -> AppResult<List<File>>
    ) {
        activeJob?.cancel()
        activeJob = launchSafely {
            _exportState.value = StudioExportState(isProcessing = true, label = label, progress = 0f)
            try {
                when (val res = block { p -> _exportState.value = _exportState.value.copy(progress = p) }) {
                    is AppResult.Success -> {
                        val firstUri = res.data.firstOrNull()?.let { Uri.fromFile(it).toString() }
                        projectManager.createProject(
                            name = "${_project.value.projectName} (${res.data.size} مقاطع)",
                            type = ProjectType.VIDEO,
                            sourceUri = sourceUriStr,
                            outputUri = firstUri,
                            notes = "تصدير متعدد (${res.data.size} ملفات MP4)"
                        )
                        _exportState.value = StudioExportState(lastExportedFiles = res.data)
                        _events.tryEmit("تم تصدير ${res.data.size} ملفات MP4 بنجاح")
                    }
                    is AppResult.Error -> {
                        _exportState.value = StudioExportState()
                        _events.tryEmit(res.message)
                    }
                }
            } catch (_: CancellationException) {
                _exportState.value = StudioExportState()
            } catch (t: Throwable) {
                _exportState.value = StudioExportState()
                _events.tryEmit("تعذر إتمام التصدير المتعدد: ${t.localizedMessage ?: t.javaClass.simpleName}")
            }
        }
    }

    fun exportFullProject(mergeOnly: Boolean = false) {
        val state = _project.value
        if (state.clips.isEmpty()) {
            _events.tryEmit("أضف فيديو أو صورة للخط الزمني أولاً.")
            return
        }
        if (mergeOnly && state.clips.size < 2) {
            _events.tryEmit("الدمج يتطلب فيديوهين أو أكثر في الخط الزمني.")
            return
        }
        activeJob?.cancel()
        activeJob = launchSafely {
            val label = if (mergeOnly) "جارٍ دمج المقاطع وتوحيد الأبعاد والصوت..." else "جارٍ تصدير الفيديو النهائي..."
            _exportState.value = StudioExportState(isProcessing = true, label = label, progress = 0f)
            try {
                val res = if (mergeOnly) {
                    studioEngine.mergeClips(state.clips) { p ->
                        _exportState.value = _exportState.value.copy(progress = p)
                    }
                } else {
                    studioEngine.exportProject(state) { p ->
                        _exportState.value = _exportState.value.copy(progress = p)
                    }
                }
                when (res) {
                    is AppResult.Success -> {
                        projectManager.createProject(
                            name = state.projectName.ifBlank { if (mergeOnly) "فيديو مدمج" else "مشروع استوديو" },
                            type = ProjectType.VIDEO,
                            sourceUri = state.clips.firstOrNull()?.sourceUri,
                            outputUri = Uri.fromFile(res.data).toString(),
                            notes = "تصدير استوديو (${state.clips.size} مقاطع، ${Formatters.formatDuration(state.totalDurationMs)})"
                        )
                        _exportState.value = StudioExportState(lastExportedFiles = listOf(res.data))
                        _events.tryEmit("تم التصدير بنجاح: ${res.data.name}")
                    }
                    is AppResult.Error -> {
                        _exportState.value = StudioExportState()
                        _events.tryEmit(res.message)
                    }
                }
            } catch (_: CancellationException) {
                _exportState.value = StudioExportState()
            } catch (t: Throwable) {
                _exportState.value = StudioExportState()
                _events.tryEmit("تعذر تصدير الفيديو: ${t.localizedMessage ?: t.javaClass.simpleName}")
            }
        }
    }

    fun cancelActiveExport() {
        activeJob?.cancel()
        activeJob = null
        _exportState.value = StudioExportState()
        _events.tryEmit("تم إلغاء العملية")
    }

    fun toggleVoiceoverRecording() {
        if (_isRecordingVoiceover.value) {
            when (val res = voiceoverRecorder.stopRecording()) {
                is AppResult.Success -> {
                    _isRecordingVoiceover.value = false
                    updateAudio {
                        it.copy(
                            voiceoverUri = Uri.fromFile(res.data).toString(),
                            voiceoverTitle = "تسجيل صوتي (${res.data.name})"
                        )
                    }
                    _events.tryEmit("تم حفظ التعليق الصوتي وإضافته للخط الزمني")
                }
                is AppResult.Error -> {
                    _isRecordingVoiceover.value = false
                    _events.tryEmit(res.message)
                }
            }
        } else {
            when (val res = voiceoverRecorder.startRecording()) {
                is AppResult.Success -> {
                    _isRecordingVoiceover.value = true
                    _events.tryEmit("بدأ تسجيل التعليق الصوتي...")
                }
                is AppResult.Error -> _events.tryEmit(res.message)
            }
        }
    }

    fun buildPreviewComposition(): Composition? {
        val state = _project.value
        if (state.clips.isEmpty()) return null
        return runCatching { studioEngine.buildComposition(state) }.getOrNull()
    }

    fun selectedClipOrFirst(): StudioTimelineClip? {
        val clips = _project.value.clips
        return clips.firstOrNull { it.id == _selectedClipId.value } ?: clips.firstOrNull()
    }

    private fun syncMultiTrimDefaultsForClip(clipId: String) {
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        if (_multiTrimRanges.value.isEmpty() && clip.sourceDurationMs >= 1000L) {
            _multiTrimRanges.value = listOf(
                MultiTrimRange("init_1", "مقطع 1", 0L, (clip.sourceDurationMs / 2L).coerceAtLeast(500L))
            )
        }
    }

    private fun commitChange(
        recordHistory: Boolean = true,
        transform: (VideoStudioProjectState) -> VideoStudioProjectState
    ) {
        val next = transform(_project.value)
        if (next == _project.value) return
        if (recordHistory) {
            historyStack.commit(next)
        } else {
            historyStack.replaceCurrent(next)
        }
        refreshUndoFlags()
        _project.value = next
        bumpPreview()
    }

    private fun ensureValidSelection() {
        val clips = _project.value.clips
        if (clips.none { it.id == _selectedClipId.value }) {
            _selectedClipId.value = clips.firstOrNull()?.id
        }
    }

    private fun refreshUndoFlags() {
        _canUndo.value = historyStack.canUndo
        _canRedo.value = historyStack.canRedo
    }

    private fun bumpPreview() {
        _previewRevision.value = _previewRevision.value + 1
    }

    override fun onCleared() {
        super.onCleared()
        voiceoverRecorder.release()
    }
}

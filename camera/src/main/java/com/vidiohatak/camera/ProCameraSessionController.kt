package com.vidiohatak.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.util.Range
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.CameraLensOption
import com.vidiohatak.domain.CameraResolutionPreset
import com.vidiohatak.domain.CameraStabilizationOption
import com.vidiohatak.domain.ProCameraSettings
import com.vidiohatak.storage.StorageWorkspaceManager
import java.io.File
import java.util.concurrent.TimeUnit

class ProCameraSessionController(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var previewUseCase: Preview? = null
    private var imageCaptureUseCase: ImageCapture? = null
    private var videoCaptureUseCase: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    fun obtainProviderAsync(
        onReady: (ProcessCameraProvider) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val existing = cameraProvider
        if (existing != null) {
            onReady(existing)
            return
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching { future.get() }
                .onSuccess { provider ->
                    cameraProvider = provider
                    onReady(provider)
                }
                .onFailure(onError)
        }, ContextCompat.getMainExecutor(context))
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    fun bindCameraSession(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        settings: ProCameraSettings,
        bindVideoCapture: Boolean = true,
        bindImageCapture: Boolean = true
    ): AppResult<Unit> {
        val provider = cameraProvider ?: return AppResult.Error("مزود الكاميرا غير جاهز بعد.")
        return try {
            val selector = when (settings.lens) {
                CameraLensOption.BACK -> if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                CameraLensOption.FRONT -> if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
            }

            val previewBuilder = Preview.Builder()
            applyCamera2Params(previewBuilder, settings)
            val preview = previewBuilder.build().apply {
                surfaceProvider = previewView.surfaceProvider
            }

            val useCases = mutableListOf<androidx.camera.core.UseCase>(preview)

            val imageCap = if (bindImageCapture) {
                val imgBuilder = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                applyCamera2Params(imgBuilder, settings)
                imgBuilder.build().also { useCases.add(it) }
            } else null

            val videoCap = if (bindVideoCapture) {
                val quality = when (settings.resolution) {
                    CameraResolutionPreset.UHD_4K -> Quality.UHD
                    CameraResolutionPreset.FHD_1080P -> Quality.FHD
                    CameraResolutionPreset.HD_720P -> Quality.HD
                    CameraResolutionPreset.SD_480P -> Quality.SD
                }
                val selectorQuality = QualitySelector.from(
                    quality,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                )
                val recorder = Recorder.Builder()
                    .setQualitySelector(selectorQuality)
                    .build()
                val vBuilder = VideoCapture.Builder(recorder)
                applyCamera2Params(vBuilder, settings)
                vBuilder.build().also { useCases.add(it) }
            } else null

            provider.unbindAll()
            val bound = provider.bindToLifecycle(
                lifecycleOwner,
                selector,
                *useCases.toTypedArray()
            )
            camera = bound
            previewUseCase = preview
            imageCaptureUseCase = imageCap
            videoCaptureUseCase = videoCap

            // Apply runtime camera controls (zoom, exposure, torch)
            applyRuntimeControls(settings)
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            AppResult.Error("تعذر تهيئة الكاميرا بهذه الإعدادات: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun <T> applyCamera2Params(
        extendable: androidx.camera.core.ExtendableBuilder<T>,
        settings: ProCameraSettings
    ) {
        val ext = Camera2Interop.Extender(extendable)
        ext.setCaptureRequestOption(
            CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
            Range(settings.fpsRange.minFps, settings.fpsRange.maxFps)
        )
        ext.setCaptureRequestOption(
            CaptureRequest.CONTROL_AWB_MODE,
            settings.awb.camera2Value
        )
        ext.setCaptureRequestOption(
            CaptureRequest.CONTROL_AF_MODE,
            settings.focus.camera2Value
        )
        when (settings.stabilization) {
            CameraStabilizationOption.OFF -> {
                ext.setCaptureRequestOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                )
            }
            CameraStabilizationOption.STANDARD_VIDEO_EIS -> {
                ext.setCaptureRequestOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                )
            }
            CameraStabilizationOption.OPTICAL_OIS -> {
                ext.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
        }
    }

    fun applyRuntimeControls(settings: ProCameraSettings) {
        val cam = camera ?: return
        runCatching {
            val zState = cam.cameraInfo.zoomState.value
            if (zState != null) {
                cam.cameraControl.setZoomRatio(
                    settings.zoomRatio.coerceIn(zState.minZoomRatio, zState.maxZoomRatio)
                )
            }
        }
        runCatching {
            val exp = cam.cameraInfo.exposureState
            if (exp.isExposureCompensationSupported) {
                val range = exp.exposureCompensationRange
                cam.cameraControl.setExposureCompensationIndex(
                    settings.exposureIndex.coerceIn(range.lower, range.upper)
                )
            }
        }
        runCatching {
            if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(settings.torchEnabled)
            }
        }
    }

    fun focusAtTap(previewView: PreviewView, x: Float, y: Float) {
        val cam = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        runCatching { cam.cameraControl.startFocusAndMetering(action) }
    }

    fun capturePhoto(
        onSaved: (File, Uri) -> Unit,
        onError: (String) -> Unit
    ) {
        val imageCap = imageCaptureUseCase ?: run {
            onError("وحدة التقاط الصور غير مفعلة.")
            return
        }
        val outFile = storageManager.createExportFile("cam_photo", "jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()
        imageCap.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val uri = outputFileResults.savedUri ?: Uri.fromFile(outFile)
                    onSaved(outFile, uri)
                }

                override fun onError(exception: ImageCaptureException) {
                    runCatching { outFile.delete() }
                    onError("فشل التقاط الصورة: ${exception.localizedMessage ?: "خطأ"}")
                }
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        withAudio: Boolean,
        onStarted: () -> Unit,
        onDurationTickMs: (Long) -> Unit,
        onPaused: () -> Unit,
        onResumed: () -> Unit,
        onFinalized: (File, Uri, Long) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (activeRecording != null) return false
        val videoCap = videoCaptureUseCase ?: run {
            onError("وحدة تسجيل الفيديو غير جاهزة.")
            return false
        }
        val outFile = storageManager.createExportFile("cam_video", "mp4")
        val outOptions = FileOutputOptions.Builder(outFile).build()
        var pending = videoCap.output.prepareRecording(context, outOptions)
        val hasAudioPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (withAudio && hasAudioPerm) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> onStarted()
                is VideoRecordEvent.Status -> {
                    val ms = event.recordingStats.recordedDurationNanos / 1_000_000L
                    onDurationTickMs(ms)
                }
                is VideoRecordEvent.Pause -> onPaused()
                is VideoRecordEvent.Resume -> onResumed()
                is VideoRecordEvent.Finalize -> {
                    val durMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                    activeRecording = null
                    if (event.hasError()) {
                        runCatching { outFile.delete() }
                        onError("توقف التسجيل بخطأ (${event.error})")
                    } else {
                        val uri = event.outputResults.outputUri.takeIf { it != Uri.EMPTY } ?: Uri.fromFile(outFile)
                        onFinalized(outFile, uri, durMs)
                    }
                }
            }
        }
        return true
    }

    fun pauseRecording() {
        activeRecording?.pause()
    }

    fun resumeRecording() {
        activeRecording?.resume()
    }

    fun stopRecording() {
        activeRecording?.stop()
    }

    fun release() {
        runCatching { activeRecording?.stop() }
        activeRecording = null
        runCatching { cameraProvider?.unbindAll() }
        camera = null
    }
}

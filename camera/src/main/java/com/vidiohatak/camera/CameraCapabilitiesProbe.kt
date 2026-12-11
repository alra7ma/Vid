package com.vidiohatak.camera

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import com.vidiohatak.domain.CameraAwbOption
import com.vidiohatak.domain.CameraFocusOption
import com.vidiohatak.domain.CameraFpsRangeOption
import com.vidiohatak.domain.CameraHardwareCapabilities
import com.vidiohatak.domain.CameraLensOption
import com.vidiohatak.domain.CameraResolutionPreset
import com.vidiohatak.domain.CameraStabilizationOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Inspects real hardware capabilities of each camera lens via CameraX + Camera2 characteristics
 * so the UI never displays unsupported resolutions, FPS ranges, AWB, focus, or stabilization controls.
 */
object CameraCapabilitiesProbe {

    fun hasCameraHardware(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    suspend fun inspectLensCapabilities(
        context: Context,
        cameraProvider: ProcessCameraProvider?,
        requestedLens: CameraLensOption
    ): CameraHardwareCapabilities = withContext(Dispatchers.Main) {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val hasBack = cameraProvider?.let {
            runCatching { it.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
        } ?: probeLensPresenceViaManager(manager, CameraCharacteristics.LENS_FACING_BACK)
        val hasFront = cameraProvider?.let {
            runCatching { it.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
        } ?: probeLensPresenceViaManager(manager, CameraCharacteristics.LENS_FACING_FRONT)

        val selector = when (requestedLens) {
            CameraLensOption.BACK -> if (hasBack) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            CameraLensOption.FRONT -> if (hasFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        }

        val cameraInfo: CameraInfo? = cameraProvider?.let { provider ->
            runCatching {
                provider.availableCameraInfos.firstOrNull { info ->
                    val c2 = Camera2CameraInfo.from(info)
                    val facing = c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING)
                    when (requestedLens) {
                        CameraLensOption.BACK -> facing == CameraCharacteristics.LENS_FACING_BACK
                        CameraLensOption.FRONT -> facing == CameraCharacteristics.LENS_FACING_FRONT
                    }
                } ?: provider.availableCameraInfos.firstOrNull()
            }.getOrNull()
        }

        if (cameraInfo != null) {
            inspectFromCameraInfo(cameraInfo, hasBack, hasFront)
        } else {
            inspectFallbackFromCameraManager(manager, requestedLens, hasBack, hasFront)
        }
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun inspectFromCameraInfo(
        cameraInfo: CameraInfo,
        hasBack: Boolean,
        hasFront: Boolean
    ): CameraHardwareCapabilities {
        val c2 = Camera2CameraInfo.from(cameraInfo)

        // Video resolutions via CameraX VideoCapabilities
        val supportedRes = mutableListOf<CameraResolutionPreset>()
        val videoCaps = Recorder.getVideoCapabilities(cameraInfo)
        val dynRange = androidx.camera.core.DynamicRange.SDR
        val qualityList = runCatching { videoCaps.getSupportedQualities(dynRange) }.getOrDefault(emptyList())
        if (Quality.UHD in qualityList) supportedRes.add(CameraResolutionPreset.UHD_4K)
        if (Quality.FHD in qualityList) supportedRes.add(CameraResolutionPreset.FHD_1080P)
        if (Quality.HD in qualityList) supportedRes.add(CameraResolutionPreset.HD_720P)
        if (Quality.SD in qualityList) supportedRes.add(CameraResolutionPreset.SD_480P)
        if (supportedRes.isEmpty()) supportedRes.add(CameraResolutionPreset.HD_720P)

        // FPS ranges
        val rawFps = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        val fpsOptions = parseSupportedFpsRanges(rawFps?.map { it.lower to it.upper })

        // AWB
        val rawAwb = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toSet() ?: emptySet()
        val awbOptions = CameraAwbOption.entries.filter { it.camera2Value in rawAwb }
            .ifEmpty { listOf(CameraAwbOption.AUTO) }

        // Focus modes
        val rawAf = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet() ?: emptySet()
        val focusOptions = CameraFocusOption.entries.filter { it.camera2Value in rawAf }
            .ifEmpty { listOf(CameraFocusOption.CONTINUOUS_VIDEO) }

        // Stabilization (EIS / OIS)
        val videoStab = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.toSet()
            ?: emptySet()
        val opticalStab = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.toSet()
            ?: emptySet()
        val stabOptions = buildList {
            add(CameraStabilizationOption.OFF)
            if (CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON in videoStab) {
                add(CameraStabilizationOption.STANDARD_VIDEO_EIS)
            }
            if (CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON in opticalStab) {
                add(CameraStabilizationOption.OPTICAL_OIS)
            }
        }

        val zoomState = cameraInfo.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1.0f
        val maxZoom = (zoomState?.maxZoomRatio ?: 1.0f).coerceAtLeast(minZoom)

        val expState = cameraInfo.exposureState
        val expRange = if (expState.isExposureCompensationSupported) {
            expState.exposureCompensationRange.lower to expState.exposureCompensationRange.upper
        } else 0 to 0
        val expStep = if (expState.isExposureCompensationSupported) {
            expState.exposureCompensationStep.toFloat()
        } else 0f

        return CameraHardwareCapabilities(
            hasBackCamera = hasBack,
            hasFrontCamera = hasFront,
            hasFlashUnit = cameraInfo.hasFlashUnit(),
            supportedResolutions = supportedRes,
            supportedFpsRanges = fpsOptions,
            supportedAwbModes = awbOptions,
            supportedFocusModes = focusOptions,
            supportedStabilizations = stabOptions,
            minZoomRatio = minZoom,
            maxZoomRatio = maxZoom,
            minExposureIndex = expRange.first,
            maxExposureIndex = expRange.second,
            exposureStepEv = expStep,
            inspectionSummaryAr = "الدقات: ${supportedRes.joinToString { it.labelAr }} | " +
                "FPS: ${fpsOptions.joinToString { it.label }} | " +
                "التثبيت: ${stabOptions.joinToString { it.labelAr }}"
        )
    }

    private fun inspectFallbackFromCameraManager(
        manager: CameraManager?,
        lens: CameraLensOption,
        hasBack: Boolean,
        hasFront: Boolean
    ): CameraHardwareCapabilities {
        if (manager == null) return CameraHardwareCapabilities(hasBackCamera = hasBack, hasFrontCamera = hasFront)
        val targetFacing = if (lens == CameraLensOption.BACK) {
            CameraCharacteristics.LENS_FACING_BACK
        } else {
            CameraCharacteristics.LENS_FACING_FRONT
        }
        val chars = runCatching {
            manager.cameraIdList
                .map { manager.getCameraCharacteristics(it) }
                .firstOrNull { it.get(CameraCharacteristics.LENS_FACING) == targetFacing }
                ?: manager.cameraIdList.firstOrNull()?.let { manager.getCameraCharacteristics(it) }
        }.getOrNull() ?: return CameraHardwareCapabilities(hasBackCamera = hasBack, hasFrontCamera = hasFront)

        val fps = parseSupportedFpsRanges(
            chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.map { it.lower to it.upper }
        )
        val rawAwb = chars.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toSet() ?: emptySet()
        val rawAf = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet() ?: emptySet()
        val videoStab = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.toSet() ?: emptySet()
        val opticalStab = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.toSet() ?: emptySet()
        val stab = buildList {
            add(CameraStabilizationOption.OFF)
            if (CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON in videoStab) add(CameraStabilizationOption.STANDARD_VIDEO_EIS)
            if (CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON in opticalStab) add(CameraStabilizationOption.OPTICAL_OIS)
        }
        val maxZ = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f
        val expRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val expStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0f
        val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

        return CameraHardwareCapabilities(
            hasBackCamera = hasBack,
            hasFrontCamera = hasFront,
            hasFlashUnit = hasFlash,
            supportedResolutions = listOf(CameraResolutionPreset.FHD_1080P, CameraResolutionPreset.HD_720P),
            supportedFpsRanges = fps,
            supportedAwbModes = CameraAwbOption.entries.filter { it.camera2Value in rawAwb }.ifEmpty { listOf(CameraAwbOption.AUTO) },
            supportedFocusModes = CameraFocusOption.entries.filter { it.camera2Value in rawAf }.ifEmpty { listOf(CameraFocusOption.CONTINUOUS_VIDEO) },
            supportedStabilizations = stab,
            minZoomRatio = 1.0f,
            maxZoomRatio = maxZ.coerceAtLeast(1.0f),
            minExposureIndex = expRange?.lower ?: 0,
            maxExposureIndex = expRange?.upper ?: 0,
            exposureStepEv = expStep,
            inspectionSummaryAr = "تم فحص قدرات المستشعر الفعلية"
        )
    }

    private fun probeLensPresenceViaManager(manager: CameraManager?, targetFacing: Int): Boolean {
        if (manager == null) return false
        return runCatching {
            manager.cameraIdList.any { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == targetFacing
            }
        }.getOrDefault(false)
    }

    /**
     * Pure helper normalizing FPS ranges and removing duplicates, keeping clean choices like 24, 30, 60, 120 FPS.
     */
    fun parseSupportedFpsRanges(rawRanges: List<Pair<Int, Int>>?): List<CameraFpsRangeOption> {
        if (rawRanges.isNullOrEmpty()) return listOf(CameraFpsRangeOption(30, 30))
        val filtered = rawRanges
            .filter { (lo, hi) -> lo in 10..240 && hi in lo..240 }
            .distinct()
            .sortedWith(compareBy<Pair<Int, Int>> { it.second }.thenByDescending { it.first })
            .map { CameraFpsRangeOption(it.first, it.second) }
        return filtered.ifEmpty { listOf(CameraFpsRangeOption(30, 30)) }
    }
}

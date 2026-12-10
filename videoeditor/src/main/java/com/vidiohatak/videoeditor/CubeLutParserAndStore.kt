package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.ColorGradingConfig
import com.vidiohatak.domain.LutPreset
import com.vidiohatak.domain.ParsedCubeLut
import com.vidiohatak.domain.VideoEnhancementConfig
import com.vidiohatak.domain.WhiteBalanceConfig
import com.vidiohatak.storage.StorageWorkspaceManager
import java.io.File
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

object CubeLutParserAndStore {

    fun builtInPresets(): List<LutPreset> = listOf(
        LutPreset(
            id = "none",
            nameAr = "الأصل الطبيعي",
            descriptionAr = "بدون تعديل لوني",
            isBuiltIn = true
        ),
        LutPreset(
            id = "cinema_teal_orange",
            nameAr = "سينمائي Teal & Orange",
            descriptionAr = "تباين سينمائي يبرز البشرة مع ظلال زرقاء دافئة",
            isBuiltIn = true,
            contrast = 1.14f,
            saturation = 1.12f,
            vibrance = 0.22f,
            whiteBalance = WhiteBalanceConfig(temperature = 0.14f, tint = -0.04f),
            grading = ColorGradingConfig(presetId = "cinema_teal_orange", shadowsLift = -0.05f, midtonesGamma = 0.96f, highlightsGain = 1.08f),
            clarity = 0.20f
        ),
        LutPreset(
            id = "crisp_daylight",
            nameAr = "إشراق نهاري واضح",
            descriptionAr = "وضوح متوازن وإضاءة نهارية نظيفة",
            isBuiltIn = true,
            brightness = 0.05f,
            contrast = 1.08f,
            saturation = 1.08f,
            vibrance = 0.18f,
            whiteBalance = WhiteBalanceConfig(temperature = 0.04f, tint = 0.0f),
            grading = ColorGradingConfig(presetId = "crisp_daylight", shadowsLift = 0.06f, midtonesGamma = 1.04f, highlightsGain = 1.02f),
            clarity = 0.25f
        ),
        LutPreset(
            id = "golden_hour",
            nameAr = "الساعة الذهبية",
            descriptionAr = "دفء غني وإضاءة شمسية ناعمة",
            isBuiltIn = true,
            brightness = 0.04f,
            contrast = 1.10f,
            saturation = 1.16f,
            vibrance = 0.25f,
            whiteBalance = WhiteBalanceConfig(temperature = 0.34f, tint = 0.08f),
            grading = ColorGradingConfig(presetId = "golden_hour", shadowsLift = 0.03f, midtonesGamma = 1.05f, highlightsGain = 1.06f)
        ),
        LutPreset(
            id = "nordic_cool",
            nameAr = "برودة إسكندنافية",
            descriptionAr = "درجات باردة هادئة للمشاهد التقنية والشتوية",
            isBuiltIn = true,
            contrast = 1.12f,
            saturation = 0.88f,
            vibrance = -0.05f,
            whiteBalance = WhiteBalanceConfig(temperature = -0.28f, tint = -0.06f),
            grading = ColorGradingConfig(presetId = "nordic_cool", shadowsLift = -0.02f, midtonesGamma = 0.95f, highlightsGain = 1.04f),
            clarity = 0.16f
        ),
        LutPreset(
            id = "matte_vintage",
            nameAr = "فيلم مطفأ كلاسيكي",
            descriptionAr = "رفع الظلال قليلاً مع ألوان هادئة",
            isBuiltIn = true,
            contrast = 0.92f,
            saturation = 0.82f,
            whiteBalance = WhiteBalanceConfig(temperature = 0.12f, tint = 0.06f),
            grading = ColorGradingConfig(presetId = "matte_vintage", shadowsLift = 0.12f, midtonesGamma = 1.02f, highlightsGain = 0.92f)
        ),
        LutPreset(
            id = "noir_drama",
            nameAr = "أبيض وأسود درامي",
            descriptionAr = "أحادية اللون بتباين عميق",
            isBuiltIn = true,
            contrast = 1.28f,
            saturation = 0.0f,
            clarity = 0.35f,
            grading = ColorGradingConfig(presetId = "noir_drama", shadowsLift = -0.08f, midtonesGamma = 0.92f, highlightsGain = 1.12f)
        )
    )

    fun getLutsDirectory(storageManager: StorageWorkspaceManager): File {
        return File(storageManager.exportsDir.parentFile ?: storageManager.exportsDir, "luts").apply { mkdirs() }
    }

    fun listSavedCubePresets(storageManager: StorageWorkspaceManager): List<LutPreset> {
        val dir = getLutsDirectory(storageManager)
        return dir.listFiles()
            ?.filter { it.isFile && it.extension.equals("cube", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.mapNotNull { file ->
                val parsed = runCatching { parseCubeText(file.readText(), file.nameWithoutExtension) }.getOrNull()
                    ?: return@mapNotNull null
                LutPreset(
                    id = "cube_${file.name}",
                    nameAr = parsed.title.ifBlank { file.nameWithoutExtension },
                    descriptionAr = "ملف LUT (${parsed.size}×${parsed.size}×${parsed.size})",
                    isBuiltIn = false,
                    cubeFilePath = file.absolutePath
                )
            }
            ?: emptyList()
    }

    fun importCubeFromUri(
        context: Context,
        storageManager: StorageWorkspaceManager,
        uri: Uri,
        displayName: String?
    ): AppResult<LutPreset> {
        return try {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return AppResult.Error("تعذر قراءة ملف LUT المحدد.")
            val fallbackTitle = displayName?.substringBeforeLast('.')?.ifBlank { "Custom_LUT" } ?: "Custom_LUT"
            val parsed = parseCubeText(content, fallbackTitle)
            val safeName = fallbackTitle.replace(Regex("[^a-zA-Z0-9_\\-\u0600-\u06FF]"), "_").take(36).ifBlank { "lut" }
            val outFile = File(getLutsDirectory(storageManager), "${safeName}_${System.currentTimeMillis()}.cube")
            outFile.writeText(content)
            AppResult.Success(
                LutPreset(
                    id = "cube_${outFile.name}",
                    nameAr = parsed.title.ifBlank { safeName },
                    descriptionAr = "LUT مستورد (${parsed.size}×${parsed.size}×${parsed.size})",
                    isBuiltIn = false,
                    cubeFilePath = outFile.absolutePath
                )
            )
        } catch (t: Throwable) {
            AppResult.Error("ملف .cube غير صالح: ${t.localizedMessage ?: "تنسيق غير مدعوم"}", t)
        }
    }

    fun saveConfigAsCubeLut(
        storageManager: StorageWorkspaceManager,
        presetName: String,
        config: VideoEnhancementConfig,
        lutSize: Int = 17
    ): AppResult<LutPreset> {
        return try {
            val size = lutSize.coerceIn(8, 33)
            val sb = StringBuilder()
            val cleanTitle = presetName.trim().ifBlank { "Vidiohatak_Custom_LUT" }
            sb.appendLine("TITLE \"$cleanTitle\"")
            sb.appendLine("LUT_3D_SIZE $size")
            sb.appendLine("DOMAIN_MIN 0.0 0.0 0.0")
            sb.appendLine("DOMAIN_MAX 1.0 1.0 1.0")

            val stepDenom = (size - 1).toFloat()
            // Standard .cube order: B outer, G middle, R inner
            for (bIdx in 0 until size) {
                val bIn = bIdx / stepDenom
                for (gIdx in 0 until size) {
                    val gIn = gIdx / stepDenom
                    for (rIdx in 0 until size) {
                        val rIn = rIdx / stepDenom
                        val (rOut, gOut, bOut) = evaluateColorPipelineRgb(rIn, gIn, bIn, config)
                        sb.appendLine(
                            String.format(
                                java.util.Locale.US,
                                "%.6f %.6f %.6f",
                                rOut, gOut, bOut
                            )
                        )
                    }
                }
            }

            val safeName = cleanTitle.replace(Regex("[^a-zA-Z0-9_\\-\u0600-\u06FF]"), "_").take(36).ifBlank { "custom_lut" }
            val outFile = File(getLutsDirectory(storageManager), "${safeName}_${System.currentTimeMillis()}.cube")
            outFile.writeText(sb.toString())

            AppResult.Success(
                LutPreset(
                    id = "cube_${outFile.name}",
                    nameAr = cleanTitle,
                    descriptionAr = "LUT محفوظ (${size}×${size}×${size})",
                    isBuiltIn = false,
                    cubeFilePath = outFile.absolutePath
                )
            )
        } catch (t: Throwable) {
            AppResult.Error("تعذر حفظ ملف LUT: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    fun parseCubeText(text: String, fallbackTitle: String = "LUT"): ParsedCubeLut {
        var title = fallbackTitle
        var size = -1
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)
        val entries = ArrayList<Float>(17 * 17 * 17 * 3)

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            when {
                line.startsWith("TITLE", ignoreCase = true) -> {
                    title = line.substringAfter(' ').trim().trim('"').ifBlank { fallbackTitle }
                }
                line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                    size = line.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull()
                        ?: throw IllegalArgumentException("قيمة LUT_3D_SIZE غير صالحة")
                }
                line.startsWith("DOMAIN_MIN", ignoreCase = true) -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 4) {
                        domainMin[0] = parts[1].toFloatOrNull() ?: 0f
                        domainMin[1] = parts[2].toFloatOrNull() ?: 0f
                        domainMin[2] = parts[3].toFloatOrNull() ?: 0f
                    }
                }
                line.startsWith("DOMAIN_MAX", ignoreCase = true) -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 4) {
                        domainMax[0] = parts[1].toFloatOrNull() ?: 1f
                        domainMax[1] = parts[2].toFloatOrNull() ?: 1f
                        domainMax[2] = parts[3].toFloatOrNull() ?: 1f
                    }
                }
                line.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
                    throw IllegalArgumentException("المدعوم حالياً هو ملفات 3D LUT (.cube)")
                }
                else -> {
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size >= 3) {
                        val r = parts[0].toFloatOrNull()
                        val g = parts[1].toFloatOrNull()
                        val b = parts[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            entries.add(r.coerceIn(0f, 1f))
                            entries.add(g.coerceIn(0f, 1f))
                            entries.add(b.coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }

        require(size in 2..65) { "حجم LUT_3D_SIZE غير مدعوم: $size" }
        val expectedFloats = size * size * size * 3
        require(entries.size == expectedFloats) {
            "عدد القيم في ملف LUT (${entries.size / 3}) لا يطابق الحجم المعلن (${size * size * size})"
        }
        return ParsedCubeLut(
            title = title,
            size = size,
            domainMin = domainMin,
            domainMax = domainMax,
            rgbTable = entries.toFloatArray()
        )
    }

    /**
     * Unwraps a 3D LUT of size N into an (N*N) x N 2D ARGB bitmap:
     * x = r + b * N, y = g (bottom-to-top or top-to-bottom matched with shader).
     */
    fun lutTo2dAtlasBitmap(lut: ParsedCubeLut): Bitmap {
        val n = lut.size
        val width = n * n
        val height = n
        val pixels = IntArray(width * height)
        for (b in 0 until n) {
            for (g in 0 until n) {
                for (r in 0 until n) {
                    val idx = ((b * n + g) * n + r) * 3
                    val rr = (lut.rgbTable[idx] * 255f).roundToInt().coerceIn(0, 255)
                    val gg = (lut.rgbTable[idx + 1] * 255f).roundToInt().coerceIn(0, 255)
                    val bb = (lut.rgbTable[idx + 2] * 255f).roundToInt().coerceIn(0, 255)
                    val px = b * n + r
                    val py = g
                    pixels[py * width + px] = Color.argb(255, rr, gg, bb)
                }
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /**
     * Pure CPU trilinear lookup for preview thumbnails & exact unit tests.
     */
    fun sampleTrilinear(lut: ParsedCubeLut, rIn: Float, gIn: Float, bIn: Float): Triple<Float, Float, Float> {
        val n = lut.size
        val maxIdx = (n - 1).toFloat()
        val rx = ((rIn - lut.domainMin[0]) / (lut.domainMax[0] - lut.domainMin[0]).coerceAtLeast(1e-4f)).coerceIn(0f, 1f) * maxIdx
        val gx = ((gIn - lut.domainMin[1]) / (lut.domainMax[1] - lut.domainMin[1]).coerceAtLeast(1e-4f)).coerceIn(0f, 1f) * maxIdx
        val bx = ((bIn - lut.domainMin[2]) / (lut.domainMax[2] - lut.domainMin[2]).coerceAtLeast(1e-4f)).coerceIn(0f, 1f) * maxIdx

        val r0 = floor(rx).toInt().coerceIn(0, n - 1)
        val g0 = floor(gx).toInt().coerceIn(0, n - 1)
        val b0 = floor(bx).toInt().coerceIn(0, n - 1)
        val r1 = (r0 + 1).coerceAtMost(n - 1)
        val g1 = (g0 + 1).coerceAtMost(n - 1)
        val b1 = (b0 + 1).coerceAtMost(n - 1)

        val fr = rx - r0
        val fg = gx - g0
        val fb = bx - b0

        fun getAt(r: Int, g: Int, b: Int, c: Int): Float {
            return lut.rgbTable[((b * n + g) * n + r) * 3 + c]
        }

        val out = FloatArray(3)
        for (c in 0..2) {
            val c000 = getAt(r0, g0, b0, c)
            val c100 = getAt(r1, g0, b0, c)
            val c010 = getAt(r0, g1, b0, c)
            val c110 = getAt(r1, g1, b0, c)
            val c001 = getAt(r0, g0, b1, c)
            val c101 = getAt(r1, g0, b1, c)
            val c011 = getAt(r0, g1, b1, c)
            val c111 = getAt(r1, g1, b1, c)

            val c00 = c000 + (c100 - c000) * fr
            val c10 = c010 + (c110 - c010) * fr
            val c01 = c001 + (c101 - c001) * fr
            val c11 = c011 + (c111 - c011) * fr
            val c0 = c00 + (c10 - c00) * fg
            val c1 = c01 + (c11 - c01) * fg
            out[c] = (c0 + (c1 - c0) * fb).coerceIn(0f, 1f)
        }
        return Triple(out[0], out[1], out[2])
    }

    fun evaluateColorPipelineRgb(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        config: VideoEnhancementConfig
    ): Triple<Float, Float, Float> {
        var r = rIn.coerceIn(0f, 1f)
        var g = gIn.coerceIn(0f, 1f)
        var b = bIn.coerceIn(0f, 1f)

        // White balance (temperature & tint)
        r += config.whiteBalance.temperature * 0.12f - config.whiteBalance.tint * 0.04f
        g += config.whiteBalance.tint * 0.09f
        b -= config.whiteBalance.temperature * 0.12f + config.whiteBalance.tint * 0.04f

        // Shadows lift, midtones gamma, highlights gain
        val luma = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
        val shadowWeight = (1f - luma).coerceIn(0f, 1f).pow(1.6f)
        val hiWeight = luma.coerceIn(0f, 1f).pow(1.6f)
        val lift = config.grading.shadowsLift * 0.35f * shadowWeight
        r = (r + lift).coerceIn(0f, 1f).pow(1f / config.grading.midtonesGamma.coerceIn(0.6f, 1.5f))
        g = (g + lift).coerceIn(0f, 1f).pow(1f / config.grading.midtonesGamma.coerceIn(0.6f, 1.5f))
        b = (b + lift).coerceIn(0f, 1f).pow(1f / config.grading.midtonesGamma.coerceIn(0.6f, 1.5f))
        val gain = 1f + (config.grading.highlightsGain - 1f) * hiWeight
        r *= gain
        g *= gain
        b *= gain

        // Brightness & contrast
        r = (r + config.brightness - 0.5f) * config.contrast + 0.5f
        g = (g + config.brightness - 0.5f) * config.contrast + 0.5f
        b = (b + config.brightness - 0.5f) * config.contrast + 0.5f

        // Saturation + vibrance
        val gray = 0.299f * r + 0.587f * g + 0.114f * b
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val satLevel = (maxC - minC).coerceIn(0f, 1f)
        val effectiveSat = (config.saturation + config.vibrance * (1f - satLevel)).coerceIn(0f, 2.5f)
        r = (gray + (r - gray) * effectiveSat).coerceIn(0f, 1f)
        g = (gray + (g - gray) * effectiveSat).coerceIn(0f, 1f)
        b = (gray + (b - gray) * effectiveSat).coerceIn(0f, 1f)
        return Triple(r, g, b)
    }
}

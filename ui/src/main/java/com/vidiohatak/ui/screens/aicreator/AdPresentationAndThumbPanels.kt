package com.vidiohatak.ui.screens.aicreator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AdCreatorConfig
import com.vidiohatak.domain.AdTemplateStyle
import com.vidiohatak.domain.CandidateThumbnailFrame
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PresentationConfig
import com.vidiohatak.domain.ThumbnailStudioConfig
import com.vidiohatak.domain.ThumbnailTemplateStyle
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AiVideoCreatorViewModel
import kotlin.math.roundToInt

private val BRAND_PALETTE = listOf(
    0xFF00C2A8L,
    0xFFFFB300L,
    0xFF38BDF8L,
    0xFFE11D48L,
    0xFF8B5CF6L,
    0xFF10B981L
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdCreatorPanel(
    config: AdCreatorConfig,
    onPickMedia: () -> Unit,
    onPickLogo: () -> Unit,
    onPickMusic: () -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "استوديو الإعلانات (6 قوالب)", icon = Icons.Default.Campaign) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AdTemplateStyle.entries.forEach { tpl ->
                        FilterChip(
                            selected = config.template == tpl,
                            onClick = { viewModel.setAdTemplate(tpl) },
                            label = { Text(tpl.labelAr) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickMedia) {
                        Text("صور/فيديو المنتج (${config.mediaItems.size})")
                    }
                    OutlinedButton(onClick = onPickLogo) {
                        Text(if (config.logoUri != null) "تغيير الشعار ✓" else "إضافة الشعار")
                    }
                    OutlinedButton(onClick = onPickMusic) {
                        Text(config.musicAsset?.title ?: "موسيقى مرخصة")
                    }
                }

                OutlinedTextField(
                    value = config.productName,
                    onValueChange = { v -> viewModel.updateAdConfig { it.copy(productName = v) } },
                    label = { Text("اسم المنتج أو الخدمة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("ad_product_name_input")
                )
                OutlinedTextField(
                    value = config.productDescription,
                    onValueChange = { v -> viewModel.updateAdConfig { it.copy(productDescription = v) } },
                    label = { Text("وصف مختصر وجذاب") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = config.optionalPrice,
                        onValueChange = { v -> viewModel.updateAdConfig { it.copy(optionalPrice = v) } },
                        label = { Text("السعر (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = config.contactInfo,
                        onValueChange = { v -> viewModel.updateAdConfig { it.copy(contactInfo = v) } },
                        label = { Text("هاتف / موقع للتواصل") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("لون الهوية التجارية:", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BRAND_PALETTE.forEach { argb ->
                        val selected = config.primaryColorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(argb.toInt()))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { viewModel.updateAdConfig { it.copy(primaryColorArgb = argb) } }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresentationStudioPanel(
    config: PresentationConfig,
    isRecordingVoiceover: Boolean,
    onPickMusic: () -> Unit,
    onPickSlideMedia: (slideId: String) -> Unit,
    onRequestSlideMicVoiceover: (slideId: String) -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "استوديو العروض المرئية (Video Presentation)", icon = Icons.Default.Slideshow) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = config.presentationTitle,
                    onValueChange = viewModel::setPresentationTitle,
                    label = { Text("عنوان العرض المرئي") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.addPresentationSlide() }, modifier = Modifier.testTag("presentation_add_slide_btn")) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إضافة شريحة جديدة")
                    }
                    OutlinedButton(onClick = onPickMusic) {
                        Text(config.backgroundMusic?.title ?: "موسيقى خلفية")
                    }
                }
            }
        }

        config.slides.forEachIndexed { idx, slide ->
            var chartLabel by remember(slide.id) { mutableStateOf("") }
            var chartValText by remember(slide.id) { mutableStateOf("") }

            SectionCard(title = "شريحة ${idx + 1}: ${slide.title.ifBlank { "بدون عنوان" }}", icon = Icons.Default.BarChart) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = slide.title,
                        onValueChange = { t -> viewModel.updatePresentationSlide(slide.id) { it.copy(title = t) } },
                        label = { Text("عنوان الشريحة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = slide.bulletPoints.joinToString("\n"),
                        onValueChange = { raw ->
                            val pts = raw.lines().filter { it.isNotBlank() }
                            viewModel.updatePresentationSlide(slide.id) { it.copy(bulletPoints = pts) }
                        },
                        label = { Text("النقاط الرئيسية (نقطة في كل سطر)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = slide.speakerNotes,
                        onValueChange = { notes -> viewModel.updatePresentationSlide(slide.id) { it.copy(speakerNotes = notes) } },
                        label = { Text("ملاحظات المتحدث (Speaker Notes)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = chartLabel,
                            onValueChange = { chartLabel = it },
                            label = { Text("اسم عمود بالرسم البياني") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = chartValText,
                            onValueChange = { chartValText = it },
                            label = { Text("القيمة") },
                            singleLine = true,
                            modifier = Modifier.width(100.dp)
                        )
                        FilledTonalButton(onClick = {
                            val num = chartValText.toFloatOrNull()
                            if (num != null && chartLabel.isNotBlank()) {
                                viewModel.addChartItemToSlide(slide.id, chartLabel, num)
                                chartLabel = ""
                                chartValText = ""
                            }
                        }) {
                            Text("إضافة")
                        }
                    }

                    if (slide.chartItems.isNotEmpty()) {
                        Text(
                            "بيانات الرسم البياني: " + slide.chartItems.joinToString(" • ") { "${it.label}: ${it.value.roundToInt()}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onPickSlideMedia(slide.id) }) {
                            Text(if (slide.mediaUri != null) "تغيير صورة الشريحة" else "إرفاق صورة للشريحة")
                        }
                        FilledTonalButton(onClick = { onRequestSlideMicVoiceover(slide.id) }) {
                            Icon(if (isRecordingVoiceover) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                when {
                                    isRecordingVoiceover -> "إيقاف التسجيل"
                                    slide.slideVoiceoverUri != null -> "إعادة تسجيل صوت الشريحة ✓"
                                    else -> "تسجيل تعليق للشريحة"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThumbnailStudioPanel(
    config: ThumbnailStudioConfig,
    candidates: List<CandidateThumbnailFrame>,
    onPickVideoForThumbnail: () -> Unit,
    onPickBackdropImage: () -> Unit,
    onPickLogo: () -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "استوديو الأغلفة المصغرة (Thumbnail Studio)", icon = Icons.Default.Image) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPickVideoForThumbnail, modifier = Modifier.testTag("thumb_pick_video_btn")) {
                        Text("استخراج أفضل إطار من فيديو")
                    }
                    FilledTonalButton(onClick = onPickBackdropImage) {
                        Text("اختيار صورة خلفية")
                    }
                    OutlinedButton(onClick = onPickLogo) {
                        Text(if (config.logoUri != null) "تغيير الشعار ✓" else "إضافة شعار")
                    }
                }

                if (candidates.isNotEmpty()) {
                    Text("الإطارات المرشحة تلقائياً (مرتبة حسب الحدة والإضاءة):", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        candidates.take(6).forEachIndexed { idx, frame ->
                            FilterChip(
                                selected = config.selectedTimestampMs == frame.timestampMs && config.selectedImageUri == null,
                                onClick = {
                                    viewModel.updateThumbnailConfig {
                                        it.copy(selectedImageUri = null, selectedTimestampMs = frame.timestampMs)
                                    }
                                },
                                label = {
                                    Text("#${idx + 1} (${Formatters.formatDurationMs(frame.timestampMs)} • ${(frame.overallScore * 100).roundToInt()}٪)")
                                }
                            )
                        }
                    }
                }

                Text("قوالب الغلاف:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThumbnailTemplateStyle.entries.forEach { tpl ->
                        FilterChip(
                            selected = config.template == tpl,
                            onClick = { viewModel.updateThumbnailConfig { it.copy(template = tpl) } },
                            label = { Text(tpl.labelAr) }
                        )
                    }
                }

                Text("نسبة الأبعاد:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        PhotoAspectMode.COVER_16_9,
                        PhotoAspectMode.REEL_9_16,
                        PhotoAspectMode.SQUARE_1_1,
                        PhotoAspectMode.PORTRAIT_4_5
                    ).forEach { aspect ->
                        FilterChip(
                            selected = config.aspectMode == aspect,
                            onClick = { viewModel.updateThumbnailConfig { it.copy(aspectMode = aspect) } },
                            label = { Text(aspect.labelAr) }
                        )
                    }
                }

                OutlinedTextField(
                    value = config.headline,
                    onValueChange = { v -> viewModel.updateThumbnailConfig { it.copy(headline = v) } },
                    label = { Text("العنوان الرئيسي على الغلاف") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = config.badgeText,
                    onValueChange = { v -> viewModel.updateThumbnailConfig { it.copy(badgeText = v) } },
                    label = { Text("شارة قصيرة (مثال: جديد / حصري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val fontRange = SliderSafety.safeSliderRange(0.7f, 1.5f)
                Text("حجم الخط: ${Formatters.wrapLtr("${(config.fontSizeScale * 100).roundToInt()}%")}")
                Slider(
                    value = SliderSafety.safeSliderValue(config.fontSizeScale, fontRange),
                    onValueChange = { sc -> viewModel.updateThumbnailConfig { it.copy(fontSizeScale = sc) } },
                    valueRange = fontRange
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("لون التمييز:", style = MaterialTheme.typography.labelLarge)
                    BRAND_PALETTE.forEach { argb ->
                        val sel = config.accentColorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(argb.toInt()))
                                .border(
                                    width = if (sel) 3.dp else 1.dp,
                                    color = if (sel) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { viewModel.updateThumbnailConfig { it.copy(accentColorArgb = argb) } }
                        )
                    }
                }

                Button(
                    onClick = { viewModel.saveThumbnailPng() },
                    modifier = Modifier.fillMaxWidth().testTag("thumb_save_png_btn")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("حفظ الغلاف بدقة عالية (PNG)")
                }
            }
        }
    }
}

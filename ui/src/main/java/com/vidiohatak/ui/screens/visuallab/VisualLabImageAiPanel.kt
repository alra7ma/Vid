package com.vidiohatak.ui.screens.visuallab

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
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.ProcessingCapabilityTier
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.VisualLabCanvasTool
import com.vidiohatak.ui.viewmodel.VisualLabViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisualLabImageAiPanel(viewModel: VisualLabViewModel) {
    val restoreOld by viewModel.restoreOldPhoto.collectAsStateWithLifecycle()
    val upscaleFactor by viewModel.imageUpscaleFactor.collectAsStateWithLifecycle()
    val healStrokes by viewModel.imageHealStrokes.collectAsStateWithLifecycle()
    val enhancement by viewModel.enhancementConfig.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var contourColor by remember { mutableIntStateOf(0xFFFFFFFF.toInt()) }
    var contourWidthPx by remember { mutableIntStateOf(14) }
    var coverHeadline by remember { mutableStateOf("ملخص الفيديو الجديد") }
    var coverBadge by remember { mutableStateOf("حصري ULTRA HD") }
    var coverAspect by remember { mutableStateOf(PhotoAspectMode.COVER_16_9) }
    var customAiInstruction by remember { mutableStateOf("أزل العنصر غير المرغوب ورمّم الإضاءة والألوان بواقعية تامة") }

    val stickerColors = listOf(
        0xFFFFFFFF.toInt(),
        0xFF00E5FF.toInt(),
        0xFFFFD54F.toInt(),
        0xFFFF4081.toInt(),
        0xFF101820.toInt()
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Image AI — المعالجة المحلية الفورية", icon = Icons.Default.AutoAwesome) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = {},
                    label = { Text("${ProcessingCapabilityTier.LOCAL_IMMEDIATE.labelAr}: يعمل دون إنترنت", style = MaterialTheme.typography.labelSmall) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ترميم الصور القديمة والبهتان", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = restoreOld, onCheckedChange = viewModel::toggleRestoreOldPhoto)
                }

                LabSliderRow("تقليل تشويش الصورة", enhancement.denoiseStrength, 0f..1f, "${(enhancement.denoiseStrength * 100).toInt()}%") { d ->
                    viewModel.updateEnhancement { it.copy(denoiseStrength = d) }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.HighQuality, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("تكبير الصورة:", style = MaterialTheme.typography.bodySmall)
                    listOf(1 to "أصلي 1x", 2 to "تكبير واضح 2x").forEach { (factor, label) ->
                        FilterChip(
                            selected = upscaleFactor == factor,
                            onClick = { viewModel.setImageUpscaleFactor(factor) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { viewModel.setCanvasTool(VisualLabCanvasTool.HEAL_OBJECT) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("إزالة عناصر بالنقر (${healStrokes.size})")
                    }
                    OutlinedButton(
                        onClick = viewModel::undoHealStroke,
                        enabled = healStrokes.isNotEmpty()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "تراجع")
                    }
                }
            }
        }

        SectionCard(title = "صانع الملصقات (PNG بحواف مقصوصة)", icon = Icons.Default.Favorite) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("اختر لون حد الملصق، واستخدم تبويب «العزل والخلفية» إن رغبت بتعديل القناع قبل التصدير:", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    stickerColors.forEach { col ->
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(col))
                                .border(
                                    width = if (contourColor == col) 3.dp else 1.dp,
                                    color = if (contourColor == col) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable { contourColor = col }
                        )
                    }
                }
                LabSliderRow("سُمك إطار الملصق", contourWidthPx.toFloat(), 4f..32f, "${contourWidthPx}px") {
                    contourWidthPx = it.toInt()
                }
                Button(
                    onClick = { viewModel.exportStickerPng(contourColor, contourWidthPx) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("إنشاء وحفظ ملصق شفاف (PNG)")
                }
            }
        }

        SectionCard(title = "إنشاء الأغلفة (Video / Social Covers)", icon = Icons.Default.PhotoSizeSelectLarge) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = coverHeadline,
                    onValueChange = { coverHeadline = it },
                    label = { Text("عنوان الغلاف العربي") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = coverBadge,
                    onValueChange = { coverBadge = it },
                    label = { Text("شارة الغلاف") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(PhotoAspectMode.COVER_16_9, PhotoAspectMode.REEL_9_16, PhotoAspectMode.SQUARE_1_1, PhotoAspectMode.PORTRAIT_4_5).forEach { m ->
                        FilterChip(
                            selected = coverAspect == m,
                            onClick = { coverAspect = m },
                            label = { Text(m.labelAr, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                FilledTonalButton(
                    onClick = { viewModel.exportCoverImage(coverHeadline, coverBadge, coverAspect) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("إنشاء وتصدير الغلاف")
                }
            }
        }

        SectionCard(title = "الذكاء الصوري السحابي (اختياري بموافقة)", icon = Icons.Default.Cloud) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${ProcessingCapabilityTier.CLOUD_CONSENT.labelAr}: إزالة العناصر المعقدة وتكبير وتوليد التفاصيل العميقة عبر Gemini السحابي لا يرفع أي صورة إلا بعد تأكيدك الصريح.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedTextField(
                    value = customAiInstruction,
                    onValueChange = { customAiInstruction = it },
                    label = { Text("وصف التعديل المطلوب") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            viewModel.requestCloudImageAi(
                                "أزل العناصر غير المرغوب فيها من الصورة واملأ الخلفية بانسجام طبيعي تام.",
                                "إزالة عناصر متقدمة سحابياً"
                            )
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("إزالة عناصر سحابياً") }
                    OutlinedButton(
                        onClick = {
                            viewModel.requestCloudImageAi(
                                customAiInstruction,
                                "تنفيذ وصف الذكاء الصوري"
                            )
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("تنفيذ الوصف") }
                }
            }
        }
    }
}

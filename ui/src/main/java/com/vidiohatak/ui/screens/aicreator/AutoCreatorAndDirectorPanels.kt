package com.vidiohatak.ui.screens.aicreator

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AiDirectorPlan
import com.vidiohatak.domain.AiGenModuleKind
import com.vidiohatak.domain.AutoMontageReport
import com.vidiohatak.domain.AutoMontageStyle
import com.vidiohatak.domain.AutoVideoStyle
import com.vidiohatak.domain.AutomaticCreatorConfig
import com.vidiohatak.domain.GeneratedSceneDraft
import com.vidiohatak.domain.MontageSegmentTag
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.components.SliderSafety
import com.vidiohatak.ui.viewmodel.AiVideoCreatorViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomaticVideoCreatorPanel(
    config: AutomaticCreatorConfig,
    isRecordingVoiceover: Boolean,
    onPickMedia: () -> Unit,
    onPickMusic: () -> Unit,
    onPickVoiceover: () -> Unit,
    onRequestMicVoiceover: () -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "1. اختيار الوسائط وترتيبها", icon = Icons.Default.PhotoLibrary) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onPickMedia,
                        modifier = Modifier.testTag("auto_creator_pick_media_btn")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إضافة صور / فيديو")
                    }
                    if (config.musicAsset != null) {
                        OutlinedButton(onClick = { viewModel.clearMusic() }) {
                            Text("إزالة الموسيقى")
                        }
                    }
                }
                if (config.mediaItems.isEmpty()) {
                    Text(
                        "لم تتم إضافة ملفات بعد. اختر صوراً أو مقاطع فيديو مملوكة لك للبدء.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    config.mediaItems.forEachIndexed { idx, item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${idx + 1}. ${item.title} (${if (item.isImage) "صورة" else "فيديو"})",
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { viewModel.moveAutomaticMedia(idx, idx - 1) },
                                        enabled = idx > 0
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "تحريك لأعلى")
                                    }
                                    IconButton(
                                        onClick = { viewModel.moveAutomaticMedia(idx, idx + 1) },
                                        enabled = idx < config.mediaItems.lastIndex
                                    ) {
                                        Icon(Icons.Default.ArrowDownward, contentDescription = "تحريك لأسفل")
                                    }
                                    IconButton(onClick = { viewModel.removeAutomaticMedia(item.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "حذف العنصر")
                                    }
                                }
                                OutlinedTextField(
                                    value = item.customCaption,
                                    onValueChange = { viewModel.updateAutomaticCaption(item.id, it) },
                                    label = { Text("نص توضيحي اختياري للمشهد") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        SectionCard(title = "2. النمط والقالب (8 أنماط)", icon = Icons.Default.AutoAwesome) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutoVideoStyle.entries.forEach { style ->
                        FilterChip(
                            selected = config.style == style,
                            onClick = { viewModel.setAutomaticStyle(style) },
                            label = { Text(style.labelAr) }
                        )
                    }
                }
                Text("الانتقال الافتراضي بين المشاهد:", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VideoTransitionType.entries.forEach { tr ->
                        FilterChip(
                            selected = config.transition == tr,
                            onClick = { viewModel.setAutomaticTransition(tr) },
                            label = { Text(tr.labelAr.substringBefore(" ")) }
                        )
                    }
                }
            }
        }

        SectionCard(title = "3. المدة والموسيقى والتعليق الصوتي", icon = Icons.Default.MusicNote) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val durRange = SliderSafety.safeSliderRange(10f, 180f)
                val durVal = SliderSafety.safeSliderValue(config.targetTotalDurationSec.toFloat(), durRange)
                Text("المدة المستهدفة: ${Formatters.wrapLtr("${config.targetTotalDurationSec}s")}", fontWeight = FontWeight.SemiBold)
                Slider(
                    value = durVal,
                    onValueChange = { viewModel.setAutomaticDuration(it.roundToInt()) },
                    valueRange = durRange
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(onClick = onPickMusic) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(config.musicAsset?.title ?: "اختيار موسيقى")
                    }
                    FilledTonalButton(onClick = onPickVoiceover) {
                        Text(config.voiceoverAsset?.title ?: "اختيار ملف تعليق")
                    }
                    FilledTonalButton(onClick = onRequestMicVoiceover) {
                        Icon(
                            if (isRecordingVoiceover) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isRecordingVoiceover) "إيقاف التسجيل" else "تسجيل تعليق بالميكروفون")
                    }
                }
                OutlinedTextField(
                    value = config.titleHeadline,
                    onValueChange = { viewModel.setAutomaticTitles(it, config.outroText) },
                    label = { Text("عنوان المقدمة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = config.outroText,
                    onValueChange = { viewModel.setAutomaticTitles(config.titleHeadline, it) },
                    label = { Text("نص الخاتمة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiVideoDirectorPanel(
    prompt: String,
    plan: AiDirectorPlan?,
    mediaCount: Int,
    onPickMedia: () -> Unit,
    onPickMusic: () -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "المخرج الذكي (AI Video Director)", icon = Icons.Default.Movie) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "يقرأ المخرج الذكي وصفك ويستخدم حصراً الصور والفيديوهات والموسيقى التي تحددها، ثم يقترح خطة قابلة للتعديل قبل الموافقة والتصدير.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickMedia) {
                        Text("الوسائط المختارة (${mediaCount})")
                    }
                    OutlinedButton(onClick = onPickMusic) {
                        Text("إضافة موسيقى مرخصة")
                    }
                }
                OutlinedTextField(
                    value = prompt,
                    onValueChange = viewModel::setDirectorPrompt,
                    label = { Text("صف الفيديو المطلوب (مثال: فيديو تذكاري مدته دقيقتان بموسيقى هادئة...)") },
                    minLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_director_prompt_input")
                )
                Button(
                    onClick = { viewModel.runAiDirector() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_director_plan_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("إنشاء خطة المخرج الذكي")
                }
            }
        }

        if (plan != null) {
            SectionCard(title = "خطة الإخراج المقترحة (قابلة للتعديل)", icon = Icons.Default.CheckCircle) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (plan.rationaleAr.isNotBlank()) {
                        Text(plan.rationaleAr, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("النمط المقترح: ${plan.style.labelAr} • المدة: ${plan.targetTotalDurationSec} ثانية", fontWeight = FontWeight.SemiBold)
                    if (plan.recommendedMusicTitle.isNotBlank()) {
                        Text("الموسيقى المختارة: ${plan.recommendedMusicTitle}", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = plan.introTitle,
                        onValueChange = { viewModel.updateDirectorPlanMetadata(introTitle = it) },
                        label = { Text("عنوان المقدمة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = plan.outroTitle,
                        onValueChange = { viewModel.updateDirectorPlanMetadata(outroTitle = it) },
                        label = { Text("عنوان الخاتمة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    plan.scenes.forEachIndexed { idx, scene ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "مشهد ${idx + 1}: ${scene.mediaTitle}",
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { viewModel.moveDirectorScene(idx, idx - 1) },
                                        enabled = idx > 0
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "أعلى")
                                    }
                                    IconButton(
                                        onClick = { viewModel.moveDirectorScene(idx, idx + 1) },
                                        enabled = idx < plan.scenes.lastIndex
                                    ) {
                                        Icon(Icons.Default.ArrowDownward, contentDescription = "أسفل")
                                    }
                                }
                                OutlinedTextField(
                                    value = scene.suggestedTitle,
                                    onValueChange = { title ->
                                        viewModel.updateDirectorSceneDecision(idx) { it.copy(suggestedTitle = title) }
                                    },
                                    label = { Text("العنوان العربي للمشهد") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    "المدة: ${(scene.suggestedDurationMs / 1000f).roundToInt()} ث • الانتقال: ${scene.transition.labelAr}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { viewModel.approveDirectorPlan() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_director_approve_button")
                    ) {
                        Text(if (plan.approvedByUser) "✓ تمت الموافقة — جاهز للتصدير" else "اعتماد الخطة والسماح بالتصدير")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiVideoGenerationPanel(
    selectedModule: AiGenModuleKind,
    cloudConsentAccepted: Boolean,
    scenes: List<GeneratedSceneDraft>,
    imageToVideoUri: String?,
    onPickImageForAnim: () -> Unit,
    onPickSceneLocalImage: (sceneId: String) -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    var topicPrompt by remember { mutableStateOf("") }
    var sceneCount by remember { mutableIntStateOf(4) }
    var imgAnimDuration by remember { mutableIntStateOf(6) }
    var imgZoom by remember { mutableFloatStateOf(1.18f) }
    var imgHeadline by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Explicit disclosure card required before optional cloud/paid AI features
        ElevatedCard(
            colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Cloud, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("إفصاح الشفافية والتكلفة والخصوصية", fontWeight = FontWeight.Bold)
                }
                Text(
                    "• الوظائف الأساسية (القص، المونتاج، Beat Sync، التحريك المحلي للصورة، العروض، الإعلانات، الأغلفة) تعمل محلياً مجاناً دون رفع ملفات.\n" +
                        "• توليد صور/إطارات بالذكاء الاصطناعي السحابي (Text/Image-to-Video Cloud) اختياري ويتطلب خطة Firebase Blaze أو مزوّداً مدفوعاً واتصال إنترنت، ويُرسل النص/الصورة للمعالجة السحابية.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("أوافق على استخدام التوليد السحابي الاختياري", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    Switch(
                        checked = cloudConsentAccepted,
                        onCheckedChange = viewModel::setCloudAiConsent,
                        modifier = Modifier.testTag("cloud_ai_consent_switch")
                    )
                }
            }
        }

        SectionCard(title = "وحدات التوليد الذكي", icon = Icons.Default.AutoAwesome) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiGenModuleKind.entries.forEach { mod ->
                        FilterChip(
                            selected = selectedModule == mod,
                            onClick = { viewModel.selectGenModule(mod) },
                            label = { Text(mod.labelAr) }
                        )
                    }
                }
                Text(selectedModule.summaryAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                when (selectedModule) {
                    AiGenModuleKind.SCRIPT_GENERATOR,
                    AiGenModuleKind.MULTI_SCENE_GENERATION,
                    AiGenModuleKind.TEXT_TO_VIDEO -> {
                        OutlinedTextField(
                            value = topicPrompt,
                            onValueChange = { topicPrompt = it },
                            label = { Text("فكرة الفيديو أو السيناريو المطلوب") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val countRange = SliderSafety.safeSliderRange(2f, 8f)
                        Text("عدد المشاهد: $sceneCount")
                        Slider(
                            value = SliderSafety.safeSliderValue(sceneCount.toFloat(), countRange),
                            onValueChange = { sceneCount = it.roundToInt() },
                            valueRange = countRange
                        )
                        Button(
                            onClick = { viewModel.generateScriptAndScenes(topicPrompt, sceneCount) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("توليد السيناريو وتقسيم المشاهد")
                        }
                    }

                    AiGenModuleKind.IMAGE_TO_VIDEO -> {
                        FilledTonalButton(onClick = onPickImageForAnim) {
                            Text(if (imageToVideoUri != null) "تغيير الصورة المختارة" else "اختيار صورة لتحريكها محلياً")
                        }
                        if (imageToVideoUri != null) {
                            Text("المسار: ${Uri.parse(imageToVideoUri).lastPathSegment}", style = MaterialTheme.typography.bodySmall)
                        }
                        val dRange = SliderSafety.safeSliderRange(2f, 15f)
                        Text("المدة: $imgAnimDuration ث")
                        Slider(
                            value = SliderSafety.safeSliderValue(imgAnimDuration.toFloat(), dRange),
                            onValueChange = { imgAnimDuration = it.roundToInt() },
                            valueRange = dRange
                        )
                        val zRange = SliderSafety.safeSliderRange(1.05f, 1.40f)
                        Text("حركة التقريب (Zoom): ${Formatters.wrapLtr(String.format("%.2fx", imgZoom))}")
                        Slider(
                            value = SliderSafety.safeSliderValue(imgZoom, zRange),
                            onValueChange = { imgZoom = it },
                            valueRange = zRange
                        )
                        OutlinedTextField(
                            value = imgHeadline,
                            onValueChange = { imgHeadline = it },
                            label = { Text("نص إضافي فوق الصورة (اختياري)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { viewModel.exportImageToAnimatedVideo(imgAnimDuration, imgZoom, imgHeadline) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("تحويل الصورة إلى فيديو MP4 محلياً")
                        }
                    }
                }
            }
        }

        if (scenes.isNotEmpty()) {
            SectionCard(title = "المشاهد المولدة (${scenes.size})", icon = Icons.Default.Movie) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    scenes.forEach { sc ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${sc.sceneNumber}. ${sc.title} (${sc.durationSec}ث)", fontWeight = FontWeight.Bold)
                                if (sc.narration.isNotBlank()) {
                                    Text("السرد: ${sc.narration}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (sc.visualCue.isNotBlank()) {
                                    Text("الوصف البصري: ${sc.visualCue}", style = MaterialTheme.typography.labelSmall)
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(onClick = { onPickSceneLocalImage(sc.id) }) {
                                        Text(if (sc.attachedMediaUri != null) "تغيير صورة المشهد" else "ربط صورة محلية")
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.generateCloudVisualForScene(sc.id) },
                                        enabled = cloudConsentAccepted
                                    ) {
                                        Text("توليد إطار سحابي (Blaze)")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoMontageAiPanel(
    selectedStyle: AutoMontageStyle,
    report: AutoMontageReport?,
    mediaCount: Int,
    onPickMedia: () -> Unit,
    viewModel: AiVideoCreatorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "المونتاج التلقائي الذكي (Auto Montage AI)", icon = Icons.Default.AutoAwesome) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "يحلل حدة الصورة، اهتزاز الكاميرا، مناطق الصمت، تغير المشاهد، واللقطات المتكررة لإخراج أنظف مونتاج تلقائي مع إمكانية استعادة أي مقطع مستبعد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickMedia) {
                        Text("الملفات المختارة ($mediaCount)")
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutoMontageStyle.entries.forEach { st ->
                        FilterChip(
                            selected = selectedStyle == st,
                            onClick = { viewModel.setAutoMontageStyle(st) },
                            label = { Text(st.labelAr) }
                        )
                    }
                }
                Button(
                    onClick = { viewModel.runAutoMontageAnalysis() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_montage_analyze_btn")
                ) {
                    Text("تحليل اللقطات وبناء المونتاج التلقائي")
                }
            }
        }

        if (report != null) {
            SectionCard(title = "نتائج التحليل (${report.includedSegments.size} مقبول / ${report.excludedSegments.size} مستبعد)", icon = Icons.Default.Warning) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(report.summaryAr, style = MaterialTheme.typography.bodySmall)
                    report.segments.forEach { seg ->
                        val bg = if (seg.isIncluded) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = bg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "${seg.sourceTitle} [${Formatters.formatDurationMs(seg.startMs)} - ${Formatters.formatDurationMs(seg.endMs)}]",
                                        fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        "${seg.tag.labelAr} • حدة: ${(seg.sharpnessScore * 100).roundToInt()}٪ • اهتزاز: ${(seg.shakeScore * 100).roundToInt()}٪",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (seg.exclusionReasonAr.isNotBlank() && !seg.isIncluded) {
                                        Text(seg.exclusionReasonAr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { viewModel.toggleMontageSegmentIncluded(seg.id) },
                                    modifier = Modifier.testTag("montage_toggle_${seg.id}")
                                ) {
                                    Icon(
                                        if (seg.isIncluded) Icons.Default.Delete else Icons.Default.Restore,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (seg.isIncluded) "استبعاد" else "استعادة")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

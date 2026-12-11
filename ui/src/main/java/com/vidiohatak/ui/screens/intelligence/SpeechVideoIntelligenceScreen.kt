package com.vidiohatak.ui.screens.intelligence

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.IntelligenceCapabilityDisclosure
import com.vidiohatak.domain.IntelligenceStudioTab
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.viewmodel.SpeechVideoIntelligenceViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeechVideoIntelligenceScreen(
    initialUri: String? = null,
    viewModel: SpeechVideoIntelligenceViewModel,
    onJumpToPlayer: (uri: String, title: String, isAudio: Boolean, seekMs: Long?) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val videoUri by viewModel.selectedVideoUri.collectAsStateWithLifecycle()
    val videoTitle by viewModel.selectedVideoTitle.collectAsStateWithLifecycle()
    val durationMs by viewModel.selectedDurationMs.collectAsStateWithLifecycle()
    val cloudConsent by viewModel.cloudConsentGranted.collectAsStateWithLifecycle()
    val sourceLang by viewModel.sourceLanguage.collectAsStateWithLifecycle()
    val includeSpeakerTurns by viewModel.includeSpeakerTurns.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val busyMsg by viewModel.busyMessage.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val segments by viewModel.transcriptSegments.collectAsStateWithLifecycle()
    val transcriptQuery by viewModel.transcriptSearchQuery.collectAsStateWithLifecycle()
    val detectedLangs by viewModel.detectedLanguages.collectAsStateWithLifecycle()
    val ocrHits by viewModel.ocrHits.collectAsStateWithLifecycle()
    val indexedVideos by viewModel.indexedVideos.collectAsStateWithLifecycle()
    val contentSearchQuery by viewModel.contentSearchQuery.collectAsStateWithLifecycle()
    val searchMatches by viewModel.searchMatches.collectAsStateWithLifecycle()
    val summary by viewModel.summaryResult.collectAsStateWithLifecycle()
    val qaHistory by viewModel.qaHistory.collectAsStateWithLifecycle()
    val subtitleTargetLang by viewModel.subtitleTargetLanguage.collectAsStateWithLifecycle()
    val dubbingState by viewModel.dubbingState.collectAsStateWithLifecycle()
    val lectureReport by viewModel.lectureReport.collectAsStateWithLifecycle()
    val studyBundle by viewModel.studyBundle.collectAsStateWithLifecycle()
    val studyPosMs by viewModel.studyCurrentPosMs.collectAsStateWithLifecycle()
    val studyLoopEnabled by viewModel.studyLoopEnabled.collectAsStateWithLifecycle()
    val studyLoopA by viewModel.studyLoopAMs.collectAsStateWithLifecycle()
    val studyLoopB by viewModel.studyLoopBMs.collectAsStateWithLifecycle()
    val seekRequest by viewModel.seekRequest.collectAsStateWithLifecycle()
    val lastExported by viewModel.lastExportedOutput.collectAsStateWithLifecycle()

    var showDisclosureDialog by remember { mutableStateOf(false) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.loadVideo(uri.toString())
    }

    LaunchedEffect(initialUri) {
        if (!initialUri.isNullOrBlank()) {
            viewModel.loadVideo(initialUri)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg -> onShowMessage(msg) }
    }

    if (showDisclosureDialog) {
        IntelligenceDisclosureDialog(onDismiss = { showDisclosureDialog = false })
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("التفريغ والترجمة والدبلجة والبحث الذكي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("intel_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = { showDisclosureDialog = true }, modifier = Modifier.testTag("intel_disclosure_button")) {
                        Icon(Icons.Default.Info, contentDescription = "النماذج واللغات والتكاليف والقيود")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SectionCard(title = "الفيديو النشط وموافقة المعالجة السحابية", icon = Icons.Default.VideoFile) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = videoTitle.ifBlank { "لم يتم اختيار فيديو بعد" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (durationMs > 0L) {
                                    Text(
                                        text = "المدة: ${Formatters.wrapLtr(Formatters.formatDurationMs(durationMs))}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                },
                                modifier = Modifier.testTag("intel_pick_video_button")
                            ) {
                                Text("اختيار فيديو")
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.CloudDone, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "أوافق على إرسال الصوت المضغوط / إطارات مختارة عبر Firebase AI Logic للمعالجة عند الضغط فقط.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Switch(
                                    checked = cloudConsent,
                                    onCheckedChange = viewModel::grantCloudConsent,
                                    modifier = Modifier.testTag("intel_cloud_consent_switch")
                                )
                            }
                        }
                    }
                }

                if (isBusy) {
                    item {
                        SectionCard(title = busyMsg.ifBlank { "جارٍ التنفيذ..." }, icon = Icons.Default.Info) {
                            LinearProgressIndicator(progress = { progress.coerceIn(0.05f, 1f) }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                lastExported?.let { (outUri, isVid) ->
                    item {
                        FilledTonalButton(
                            onClick = { onJumpToPlayer(outUri, "الملف المصدّر", !isVid, null) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تشغيل أحدث ملف تم تصديره الآن")
                        }
                    }
                }

                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(IntelligenceStudioTab.entries) { tab ->
                            FilterChip(
                                selected = activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                label = { Text(tab.labelAr) },
                                modifier = Modifier.testTag("intel_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                item {
                    val jumpToCurrent: (Long) -> Unit = { ts ->
                        val uri = videoUri
                        if (!uri.isNullOrBlank()) {
                            onJumpToPlayer(uri, videoTitle.ifBlank { "فيديو" }, false, ts)
                        }
                    }
                    val hasTranscriptOrOcr = segments.isNotEmpty() || ocrHits.isNotEmpty()

                    when (activeTab) {
                        IntelligenceStudioTab.SPEECH_TO_TEXT -> SpeechToTextPanel(
                            hasVideo = !videoUri.isNullOrBlank(),
                            isBusy = isBusy,
                            sourceLanguage = sourceLang,
                            includeSpeakerTurns = includeSpeakerTurns,
                            detectedLanguages = detectedLangs,
                            segments = segments,
                            transcriptSearchQuery = transcriptQuery,
                            onSelectLanguage = viewModel::setSourceLanguage,
                            onToggleSpeakerTurns = viewModel::setIncludeSpeakerTurns,
                            onStartTranscribe = viewModel::runSpeechToText,
                            onSplitSentences = viewModel::splitSentencesLocally,
                            onSearchQueryChange = viewModel::setTranscriptSearchQuery,
                            onUpdateSegment = viewModel::updateTranscriptSegment,
                            onExportTxt = { viewModel.exportTranscriptTxt(useTranslation = false) },
                            onExportSrt = { viewModel.exportSubtitleFile(asVtt = false, useTranslation = false) },
                            onExportVtt = { viewModel.exportSubtitleFile(asVtt = true, useTranslation = false) },
                            onJumpToMoment = jumpToCurrent
                        )

                        IntelligenceStudioTab.CONTENT_SEARCH -> VideoContentSearchPanel(
                            indexedVideos = indexedVideos,
                            query = contentSearchQuery,
                            matches = searchMatches,
                            onQueryChange = viewModel::searchVideoContent,
                            onExecuteSearch = viewModel::searchVideoContent,
                            onJumpToMatch = { uri, title, ts -> onJumpToPlayer(uri, title, false, ts) }
                        )

                        IntelligenceStudioTab.OCR_SEARCH -> OcrVideoSearchPanel(
                            hasVideo = !videoUri.isNullOrBlank(),
                            isBusy = isBusy,
                            ocrHits = ocrHits,
                            onExtractOcr = viewModel::runOcrExtraction,
                            onJumpToMoment = jumpToCurrent
                        )

                        IntelligenceStudioTab.SUMMARIZER -> VideoSummarizerPanel(
                            hasContent = hasTranscriptOrOcr,
                            isBusy = isBusy,
                            summary = summary,
                            onGenerateSummary = viewModel::generateSummary,
                            onJumpToMoment = jumpToCurrent
                        )

                        IntelligenceStudioTab.ASK_VIDEO -> AskAboutVideoPanel(
                            hasContent = hasTranscriptOrOcr,
                            isBusy = isBusy,
                            qaHistory = qaHistory,
                            onAskQuestion = viewModel::askAboutVideo,
                            onJumpToMoment = jumpToCurrent
                        )

                        IntelligenceStudioTab.AUTO_SUBTITLES -> AutoSubtitleStudioPanel(
                            hasVideo = !videoUri.isNullOrBlank(),
                            isBusy = isBusy,
                            segments = segments,
                            targetLanguage = subtitleTargetLang,
                            onSelectTargetLanguage = viewModel::setSubtitleTargetLanguage,
                            onTranslateSubtitles = viewModel::translateSegments,
                            onUpdateSegment = viewModel::updateTranscriptSegment,
                            onExportSrt = { tr -> viewModel.exportSubtitleFile(asVtt = false, useTranslation = tr) },
                            onExportVtt = { tr -> viewModel.exportSubtitleFile(asVtt = true, useTranslation = tr) },
                            onBurnInSubtitlesVideo = viewModel::burnSubtitlesIntoNewVideo
                        )

                        IntelligenceStudioTab.AI_DUBBING -> AiDubbingStudioPanel(
                            hasVideo = !videoUri.isNullOrBlank(),
                            isBusy = isBusy,
                            dubbingState = dubbingState,
                            onUpdateConfig = viewModel::updateDubbingConfig,
                            onTranscribeFirst = viewModel::runSpeechToText,
                            onTranslateForDubbing = viewModel::translateSegments,
                            onEditSegmentText = viewModel::updateDubbingSegmentText,
                            onSynthesizeSegments = viewModel::synthesizeDubbingSegments,
                            onSyncAndExportMp4 = viewModel::syncAndExportDubbedMp4,
                            onPlayExportedVideo = { uri, title -> onJumpToPlayer(uri, title, false, null) }
                        )

                        IntelligenceStudioTab.SPEAKER_LECTURE -> SpeakerAndLecturePanel(
                            hasContent = hasTranscriptOrOcr,
                            isBusy = isBusy,
                            report = lectureReport,
                            onAnalyzeLecture = viewModel::analyzeSpeakerLecture,
                            onExportNotes = viewModel::exportLectureNotes,
                            onJumpToMoment = jumpToCurrent
                        )

                        IntelligenceStudioTab.STUDY_MODE -> StudyModePanel(
                            videoUri = videoUri,
                            videoTitle = videoTitle.ifBlank { "فيديو المذاكرة" },
                            hasContent = hasTranscriptOrOcr,
                            isBusy = isBusy,
                            studyBundle = studyBundle,
                            currentPosMs = studyPosMs,
                            loopEnabled = studyLoopEnabled,
                            loopAMs = studyLoopA,
                            loopBMs = studyLoopB,
                            seekRequest = seekRequest,
                            onPositionChanged = viewModel::updateStudyPlayhead,
                            onSetLoopA = viewModel::setStudyLoopA,
                            onSetLoopB = viewModel::setStudyLoopB,
                            onToggleLoop = viewModel::toggleStudyLoop,
                            onClearLoop = viewModel::clearStudyLoop,
                            onSeekTo = viewModel::requestStudySeek,
                            onAddNote = { txt -> viewModel.addStudyNote(txt) },
                            onExtractExcerpt = viewModel::extractTranscriptExcerptAtPlayhead,
                            onDeleteNote = viewModel::deleteStudyNote,
                            onSaveConcept = viewModel::saveStudyConcept,
                            onGenerateStudyKit = viewModel::generateStudyKit,
                            onAnswerQuiz = viewModel::answerStudyQuiz,
                            onToggleCardMastered = viewModel::toggleFlashcardMastered
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IntelligenceDisclosureDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("النماذج واللغات والتكاليف والقيود") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("النماذج المستخدمة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "• التفريغ والترجمة وOCR والتلخيص والأسئلة والمحاضرات والمذاكرة: ${IntelligenceCapabilityDisclosure.PRIMARY_MODEL} (واحتياطي ${IntelligenceCapabilityDisclosure.FALLBACK_MODEL}).\n" +
                        "• النطق في الدبلجة: Android TTS المحلي (افتراضي ومجاني) + خيار سحابي ${IntelligenceCapabilityDisclosure.CLOUD_TTS_MODEL}.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text("اللغات المدعومة:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(IntelligenceCapabilityDisclosure.supportedLanguagesSummaryAr, style = MaterialTheme.typography.bodySmall)
                Text("التكاليف ومتطلبات Blaze:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(IntelligenceCapabilityDisclosure.pricingAndRequirementsAr, style = MaterialTheme.typography.bodySmall)
                Text("القيود ودقة النتائج:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(IntelligenceCapabilityDisclosure.accuracyAndEthicsLimitationsAr, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("فهمت") }
        }
    )
}

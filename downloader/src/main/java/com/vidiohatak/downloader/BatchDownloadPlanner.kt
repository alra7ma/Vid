package com.vidiohatak.downloader

import com.vidiohatak.domain.BatchDownloadReport
import com.vidiohatak.domain.BatchLinkEntry
import com.vidiohatak.domain.DownloadPriority
import com.vidiohatak.domain.LinkSource
import com.vidiohatak.domain.QualityPreset
import com.vidiohatak.linkresolver.SmartLinkImportParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

class BatchDownloadPlanner(
    private val importParser: SmartLinkImportParser,
    private val smartMediaAnalyzer: SmartMediaAnalyzer
) {
    fun extractEntries(
        rawContent: String,
        source: LinkSource,
        fileName: String = "batch"
    ): List<BatchLinkEntry> {
        val parsed = importParser.parseTextOrJson(rawContent, source, fileName)
        return parsed.distinctBy { it.canonicalUrl }.map { item ->
            BatchLinkEntry(
                id = UUID.randomUUID().toString(),
                rawUrl = item.url,
                canonicalUrl = item.canonicalUrl,
                title = item.title,
                platform = item.platform,
                isSelected = true,
                statusLabel = if (item.isDirectDownloadable) "مرشح مباشر" else "فحص الصلاحية والقيود",
                canDownload = item.isDirectDownloadable,
                restrictionReason = item.restrictionReason
            )
        }
    }

    suspend fun analyzeBatch(
        entries: List<BatchLinkEntry>,
        preset: QualityPreset
    ): List<BatchLinkEntry> = withContext(Dispatchers.IO) {
        entries.map { entry ->
            if (!entry.isSelected) {
                entry
            } else {
                val analysis = runCatching { smartMediaAnalyzer.analyze(entry.rawUrl) }.getOrNull()
                if (analysis == null) {
                    entry.copy(
                        statusLabel = "فشل الفحص",
                        canDownload = false,
                        restrictionReason = "تعذر تحليل الرابط أو الاتصال بالخادم."
                    )
                } else {
                    val chosen = UltimateQualitySelector.selectQuality(analysis.qualityOptions, preset)
                    entry.copy(
                        title = analysis.title,
                        platform = analysis.platform,
                        analysis = analysis,
                        selectedQuality = chosen,
                        statusLabel = if (analysis.isDownloadable && chosen != null) {
                            "جاهز (${chosen.label})"
                        } else {
                            "غير متاح للتنزيل"
                        },
                        canDownload = analysis.isDownloadable && chosen != null,
                        restrictionReason = analysis.restrictionNote
                    )
                }
            }
        }
    }

    suspend fun executeBatch(
        entries: List<BatchLinkEntry>,
        preset: QualityPreset,
        priority: DownloadPriority,
        downloadController: DownloadController
    ): BatchDownloadReport {
        val selected = entries.filter { it.isSelected }
        var enqueued = 0
        var failedAnalysis = 0
        var skippedRestricted = 0
        var duplicateSkipped = 0
        val details = mutableListOf<String>()

        for (entry in selected) {
            val analysis = entry.analysis ?: runCatching { smartMediaAnalyzer.analyze(entry.rawUrl) }.getOrNull()
            if (analysis == null) {
                failedAnalysis++
                details.add("فشل فحص: ${entry.title}")
                continue
            }
            if (!analysis.isDownloadable) {
                skippedRestricted++
                details.add("مقيّد (${analysis.platform.labelAr}): ${analysis.title}")
                continue
            }
            val quality = entry.selectedQuality
                ?: UltimateQualitySelector.selectQuality(analysis.qualityOptions, preset)
            if (quality == null) {
                failedAnalysis++
                details.add("لا توجد جودة متاحة: ${analysis.title}")
                continue
            }
            when (val outcome = downloadController.enqueueSmartDownload(analysis, quality, priority)) {
                is EnqueueOutcome.Enqueued -> {
                    enqueued++
                    details.add("أُضيف: ${analysis.title} (${quality.label})")
                }
                is EnqueueOutcome.DuplicateSkipped -> {
                    duplicateSkipped++
                    details.add("تم تخطي المكرر: ${analysis.title}")
                }
                is EnqueueOutcome.Rejected -> {
                    skippedRestricted++
                    details.add("مرفوض: ${outcome.reason}")
                }
            }
        }

        return BatchDownloadReport(
            totalRequested = selected.size,
            enqueuedCount = enqueued,
            failedAnalysisCount = failedAnalysis,
            skippedRestrictedCount = skippedRestricted,
            duplicateSkippedCount = duplicateSkipped,
            details = details
        )
    }
}

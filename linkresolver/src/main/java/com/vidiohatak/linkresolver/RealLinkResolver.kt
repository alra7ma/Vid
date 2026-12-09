package com.vidiohatak.linkresolver

import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.LinkAnalysisResult
import com.vidiohatak.domain.LinkInspectionReport
import okhttp3.OkHttpClient

class RealLinkResolver(
    okHttpClient: OkHttpClient,
    private val inspectorEngine: LinkInspectorEngine = LinkInspectorEngine(okHttpClient)
) {
    suspend fun inspectUrl(rawUrl: String): LinkInspectionReport = inspectorEngine.inspect(rawUrl)

    fun quickClassify(rawUrl: String): LinkInspectionReport = inspectorEngine.quickClassify(rawUrl)

    suspend fun analyzeUrl(rawUrl: String): AppResult<LinkAnalysisResult> {
        val report = inspectorEngine.inspect(rawUrl)
        if (!report.isValidSyntax || !report.isSecuritySafe) {
            return AppResult.Error(report.securityNote ?: report.errors.firstOrNull() ?: "الرابط غير صالح أو غير آمن.")
        }
        if (!report.isReachable && report.errors.isNotEmpty() && report.youtubeMetadata == null) {
            return AppResult.Error(report.errors.first())
        }
        return AppResult.Success(report.toLinkAnalysisResult())
    }
}

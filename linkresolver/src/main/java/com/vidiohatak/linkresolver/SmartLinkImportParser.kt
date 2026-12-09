package com.vidiohatak.linkresolver

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.InboxAnalysisStatus
import com.vidiohatak.domain.LinkSource
import com.vidiohatak.domain.SmartInboxItem
import com.vidiohatak.linkresolver.youtube.GoogleTakeoutParser
import java.util.UUID

class SmartLinkImportParser(
    private val securityValidator: LinkSecurityValidator = LinkSecurityValidator(),
    private val adapterRegistry: PlatformAdapterRegistry = PlatformAdapterRegistry(),
    private val takeoutParser: GoogleTakeoutParser = GoogleTakeoutParser()
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val exportAdapter = moshi.adapter<List<Map<String, Any?>>>(
        Types.newParameterizedType(
            List::class.java,
            Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        )
    ).indent("  ")

    fun parseTextOrJson(
        content: String,
        source: LinkSource,
        fileName: String = "import"
    ): List<SmartInboxItem> {
        val trimmed = content.trim()
        if (trimmed.isBlank()) return emptyList()

        val candidates: List<Pair<String, String?>> = when {
            source == LinkSource.JSON_IMPORT || trimmed.startsWith("[") || trimmed.startsWith("{") -> {
                takeoutParser.parse(trimmed, fileName).map { it.url to it.title }
            }
            fileName.endsWith(".csv", ignoreCase = true) -> {
                takeoutParser.parse(trimmed, fileName).map { it.url to it.title }
            }
            else -> Formatters.extractAllUrls(trimmed).map { it to null }
        }

        val now = System.currentTimeMillis()
        return candidates
            .mapNotNull { (rawUrl, hintTitle) ->
                val sec = securityValidator.validate(rawUrl)
                if (!sec.isValidSyntax || !sec.isSafe) return@mapNotNull null
                val canonical = securityValidator.canonicalizeUrl(sec.normalizedUrl)
                val match = adapterRegistry.resolve(canonical, securityValidator)
                val cap = PlatformCapabilityRegistry.getCapability(match.platform)
                SmartInboxItem(
                    id = UUID.randomUUID().toString(),
                    url = sec.normalizedUrl,
                    canonicalUrl = canonical,
                    title = hintTitle?.takeIf { it.isNotBlank() }
                        ?: match.extractedId?.let { "${match.platform.labelAr} • $it" }
                        ?: sec.domain,
                    platform = match.platform,
                    contentType = match.contentType,
                    source = source,
                    analysisStatus = InboxAnalysisStatus.PENDING,
                    isDirectDownloadable = cap.canDirectDownload,
                    restrictionReason = if (!cap.canDirectDownload) cap.knownRestrictions else null,
                    receivedAtMs = now,
                    updatedAtMs = now
                )
            }
            .distinctBy { it.canonicalUrl }
    }

    fun exportAsTxt(items: List<SmartInboxItem>): String {
        return items.joinToString("\n") { it.url }
    }

    fun exportAsJson(items: List<SmartInboxItem>): String {
        val payload = items.map { item ->
            mapOf(
                "id" to item.id,
                "url" to item.url,
                "canonicalUrl" to item.canonicalUrl,
                "title" to item.title,
                "platform" to item.platform.name,
                "contentType" to item.contentType.name,
                "source" to item.source.name,
                "analysisStatus" to item.analysisStatus.name,
                "downloadStatus" to item.downloadStatus?.name,
                "isDirectDownloadable" to item.isDirectDownloadable,
                "receivedAtMs" to item.receivedAtMs
            )
        }
        return exportAdapter.toJson(payload)
    }
}

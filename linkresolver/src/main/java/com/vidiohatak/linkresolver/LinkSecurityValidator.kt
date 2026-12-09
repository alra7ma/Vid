package com.vidiohatak.linkresolver

import com.vidiohatak.core.Formatters
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

data class SecurityValidationResult(
    val isValidSyntax: Boolean,
    val isSafe: Boolean,
    val normalizedUrl: String,
    val domain: String,
    val reason: String? = null
)

class LinkSecurityValidator(
    private val allowLoopbackForTesting: Boolean = false
) {
    private val blockedSchemes = setOf(
        "javascript", "data", "file", "content", "vbscript", "ftp", "intent", "tel", "mailto", "sms"
    )

    private val blockedHosts = setOf(
        "localhost",
        "localhost.localdomain",
        "ip6-localhost",
        "ip6-loopback",
        "metadata.google.internal",
        "169.254.169.254"
    )

    fun validate(rawUrl: String): SecurityValidationResult {
        val cleaned = Formatters.cleanUrl(rawUrl)
        if (cleaned.isBlank()) {
            return SecurityValidationResult(
                isValidSyntax = false,
                isSafe = false,
                normalizedUrl = "",
                domain = "",
                reason = "الرابط فارغ"
            )
        }

        val scheme = cleaned.substringBefore(':', missingDelimiterValue = "").lowercase()
        if (scheme in blockedSchemes) {
            return SecurityValidationResult(
                isValidSyntax = false,
                isSafe = false,
                normalizedUrl = cleaned,
                domain = "",
                reason = "تم رفض المخطط غير الموثوق ($scheme:) لأسباب أمنية."
            )
        }

        val parsed = cleaned.toHttpUrlOrNull()
            ?: return SecurityValidationResult(
                isValidSyntax = false,
                isSafe = false,
                normalizedUrl = cleaned,
                domain = "",
                reason = "صيغة الرابط غير صالحة. يجب استخدام http:// أو https://"
            )

        if (parsed.scheme != "http" && parsed.scheme != "https") {
            return SecurityValidationResult(
                isValidSyntax = false,
                isSafe = false,
                normalizedUrl = cleaned,
                domain = parsed.host,
                reason = "يُسمح فقط بروابط http و https."
            )
        }

        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return SecurityValidationResult(
                isValidSyntax = true,
                isSafe = false,
                normalizedUrl = parsed.toString(),
                domain = parsed.host,
                reason = "تم حظر الرابط لاحتوائه على بيانات اعتماد مضمّنة في العنوان."
            )
        }

        val host = parsed.host.lowercase().trimEnd('.')
        if (host.isBlank()) {
            return SecurityValidationResult(
                isValidSyntax = false,
                isSafe = false,
                normalizedUrl = parsed.toString(),
                domain = "",
                reason = "اسم النطاق فارغ أو غير صالح."
            )
        }

        if (!allowLoopbackForTesting) {
            if (host in blockedHosts || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) {
                return SecurityValidationResult(
                    isValidSyntax = true,
                    isSafe = false,
                    normalizedUrl = parsed.toString(),
                    domain = host,
                    reason = "تم حظر النطاق الداخلي أو المحلي ($host) لحماية الشبكة."
                )
            }

            if (isIpLiteralBlocked(host)) {
                return SecurityValidationResult(
                    isValidSyntax = true,
                    isSafe = false,
                    normalizedUrl = parsed.toString(),
                    domain = host,
                    reason = "تم حظر عنوان IP الخاص أو المحلي ($host) لأسباب أمنية."
                )
            }
        }

        return SecurityValidationResult(
            isValidSyntax = true,
            isSafe = true,
            normalizedUrl = parsed.toString(),
            domain = host,
            reason = null
        )
    }

    fun canonicalizeUrl(rawUrl: String): String {
        val cleaned = Formatters.cleanUrl(rawUrl)
        val parsed = cleaned.toHttpUrlOrNull() ?: return cleaned
        val stripTracking = setOf(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "fbclid", "gclid", "igshid", "igsh", "ref_src", "ref_url"
        )
        val builder = parsed.newBuilder().fragment(null)
        if (parsed.querySize > 0) {
            val kept = mutableListOf<Pair<String, String?>>()
            for (i in 0 until parsed.querySize) {
                val name = parsed.queryParameterName(i)
                if (name.lowercase() !in stripTracking) {
                    kept.add(name to parsed.queryParameterValue(i))
                }
            }
            builder.query(null)
            kept.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        }
        return builder.build().toString()
    }

    private fun isIpLiteralBlocked(host: String): Boolean {
        val cleanIp = host.trim('[', ']')
        val looksLikeIp = cleanIp.all { it.isDigit() || it == '.' } || cleanIp.contains(':')
        if (!looksLikeIp) return false
        val addr = runCatching { InetAddress.getByName(cleanIp) }.getOrNull() ?: return false
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isMulticastAddress || addr.isSiteLocalAddress
        ) {
            return true
        }
        return when (addr) {
            is Inet4Address -> {
                val b = addr.address
                val first = b[0].toInt() and 0xFF
                val second = b[1].toInt() and 0xFF
                first == 0 ||
                    first == 10 ||
                    first == 127 ||
                    (first == 100 && second in 64..127) ||
                    (first == 169 && second == 254) ||
                    (first == 172 && second in 16..31) ||
                    (first == 192 && second == 168)
            }
            is Inet6Address -> {
                val first = addr.address[0].toInt() and 0xFF
                (first and 0xFE) == 0xFC // Unique local fc00::/7
            }
            else -> false
        }
    }

    fun isShortenerHost(url: HttpUrl): Boolean {
        val host = url.host.lowercase()
        return host in setOf(
            "youtu.be", "fb.watch", "instagr.am", "vt.tiktok.com", "vm.tiktok.com",
            "t.co", "bit.ly", "tinyurl.com", "rb.gy", "is.gd", "shorturl.at", "ow.ly"
        )
    }
}

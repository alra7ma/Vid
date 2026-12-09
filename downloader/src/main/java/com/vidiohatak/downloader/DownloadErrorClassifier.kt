package com.vidiohatak.downloader

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.math.pow

data class ClassifiedDownloadError(
    val arabicMessage: String,
    val httpCode: Int? = null,
    val isRetryable: Boolean,
    val isExpiredLink: Boolean = false
)

object DownloadErrorClassifier {

    fun classifyHttpCode(code: Int): ClassifiedDownloadError {
        return when (code) {
            403, 410 -> ClassifiedDownloadError(
                arabicMessage = "انتهت صلاحية رابط التنزيل أو تم رفض الوصول (HTTP $code). أعد تحليل الرابط.",
                httpCode = code,
                isRetryable = false,
                isExpiredLink = true
            )
            404 -> ClassifiedDownloadError(
                arabicMessage = "الملف المطلوب غير موجود على الخادم (HTTP 404).",
                httpCode = code,
                isRetryable = false,
                isExpiredLink = true
            )
            401 -> ClassifiedDownloadError(
                arabicMessage = "يتطلب هذا الملف تصريح وصول أو تسجيل دخول (HTTP 401).",
                httpCode = code,
                isRetryable = false
            )
            416 -> ClassifiedDownloadError(
                arabicMessage = "نطاق الاستئناف غير متوافق مع الخادم (HTTP 416).",
                httpCode = code,
                isRetryable = true
            )
            429, 500, 502, 503, 504 -> ClassifiedDownloadError(
                arabicMessage = "الخادم مشغول أو متعذر مؤقتاً (HTTP $code). ستتم إعادة المحاولة.",
                httpCode = code,
                isRetryable = true
            )
            in 400..499 -> ClassifiedDownloadError(
                arabicMessage = "رفض الخادم الطلب برمز خطأ ($code).",
                httpCode = code,
                isRetryable = false
            )
            else -> ClassifiedDownloadError(
                arabicMessage = "استجابة غير متوقعة من الخادم (HTTP $code).",
                httpCode = code,
                isRetryable = true
            )
        }
    }

    fun classifyException(throwable: Throwable): ClassifiedDownloadError {
        return when (throwable) {
            is UnknownHostException -> ClassifiedDownloadError(
                arabicMessage = "تعذر الوصول إلى الخادم؛ تحقق من اتصال الإنترنت.",
                isRetryable = true
            )
            is SocketTimeoutException, is InterruptedIOException -> ClassifiedDownloadError(
                arabicMessage = "انتهت مهلة الاتصال بالخادم أثناء التنزيل.",
                isRetryable = true
            )
            is ConnectException -> ClassifiedDownloadError(
                arabicMessage = "انقطع الاتصال بالخادم أو رُفض الاتصال.",
                isRetryable = true
            )
            is IOException -> ClassifiedDownloadError(
                arabicMessage = "خطأ إدخال/إخراج أو انقطاع الشبكة: ${throwable.localizedMessage ?: "اتصال غير مستقر"}",
                isRetryable = true
            )
            else -> ClassifiedDownloadError(
                arabicMessage = throwable.localizedMessage ?: "حدث خطأ غير متوقع أثناء التنزيل.",
                isRetryable = false
            )
        }
    }

    fun computeRetryDelaySeconds(retryAttempt: Int): Long {
        val safeAttempt = retryAttempt.coerceAtLeast(1)
        return (5.0 * 3.0.pow((safeAttempt - 1).toDouble())).toLong().coerceAtMost(180L)
    }
}

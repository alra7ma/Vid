package com.vidiohatak.network

import android.os.Build
import com.vidiohatak.domain.LanIncomingApprovalRequest
import com.vidiohatak.domain.LanTransferFileEntry
import com.vidiohatak.domain.LanTransferSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID

/**
 * Local Wi-Fi transfer session server.
 * NEVER auto-starts on app launch. Starts ONLY when the user explicitly starts a session,
 * gates access behind per-device approval, and closes immediately on stopSession().
 */
class LanTransferServerManager(
    private val receiveDestinationDirProvider: () -> File
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _sessionState = MutableStateFlow(
        LanTransferSessionState(
            isRunning = false,
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        )
    )
    val sessionState: StateFlow<LanTransferSessionState> = _sessionState.asStateFlow()

    fun addSharedFile(file: File, mimeType: String = "application/octet-stream") {
        if (!file.exists() || file.length() <= 0L) return
        val entry = LanTransferFileEntry(
            id = UUID.randomUUID().toString().take(8),
            name = file.name,
            path = file.absolutePath,
            sizeBytes = file.length(),
            mimeType = mimeType
        )
        val current = _sessionState.value
        val updated = (current.sharedFiles.filterNot { it.path == file.absolutePath } + entry)
        _sessionState.value = current.copy(
            sharedFiles = updated,
            statusLog = (listOf("تمت إضافة للمشاركة المحلية: ${file.name}") + current.statusLog).take(20)
        )
    }

    fun removeSharedFile(id: String) {
        val current = _sessionState.value
        _sessionState.value = current.copy(sharedFiles = current.sharedFiles.filterNot { it.id == id })
    }

    fun startSession(preferredPort: Int = 0): Boolean {
        if (_sessionState.value.isRunning) return true
        return try {
            val socket = ServerSocket(preferredPort)
            serverSocket = socket
            val port = socket.localPort
            val ip = findLocalIpv4Address() ?: "127.0.0.1"
            val url = "http://$ip:$port"

            _sessionState.value = _sessionState.value.copy(
                isRunning = true,
                localIp = ip,
                port = port,
                serverUrl = url,
                pendingApproval = null,
                statusLog = (listOf("تم تشغيل جلسة النقل على $url (بانتظار موافقتك للأجهزة المتصلة)") + _sessionState.value.statusLog).take(20)
            )

            acceptJob = scope.launch {
                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }
            true
        } catch (t: Throwable) {
            _sessionState.value = _sessionState.value.copy(
                isRunning = false,
                statusLog = (listOf("تعذر بدء جلسة النقل المحلي: ${t.localizedMessage}") + _sessionState.value.statusLog).take(20)
            )
            false
        }
    }

    fun approveClient(remoteAddress: String) {
        val current = _sessionState.value
        _sessionState.value = current.copy(
            approvedClients = current.approvedClients + remoteAddress,
            pendingApproval = if (current.pendingApproval?.remoteAddress == remoteAddress) null else current.pendingApproval,
            statusLog = (listOf("تم قبول الجهاز: $remoteAddress") + current.statusLog).take(20)
        )
    }

    fun rejectClient(remoteAddress: String) {
        val current = _sessionState.value
        _sessionState.value = current.copy(
            approvedClients = current.approvedClients - remoteAddress,
            pendingApproval = if (current.pendingApproval?.remoteAddress == remoteAddress) null else current.pendingApproval,
            statusLog = (listOf("تم رفض اتصال الجهاز: $remoteAddress") + current.statusLog).take(20)
        )
    }

    fun stopSession() {
        runCatching { acceptJob?.cancel() }
        runCatching { serverSocket?.close() }
        acceptJob = null
        serverSocket = null
        val current = _sessionState.value
        _sessionState.value = current.copy(
            isRunning = false,
            port = 0,
            serverUrl = null,
            pendingApproval = null,
            approvedClients = emptySet(),
            statusLog = (listOf("تم إنهاء جلسة النقل وإغلاق المنفذ المحلي بأمان.") + current.statusLog).take(20)
        )
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            runCatching {
                val remoteIp = client.inetAddress?.hostAddress ?: "unknown"
                val input = BufferedInputStream(client.getInputStream())
                val output = client.getOutputStream()

                val headerBlock = readHeadersBlock(input) ?: return
                val lines = headerBlock.split("\r\n")
                val requestLine = lines.firstOrNull().orEmpty()
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0).orEmpty()
                val rawPath = parts.getOrNull(1) ?: "/"
                val headers = lines.drop(1).associate { line ->
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
                    } else "" to ""
                }

                val isApproved = remoteIp == "127.0.0.1" || remoteIp in _sessionState.value.approvedClients
                if (!isApproved) {
                    val userAgent = headers["user-agent"] ?: "جهاز على الشبكة"
                    val current = _sessionState.value
                    _sessionState.value = current.copy(
                        pendingApproval = LanIncomingApprovalRequest(
                            requestId = UUID.randomUUID().toString(),
                            remoteAddress = remoteIp,
                            userAgent = userAgent.take(64),
                            requestedAction = "$method $rawPath"
                        )
                    )
                    sendHtml(
                        output,
                        403,
                        "<html dir='rtl'><body style='font-family:sans-serif;padding:24px'><h2>بانتظار موافقة صاحب الهاتف</h2><p>عنوان جهازك ($remoteIp) ينتظر التأكيد داخل تطبيق فيديوهاتك، ثم أعد تحديث الصفحة.</p></body></html>"
                    )
                    return
                }

                when {
                    method == "GET" && rawPath == "/" -> {
                        sendHtml(output, 200, buildPortalHtml())
                    }
                    method == "GET" && rawPath.startsWith("/file/") -> {
                        val fileId = rawPath.removePrefix("/file/").substringBefore('?')
                        val entry = _sessionState.value.sharedFiles.firstOrNull { it.id == fileId }
                        if (entry == null) {
                            sendHtml(output, 404, "<h3>File not found</h3>")
                        } else {
                            sendFile(output, File(entry.path), entry.mimeType, entry.name)
                        }
                    }
                    method == "POST" && rawPath.startsWith("/upload") -> {
                        val len = headers["content-length"]?.toLongOrNull() ?: 0L
                        val rawName = rawPath.substringAfter("name=", "")
                            .substringBefore("&")
                            .ifBlank { headers["x-file-name"].orEmpty() }
                            .ifBlank { "lan_upload_${System.currentTimeMillis()}.bin" }
                        val decodedName = runCatching { URLDecoder.decode(rawName, "UTF-8") }.getOrDefault(rawName)
                            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
                        val dir = receiveDestinationDirProvider().apply { mkdirs() }
                        val destFile = File(dir, decodedName)
                        var remaining = len
                        val buf = ByteArray(16 * 1024)
                        FileOutputStream(destFile).use { fos ->
                            while (remaining > 0L) {
                                val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                                if (read == -1) break
                                fos.write(buf, 0, read)
                                remaining -= read
                            }
                        }
                        val receivedEntry = LanTransferFileEntry(
                            id = UUID.randomUUID().toString().take(8),
                            name = destFile.name,
                            path = destFile.absolutePath,
                            sizeBytes = destFile.length(),
                            mimeType = "application/octet-stream"
                        )
                        val cur = _sessionState.value
                        _sessionState.value = cur.copy(
                            receivedFiles = cur.receivedFiles + receivedEntry,
                            statusLog = (listOf("تم استلام ملف عبر الشبكة المحلية: ${destFile.name}") + cur.statusLog).take(20)
                        )
                        sendHtml(output, 200, "OK:${destFile.name}")
                    }
                    else -> sendHtml(output, 404, "<h3>Unsupported endpoint</h3>")
                }
            }
        }
    }

    private fun readHeadersBlock(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var state = 0
        while (baos.size() < 16 * 1024) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> {
                    return baos.toString("UTF-8")
                }
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return null
    }

    private fun sendHtml(output: OutputStream, status: Int, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 $status OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(hdr.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun sendFile(output: OutputStream, file: File, mimeType: String, fileName: String) {
        if (!file.exists()) {
            sendHtml(output, 404, "<h3>Missing</h3>")
            return
        }
        val hdr = "HTTP/1.1 200 OK\r\nContent-Type: $mimeType\r\nContent-Disposition: attachment; filename=\"$fileName\"\r\nContent-Length: ${file.length()}\r\nConnection: close\r\n\r\n"
        output.write(hdr.toByteArray(Charsets.US_ASCII))
        FileInputStream(file).use { fis -> fis.copyTo(output, 32 * 1024) }
        output.flush()
    }

    private fun buildPortalHtml(): String {
        val listHtml = if (_sessionState.value.sharedFiles.isEmpty()) {
            "<p>لا توجد ملفات معروضة للمشاركة حالياً.</p>"
        } else {
            _sessionState.value.sharedFiles.joinToString("") { item ->
                "<li style='margin:8px 0'><a href='/file/${item.id}'>${item.name}</a> (${item.sizeBytes / 1024} KB)</li>"
            }
        }
        return """
            <!doctype html>
            <html dir="rtl" lang="ar">
            <head><meta charset="utf-8"><title>نقل فيديوهاتك المحلي</title></head>
            <body style="font-family:sans-serif;max-width:640px;margin:24px auto;padding:16px">
              <h2>بوابة النقل المحلي - فيديوهاتك</h2>
              <h3>الملفات المتاحة للتنزيل:</h3>
              <ul>$listHtml</ul>
              <hr/>
              <h3>إرسال ملف إلى الهاتف:</h3>
              <input id="f" type="file" /><button onclick="up()">إرسال</button>
              <p id="st"></p>
              <script>
              async function up(){
                const file=document.getElementById('f').files[0];
                if(!file)return;
                document.getElementById('st').innerText='جاري الإرسال...';
                const r=await fetch('/upload?name='+encodeURIComponent(file.name),{method:'POST',body:file});
                document.getElementById('st').innerText=r.ok?'تم الإرسال بنجاح':'فشل الإرسال';
              }
              </script>
            </body></html>
        """.trimIndent()
    }

    fun findLocalIpv4Address(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { addr -> addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}

package com.vidiohatak.security

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.MediaType
import com.vidiohatak.domain.VaultEntry
import com.vidiohatak.domain.VaultStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

@JsonClass(generateAdapter = false)
data class VaultStoredMetadata(
    val pinHashBase64: String? = null,
    val pinSaltBase64: String? = null,
    val biometricEnabled: Boolean = false,
    val autoLockMinutes: Int = 2,
    val hideDetailsInNotifications: Boolean = true,
    val entries: List<VaultEntryDto> = emptyList()
)

@JsonClass(generateAdapter = false)
data class VaultEntryDto(
    val id: String,
    val originalName: String,
    val originalMediaType: String,
    val mimeType: String,
    val encryptedFileName: String,
    val originalSizeBytes: Long,
    val encryptedSizeBytes: Long,
    val originalSourceUri: String? = null,
    val addedAtMs: Long = System.currentTimeMillis()
)

class PrivateVaultManager(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val metaAdapter = moshi.adapter(VaultStoredMetadata::class.java)

    val vaultDir: File
        get() = File(context.filesDir, "private_vault").apply {
            if (!exists()) mkdirs()
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        }

    private val metaFile: File
        get() = File(vaultDir, "vault_index.vhmeta")

    private val _status = MutableStateFlow(loadStatusSnapshot(unlocked = false))
    val status: StateFlow<VaultStatus> = _status.asStateFlow()

    private val _entries = MutableStateFlow<List<VaultEntry>>(emptyList())
    val entries: StateFlow<List<VaultEntry>> = _entries.asStateFlow()

    private var unlocked: Boolean = false
    private var lastUnlockAtMs: Long? = null
    private var backgroundEnteredAtMs: Long? = null

    init {
        refreshMetadataOnly()
    }

    fun isBiometricAvailable(): Boolean {
        val manager = BiometricManager.from(context)
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    suspend fun setPin(pin: String): AppResult<Unit> = withContext(Dispatchers.IO) {
        val trimmed = pin.trim()
        if (trimmed.length < 4) {
            return@withContext AppResult.Error("يجب أن يتكون رمز PIN من 4 أرقام أو رموز على الأقل.")
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashPin(trimmed, salt)
        val current = readStoredMetadata()
        val updated = current.copy(
            pinHashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            pinSaltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        )
        writeStoredMetadata(updated)
        unlocked = true
        lastUnlockAtMs = System.currentTimeMillis()
        emitState(updated)
        AppResult.Success(Unit)
    }

    suspend fun verifyAndUnlockWithPin(pin: String): Boolean = withContext(Dispatchers.IO) {
        val stored = readStoredMetadata()
        val saltB64 = stored.pinSaltBase64 ?: return@withContext false
        val expectedHashB64 = stored.pinHashBase64 ?: return@withContext false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(expectedHashB64, Base64.NO_WRAP)
        val candidateHash = hashPin(pin.trim(), salt)
        val matches = MessageDigest.isEqual(expectedHash, candidateHash)
        if (matches) {
            unlocked = true
            lastUnlockAtMs = System.currentTimeMillis()
            backgroundEnteredAtMs = null
            emitState(stored)
        }
        matches
    }

    fun authenticateWithBiometric(
        activity: FragmentActivity,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (!isBiometricAvailable()) {
            onResult(false, "المصادقة البيومترية أو قفل الجهاز غير مفعّلة على هذا الهاتف.")
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked = true
                lastUnlockAtMs = System.currentTimeMillis()
                backgroundEnteredAtMs = null
                refreshMetadataOnly()
                onResult(true, null)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onResult(false, errString.toString())
            }

            override fun onAuthenticationFailed() {
                onResult(false, "لم يتم التعرّف على البصمة؛ أعد المحاولة.")
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("فتح الخزنة الخاصة - فيديوهاتك")
            .setSubtitle("تحقق عبر بصمة الإصبع أو قفل النظام للوصول للملفات المشفرة")
            .setAllowedAuthenticators(allowed)
            .build()
        prompt.authenticate(info)
    }

    suspend fun setBiometricEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        val current = readStoredMetadata()
        val updated = current.copy(biometricEnabled = enabled)
        writeStoredMetadata(updated)
        emitState(updated)
    }

    suspend fun setAutoLockMinutes(minutes: Int) = withContext(Dispatchers.IO) {
        val current = readStoredMetadata()
        val updated = current.copy(autoLockMinutes = minutes.coerceIn(0, 60))
        writeStoredMetadata(updated)
        emitState(updated)
    }

    suspend fun setHideDetailsInNotifications(hide: Boolean) = withContext(Dispatchers.IO) {
        val current = readStoredMetadata()
        val updated = current.copy(hideDetailsInNotifications = hide)
        writeStoredMetadata(updated)
        emitState(updated)
    }

    fun lockNow() {
        unlocked = false
        _entries.value = emptyList()
        refreshMetadataOnly()
    }

    fun onAppPaused() {
        if (unlocked) {
            backgroundEnteredAtMs = System.currentTimeMillis()
        }
    }

    fun onAppResumed() {
        val stored = readStoredMetadata()
        if (stored.pinHashBase64 == null) return
        val timeoutMs = stored.autoLockMinutes.toLong() * 60_000L
        val pausedAt = backgroundEnteredAtMs
        if (unlocked && pausedAt != null) {
            val elapsed = System.currentTimeMillis() - pausedAt
            if (timeoutMs == 0L || elapsed >= timeoutMs) {
                lockNow()
            }
        }
        backgroundEnteredAtMs = null
    }

    suspend fun importFileToVault(
        sourceFile: File,
        mediaType: MediaType,
        mimeType: String,
        deleteWorkspaceOriginalAfterEncrypt: Boolean = false
    ): AppResult<VaultEntry> = withContext(Dispatchers.IO) {
        if (!unlocked && readStoredMetadata().pinHashBase64 != null) {
            return@withContext AppResult.Error("الخزنة مقفلة؛ يرجى فتحها أولاً قبل إضافة ملفات.")
        }
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return@withContext AppResult.Error("الملف المحدد غير موجود أو فارغ.")
        }
        try {
            val id = UUID.randomUUID().toString()
            val encName = "$id.vhvault"
            val encFile = File(vaultDir, encName)
            cryptoManager.encryptFile(sourceFile, encFile)

            val entry = VaultEntry(
                id = id,
                originalName = sourceFile.name,
                originalMediaType = mediaType,
                mimeType = mimeType,
                encryptedFileName = encName,
                originalSizeBytes = sourceFile.length(),
                encryptedSizeBytes = encFile.length(),
                originalSourceUri = Uri.fromFile(sourceFile).toString()
            )
            val current = readStoredMetadata()
            val updated = current.copy(entries = current.entries + entry.toDto())
            writeStoredMetadata(updated)

            if (deleteWorkspaceOriginalAfterEncrypt) {
                runCatching { sourceFile.delete() }
            }
            emitState(updated)
            AppResult.Success(entry)
        } catch (t: Throwable) {
            AppResult.Error("فشل تشفير الملف إلى الخزنة: ${t.localizedMessage}", t)
        }
    }

    suspend fun importUriToVault(sourceUri: Uri, fallbackExt: String = "mp4"): AppResult<VaultEntry> =
        withContext(Dispatchers.IO) {
            if (!unlocked && readStoredMetadata().pinHashBase64 != null) {
                return@withContext AppResult.Error("الخزنة مقفلة؛ يرجى فتحها أولاً قبل إضافة ملفات.")
            }
            val displayName = resolveName(sourceUri) ?: "vault_item_${System.currentTimeMillis()}.$fallbackExt"
            val mime = context.contentResolver.getType(sourceUri) ?: "application/octet-stream"
            val mediaType = when {
                mime.startsWith("video/") -> MediaType.VIDEO
                mime.startsWith("audio/") -> MediaType.AUDIO
                mime.startsWith("image/") -> MediaType.IMAGE
                else -> MediaType.VIDEO
            }
            val tempPlain = File(vaultDir, "tmp_import_${System.currentTimeMillis()}")
            try {
                val copied = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    tempPlain.outputStream().use { out -> input.copyTo(out) }
                    true
                } ?: false
                if (!copied || !tempPlain.exists() || tempPlain.length() == 0L) {
                    tempPlain.delete()
                    return@withContext AppResult.Error("تعذر قراءة الملف المحدد لاستيراده إلى الخزنة.")
                }

                val id = UUID.randomUUID().toString()
                val encName = "$id.vhvault"
                val encFile = File(vaultDir, encName)
                cryptoManager.encryptFile(tempPlain, encFile)
                val origLen = tempPlain.length()
                tempPlain.delete()

                val entry = VaultEntry(
                    id = id,
                    originalName = displayName,
                    originalMediaType = mediaType,
                    mimeType = mime,
                    encryptedFileName = encName,
                    originalSizeBytes = origLen,
                    encryptedSizeBytes = encFile.length(),
                    originalSourceUri = sourceUri.toString()
                )
                val current = readStoredMetadata()
                val updated = current.copy(entries = current.entries + entry.toDto())
                writeStoredMetadata(updated)
                emitState(updated)
                AppResult.Success(entry)
            } catch (t: Throwable) {
                tempPlain.delete()
                AppResult.Error("فشل تشفير الملف إلى الخزنة: ${t.localizedMessage}", t)
            }
        }

    suspend fun exportEntryToFile(entryId: String, destinationFile: File): AppResult<File> =
        withContext(Dispatchers.IO) {
            val stored = readStoredMetadata()
            if (stored.pinHashBase64 != null && !unlocked) {
                return@withContext AppResult.Error("يجب فتح قفل الخزنة والتحقق من هويتك قبل إخراج أي ملف.")
            }
            val dto = stored.entries.firstOrNull { it.id == entryId }
                ?: return@withContext AppResult.Error("الملف غير موجود داخل الخزنة.")
            val encFile = File(vaultDir, dto.encryptedFileName)
            if (!encFile.exists()) {
                return@withContext AppResult.Error("الملف المشفر مفقود من مجلد الخزنة.")
            }
            return@withContext try {
                cryptoManager.decryptFile(encFile, destinationFile)
                AppResult.Success(destinationFile)
            } catch (t: Throwable) {
                runCatching { destinationFile.delete() }
                AppResult.Error("فشل فك التشفير: ${t.localizedMessage}", t)
            }
        }

    suspend fun deleteVaultEntry(entryId: String): AppResult<Unit> = withContext(Dispatchers.IO) {
        val stored = readStoredMetadata()
        if (stored.pinHashBase64 != null && !unlocked) {
            return@withContext AppResult.Error("يجب فتح قفل الخزنة قبل الحذف.")
        }
        val dto = stored.entries.firstOrNull { it.id == entryId }
            ?: return@withContext AppResult.Error("الملف غير موجود داخل الخزنة.")
        File(vaultDir, dto.encryptedFileName).delete()
        val updated = stored.copy(entries = stored.entries.filterNot { it.id == entryId })
        writeStoredMetadata(updated)
        emitState(updated)
        AppResult.Success(Unit)
    }

    fun shouldHideNotificationDetails(): Boolean = readStoredMetadata().hideDetailsInNotifications

    private fun refreshMetadataOnly() {
        val stored = readStoredMetadata()
        emitState(stored)
    }

    private fun emitState(stored: VaultStoredMetadata) {
        val mapped = if (unlocked || stored.pinHashBase64 == null) {
            stored.entries.map { it.toDomain() }.sortedByDescending { it.addedAtMs }
        } else {
            emptyList()
        }
        _entries.value = mapped
        _status.value = VaultStatus(
            isPinConfigured = stored.pinHashBase64 != null,
            isBiometricEnabled = stored.biometricEnabled,
            isBiometricAvailableOnDevice = isBiometricAvailable(),
            isUnlocked = unlocked,
            autoLockMinutes = stored.autoLockMinutes,
            hideDetailsInNotifications = stored.hideDetailsInNotifications,
            entriesCount = stored.entries.size,
            totalEncryptedBytes = stored.entries.sumOf { it.encryptedSizeBytes },
            lastUnlockAtMs = lastUnlockAtMs
        )
    }

    private fun loadStatusSnapshot(unlocked: Boolean): VaultStatus {
        val stored = readStoredMetadata()
        return VaultStatus(
            isPinConfigured = stored.pinHashBase64 != null,
            isBiometricEnabled = stored.biometricEnabled,
            isBiometricAvailableOnDevice = isBiometricAvailable(),
            isUnlocked = unlocked,
            autoLockMinutes = stored.autoLockMinutes,
            hideDetailsInNotifications = stored.hideDetailsInNotifications,
            entriesCount = stored.entries.size,
            totalEncryptedBytes = stored.entries.sumOf { it.encryptedSizeBytes },
            lastUnlockAtMs = lastUnlockAtMs
        )
    }

    private fun readStoredMetadata(): VaultStoredMetadata {
        if (!metaFile.exists()) return VaultStoredMetadata()
        return runCatching {
            val raw = metaFile.readText(Charsets.UTF_8)
            val json = if (raw.startsWith("VHVAULT1:")) {
                cryptoManager.decryptFromBase64(raw.removePrefix("VHVAULT1:"))
            } else raw
            metaAdapter.fromJson(json)
        }.getOrNull() ?: VaultStoredMetadata()
    }

    private fun writeStoredMetadata(meta: VaultStoredMetadata) {
        val json = metaAdapter.toJson(meta)
        val encrypted = "VHVAULT1:${cryptoManager.encryptToBase64(json)}"
        metaFile.writeText(encrypted, Charsets.UTF_8)
    }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 12_000, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    private fun resolveName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun VaultEntry.toDto() = VaultEntryDto(
        id = id,
        originalName = originalName,
        originalMediaType = originalMediaType.name,
        mimeType = mimeType,
        encryptedFileName = encryptedFileName,
        originalSizeBytes = originalSizeBytes,
        encryptedSizeBytes = encryptedSizeBytes,
        originalSourceUri = originalSourceUri,
        addedAtMs = addedAtMs
    )

    private fun VaultEntryDto.toDomain() = VaultEntry(
        id = id,
        originalName = originalName,
        originalMediaType = runCatching { MediaType.valueOf(originalMediaType) }.getOrDefault(MediaType.VIDEO),
        mimeType = mimeType,
        encryptedFileName = encryptedFileName,
        originalSizeBytes = originalSizeBytes,
        encryptedSizeBytes = encryptedSizeBytes,
        originalSourceUri = originalSourceUri,
        addedAtMs = addedAtMs
    )
}

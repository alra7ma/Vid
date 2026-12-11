package com.vidiohatak.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class KeystoreCryptoManager(
    private val context: Context? = null
) {
    private val keyStore: KeyStore? by lazy {
        runCatching { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }.getOrNull()
    }

    @Volatile
    private var localFallbackKey: SecretKey? = null

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = keyStore
        if (ks != null) {
            val fromKeystore = runCatching {
                val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
                if (existing != null) return@runCatching existing.secretKey

                val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            }.getOrNull()
            if (fromKeystore != null) return fromKeystore
        }

        // Local AES-256 fallback used only when AndroidKeyStore is absent (e.g. JVM unit tests).
        return localFallbackKey ?: synchronized(this) {
            localFallbackKey ?: loadOrGenerateLocalKey().also { localFallbackKey = it }
        }
    }

    private fun loadOrGenerateLocalKey(): SecretKey {
        val keyFile = context?.let { File(it.noBackupFilesDir, "vh_local_vault.key") }
        if (keyFile != null && keyFile.exists() && keyFile.length() == 32L) {
            return SecretKeySpec(keyFile.readBytes(), "AES")
        }
        val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        if (keyFile != null) {
            runCatching {
                keyFile.parentFile?.mkdirs()
                keyFile.writeBytes(keyBytes)
            }
        }
        return SecretKeySpec(keyBytes, "AES")
    }

    fun hasActiveKey(): Boolean = runCatching { keyStore?.containsAlias(KEY_ALIAS) == true }.getOrDefault(false)

    fun encryptBytes(plainBytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainBytes)
        return ByteBuffer.allocate(4 + iv.size + cipherBytes.size)
            .putInt(iv.size)
            .put(iv)
            .put(cipherBytes)
            .array()
    }

    fun decryptBytes(packed: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(packed)
        val ivLength = buffer.int
        require(ivLength in 12..32) { "Invalid IV length in encrypted payload" }
        val iv = ByteArray(ivLength)
        buffer.get(iv)
        val cipherBytes = ByteArray(buffer.remaining())
        buffer.get(cipherBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherBytes)
    }

    fun encryptToBase64(plainText: String): String {
        val packed = encryptBytes(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    fun decryptFromBase64(encodedPayload: String): String {
        val packed = Base64.decode(encodedPayload, Base64.NO_WRAP)
        val plainBytes = decryptBytes(packed)
        return String(plainBytes, Charsets.UTF_8)
    }

    fun encryptFile(sourceFile: File, encryptedOutputFile: File) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        encryptedOutputFile.parentFile?.mkdirs()
        FileOutputStream(encryptedOutputFile).use { fos ->
            val header = ByteBuffer.allocate(4 + iv.size).putInt(iv.size).put(iv).array()
            fos.write(header)
            CipherOutputStream(fos, cipher).use { cos ->
                FileInputStream(sourceFile).use { fis ->
                    fis.copyTo(cos, bufferSize = 32 * 1024)
                }
            }
        }
    }

    fun decryptFile(encryptedFile: File, plainOutputFile: File) {
        plainOutputFile.parentFile?.mkdirs()
        FileInputStream(encryptedFile).use { fis ->
            val lenBytes = ByteArray(4)
            val readLen = fis.read(lenBytes)
            require(readLen == 4) { "Corrupt encrypted file header" }
            val ivLength = ByteBuffer.wrap(lenBytes).int
            require(ivLength in 12..32) { "Invalid IV length in encrypted file" }
            val iv = ByteArray(ivLength)
            val readIv = fis.read(iv)
            require(readIv == ivLength) { "Incomplete IV in encrypted file" }

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            CipherInputStream(fis, cipher).use { cis ->
                FileOutputStream(plainOutputFile).use { fos ->
                    cis.copyTo(fos, bufferSize = 32 * 1024)
                }
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "vidiohatak_master_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

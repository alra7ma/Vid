package com.vidiohatak.videoeditor

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.vidiohatak.core.AppResult
import com.vidiohatak.storage.StorageWorkspaceManager
import java.io.File

class VoiceoverRecorder(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    private var recorder: MediaRecorder? = null
    private var currentOutputFile: File? = null

    val isRecording: Boolean
        get() = recorder != null

    fun startRecording(): AppResult<File> {
        if (recorder != null) {
            return AppResult.Error("يوجد تسجيل صوتي قيد التشغيل بالفعل.")
        }
        val outFile = File(storageManager.exportsDir, "voiceover_${System.currentTimeMillis()}.m4a")
        return try {
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128_000)
                setAudioSamplingRate(44_100)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            currentOutputFile = outFile
            AppResult.Success(outFile)
        } catch (t: Throwable) {
            runCatching { recorder?.release() }
            recorder = null
            runCatching { outFile.delete() }
            currentOutputFile = null
            AppResult.Error("تعذر بدء تسجيل التعليق الصوتي: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    fun stopRecording(): AppResult<File> {
        val active = recorder ?: return AppResult.Error("لا يوجد تسجيل نشط.")
        val file = currentOutputFile
        return try {
            active.stop()
            active.release()
            recorder = null
            currentOutputFile = null
            if (file != null && file.exists() && file.length() > 0L) {
                AppResult.Success(file)
            } else {
                AppResult.Error("لم يتم حفظ صوت صالح من الميكروفون.")
            }
        } catch (t: Throwable) {
            runCatching { active.release() }
            recorder = null
            currentOutputFile = null
            runCatching { file?.delete() }
            AppResult.Error("فشل إنهاء التسجيل الصوتي: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    fun release() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        currentOutputFile = null
    }
}

package com.vidiohatak.videoeditor

import android.content.Context
import com.vidiohatak.domain.MediaLibraryRepository
import com.vidiohatak.domain.MediaMetadataRecord
import com.vidiohatak.domain.OcrCategory
import com.vidiohatak.domain.OcrFrameHit
import com.vidiohatak.domain.StudyConcept
import com.vidiohatak.domain.StudyFlashcard
import com.vidiohatak.domain.StudyNote
import com.vidiohatak.domain.StudyQuizQuestion
import com.vidiohatak.domain.TranscriptSegment
import com.vidiohatak.domain.VideoIntelligenceIndex
import com.vidiohatak.domain.VideoStudyBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent local JSON store for Video Intelligence search indexes (speech + OCR + thumbnails)
 * and Study Mode data (timestamped notes, flashcards, review quiz questions, key concepts).
 */
class SpeechIntelligenceStore(
    context: Context
) {
    private val storeDir = File(context.applicationContext.filesDir, "speech_intelligence").apply { mkdirs() }
    private val indexesFile = File(storeDir, "video_indexes.json")
    private val studyFile = File(storeDir, "study_bundles.json")

    suspend fun loadIndexes(): List<VideoIntelligenceIndex> = withContext(Dispatchers.IO) {
        if (!indexesFile.exists()) return@withContext emptyList()
        runCatching { decodeIndexes(indexesFile.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
    }

    suspend fun saveIndexes(indexes: List<VideoIntelligenceIndex>) = withContext(Dispatchers.IO) {
        runCatching {
            indexesFile.writeText(encodeIndexes(indexes), Charsets.UTF_8)
        }
    }

    suspend fun loadStudyBundles(): Map<String, VideoStudyBundle> = withContext(Dispatchers.IO) {
        if (!studyFile.exists()) return@withContext emptyMap()
        runCatching { decodeStudyBundles(studyFile.readText(Charsets.UTF_8)) }.getOrDefault(emptyMap())
    }

    suspend fun saveStudyBundles(bundles: Map<String, VideoStudyBundle>) = withContext(Dispatchers.IO) {
        runCatching {
            studyFile.writeText(encodeStudyBundles(bundles), Charsets.UTF_8)
        }
    }

    suspend fun syncIndexToLibrary(
        index: VideoIntelligenceIndex,
        libraryRepository: MediaLibraryRepository
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val existing = libraryRepository.getMetadata(index.videoUri)
                ?: MediaMetadataRecord(uriString = index.videoUri, durationMs = index.durationMs)
            val speechJoined = index.transcriptSegments.joinToString(" ") { it.text }.take(12_000)
            val ocrJoined = index.ocrHits.joinToString(" ") { it.detectedText }.take(12_000)
            val subtitleJoined = index.transcriptSegments.joinToString("\n") {
                it.translatedText.ifBlank { it.text }
            }.take(12_000)
            libraryRepository.upsertMetadata(
                existing.copy(
                    durationMs = existing.durationMs.takeIf { it > 0L } ?: index.durationMs,
                    indexedTranscriptText = speechJoined,
                    indexedScreenText = ocrJoined,
                    subtitleText = subtitleJoined,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    companion object {
        fun encodeIndexes(list: List<VideoIntelligenceIndex>): String {
            val root = JSONArray()
            for (idx in list) {
                val obj = JSONObject().apply {
                    put("videoUri", idx.videoUri)
                    put("videoTitle", idx.videoTitle)
                    put("durationMs", idx.durationMs)
                    put("modelUsed", idx.modelUsed)
                    put("updatedAtMs", idx.updatedAtMs)
                    put("detectedLanguages", JSONArray(idx.detectedLanguages))
                    put("transcriptSegments", JSONArray().apply {
                        idx.transcriptSegments.forEach { seg ->
                            put(JSONObject().apply {
                                put("id", seg.id)
                                put("index", seg.index)
                                put("startMs", seg.startMs)
                                put("endMs", seg.endMs)
                                put("text", seg.text)
                                put("languageCode", seg.languageCode)
                                put("speakerLabel", seg.speakerLabel ?: JSONObject.NULL)
                                put("translatedText", seg.translatedText)
                                put("confidenceNote", seg.confidenceNote)
                            })
                        }
                    })
                    put("ocrHits", JSONArray().apply {
                        idx.ocrHits.forEach { hit ->
                            put(JSONObject().apply {
                                put("id", hit.id)
                                put("timestampMs", hit.timestampMs)
                                put("detectedText", hit.detectedText)
                                put("category", hit.category.name)
                                put("thumbnailPath", hit.thumbnailPath ?: JSONObject.NULL)
                                put("caveatAr", hit.caveatAr)
                            })
                        }
                    })
                }
                root.put(obj)
            }
            return root.toString()
        }

        fun decodeIndexes(raw: String): List<VideoIntelligenceIndex> {
            val arr = JSONArray(raw)
            val out = mutableListOf<VideoIntelligenceIndex>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val langs = mutableListOf<String>()
                obj.optJSONArray("detectedLanguages")?.let { la ->
                    for (j in 0 until la.length()) langs.add(la.optString(j))
                }
                val segs = mutableListOf<TranscriptSegment>()
                obj.optJSONArray("transcriptSegments")?.let { sa ->
                    for (j in 0 until sa.length()) {
                        val s = sa.optJSONObject(j) ?: continue
                        segs.add(
                            TranscriptSegment(
                                id = s.optString("id"),
                                index = s.optInt("index", j + 1),
                                startMs = s.optLong("startMs"),
                                endMs = s.optLong("endMs"),
                                text = s.optString("text"),
                                languageCode = s.optString("languageCode", "ar"),
                                speakerLabel = if (s.isNull("speakerLabel")) null else s.optString("speakerLabel").takeIf { it.isNotBlank() },
                                translatedText = s.optString("translatedText"),
                                confidenceNote = s.optString("confidenceNote")
                            )
                        )
                    }
                }
                val hits = mutableListOf<OcrFrameHit>()
                obj.optJSONArray("ocrHits")?.let { ha ->
                    for (j in 0 until ha.length()) {
                        val h = ha.optJSONObject(j) ?: continue
                        hits.add(
                            OcrFrameHit(
                                id = h.optString("id"),
                                timestampMs = h.optLong("timestampMs"),
                                detectedText = h.optString("detectedText"),
                                category = runCatching { OcrCategory.valueOf(h.optString("category")) }.getOrDefault(OcrCategory.OTHER),
                                thumbnailPath = if (h.isNull("thumbnailPath")) null else h.optString("thumbnailPath").takeIf { it.isNotBlank() },
                                caveatAr = h.optString("caveatAr")
                            )
                        )
                    }
                }
                out.add(
                    VideoIntelligenceIndex(
                        videoUri = obj.optString("videoUri"),
                        videoTitle = obj.optString("videoTitle"),
                        durationMs = obj.optLong("durationMs"),
                        detectedLanguages = langs.filter { it.isNotBlank() },
                        transcriptSegments = segs,
                        ocrHits = hits,
                        modelUsed = obj.optString("modelUsed"),
                        updatedAtMs = obj.optLong("updatedAtMs")
                    )
                )
            }
            return out
        }

        fun encodeStudyBundles(map: Map<String, VideoStudyBundle>): String {
            val root = JSONArray()
            map.values.forEach { bundle ->
                val obj = JSONObject().apply {
                    put("videoUri", bundle.videoUri)
                    put("notes", JSONArray().apply {
                        bundle.notes.forEach { n ->
                            put(JSONObject().apply {
                                put("id", n.id)
                                put("videoUri", n.videoUri)
                                put("timestampMs", n.timestampMs)
                                put("noteText", n.noteText)
                                put("excerptText", n.excerptText)
                                put("createdAtMs", n.createdAtMs)
                            })
                        }
                    })
                    put("quizQuestions", JSONArray().apply {
                        bundle.quizQuestions.forEach { q ->
                            put(JSONObject().apply {
                                put("id", q.id)
                                put("question", q.question)
                                put("options", JSONArray(q.options))
                                put("correctIndex", q.correctIndex)
                                put("explanation", q.explanation)
                                put("timestampMs", q.timestampMs ?: JSONObject.NULL)
                                put("selectedOptionIndex", q.selectedOptionIndex ?: JSONObject.NULL)
                            })
                        }
                    })
                    put("flashcards", JSONArray().apply {
                        bundle.flashcards.forEach { c ->
                            put(JSONObject().apply {
                                put("id", c.id)
                                put("videoUri", c.videoUri)
                                put("frontPrompt", c.frontPrompt)
                                put("backAnswer", c.backAnswer)
                                put("timestampMs", c.timestampMs ?: JSONObject.NULL)
                                put("mastered", c.mastered)
                            })
                        }
                    })
                    put("concepts", JSONArray().apply {
                        bundle.concepts.forEach { k ->
                            put(JSONObject().apply {
                                put("id", k.id)
                                put("videoUri", k.videoUri)
                                put("term", k.term)
                                put("summary", k.summary)
                                put("timestampMs", k.timestampMs ?: JSONObject.NULL)
                                put("savedAtMs", k.savedAtMs)
                            })
                        }
                    })
                }
                root.put(obj)
            }
            return root.toString()
        }

        fun decodeStudyBundles(raw: String): Map<String, VideoStudyBundle> {
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, VideoStudyBundle>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val uri = obj.optString("videoUri")
                if (uri.isBlank()) continue
                val notes = mutableListOf<StudyNote>()
                obj.optJSONArray("notes")?.let { na ->
                    for (j in 0 until na.length()) {
                        val n = na.optJSONObject(j) ?: continue
                        notes.add(
                            StudyNote(
                                id = n.optString("id"),
                                videoUri = n.optString("videoUri"),
                                timestampMs = n.optLong("timestampMs"),
                                noteText = n.optString("noteText"),
                                excerptText = n.optString("excerptText"),
                                createdAtMs = n.optLong("createdAtMs")
                            )
                        )
                    }
                }
                val questions = mutableListOf<StudyQuizQuestion>()
                obj.optJSONArray("quizQuestions")?.let { qa ->
                    for (j in 0 until qa.length()) {
                        val q = qa.optJSONObject(j) ?: continue
                        val opts = mutableListOf<String>()
                        q.optJSONArray("options")?.let { oa ->
                            for (k in 0 until oa.length()) opts.add(oa.optString(k))
                        }
                        questions.add(
                            StudyQuizQuestion(
                                id = q.optString("id"),
                                question = q.optString("question"),
                                options = opts,
                                correctIndex = q.optInt("correctIndex", 0),
                                explanation = q.optString("explanation"),
                                timestampMs = if (q.isNull("timestampMs")) null else q.optLong("timestampMs"),
                                selectedOptionIndex = if (q.isNull("selectedOptionIndex")) null else q.optInt("selectedOptionIndex")
                            )
                        )
                    }
                }
                val cards = mutableListOf<StudyFlashcard>()
                obj.optJSONArray("flashcards")?.let { ca ->
                    for (j in 0 until ca.length()) {
                        val c = ca.optJSONObject(j) ?: continue
                        cards.add(
                            StudyFlashcard(
                                id = c.optString("id"),
                                videoUri = c.optString("videoUri"),
                                frontPrompt = c.optString("frontPrompt"),
                                backAnswer = c.optString("backAnswer"),
                                timestampMs = if (c.isNull("timestampMs")) null else c.optLong("timestampMs"),
                                mastered = c.optBoolean("mastered", false)
                            )
                        )
                    }
                }
                val concepts = mutableListOf<StudyConcept>()
                obj.optJSONArray("concepts")?.let { ka ->
                    for (j in 0 until ka.length()) {
                        val k = ka.optJSONObject(j) ?: continue
                        concepts.add(
                            StudyConcept(
                                id = k.optString("id"),
                                videoUri = k.optString("videoUri"),
                                term = k.optString("term"),
                                summary = k.optString("summary"),
                                timestampMs = if (k.isNull("timestampMs")) null else k.optLong("timestampMs"),
                                savedAtMs = k.optLong("savedAtMs")
                            )
                        )
                    }
                }
                map[uri] = VideoStudyBundle(
                    videoUri = uri,
                    notes = notes,
                    quizQuestions = questions,
                    flashcards = cards,
                    concepts = concepts
                )
            }
            return map
        }
    }
}

package com.vidiohatak.automation

import android.content.Context
import android.net.Uri
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.RecipeBatchRunResult
import com.vidiohatak.domain.RecipeStepType
import com.vidiohatak.domain.WorkflowRecipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@JsonClass(generateAdapter = false)
data class RecipeStoreDto(
    val recipes: List<WorkflowRecipeDto> = emptyList()
)

@JsonClass(generateAdapter = false)
data class WorkflowRecipeDto(
    val id: String,
    val name: String,
    val description: String,
    val isBuiltIn: Boolean,
    val steps: List<String>,
    val targetOutputFormat: String,
    val lastRunMs: Long? = null
)

class WorkflowRecipeEngine(
    private val context: Context
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val storeAdapter = moshi.adapter(RecipeStoreDto::class.java)

    private val storeFile: File
        get() = File(context.filesDir, "workflow_recipes.json")

    private val _recipes = MutableStateFlow<List<WorkflowRecipe>>(emptyList())
    val recipes: StateFlow<List<WorkflowRecipe>> = _recipes.asStateFlow()

    init {
        ensureBuiltInRecipes()
    }

    fun ensureBuiltInRecipes() {
        val current = readStore()
        val existingIds = current.recipes.map { it.id }.toSet()
        val defaults = listOf(
            WorkflowRecipe(
                id = "recipe_audio_mp3_norm",
                name = "استخراج صوت -> MP3 -> تطبيع -> حفظ",
                description = "استخراج الصوت من الفيديو، تحويله لصيغة MP3/M4A، تطبيع مستوى الصوت، التسمية التلقائية والحفظ.",
                isBuiltIn = true,
                steps = listOf(
                    RecipeStepType.EXTRACT_AUDIO,
                    RecipeStepType.CONVERT_MP3,
                    RecipeStepType.NORMALIZE_AUDIO,
                    RecipeStepType.AUTO_NAME_FILE,
                    RecipeStepType.EXPORT_AND_SAVE
                ),
                targetOutputFormat = "mp3"
            ),
            WorkflowRecipe(
                id = "recipe_photos_to_video",
                name = "صور -> ترتيب -> موسيقى وانتقالات -> تصدير",
                description = "ترتيب الصور المختارة، تحديد مدة العرض، إضافة موسيقى وانتقالات وعنوان، ثم التصدير كفيديو جاهز.",
                isBuiltIn = true,
                steps = listOf(
                    RecipeStepType.ORDER_PHOTOS,
                    RecipeStepType.SET_PHOTO_DURATION,
                    RecipeStepType.ADD_BACKGROUND_MUSIC,
                    RecipeStepType.APPLY_TRANSITIONS,
                    RecipeStepType.ADD_TITLE_OVERLAY,
                    RecipeStepType.EXPORT_AND_SAVE
                ),
                targetOutputFormat = "mp4"
            ),
            WorkflowRecipe(
                id = "recipe_voice_enhance_transcript",
                name = "تحسين الصوت -> إزالة ضوضاء -> تفريغ نصي -> حفظ",
                description = "تنقية التسجيل الصوتي، تعزيز وضوح الكلام، تطبيع الصوت، توليد نص/ترجمة وحفظ النتيجة.",
                isBuiltIn = true,
                steps = listOf(
                    RecipeStepType.ENHANCE_VOICE,
                    RecipeStepType.BOOST_SPEECH,
                    RecipeStepType.NORMALIZE_AUDIO,
                    RecipeStepType.GENERATE_TRANSCRIPT,
                    RecipeStepType.EXPORT_AND_SAVE
                ),
                targetOutputFormat = "m4a"
            )
        )
        val merged = (current.recipes + defaults.filter { it.id !in existingIds }.map { it.toDto() })
        val next = RecipeStoreDto(merged)
        writeStore(next)
        emit(next)
    }

    suspend fun saveCustomRecipe(
        name: String,
        description: String,
        steps: List<RecipeStepType>,
        outputFormat: String
    ): AppResult<WorkflowRecipe> = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (cleanName.isBlank() || steps.isEmpty()) {
            return@withContext AppResult.Error("يرجى إدخال اسم الوصفة واختيار خطوة واحدة على الأقل.")
        }
        val recipe = WorkflowRecipe(
            id = "recipe_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            description = description.trim().ifBlank { "وصفة مخصصة (${steps.size} خطوات)" },
            isBuiltIn = false,
            steps = steps,
            targetOutputFormat = outputFormat.ifBlank { "mp4" }
        )
        val current = readStore()
        val next = current.copy(recipes = current.recipes + recipe.toDto())
        writeStore(next)
        emit(next)
        AppResult.Success(recipe)
    }

    suspend fun deleteRecipe(id: String) = withContext(Dispatchers.IO) {
        val current = readStore()
        val next = current.copy(recipes = current.recipes.filterNot { it.id == id && !it.isBuiltIn })
        writeStore(next)
        emit(next)
    }

    fun exportRecipesJson(): String? = runCatching {
        if (storeFile.exists()) storeFile.readText(Charsets.UTF_8) else null
    }.getOrNull()

    fun importRecipesJson(rawJson: String) {
        runCatching {
            val parsed = storeAdapter.fromJson(rawJson) ?: return
            val existingIds = readStore().recipes.map { it.id }.toSet()
            val merged = readStore().recipes + parsed.recipes.filter { it.id !in existingIds }
            val next = RecipeStoreDto(merged)
            writeStore(next)
            emit(next)
        }
    }

    /**
     * Executes a recipe over a user-confirmed batch of URIs using the provided real media processor callback.
     */
    suspend fun executeBatch(
        recipe: WorkflowRecipe,
        selectedUris: List<Uri>,
        confirmedByUser: Boolean,
        stepProcessor: suspend (WorkflowRecipe, Uri, Int) -> AppResult<File>
    ): RecipeBatchRunResult = withContext(Dispatchers.IO) {
        if (!confirmedByUser) {
            return@withContext RecipeBatchRunResult(
                recipeName = recipe.name,
                processedCount = 0,
                failedCount = 0,
                logs = listOf("تتطلب المعالجة الجماعية تأكيد المستخدم الصريح قبل التنفيذ.")
            )
        }
        if (selectedUris.isEmpty()) {
            return@withContext RecipeBatchRunResult(
                recipeName = recipe.name,
                processedCount = 0,
                failedCount = 0,
                logs = listOf("لم يتم اختيار ملفات لتطبيق الوصفة عليها.")
            )
        }

        var okCount = 0
        var failCount = 0
        val outputs = mutableListOf<String>()
        val logs = mutableListOf<String>()

        selectedUris.forEachIndexed { idx, uri ->
            when (val res = stepProcessor(recipe, uri, idx)) {
                is AppResult.Success -> {
                    okCount++
                    outputs.add(res.data.absolutePath)
                    logs.add("تم بنجاح (${idx + 1}/${selectedUris.size}): ${res.data.name}")
                }
                is AppResult.Error -> {
                    failCount++
                    logs.add("تعذر (${idx + 1}/${selectedUris.size}): ${res.message}")
                }
            }
        }

        val current = readStore()
        val updated = current.copy(
            recipes = current.recipes.map {
                if (it.id == recipe.id) it.copy(lastRunMs = System.currentTimeMillis()) else it
            }
        )
        writeStore(updated)
        emit(updated)

        RecipeBatchRunResult(
            recipeName = recipe.name,
            processedCount = okCount,
            failedCount = failCount,
            outputPaths = outputs,
            logs = logs
        )
    }

    private fun readStore(): RecipeStoreDto {
        if (!storeFile.exists()) return RecipeStoreDto()
        return runCatching { storeAdapter.fromJson(storeFile.readText(Charsets.UTF_8)) }.getOrNull() ?: RecipeStoreDto()
    }

    private fun writeStore(dto: RecipeStoreDto) {
        storeFile.writeText(storeAdapter.toJson(dto), Charsets.UTF_8)
    }

    private fun emit(dto: RecipeStoreDto) {
        _recipes.value = dto.recipes.map {
            WorkflowRecipe(
                id = it.id,
                name = it.name,
                description = it.description,
                isBuiltIn = it.isBuiltIn,
                steps = it.steps.mapNotNull { s -> runCatching { RecipeStepType.valueOf(s) }.getOrNull() },
                targetOutputFormat = it.targetOutputFormat,
                lastRunMs = it.lastRunMs
            )
        }
    }

    private fun WorkflowRecipe.toDto() = WorkflowRecipeDto(
        id = id,
        name = name,
        description = description,
        isBuiltIn = isBuiltIn,
        steps = steps.map { it.name },
        targetOutputFormat = targetOutputFormat,
        lastRunMs = lastRunMs
    )
}

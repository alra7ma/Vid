package com.vidiohatak.ui.screens.management

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.domain.AssistantActionType
import com.vidiohatak.domain.ParsedAssistantCommand
import com.vidiohatak.domain.RecipeStepType
import com.vidiohatak.domain.WorkflowRecipe
import com.vidiohatak.ui.components.SectionCard
import com.vidiohatak.ui.screens.SubScreenHeader
import com.vidiohatak.ui.viewmodel.ManagementEcosystemViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceCommandAndAiAssistantScreen(
    viewModel: ManagementEcosystemViewModel,
    onExecuteParsedCommand: (ParsedAssistantCommand) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val inputText by viewModel.assistantInputText.collectAsStateWithLifecycle()
    val pendingCommand by viewModel.pendingCommand.collectAsStateWithLifecycle()
    val aiReply by viewModel.assistantReply.collectAsStateWithLifecycle()

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                viewModel.submitVoiceOrTextCommand(spoken)
            }
        }
    }

    fun launchSpeechRecognizer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "تحدث الآن بأمرك لتطبيق فيديوهاتك")
        }
        runCatching { speechLauncher.launch(intent) }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchSpeechRecognizer()
    }

    val quickExamples = remember {
        listOf(
            "افتح فيديوهاتي",
            "افحص الحافظة",
            "شغل آخر فيديو",
            "اعرض الملفات الكبيرة",
            "ابدأ التنزيلات المسموح بها",
            "استخرج الصوت",
            "افصل الغناء عن الموسيقى",
            "أنشئ ترجمة",
            "افتح مشروعاتي"
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "المساعد الذكي والأوامر الصوتية", onBack = onBack) }

        item {
            SectionCard(
                title = "مركز الأوامر الصوتية والنصية",
                subtitle = "لا يعمل الميكروفون في الخلفية إطلاقاً — يبدأ فقط عند ضغطك، ويعرض الأمر المفهوم لتأكيدك قبل التنفيذ",
                icon = Icons.Default.Mic
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = viewModel::updateAssistantInput,
                    label = { Text("اكتب أو انطق أمرك بالعربية") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_command_input")
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val hasMic = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasMic) launchSpeechRecognizer()
                            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        modifier = Modifier.testTag("voice_mic_button")
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تحدث الآن (ميكروفون)")
                    }
                    FilledTonalButton(
                        onClick = { viewModel.submitVoiceOrTextCommand(inputText) },
                        modifier = Modifier.testTag("voice_parse_button")
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("فهم الأمر")
                    }
                }
            }
        }

        pendingCommand?.let { cmd ->
            item {
                SectionCard(
                    title = "الأمر المفهوم — بانتظار تأكيدك",
                    subtitle = if (cmd.requiresConfirmation) "إجراء حساس يتطلب موافقة صريحة" else "تأكيد قبل التنفيذ",
                    icon = Icons.Default.AutoAwesome
                ) {
                    Text("النص: «${cmd.rawInput}»", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text("الإجراء المقترح: ${cmd.summaryAr}", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (cmd.actionType == AssistantActionType.UNKNOWN) {
                                    viewModel.askAiGeneralFallback(cmd.rawInput)
                                } else {
                                    onExecuteParsedCommand(cmd)
                                }
                                viewModel.clearPendingCommand()
                            },
                            modifier = Modifier.testTag("voice_confirm_execute_button")
                        ) {
                            Text(if (cmd.actionType == AssistantActionType.UNKNOWN) "اسأل المساعد الذكي" else "تأكيد وتنفيذ")
                        }
                        OutlinedButton(onClick = viewModel::clearPendingCommand) {
                            Text("إلغاء")
                        }
                    }
                }
            }
        }

        aiReply?.let { reply ->
            item {
                SectionCard(title = "رد المساعد الذكي", icon = Icons.Default.AutoAwesome) {
                    Text(reply, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        item {
            SectionCard(title = "أوامر سريعة مدعومة", icon = Icons.Default.AutoAwesome) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickExamples.forEach { sample ->
                        FilterChip(
                            selected = false,
                            onClick = { viewModel.submitVoiceOrTextCommand(sample) },
                            label = { Text(sample) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkflowRecipesScreen(
    viewModel: ManagementEcosystemViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val recipes by viewModel.recipes.collectAsStateWithLifecycle()
    val running by viewModel.isRunningRecipe.collectAsStateWithLifecycle()
    val lastResult by viewModel.lastRecipeResult.collectAsStateWithLifecycle()

    var pendingRecipeForBatch by remember { mutableStateOf<WorkflowRecipe?>(null) }
    var selectedBatchUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showConfirmBatchDialog by remember { mutableStateOf(false) }

    var customName by remember { mutableStateOf("") }
    var customSteps by remember { mutableStateOf(setOf(RecipeStepType.EXTRACT_AUDIO, RecipeStepType.NORMALIZE_AUDIO)) }

    val multiFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty() && pendingRecipeForBatch != null) {
            selectedBatchUris = uris
            showConfirmBatchDialog = true
        }
    }

    if (showConfirmBatchDialog && pendingRecipeForBatch != null) {
        val recipe = pendingRecipeForBatch!!
        AlertDialog(
            onDismissRequest = { showConfirmBatchDialog = false },
            title = { Text("تأكيد التشغيل الجماعي للوصفة") },
            text = {
                Text("سيتم تطبيق «${recipe.name}» على ${selectedBatchUris.size} ملفات وإنشاء نسخ معالجة جديدة دون تعديل الأصل.")
            },
            confirmButton = {
                Button(onClick = {
                    showConfirmBatchDialog = false
                    viewModel.runBatchRecipe(recipe, selectedBatchUris, confirmedByUser = true)
                }) { Text("تنفيذ الآن") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmBatchDialog = false }) { Text("إلغاء") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SubScreenHeader(title = "وصفات سير العمل (Workflow Recipes)", onBack = onBack) }

        if (running) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        lastResult?.let { res ->
            item {
                SectionCard(
                    title = "تقرير تنفيذ: ${res.recipeName}",
                    subtitle = "نجح ${res.processedCount} • تعذر ${res.failedCount}"
                ) {
                    res.logs.forEach { log ->
                        Text("• $log", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        items(recipes, key = { it.id }) { recipe ->
            SectionCard(
                title = recipe.name,
                subtitle = recipe.description,
                headerAction = {
                    if (!recipe.isBuiltIn) {
                        IconButton(onClick = { viewModel.deleteCustomRecipe(recipe.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الوصفة")
                        }
                    }
                }
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    recipe.steps.forEach { step ->
                        FilterChip(selected = true, onClick = {}, label = { Text(step.labelAr) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        pendingRecipeForBatch = recipe
                        multiFileLauncher.launch(arrayOf("video/*", "audio/*"))
                    },
                    enabled = !running,
                    modifier = Modifier.testTag("run_recipe_${recipe.id}")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("اختيار ملفات وتشغيل جماعي")
                }
            }
        }

        item {
            SectionCard(title = "إنشاء وصفة مخصصة جديدة", icon = Icons.Default.Add) {
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("اسم الوصفة المخصصة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecipeStepType.entries.forEach { step ->
                        val active = step in customSteps
                        FilterChip(
                            selected = active,
                            onClick = {
                                customSteps = if (active) customSteps - step else customSteps + step
                            },
                            label = { Text(step.labelAr) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(onClick = {
                    viewModel.saveCustomRecipe(customName, "وصفة مستخدم مخصصة", customSteps.toList(), "m4a")
                    customName = ""
                }) {
                    Text("حفظ الوصفة")
                }
            }
        }
    }
}

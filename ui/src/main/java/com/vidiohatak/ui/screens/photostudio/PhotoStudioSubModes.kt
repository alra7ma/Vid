package com.vidiohatak.ui.screens.photostudio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PhotoCollageLayout
import com.vidiohatak.ui.viewmodel.PhotoStudioViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoCollagePanel(viewModel: PhotoStudioViewModel) {
    val preview by viewModel.collagePreview.collectAsStateWithLifecycle()
    val state by viewModel.photoState.collectAsStateWithLifecycle()

    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var layout by remember { mutableStateOf(PhotoCollageLayout.FOUR_GRID) }
    var gapDp by remember { mutableFloatStateOf(14f) }
    var cornerDp by remember { mutableFloatStateOf(18f) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6)
    ) { uris ->
        if (uris.isNotEmpty()) selectedUris = uris
    }

    LaunchedEffect(selectedUris, layout, gapDp, cornerDp) {
        if (selectedUris.isNotEmpty()) {
            viewModel.renderCollagePreviewAndSave(
                uris = selectedUris,
                layout = layout,
                gapDp = gapDp,
                cornerRadiusDp = cornerDp,
                bgColorArgb = 0xFF0E1726.toInt(),
                saveToDisk = false
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                val bmp = preview
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "معاينة الكولاج",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                    )
                } else {
                    Text("اختر من 2 إلى 6 صور لإنشاء الكولاج")
                }
            }
        }

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.testTag("pick_collage_photos_button")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("اختيار صور (${selectedUris.size}/6)")
                    }
                    Button(
                        enabled = selectedUris.isNotEmpty() && !state.isExporting,
                        onClick = {
                            viewModel.renderCollagePreviewAndSave(
                                uris = selectedUris,
                                layout = layout,
                                gapDp = gapDp,
                                cornerRadiusDp = cornerDp,
                                bgColorArgb = 0xFF0E1726.toInt(),
                                saveToDisk = true
                            )
                        },
                        modifier = Modifier.testTag("export_collage_button")
                    ) {
                        Icon(Icons.Default.DownloadDone, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("حفظ الكولاج")
                    }
                }

                Text("تخطيط الكولاج", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhotoCollageLayout.entries.forEach { item ->
                        FilterChip(
                            selected = layout == item,
                            onClick = { layout = item },
                            label = { Text(item.labelAr) }
                        )
                    }
                }

                Text("المسافة بين الصور (${gapDp.roundToInt()})")
                Slider(value = gapDp, onValueChange = { gapDp = it }, valueRange = 0f..40f)

                Text("استدارة الحواف (${cornerDp.roundToInt()})")
                Slider(value = cornerDp, onValueChange = { cornerDp = it }, valueRange = 0f..48f)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoCoverMakerPanel(
    viewModel: PhotoStudioViewModel,
    defaultBackdropUri: Uri?
) {
    val coverBmp by viewModel.coverPreview.collectAsStateWithLifecycle()
    val state by viewModel.photoState.collectAsStateWithLifecycle()

    var backdropUri by remember(defaultBackdropUri) { mutableStateOf(defaultBackdropUri) }
    var headline by remember { mutableStateOf("أقوى مراجعة حصرية") }
    var badgeText by remember { mutableStateOf("حصرياً 4K") }
    var aspectMode by remember { mutableStateOf(PhotoAspectMode.COVER_16_9) }
    var accentArgb by remember { mutableStateOf(0xFF00C2FF.toInt()) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) backdropUri = uri
    }

    LaunchedEffect(backdropUri, headline, badgeText, aspectMode, accentArgb) {
        viewModel.renderVideoCoverPreviewAndSave(
            backdropUri = backdropUri,
            headline = headline,
            badgeText = badgeText,
            aspectMode = aspectMode,
            accentColorArgb = accentArgb,
            saveToDisk = false
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                val bmp = coverBmp
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "معاينة غلاف الفيديو",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
            }
        }

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("تصميم أغلفة الفيديو والريلز", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        PhotoAspectMode.COVER_16_9,
                        PhotoAspectMode.REEL_9_16,
                        PhotoAspectMode.SQUARE_1_1,
                        PhotoAspectMode.PORTRAIT_4_5
                    ).forEach { mode ->
                        FilterChip(
                            selected = aspectMode == mode,
                            onClick = { aspectMode = mode },
                            label = { Text(mode.labelAr) }
                        )
                    }
                }
                OutlinedTextField(
                    value = headline,
                    onValueChange = { headline = it },
                    label = { Text("العنوان الرئيسي للغلاف") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = badgeText,
                    onValueChange = { badgeText = it },
                    label = { Text("شارة قصيرة") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Text(if (backdropUri == null) "اختيار صورة خلفية" else "تغيير الخلفية")
                    }
                    Button(
                        enabled = !state.isExporting,
                        onClick = {
                            viewModel.renderVideoCoverPreviewAndSave(
                                backdropUri = backdropUri,
                                headline = headline,
                                badgeText = badgeText,
                                aspectMode = aspectMode,
                                accentColorArgb = accentArgb,
                                saveToDisk = true
                            )
                        },
                        modifier = Modifier.testTag("export_video_cover_button")
                    ) {
                        Icon(Icons.Default.DownloadDone, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("حفظ الغلاف")
                    }
                }
            }
        }
    }
}

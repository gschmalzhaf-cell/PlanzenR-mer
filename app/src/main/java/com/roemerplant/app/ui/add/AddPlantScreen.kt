package com.roemerplant.app.ui.add

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil.compose.AsyncImage
import com.roemerplant.app.data.model.Plant
import com.roemerplant.app.ui.components.EditableField
import com.roemerplant.app.ui.components.GrowingPlantLoader
import com.roemerplant.app.ui.components.HealthStatusSelector
import com.roemerplant.app.ui.components.SectionCard
import kotlin.math.roundToInt

@Composable
fun AddPlantScreen(
    onSaved: (List<Long>) -> Unit,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit = {},
    viewModel: AddPlantViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val apiKeyConfigured by viewModel.apiKeyConfigured.collectAsState()

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let(viewModel::onPhotoPicked) }

    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success -> cameraUri?.let { uri -> viewModel.onPhotoTaken(uri, success) } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                onClick = onBack,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = CircleShape,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Zurück",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Column {
                Text(
                    if (state.mode == AddPlantMode.UPDATE) "Pflanzen aktualisieren" else "Fundstück erfassen",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    if (state.mode == AddPlantMode.UPDATE) {
                        "Einzel- oder Gruppenfoto für Status- & Foto-Update"
                    } else {
                        "Einzel- oder Gruppenfoto machen oder manuell eintragen"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            ModeSwitcherRow(
                mode = state.mode,
                onSelectMode = viewModel::setMode
            )

            if (state.detectedDrafts.isNotEmpty() && (state.originalPhotoUri ?: state.photoUri) != null) {
                AnnotatedMultiPlantPreview(
                    photoUri = state.originalPhotoUri ?: state.photoUri.orEmpty(),
                    drafts = state.detectedDrafts,
                    onRetakePhoto = {
                        val uri = viewModel.createCameraCaptureUri()
                        cameraUri = uri
                        takePicture.launch(uri)
                    },
                    onPickPhoto = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
            } else {
                ViewfinderBox(
                    photoUri = state.photoUri,
                    onTakePhoto = {
                        val uri = viewModel.createCameraCaptureUri()
                        cameraUri = uri
                        takePicture.launch(uri)
                    },
                    onPickPhoto = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
            }

            state.error?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if ((state.originalPhotoUri ?: state.photoUri) != null) {
                if (apiKeyConfigured) {
                    Button(
                        onClick = viewModel::analyzePhoto,
                        enabled = !state.isAnalyzing,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isAnalyzing) {
                            GrowingPlantLoader(
                                modifier = Modifier.padding(end = 8.dp),
                                stemColor = MaterialTheme.colorScheme.onPrimary,
                                leafColor = MaterialTheme.colorScheme.onPrimary,
                                potColor = MaterialTheme.colorScheme.onPrimary
                            )
                            Text("KI analysiert Foto …")
                        } else {
                            Icon(
                                if (state.mode == AddPlantMode.UPDATE) Icons.Filled.Sync else Icons.Filled.TravelExplore,
                                contentDescription = null
                            )
                            Text(
                                if (state.mode == AddPlantMode.UPDATE) {
                                    "Pflanzen erkennen & zuordnen"
                                } else {
                                    "Pflanze(n) bestimmen"
                                },
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                } else {
                    Surface(
                        onClick = onOpenSettings,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                "Mistral-API-Key fehlt",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                "Tippe hier, um im Profil deinen API-Key für die KI-Bestimmung zu hinterlegen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }

            if (state.detectedDrafts.isNotEmpty()) {
                MultiPlantReviewSection(
                    drafts = state.detectedDrafts,
                    existingPlants = state.existingPlants,
                    isSaving = state.isSaving,
                    onToggleIncluded = viewModel::toggleDraftIncluded,
                    onToggleUpdatePhoto = viewModel::toggleDraftUpdatePhoto,
                    onUpdateDraft = viewModel::updateDraft,
                    onSelectTarget = viewModel::setDraftTargetPlant,
                    onClearDrafts = viewModel::clearDrafts,
                    onSaveAll = { viewModel.save(onSaved) }
                )
            } else {
                SectionCard("Allgemein") {
                    EditableField("Name", state.name) { v -> viewModel.update { it.copy(name = v) } }
                    EditableField("Art (z. B. Monstera deliciosa)", state.species) { v ->
                        viewModel.update { it.copy(species = v) }
                    }
                    if (apiKeyConfigured && (state.name.isNotBlank() || state.species.isNotBlank())) {
                        OutlinedButton(
                            onClick = viewModel::generateProfileFromName,
                            enabled = !state.isAnalyzing,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (state.isAnalyzing) {
                                GrowingPlantLoader(
                                    modifier = Modifier.padding(end = 8.dp),
                                    size = 20.dp
                                )
                                Text("KI erstellt Pflegeplan …")
                            } else {
                                Icon(Icons.Filled.TravelExplore, contentDescription = null)
                                Text("Pflegeplan per KI ergänzen", modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    EditableField("Familie (z. B. Aronstabgewächse)", state.family) { v ->
                        viewModel.update { it.copy(family = v) }
                    }
                    EditableField(
                        "Beschreibung & Notizen", state.description,
                        minLines = 3
                    ) { v -> viewModel.update { it.copy(description = v) } }
                }

                SectionCard("Pflege") {
                    EditableField("Licht", state.careLight) { v -> viewModel.update { it.copy(careLight = v) } }
                    EditableField("Gießen", state.careWater) { v -> viewModel.update { it.copy(careWater = v) } }
                    EditableField("Luftfeuchtigkeit", state.careHumidity) { v -> viewModel.update { it.copy(careHumidity = v) } }
                    EditableField("Temperatur", state.careTemperature) { v -> viewModel.update { it.copy(careTemperature = v) } }
                    EditableField("Düngen", state.careFertilizer) { v -> viewModel.update { it.copy(careFertilizer = v) } }
                    EditableField("Substrat", state.careSoil) { v -> viewModel.update { it.copy(careSoil = v) } }
                }

                SectionCard("Gesundheit") {
                    HealthStatusSelector(
                        selectedStatus = state.healthStatus,
                        onSelect = { v -> viewModel.update { it.copy(healthStatus = v) } }
                    )
                    EditableField("Status", state.healthStatus) { v -> viewModel.update { it.copy(healthStatus = v) } }
                    EditableField("Analyse", state.healthAnalysis, minLines = 3) { v ->
                        viewModel.update { it.copy(healthAnalysis = v) }
                    }
                    EditableField(
                        "Anweisungen (eine pro Zeile)", state.healthInstructions,
                        minLines = 3
                    ) { v -> viewModel.update { it.copy(healthInstructions = v) } }
                }

                Button(
                    onClick = { viewModel.save(onSaved) },
                    enabled = !state.isSaving,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Icon(Icons.Filled.LocalFlorist, contentDescription = null)
                    Text(
                        "Ins Herbarium pressen",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeSwitcherRow(
    mode: AddPlantMode,
    onSelectMode: (AddPlantMode) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val items = listOf(
            Triple(AddPlantMode.CAPTURE, "Erfassen", Icons.Filled.Add),
            Triple(AddPlantMode.UPDATE, "Aktualisieren", Icons.Filled.Sync)
        )
        items.forEach { (itemMode, label, icon) ->
            val selected = mode == itemMode
            Surface(
                onClick = { onSelectMode(itemMode) },
                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                shape = RoundedCornerShape(50),
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                ),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AnnotatedMultiPlantPreview(
    photoUri: String,
    drafts: List<DetectedPlantDraft>,
    onRetakePhoto: () -> Unit,
    onPickPhoto: () -> Unit
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.outline
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
        ) {
            AsyncImage(
                model = photoUri,
                contentDescription = "Erkannte Pflanzen",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth()
            )
            Canvas(modifier = Modifier.matchParentSize()) {
                drafts.forEach { draft ->
                    val box = draft.boundingBox?.takeIf { it.isValid() }?.clamped() ?: return@forEach
                    val left = box.xMin * size.width
                    val top = box.yMin * size.height
                    val w = (box.xMax - box.xMin) * size.width
                    val h = (box.yMax - box.yMin) * size.height
                    val color = if (draft.included) activeColor else inactiveColor.copy(alpha = 0.6f)
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(14f, 14f),
                        style = Stroke(width = if (draft.included) 5f else 3f)
                    )
                }
            }
            BoxWithConstraints(modifier = Modifier.matchParentSize()) {
                val widthPx = constraints.maxWidth.toFloat()
                val heightPx = constraints.maxHeight.toFloat()
                drafts.forEach { draft ->
                    val box = draft.boundingBox?.takeIf { it.isValid() }?.clamped() ?: return@forEach
                    val x = (box.xMin * widthPx).roundToInt().coerceIn(0, (widthPx - 64f).toInt().coerceAtLeast(0))
                    val y = (box.yMin * heightPx).roundToInt().coerceIn(0, (heightPx - 48f).toInt().coerceAtLeast(0))
                    Surface(
                        color = if (draft.included) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (draft.included) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = RoundedCornerShape(50),
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .offset { IntOffset(x + 6, y + 6) }
                    ) {
                        Text(
                            "#${draft.index}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = onRetakePhoto,
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Neu aufnehmen", modifier = Modifier.padding(start = 6.dp))
            }
            OutlinedButton(
                onClick = onPickPhoto,
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Anderes Foto", modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun MultiPlantReviewSection(
    drafts: List<DetectedPlantDraft>,
    existingPlants: List<Plant>,
    isSaving: Boolean,
    onToggleIncluded: (Int) -> Unit,
    onToggleUpdatePhoto: (Int) -> Unit,
    onUpdateDraft: (Int, (DetectedPlantDraft) -> DetectedPlantDraft) -> Unit,
    onSelectTarget: (Int, Long) -> Unit,
    onClearDrafts: () -> Unit,
    onSaveAll: () -> Unit
) {
    val selected = drafts.filter { it.included }
    val updateCount = selected.count { it.targetPlantId > 0L }
    val newCount = selected.size - updateCount
    val ctaLabel = when {
        selected.isEmpty() -> "Keine Pflanze ausgewählt"
        updateCount > 0 && newCount == 0 ->
            if (updateCount == 1) "1 Pflanze aktualisieren" else "$updateCount Pflanzen aktualisieren"
        newCount > 0 && updateCount == 0 ->
            if (newCount == 1) "1 Pflanze ins Herbarium pressen" else "$newCount Pflanzen ins Herbarium pressen"
        else -> "${selected.size} Pflanzen speichern ($updateCount aktualisieren, $newCount neu)"
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${drafts.size} ${if (drafts.size == 1) "Pflanze" else "Pflanzen"} erkannt",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Prüfe Zuschnitt, Zuordnung und Status vor dem Speichern",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onClearDrafts) {
                Text("Zurücksetzen")
            }
        }

        drafts.forEach { draft ->
            DetectedPlantDraftCard(
                draft = draft,
                existingPlants = existingPlants,
                onToggleIncluded = { onToggleIncluded(draft.index) },
                onToggleUpdatePhoto = { onToggleUpdatePhoto(draft.index) },
                onNameChange = { v -> onUpdateDraft(draft.index) { it.copy(name = v) } },
                onSpeciesChange = { v -> onUpdateDraft(draft.index) { it.copy(species = v) } },
                onStatusSelect = { v -> onUpdateDraft(draft.index) { it.copy(healthStatus = v) } },
                onSelectTarget = { targetId -> onSelectTarget(draft.index, targetId) }
            )
        }

        Button(
            onClick = onSaveAll,
            enabled = !isSaving && selected.isNotEmpty(),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) {
            Icon(
                if (updateCount > 0 && newCount == 0) Icons.Filled.Sync else Icons.Filled.LocalFlorist,
                contentDescription = null
            )
            Text(
                ctaLabel,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 10.dp)
            )
        }
    }
}

@Composable
private fun DetectedPlantDraftCard(
    draft: DetectedPlantDraft,
    existingPlants: List<Plant>,
    onToggleIncluded: () -> Unit,
    onToggleUpdatePhoto: () -> Unit,
    onNameChange: (String) -> Unit,
    onSpeciesChange: (String) -> Unit,
    onStatusSelect: (String) -> Unit,
    onSelectTarget: (Long) -> Unit
) {
    var dropdownExpanded by remember { mutableStateOf(false) }
    val matchedPlant = existingPlants.firstOrNull { it.id == draft.targetPlantId }

    Surface(
        color = if (draft.included) MaterialTheme.colorScheme.surfaceContainerLowest
        else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (draft.included) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        ),
        shadowElevation = if (draft.included) 3.dp else 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    if (draft.croppedPhotoUri != null) {
                        AsyncImage(
                            model = draft.croppedPhotoUri,
                            contentDescription = draft.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Filled.Eco,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                )
                            }
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(bottomEnd = 10.dp)
                    ) {
                        Text(
                            "#${draft.index}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            draft.name.ifBlank { "Pflanze #${draft.index}" },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (draft.positionLabel.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    draft.positionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (draft.species.isNotBlank()) {
                        Text(
                            draft.species,
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Checkbox(
                    checked = draft.included,
                    onCheckedChange = { onToggleIncluded() }
                )
            }

            if (draft.included) {
                Box {
                    Surface(
                        onClick = { dropdownExpanded = true },
                        color = if (matchedPlant != null) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    if (matchedPlant != null) Icons.Filled.Sync else Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = if (matchedPlant != null) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    if (matchedPlant != null) {
                                        "Aktualisieren: ${matchedPlant.name}"
                                    } else {
                                        "Als neue Pflanze anlegen"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (matchedPlant != null) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.Filled.ArrowDropDown,
                                contentDescription = "Ziel wählen",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Als neue Pflanze anlegen") },
                            onClick = {
                                dropdownExpanded = false
                                onSelectTarget(0L)
                            }
                        )
                        existingPlants.forEach { plant ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        buildString {
                                            append("Aktualisieren: ${plant.name}")
                                            if (plant.species.isNotBlank()) append(" (${plant.species})")
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    dropdownExpanded = false
                                    onSelectTarget(plant.id)
                                }
                            )
                        }
                    }
                }

                if (draft.targetPlantId > 0L) {
                    PhotoUpdateComparisonRow(
                        existingPhotoUri = draft.existingPhotoUri,
                        newPhotoUri = draft.croppedPhotoUri,
                        updatePhoto = draft.updatePhoto,
                        reason = draft.photoQualityReason,
                        onToggleUpdatePhoto = onToggleUpdatePhoto
                    )
                }

                EditableField("Name", draft.name, onValueChange = onNameChange)
                EditableField("Art", draft.species, onValueChange = onSpeciesChange)
                HealthStatusSelector(
                    selectedStatus = draft.healthStatus,
                    onSelect = onStatusSelect
                )
                if (draft.healthAnalysis.isNotBlank()) {
                    Text(
                        draft.healthAnalysis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoUpdateComparisonRow(
    existingPhotoUri: String?,
    newPhotoUri: String?,
    updatePhoto: Boolean,
    reason: String,
    onToggleUpdatePhoto: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (existingPhotoUri != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PhotoComparisonThumb(
                        photoUri = existingPhotoUri,
                        label = "Alt",
                        selected = !updatePhoto
                    )
                    PhotoComparisonThumb(
                        photoUri = newPhotoUri,
                        label = "Neu",
                        selected = updatePhoto
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        if (updatePhoto) "Neues Foto übernehmen" else "Bisheriges Foto behalten",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (reason.isNotBlank()) {
                        Text(
                            reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Switch(
                    checked = updatePhoto,
                    onCheckedChange = { onToggleUpdatePhoto() }
                )
            }
        }
    }
}

@Composable
private fun PhotoComparisonThumb(
    photoUri: String?,
    label: String,
    selected: Boolean
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        ),
        modifier = Modifier.size(52.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (photoUri != null) {
                AsyncImage(
                    model = photoUri,
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Eco,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Surface(
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(topEnd = 6.dp),
                modifier = Modifier.align(Alignment.BottomStart)
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun ViewfinderBox(
    photoUri: String?,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp)
                .clip(RoundedCornerShape(28.dp))
        ) {
            if (photoUri != null) {
                AsyncImage(
                    model = photoUri,
                    contentDescription = "Pflanzenfoto",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    onClick = onTakePhoto,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(50),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            Icons.Filled.PhotoCamera,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "Neu aufnehmen",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Filled.Eco,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                modifier = Modifier.size(72.dp)
                            )
                            Text(
                                "Pflanze ins Visier nehmen",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                            Text(
                                "Foto aufnehmen oder aus der Galerie wählen",
                                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onTakePhoto,
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                Text("Foto aufnehmen", modifier = Modifier.padding(start = 8.dp))
            }
            OutlinedButton(
                onClick = onPickPhoto,
                shape = RoundedCornerShape(50),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                Text("Aus Galerie", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

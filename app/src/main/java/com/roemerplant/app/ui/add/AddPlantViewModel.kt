package com.roemerplant.app.ui.add

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roemerplant.app.data.PlantRepository
import com.roemerplant.app.data.ai.PlantAiRepository
import com.roemerplant.app.data.ai.PlantAnalysis
import com.roemerplant.app.data.ai.PlantBoundingBox
import com.roemerplant.app.data.ai.resolveMatchedPlantId
import com.roemerplant.app.data.model.Plant
import com.roemerplant.app.data.settings.SettingsRepository
import com.roemerplant.app.ui.Routes
import com.roemerplant.app.util.ImageHandler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AddPlantMode {
    CAPTURE,
    UPDATE
}

data class DetectedPlantDraft(
    val index: Int,
    val included: Boolean = true,
    val name: String,
    val species: String,
    val family: String,
    val description: String,
    val careLight: String,
    val careWater: String,
    val careHumidity: String,
    val careTemperature: String,
    val careFertilizer: String,
    val careSoil: String,
    val healthStatus: String,
    val healthAnalysis: String,
    val healthInstructions: String,
    val croppedPhotoUri: String?,
    val boundingBox: PlantBoundingBox?,
    val positionLabel: String,
    val targetPlantId: Long = 0L,
    val updatePhoto: Boolean = true,
    val existingPhotoUri: String? = null,
    val photoQualityReason: String = "",
    val rawAnalysis: PlantAnalysis
)

data class AddPlantUiState(
    val mode: AddPlantMode = AddPlantMode.CAPTURE,
    val name: String = "",
    val species: String = "",
    val family: String = "",
    val description: String = "",
    val careLight: String = "",
    val careWater: String = "",
    val careHumidity: String = "",
    val careTemperature: String = "",
    val careFertilizer: String = "",
    val careSoil: String = "",
    val healthStatus: String = "",
    val healthAnalysis: String = "",
    val healthInstructions: String = "",
    val photoUri: String? = null,
    val originalPhotoUri: String? = null,
    val detectedDrafts: List<DetectedPlantDraft> = emptyList(),
    val existingPlants: List<Plant> = emptyList(),
    val isAnalyzing: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class AddPlantViewModel @Inject constructor(
    private val repository: PlantRepository,
    private val aiRepository: PlantAiRepository,
    private val imageHandler: ImageHandler,
    settings: SettingsRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val initialMode = if (savedStateHandle.get<String>("mode") == Routes.MODE_UPDATE) {
        AddPlantMode.UPDATE
    } else {
        AddPlantMode.CAPTURE
    }

    private val _state = MutableStateFlow(AddPlantUiState(mode = initialMode))
    val state: StateFlow<AddPlantUiState> = _state

    val apiKeyConfigured: StateFlow<Boolean> = settings.mistralApiKey
        .map { it.isNotBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    init {
        viewModelScope.launch {
            repository.observeAll().collect { plants ->
                _state.value = _state.value.copy(existingPlants = plants)
            }
        }
    }

    fun setMode(mode: AddPlantMode) {
        _state.value = _state.value.copy(mode = mode, error = null)
    }

    fun update(transform: (AddPlantUiState) -> AddPlantUiState) {
        _state.value = transform(_state.value)
    }

    fun onPhotoPicked(uri: Uri) {
        val copied = imageHandler.copyToInternalStorage(uri) ?: uri.toString()
        _state.value = _state.value.copy(
            photoUri = copied,
            originalPhotoUri = copied,
            detectedDrafts = emptyList(),
            error = null
        )
    }

    fun createCameraCaptureUri(): Uri = imageHandler.createCameraCaptureUri()

    fun onPhotoTaken(uri: Uri, success: Boolean) {
        if (success) onPhotoPicked(uri)
    }

    fun toggleDraftIncluded(index: Int) {
        updateDraft(index) { it.copy(included = !it.included) }
    }

    fun updateDraft(index: Int, transform: (DetectedPlantDraft) -> DetectedPlantDraft) {
        _state.value = _state.value.copy(
            detectedDrafts = _state.value.detectedDrafts.map { draft ->
                if (draft.index == index) transform(draft) else draft
            }
        )
    }

    fun toggleDraftUpdatePhoto(index: Int) {
        updateDraft(index) { it.copy(updatePhoto = !it.updatePhoto) }
    }

    fun setDraftTargetPlant(index: Int, targetPlantId: Long) {
        if (targetPlantId == 0L) {
            updateDraft(index) { draft ->
                draft.copy(
                    targetPlantId = 0L,
                    name = draft.rawAnalysis.commonName.ifBlank { draft.rawAnalysis.species },
                    updatePhoto = true,
                    existingPhotoUri = null,
                    photoQualityReason = ""
                )
            }
            return
        }
        val matched = _state.value.existingPlants.firstOrNull { it.id == targetPlantId }
        val croppedUri = _state.value.detectedDrafts.firstOrNull { it.index == index }?.croppedPhotoUri
        updateDraft(index) { draft ->
            draft.copy(
                targetPlantId = targetPlantId,
                name = matched?.name ?: draft.rawAnalysis.commonName.ifBlank { draft.rawAnalysis.species },
                existingPhotoUri = matched?.photoUri,
                photoQualityReason = ""
            )
        }
        viewModelScope.launch {
            val comparison = imageHandler.comparePhotoQuality(matched?.photoUri, croppedUri)
            updateDraft(index) { draft ->
                if (draft.targetPlantId == targetPlantId) {
                    draft.copy(
                        updatePhoto = comparison.shouldReplace,
                        existingPhotoUri = matched?.photoUri,
                        photoQualityReason = comparison.reason
                    )
                } else {
                    draft
                }
            }
        }
    }

    fun clearDrafts() {
        _state.value = _state.value.copy(detectedDrafts = emptyList())
    }

    fun analyzePhoto() {
        val current = _state.value
        val sourceUriString = current.originalPhotoUri ?: current.photoUri ?: return
        val hint = listOf(current.name, current.species).filter { it.isNotBlank() }.joinToString(" / ")
        _state.value = current.copy(isAnalyzing = true, error = null)
        viewModelScope.launch {
            val sourceUri = Uri.parse(sourceUriString)
            val base64 = imageHandler.toBase64Jpeg(sourceUri)
            if (base64 == null) {
                _state.value = _state.value.copy(isAnalyzing = false, error = "Foto konnte nicht gelesen werden.")
                return@launch
            }
            val existing = repository.observeAll().first()
            val plantsForMatching = if (current.mode == AddPlantMode.UPDATE || existing.isNotEmpty()) {
                existing
            } else {
                emptyList()
            }
            aiRepository.analyzePlants(
                base64Jpeg = base64,
                existingPlants = plantsForMatching,
                userHint = hint
            ).onSuccess { multi ->
                val detected = multi.plants
                if (detected.isEmpty()) {
                    _state.value = _state.value.copy(
                        isAnalyzing = false,
                        error = "Keine Pflanze auf dem Foto erkannt."
                    )
                    return@onSuccess
                }

                val latest = _state.value
                val singleUnmatchedCapture = latest.mode == AddPlantMode.CAPTURE &&
                    detected.size == 1 &&
                    resolveMatchedPlantId(detected.first(), existing) == 0L
                if (singleUnmatchedCapture) {
                    val analysis = detected.first()
                    val cropped = imageHandler.cropAndSave(sourceUri, analysis.boundingBox) ?: sourceUriString
                    _state.value = latest.copy(
                        photoUri = cropped,
                        name = latest.name.ifBlank { analysis.commonName.ifBlank { analysis.species } },
                        species = analysis.species,
                        family = analysis.family,
                        description = analysis.description,
                        careLight = analysis.care.light,
                        careWater = analysis.care.water,
                        careHumidity = analysis.care.humidity,
                        careTemperature = analysis.care.temperature,
                        careFertilizer = analysis.care.fertilizer,
                        careSoil = analysis.care.soil,
                        healthStatus = analysis.health.status,
                        healthAnalysis = analysis.health.analysis,
                        healthInstructions = analysis.health.instructions.joinToString("\n"),
                        detectedDrafts = emptyList(),
                        isAnalyzing = false
                    )
                } else {
                    val claimedIds = mutableSetOf<Long>()
                    val drafts = detected.mapIndexed { idx, analysis ->
                        val cropped = imageHandler.cropAndSave(sourceUri, analysis.boundingBox) ?: sourceUriString
                        val matchedId = resolveMatchedPlantId(analysis, existing, claimedIds)
                        if (matchedId > 0L) claimedIds.add(matchedId)
                        val matchedPlant = existing.firstOrNull { it.id == matchedId }
                        val comparison = matchedPlant?.let {
                            imageHandler.comparePhotoQuality(it.photoUri, cropped)
                        }
                        DetectedPlantDraft(
                            index = idx + 1,
                            included = true,
                            name = matchedPlant?.name ?: analysis.commonName.ifBlank { analysis.species },
                            species = analysis.species,
                            family = analysis.family,
                            description = analysis.description,
                            careLight = analysis.care.light,
                            careWater = analysis.care.water,
                            careHumidity = analysis.care.humidity,
                            careTemperature = analysis.care.temperature,
                            careFertilizer = analysis.care.fertilizer,
                            careSoil = analysis.care.soil,
                            healthStatus = analysis.health.status,
                            healthAnalysis = analysis.health.analysis,
                            healthInstructions = analysis.health.instructions.joinToString("\n"),
                            croppedPhotoUri = cropped,
                            boundingBox = analysis.boundingBox,
                            positionLabel = analysis.positionLabel,
                            targetPlantId = matchedId,
                            updatePhoto = comparison?.shouldReplace ?: true,
                            existingPhotoUri = matchedPlant?.photoUri,
                            photoQualityReason = comparison?.reason.orEmpty(),
                            rawAnalysis = analysis
                        )
                    }
                    _state.value = latest.copy(
                        detectedDrafts = drafts,
                        existingPlants = existing,
                        isAnalyzing = false
                    )
                }
            }.onFailure { error ->
                _state.value = _state.value.copy(isAnalyzing = false, error = error.message)
            }
        }
    }

    fun generateProfileFromName() {
        val current = _state.value
        val query = current.species.ifBlank { current.name }.trim()
        if (query.isBlank()) {
            _state.value = current.copy(error = "Bitte zuerst einen Namen oder eine Art eingeben.")
            return
        }
        _state.value = current.copy(isAnalyzing = true, error = null)
        viewModelScope.launch {
            aiRepository.generateCareProfileByName(query)
                .onSuccess { analysis ->
                    val latest = _state.value
                    _state.value = latest.copy(
                        name = latest.name.ifBlank { analysis.commonName.ifBlank { analysis.species } },
                        species = analysis.species.ifBlank { latest.species },
                        family = analysis.family.ifBlank { latest.family },
                        description = analysis.description.ifBlank { latest.description },
                        careLight = analysis.care.light.ifBlank { latest.careLight },
                        careWater = analysis.care.water.ifBlank { latest.careWater },
                        careHumidity = analysis.care.humidity.ifBlank { latest.careHumidity },
                        careTemperature = analysis.care.temperature.ifBlank { latest.careTemperature },
                        careFertilizer = analysis.care.fertilizer.ifBlank { latest.careFertilizer },
                        careSoil = analysis.care.soil.ifBlank { latest.careSoil },
                        healthInstructions = if (latest.healthInstructions.isBlank()) {
                            analysis.health.instructions.joinToString("\n")
                        } else latest.healthInstructions,
                        isAnalyzing = false
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(isAnalyzing = false, error = error.message)
                }
        }
    }

    fun save(onSaved: (List<Long>) -> Unit) {
        val s = _state.value
        if (s.detectedDrafts.isNotEmpty()) {
            val selected = s.detectedDrafts.filter { it.included }
            if (selected.isEmpty()) {
                _state.value = s.copy(error = "Bitte mindestens eine Pflanze auswählen.")
                return
            }
            _state.value = s.copy(isSaving = true, error = null)
            viewModelScope.launch {
                val existingById = repository.observeAll().first().associateBy { it.id }
                val savedIds = mutableListOf<Long>()
                for (draft in selected) {
                    val existing = existingById[draft.targetPlantId]
                    val id = if (existing != null) {
                        val updated = repository.applyAnalysis(
                            plant = existing,
                            analysis = draft.rawAnalysis,
                            photoUri = if (draft.updatePhoto) draft.croppedPhotoUri else null
                        ).copy(
                            name = draft.name.ifBlank { existing.name },
                            species = draft.species.ifBlank { existing.species },
                            family = draft.family.ifBlank { existing.family },
                            healthStatus = draft.healthStatus.ifBlank { existing.healthStatus },
                            updatedAt = System.currentTimeMillis()
                        )
                        repository.save(updated)
                    } else {
                        repository.save(
                            Plant(
                                name = draft.name.ifBlank { draft.species.ifBlank { "Pflanze #${draft.index}" } },
                                species = draft.species,
                                family = draft.family,
                                photoUri = draft.croppedPhotoUri,
                                description = draft.description,
                                careLight = draft.careLight,
                                careWater = draft.careWater,
                                careHumidity = draft.careHumidity,
                                careTemperature = draft.careTemperature,
                                careFertilizer = draft.careFertilizer,
                                careSoil = draft.careSoil,
                                healthStatus = draft.healthStatus,
                                healthAnalysis = draft.healthAnalysis,
                                healthInstructions = draft.healthInstructions,
                                lastAnalyzedAt = if (draft.healthAnalysis.isNotBlank() || draft.healthStatus.isNotBlank()) {
                                    System.currentTimeMillis()
                                } else null
                            )
                        )
                    }
                    savedIds.add(id)
                }
                _state.value = _state.value.copy(isSaving = false)
                onSaved(savedIds)
            }
            return
        }

        if (s.name.isBlank() && s.species.isBlank()) {
            _state.value = s.copy(error = "Bitte einen Namen oder eine Art angeben.")
            return
        }
        _state.value = s.copy(isSaving = true, error = null)
        viewModelScope.launch {
            val id = repository.save(
                Plant(
                    name = s.name.ifBlank { s.species },
                    species = s.species,
                    family = s.family,
                    photoUri = s.photoUri,
                    description = s.description,
                    careLight = s.careLight,
                    careWater = s.careWater,
                    careHumidity = s.careHumidity,
                    careTemperature = s.careTemperature,
                    careFertilizer = s.careFertilizer,
                    careSoil = s.careSoil,
                    healthStatus = s.healthStatus,
                    healthAnalysis = s.healthAnalysis,
                    healthInstructions = s.healthInstructions,
                    lastAnalyzedAt = if (s.healthAnalysis.isNotBlank()) System.currentTimeMillis() else null
                )
            )
            _state.value = _state.value.copy(isSaving = false)
            onSaved(listOf(id))
        }
    }
}

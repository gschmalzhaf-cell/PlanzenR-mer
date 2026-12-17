package com.roemerplant.app.ui.detail

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.roemerplant.app.data.PlantRepository
import com.roemerplant.app.data.ai.PlantAiRepository
import com.roemerplant.app.data.ai.PlantAnalysis
import com.roemerplant.app.data.ai.resolveMatchedPlantId
import com.roemerplant.app.data.model.Plant
import com.roemerplant.app.data.settings.SettingsRepository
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

data class AdditionalDetectedPlant(
    val index: Int,
    val included: Boolean = true,
    val analysis: PlantAnalysis,
    val croppedPhotoUri: String?,
    val matchedPlantId: Long = 0L,
    val matchedPlantName: String? = null,
    val updatePhoto: Boolean = true,
    val existingPhotoUri: String? = null,
    val photoQualityReason: String = ""
)

data class PlantDetailUiState(
    val plant: Plant? = null,
    val isEditing: Boolean = false,
    val isAnalyzing: Boolean = false,
    val advisorQuestion: String = "",
    val advisorAnswer: String? = null,
    val isAskingAdvisor: Boolean = false,
    val additionalDetectedPlants: List<AdditionalDetectedPlant> = emptyList(),
    val isApplyingAdditional: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class PlantDetailViewModel @Inject constructor(
    private val repository: PlantRepository,
    private val aiRepository: PlantAiRepository,
    private val imageHandler: ImageHandler,
    private val settings: SettingsRepository,
    savedStateHandle: androidx.lifecycle.SavedStateHandle
) : ViewModel() {

    private val plantId: Long = savedStateHandle.get<Long>("plantId") ?: 0L

    private val _state = MutableStateFlow(PlantDetailUiState())
    val state: StateFlow<PlantDetailUiState> = _state

    val apiKeyConfigured: StateFlow<Boolean> = settings.mistralApiKey
        .map { it.isNotBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    init {
        viewModelScope.launch {
            repository.observeById(plantId).collect { plant ->
                _state.value = _state.value.copy(plant = plant)
            }
        }
    }

    fun updatePlant(transform: (Plant) -> Plant) {
        val current = _state.value.plant ?: return
        viewModelScope.launch { repository.save(transform(current)) }
    }

    fun setEditing(editing: Boolean) {
        _state.value = _state.value.copy(isEditing = editing)
    }

    fun delete() {
        val current = _state.value.plant ?: return
        viewModelScope.launch { repository.delete(current) }
    }

    fun createCameraCaptureUri(): Uri = imageHandler.createCameraCaptureUri()

    fun onPhotoPicked(uri: Uri) {
        val copied = imageHandler.copyToInternalStorage(uri) ?: uri.toString()
        updatePlant { it.copy(photoUri = copied, updatedAt = System.currentTimeMillis()) }
    }

    fun onPhotoTaken(uri: Uri, success: Boolean) {
        if (success) onPhotoPicked(uri)
    }

    fun onAdvisorQuestionChange(value: String) {
        _state.value = _state.value.copy(advisorQuestion = value)
    }

    fun askAdvisor(presetQuestion: String? = null) {
        val plant = _state.value.plant ?: return
        val question = (presetQuestion ?: _state.value.advisorQuestion).trim()
        if (question.isBlank()) return
        _state.value = _state.value.copy(
            advisorQuestion = question,
            isAskingAdvisor = true,
            error = null
        )
        viewModelScope.launch {
            aiRepository.askPlantAdvisor(plant, question)
                .onSuccess { answer ->
                    _state.value = _state.value.copy(
                        advisorAnswer = answer,
                        isAskingAdvisor = false
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(
                        isAskingAdvisor = false,
                        error = error.message
                    )
                }
        }
    }

    fun toggleAdditionalPlant(index: Int) {
        _state.value = _state.value.copy(
            additionalDetectedPlants = _state.value.additionalDetectedPlants.map { item ->
                if (item.index == index) item.copy(included = !item.included) else item
            }
        )
    }

    fun toggleAdditionalPlantUpdatePhoto(index: Int) {
        _state.value = _state.value.copy(
            additionalDetectedPlants = _state.value.additionalDetectedPlants.map { item ->
                if (item.index == index) item.copy(updatePhoto = !item.updatePhoto) else item
            }
        )
    }

    fun dismissAdditionalPlants() {
        _state.value = _state.value.copy(additionalDetectedPlants = emptyList())
    }

    fun applyAdditionalPlants() {
        val selected = _state.value.additionalDetectedPlants.filter { it.included }
        if (selected.isEmpty()) {
            dismissAdditionalPlants()
            return
        }
        _state.value = _state.value.copy(isApplyingAdditional = true)
        viewModelScope.launch {
            val existingById = repository.observeAll().first().associateBy { it.id }
            for (item in selected) {
                val existing = existingById[item.matchedPlantId]
                if (existing != null) {
                    repository.save(
                        repository.applyAnalysis(
                            plant = existing,
                            analysis = item.analysis,
                            photoUri = if (item.updatePhoto) item.croppedPhotoUri else null
                        )
                    )
                } else {
                    val analysis = item.analysis
                    repository.save(
                        Plant(
                            name = analysis.commonName.ifBlank { analysis.species.ifBlank { "Pflanze #${item.index}" } },
                            species = analysis.species,
                            family = analysis.family,
                            photoUri = item.croppedPhotoUri,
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
                            lastAnalyzedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
            _state.value = _state.value.copy(
                additionalDetectedPlants = emptyList(),
                isApplyingAdditional = false
            )
        }
    }

    fun analyzeHealth() {
        val plant = _state.value.plant ?: return
        val photoUri = plant.photoUri ?: return
        _state.value = _state.value.copy(isAnalyzing = true, error = null)
        viewModelScope.launch {
            val sourceUri = Uri.parse(photoUri)
            val base64 = imageHandler.toBase64Jpeg(sourceUri)
            if (base64 == null) {
                _state.value = _state.value.copy(isAnalyzing = false, error = "Foto konnte nicht gelesen werden.")
                return@launch
            }
            val existing = repository.observeAll().first()
            val hint = "Aktuelle Pflanze (ID ${plant.id}): ${plant.species.ifBlank { plant.name }}"
            aiRepository.analyzePlants(
                base64Jpeg = base64,
                existingPlants = existing,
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

                val primaryIdx = detected.indexOfFirst { it.matchedPlantId == plant.id }
                    .takeIf { it >= 0 }
                    ?: detected.indexOfFirst { resolveMatchedPlantId(it, listOf(plant)) == plant.id }
                        .takeIf { it >= 0 }
                    ?: 0

                val primary = detected[primaryIdx]
                val primaryCropped = imageHandler.cropAndSave(sourceUri, primary.boundingBox)
                val updatedPrimary = repository.applyAnalysis(
                    plant = plant,
                    analysis = primary,
                    photoUri = primaryCropped
                )
                repository.save(updatedPrimary)

                val claimedIds = mutableSetOf(plant.id)
                val others = detected.mapIndexedNotNull { idx, analysis ->
                    if (idx == primaryIdx) return@mapIndexedNotNull null
                    val cropped = imageHandler.cropAndSave(sourceUri, analysis.boundingBox) ?: photoUri
                    val matchedId = resolveMatchedPlantId(analysis, existing, claimedIds)
                    if (matchedId > 0L) claimedIds.add(matchedId)
                    val matchedPlant = existing.firstOrNull { it.id == matchedId }
                    val comparison = matchedPlant?.let {
                        imageHandler.comparePhotoQuality(it.photoUri, cropped)
                    }
                    AdditionalDetectedPlant(
                        index = idx + 1,
                        included = true,
                        analysis = analysis,
                        croppedPhotoUri = cropped,
                        matchedPlantId = matchedId,
                        matchedPlantName = matchedPlant?.name,
                        updatePhoto = comparison?.shouldReplace ?: true,
                        existingPhotoUri = matchedPlant?.photoUri,
                        photoQualityReason = comparison?.reason.orEmpty()
                    )
                }

                _state.value = _state.value.copy(
                    isAnalyzing = false,
                    additionalDetectedPlants = others
                )
            }.onFailure { error ->
                _state.value = _state.value.copy(isAnalyzing = false, error = error.message)
            }
        }
    }
}

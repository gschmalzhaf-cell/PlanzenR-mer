package com.roemerplant.app.data

import com.roemerplant.app.data.ai.PlantAnalysis
import com.roemerplant.app.data.db.PlantDao
import com.roemerplant.app.data.model.Plant
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlantRepository @Inject constructor(
    private val plantDao: PlantDao
) {
    fun observeAll(): Flow<List<Plant>> = plantDao.observeAll()

    fun observeById(id: Long): Flow<Plant?> = plantDao.observeById(id)

    suspend fun save(plant: Plant): Long =
        if (plant.id == 0L) plantDao.insert(plant) else {
            plantDao.update(plant)
            plant.id
        }

    suspend fun delete(plant: Plant) = plantDao.delete(plant)

    fun applyAnalysis(
        plant: Plant,
        analysis: PlantAnalysis,
        photoUri: String? = null
    ): Plant = plant.copy(
        photoUri = photoUri ?: plant.photoUri,
        species = listOf(analysis.species, analysis.commonName)
            .filter { it.isNotBlank() }
            .joinToString(" — ")
            .ifBlank { plant.species },
        family = if (plant.family.isBlank()) analysis.family else plant.family,
        description = analysis.description.ifBlank { plant.description },
        careLight = analysis.care.light.ifBlank { plant.careLight },
        careWater = analysis.care.water.ifBlank { plant.careWater },
        careHumidity = analysis.care.humidity.ifBlank { plant.careHumidity },
        careTemperature = analysis.care.temperature.ifBlank { plant.careTemperature },
        careFertilizer = analysis.care.fertilizer.ifBlank { plant.careFertilizer },
        careSoil = analysis.care.soil.ifBlank { plant.careSoil },
        healthStatus = analysis.health.status.ifBlank { plant.healthStatus },
        healthAnalysis = analysis.health.analysis,
        healthInstructions = analysis.health.instructions.joinToString("\n"),
        lastAnalyzedAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis()
    )
}

package com.roemerplant.app.data.ai

import com.roemerplant.app.data.model.Plant
import kotlinx.serialization.Serializable

@Serializable
data class MultiPlantAnalysis(
    val plants: List<PlantAnalysis> = emptyList()
)

@Serializable
data class PlantBoundingBox(
    val xMin: Float = 0f,
    val yMin: Float = 0f,
    val xMax: Float = 1f,
    val yMax: Float = 1f
) {
    /**
     * Clamps coordinates to [0f, 1f] (normalizing swapped min/max if needed)
     * and optionally expands each edge by [paddingFraction] of the box width/height.
     */
    fun clamped(paddingFraction: Float = 0f): PlantBoundingBox {
        val rawX1 = minOf(xMin, xMax).coerceIn(0f, 1f)
        val rawX2 = maxOf(xMin, xMax).coerceIn(0f, 1f)
        val rawY1 = minOf(yMin, yMax).coerceIn(0f, 1f)
        val rawY2 = maxOf(yMin, yMax).coerceIn(0f, 1f)
        val padX = (rawX2 - rawX1) * paddingFraction.coerceAtLeast(0f)
        val padY = (rawY2 - rawY1) * paddingFraction.coerceAtLeast(0f)
        return PlantBoundingBox(
            xMin = (rawX1 - padX).coerceIn(0f, 1f),
            yMin = (rawY1 - padY).coerceIn(0f, 1f),
            xMax = (rawX2 + padX).coerceIn(0f, 1f),
            yMax = (rawY2 + padY).coerceIn(0f, 1f)
        )
    }

    val width: Float
        get() = maxOf(xMin, xMax).coerceIn(0f, 1f) - minOf(xMin, xMax).coerceIn(0f, 1f)

    val height: Float
        get() = maxOf(yMin, yMax).coerceIn(0f, 1f) - minOf(yMin, yMax).coerceIn(0f, 1f)

    val area: Float
        get() = width * height

    fun isValid(minSide: Float = 0.03f): Boolean =
        xMin.isFinite() && yMin.isFinite() && xMax.isFinite() && yMax.isFinite() &&
            width >= minSide && height >= minSide

    fun isNearlyFullFrame(thresholdArea: Float = 0.95f): Boolean = area >= thresholdArea
}

@Serializable
data class PlantAnalysis(
    val species: String = "",
    val commonName: String = "",
    val family: String = "",
    val description: String = "",
    val care: CareInstructions = CareInstructions(),
    val health: HealthAssessment = HealthAssessment(),
    val boundingBox: PlantBoundingBox? = null,
    val matchedPlantId: Long = 0L,
    val positionLabel: String = ""
)

@Serializable
data class CareInstructions(
    val light: String = "",
    val water: String = "",
    val humidity: String = "",
    val temperature: String = "",
    val fertilizer: String = "",
    val soil: String = ""
)

@Serializable
data class HealthAssessment(
    val status: String = "unbekannt",
    val analysis: String = "",
    val instructions: List<String> = emptyList()
)

/**
 * Resolves the best matching existing [Plant.id] for a detected [PlantAnalysis],
 * preferring a valid AI-provided [PlantAnalysis.matchedPlantId] and falling back
 * to normalized species/name matching among unclaimed [existingPlants].
 * Returns `0L` if no confident match exists.
 */
fun resolveMatchedPlantId(
    analysis: PlantAnalysis,
    existingPlants: List<Plant>,
    alreadyClaimedIds: Set<Long> = emptySet()
): Long {
    if (existingPlants.isEmpty()) return 0L

    val available = existingPlants.filter { it.id > 0L && it.id !in alreadyClaimedIds }
    if (available.isEmpty()) return 0L

    if (analysis.matchedPlantId > 0L && available.any { it.id == analysis.matchedPlantId }) {
        return analysis.matchedPlantId
    }

    val candidateTokens = extractPlantTerms(analysis.species, analysis.commonName)
    if (candidateTokens.isEmpty()) return 0L
    val candidateGenus = extractGenus(analysis.species)

    var bestId = 0L
    var bestScore = 0
    for (plant in available) {
        val plantTokens = extractPlantTerms(plant.species, plant.name)
        if (plantTokens.isEmpty()) continue
        val plantGenus = extractGenus(plant.species)

        val score = when {
            candidateTokens.any { c -> plantTokens.any { p -> c == p } } -> 100
            candidateTokens.any { c ->
                c.length >= 4 && plantTokens.any { p -> p.length >= 4 && (c.contains(p) || p.contains(c)) }
            } -> 60
            candidateGenus != null && candidateGenus == plantGenus -> 40
            else -> 0
        }
        if (score > bestScore) {
            bestScore = score
            bestId = plant.id
        }
    }
    return if (bestScore >= 40) bestId else 0L
}

private fun extractPlantTerms(vararg values: String): Set<String> =
    values.asSequence()
        .flatMap { it.split("—", "–", "/", "(", ")", ",", ";").asSequence() }
        .map { it.trim().lowercase().replace(Regex("\\s+"), " ") }
        .filter { it.length >= 3 && it != "unbekannt" && it != "unbestimmt" }
        .toSet()

private fun extractGenus(species: String): String? {
    val firstSegment = species.split("—", "–", "/", "(", ",").firstOrNull()?.trim() ?: return null
    val firstWord = firstSegment.split(Regex("\\s+")).firstOrNull()?.lowercase() ?: return null
    return firstWord.takeIf { it.length >= 4 && it != "unbekannt" && it != "unbestimmt" }
}

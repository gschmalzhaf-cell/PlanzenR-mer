package com.roemerplant.app.data.ai

import com.roemerplant.app.data.model.Plant
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlantAnalysisTest {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Test
    fun `analysis parses complete mistral response`() {
        val content = """
            {
              "species": "Monstera deliciosa",
              "commonName": "Fensterblatt",
              "description": "Beliebte Zimmerpflanze mit charakteristischen Blattschlitzen.",
              "care": {
                "light": "Hell, ohne direkte Mittagssonne",
                "water": "Leicht feucht halten, Staunässe vermeiden",
                "humidity": "Mittlere bis hohe Luftfeuchtigkeit",
                "temperature": "18-27 °C",
                "fertilizer": "Alle 4 Wochen im Sommer",
                "soil": "Lockere, humusreiche Erde"
              },
              "health": {
                "status": "gesund",
                "analysis": "Pflanze wirkt vital, keine Schäden erkennbar.",
                "instructions": ["Weiterhin so pflegen"]
              }
            }
        """.trimIndent()

        val analysis = json.decodeFromString<PlantAnalysis>(content)

        assertEquals("Monstera deliciosa", analysis.species)
        assertEquals("Fensterblatt", analysis.commonName)
        assertEquals("hell, ohne direkte mittagssonne", analysis.care.light.lowercase())
        assertEquals("gesund", analysis.health.status)
        assertTrue(analysis.health.instructions.isNotEmpty())
        assertEquals(0L, analysis.matchedPlantId)
        assertEquals("", analysis.positionLabel)
    }

    @Test
    fun `analysis tolerates missing optional fields`() {
        val content = """{"species": "Unbekannt"}"""
        val analysis = json.decodeFromString<PlantAnalysis>(content)
        assertEquals("Unbekannt", analysis.species)
        assertEquals("", analysis.care.water)
        assertEquals(emptyList<String>(), analysis.health.instructions)
    }

    @Test
    fun `multi plant analysis parses bounding boxes and matching metadata`() {
        val content = """
            {
              "plants": [
                {
                  "species": "Monstera deliciosa",
                  "commonName": "Fensterblatt",
                  "family": "Araceae",
                  "description": "Kräftige Monstera links am Fenster.",
                  "care": {
                    "light": "Hell",
                    "water": "Mäßig",
                    "humidity": "Mittel",
                    "temperature": "20-25 °C",
                    "fertilizer": "Alle 4 Wochen",
                    "soil": "Locker"
                  },
                  "health": {
                    "status": "gesund",
                    "analysis": "Vitales grünes Laub.",
                    "instructions": []
                  },
                  "boundingBox": {"xMin": 0.05, "yMin": 0.1, "xMax": 0.45, "yMax": 0.9},
                  "matchedPlantId": 7,
                  "positionLabel": "links"
                },
                {
                  "species": "Ficus lyrata",
                  "commonName": "Geigenfeige",
                  "family": "Moraceae",
                  "description": "Geigenfeige rechts.",
                  "care": {
                    "light": "Hell",
                    "water": "Mäßig",
                    "humidity": "Mittel",
                    "temperature": "18-24 °C",
                    "fertilizer": "Alle 4 Wochen",
                    "soil": "Durchlässig"
                  },
                  "health": {
                    "status": "gesund",
                    "analysis": "Unauffällig und vital.",
                    "instructions": ["Gelegentlich abstauben"]
                  },
                  "boundingBox": {"xMin": 0.52, "yMin": 0.15, "xMax": 0.95, "yMax": 0.92},
                  "matchedPlantId": 0,
                  "positionLabel": "rechts"
                }
              ]
            }
        """.trimIndent()

        val result = json.decodeFromString<MultiPlantAnalysis>(content)
        assertEquals(2, result.plants.size)

        val first = result.plants[0]
        assertEquals("Monstera deliciosa", first.species)
        assertEquals(7L, first.matchedPlantId)
        assertEquals("links", first.positionLabel)
        assertNotNull(first.boundingBox)
        val box = first.boundingBox!!
        assertEquals(0.05f, box.xMin, 0.0001f)
        assertEquals(0.45f, box.xMax, 0.0001f)
        assertTrue(box.isValid())
        assertFalse(box.isNearlyFullFrame())

        val second = result.plants[1]
        assertEquals("Ficus lyrata", second.species)
        assertEquals(0L, second.matchedPlantId)
        assertEquals("rechts", second.positionLabel)
    }

    @Test
    fun `bounding box clamps swapped and out-of-range coordinates with padding`() {
        val swapped = PlantBoundingBox(xMin = 0.8f, yMin = 0.9f, xMax = 0.2f, yMax = 0.1f)
        val clamped = swapped.clamped(paddingFraction = 0.1f)
        // raw width = 0.6 -> padX = 0.06 -> [0.14, 0.86]
        // raw height = 0.8 -> padY = 0.08 -> [0.02, 0.98]
        assertEquals(0.14f, clamped.xMin, 0.001f)
        assertEquals(0.86f, clamped.xMax, 0.001f)
        assertEquals(0.02f, clamped.yMin, 0.001f)
        assertEquals(0.98f, clamped.yMax, 0.001f)
        assertTrue(swapped.isValid())

        val degenerate = PlantBoundingBox(xMin = 0.5f, yMin = 0.5f, xMax = 0.51f, yMax = 0.8f)
        assertFalse(degenerate.isValid())

        val fullFrame = PlantBoundingBox(xMin = 0.01f, yMin = 0.01f, xMax = 0.99f, yMax = 0.99f)
        assertTrue(fullFrame.isNearlyFullFrame())
    }

    @Test
    fun `resolveMatchedPlantId prefers valid AI match and falls back to species or name`() {
        val existing = listOf(
            Plant(id = 1, name = "Wohnzimmer-Monstera", species = "Monstera deliciosa — Fensterblatt"),
            Plant(id = 2, name = "Geigenfeige", species = "Ficus lyrata"),
            Plant(id = 3, name = "Aloe", species = "Aloe vera")
        )

        // 1. Valid AI match wins
        val aiMatched = PlantAnalysis(species = "Ficus elastica", matchedPlantId = 2L)
        assertEquals(2L, resolveMatchedPlantId(aiMatched, existing))

        // 2. Fallback exact match on species / commonName when matchedPlantId == 0
        val fallbackMonstera = PlantAnalysis(species = "Monstera deliciosa", commonName = "Fensterblatt", matchedPlantId = 0L)
        assertEquals(1L, resolveMatchedPlantId(fallbackMonstera, existing))

        // 3. Respects alreadyClaimedIds
        assertEquals(0L, resolveMatchedPlantId(fallbackMonstera, existing, alreadyClaimedIds = setOf(1L)))

        // 4. Genus-level fallback when species differs slightly
        val fallbackGenus = PlantAnalysis(species = "Ficus benjamina", commonName = "Birkenfeige", matchedPlantId = 0L)
        assertEquals(2L, resolveMatchedPlantId(fallbackGenus, existing))

        // 5. No match for unrelated plant
        val unrelated = PlantAnalysis(species = "Calathea orbifolia", commonName = "Korbmarante", matchedPlantId = 0L)
        assertEquals(0L, resolveMatchedPlantId(unrelated, existing))
    }
}

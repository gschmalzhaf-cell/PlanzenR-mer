package com.roemerplant.app.data.ai

import com.roemerplant.app.data.model.Plant
import com.roemerplant.app.data.settings.SettingsRepository
import com.roemerplant.app.util.PlantIntelligence
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlantAiRepository @Inject constructor(
    private val settings: SettingsRepository
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val api: MistralApi = run {
        val logging = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val key = runCatching {
                    kotlinx.coroutines.runBlocking { settings.mistralApiKey.first() }
                }.getOrNull().orEmpty()
                val request = chain.request().newBuilder()
                    .header("Authorization", "Bearer $key")
                    .build()
                chain.proceed(request)
            }
            .addInterceptor(logging)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://api.mistral.ai/v1/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MistralApi::class.java)
    }

    suspend fun loadModels(): Result<List<String>> = runCatching {
        api.models().data.map { it.id }.sorted()
    }

    suspend fun analyzePlant(base64Jpeg: String, userHint: String = ""): Result<PlantAnalysis> =
        runCatching {
            val season = PlantIntelligence.currentSeason().label
            val prompt = buildString {
                append(
                    "Du bist ein erfahrener Botaniker und Pflanzenexperte. Analysiere die Pflanze auf dem Foto. " +
                        "Aktuelle Jahreszeit (nur für saisonale Pflegetipps relevant, nicht für die Gesundheitsdiagnose): $season. " +
                        "Bestimme die Pflanzenart, erstelle eine kurze Beschreibung, " +
                        "vollständige Pflegeanweisungen und eine objektive Gesundheitsanalyse. " +
                        HEALTH_CALIBRATION_GUIDANCE + " " +
                        "Beantworte alles auf Deutsch. Wenn du die Pflanze nicht sicher bestimmen kannst, " +
                        "schreibe es ehrlich und gib die wahrscheinlichsten Möglichkeiten an."
                )
                if (userHint.isNotBlank()) {
                    append(" Zusatzinfo vom Nutzer: $userHint")
                }
            }
            val request = ChatCompletionRequest(
                model = settings.mistralModel.first(),
                temperature = 0.2,
                messages = listOf(
                    ChatMessage(
                        role = "user",
                        content = listOf(
                            ContentPart.text(prompt),
                            ContentPart.image("data:image/jpeg;base64,$base64Jpeg")
                        )
                    )
                ),
                response_format = ResponseFormat(
                    type = "json_schema",
                    json_schema = JsonSchemaSpec(
                        name = "plant_analysis",
                        schema = json.parseToJsonElement(ANALYSIS_SCHEMA)
                    )
                )
            )
            val response = api.chatCompletions(request)
            val content = response.choices.firstOrNull()?.message?.content
                ?: throw IllegalStateException("Leere Antwort von Mistral")
            json.decodeFromString<PlantAnalysis>(content)
        }.recoverMistralErrors()

    suspend fun analyzePlants(
        base64Jpeg: String,
        existingPlants: List<Plant> = emptyList(),
        userHint: String = ""
    ): Result<MultiPlantAnalysis> =
        runCatching {
            val season = PlantIntelligence.currentSeason().label
            val prompt = buildString {
                appendLine(
                    "Du bist ein erfahrener Botaniker und Pflanzenexperte. " +
                        "Erkenne ALLE einzelnen, deutlich sichtbaren Pflanzen auf dem Foto (maximal 10, von links nach rechts geordnet). " +
                        "Wenn nur eine Pflanze zu sehen ist, gib genau 1 Eintrag in 'plants' zurück."
                )
                appendLine(
                    "Gib für jede Pflanze eine präzise normalisierte boundingBox (xMin, yMin, xMax, yMax jeweils 0.0 bis 1.0, " +
                        "Ursprung oben links) an, die die gesamte Pflanze inklusive Blättern und Topf (falls sichtbar) umschließt, " +
                        "sowie eine kurze positionLabel (z. B. 'links vorne', 'Mitte', 'rechts')."
                )
                appendLine(
                    "Aktuelle Jahreszeit (nur für saisonale Pflegetipps relevant, nicht für die Gesundheitsdiagnose): $season."
                )
                appendLine(HEALTH_CALIBRATION_GUIDANCE)
                appendLine(
                    "Beantworte alles auf Deutsch. Wenn du eine Pflanze nicht sicher bestimmen kannst, " +
                        "schreibe es ehrlich und gib die wahrscheinlichsten Möglichkeiten an."
                )
                if (existingPlants.isNotEmpty()) {
                    appendLine("Bestehende Pflanzen in der Sammlung des Nutzers:")
                    existingPlants.forEach { p ->
                        val parts = buildList {
                            add("ID=${p.id}")
                            if (p.name.isNotBlank()) add("Name=\"${p.name}\"")
                            if (p.species.isNotBlank()) add("Art=\"${p.species}\"")
                            if (p.family.isNotBlank()) add("Familie=\"${p.family}\"")
                        }
                        appendLine("- ${parts.joinToString(", ")}")
                    }
                    appendLine(
                        "Ordne jede erkannte Pflanze über matchedPlantId der wahrscheinlichsten bestehenden ID zu " +
                            "(jede ID möglichst höchstens einmal), oder setze matchedPlantId auf 0, wenn es eine neue Pflanze ist."
                    )
                } else {
                    appendLine("Setze matchedPlantId immer auf 0.")
                }
                if (userHint.isNotBlank()) {
                    append("Zusatzinfo vom Nutzer: $userHint")
                }
            }
            val request = ChatCompletionRequest(
                model = settings.mistralModel.first(),
                temperature = 0.2,
                messages = listOf(
                    ChatMessage(
                        role = "user",
                        content = listOf(
                            ContentPart.text(prompt),
                            ContentPart.image("data:image/jpeg;base64,$base64Jpeg")
                        )
                    )
                ),
                response_format = ResponseFormat(
                    type = "json_schema",
                    json_schema = JsonSchemaSpec(
                        name = "multi_plant_analysis",
                        schema = json.parseToJsonElement(MULTI_ANALYSIS_SCHEMA)
                    )
                )
            )
            val response = api.chatCompletions(request)
            val content = response.choices.firstOrNull()?.message?.content
                ?: throw IllegalStateException("Leere Antwort von Mistral")
            val parsed = json.decodeFromString<MultiPlantAnalysis>(content)
            val validIds = existingPlants.mapTo(mutableSetOf()) { it.id }
            val sanitized = parsed.plants.map { item ->
                if (item.matchedPlantId !in validIds) item.copy(matchedPlantId = 0L) else item
            }
            MultiPlantAnalysis(plants = sanitized)
        }.recoverMistralErrors()

    suspend fun generateCareProfileByName(plantNameOrSpecies: String): Result<PlantAnalysis> =
        runCatching {
            val season = PlantIntelligence.currentSeason().label
            val prompt = "Du bist ein erfahrener Botaniker. Erstelle einen vollständigen, praxisnahen " +
                "Pflege-Steckbrief für die Pflanze „$plantNameOrSpecies“ (aktuelle Jahreszeit: $season). " +
                "Ergänze den botanischen Artnamen, den deutschen Namen, die Pflanzenfamilie, eine kurze " +
                "Beschreibung und konkrete Pflegehinweise (Licht, Gießen, Luftfeuchtigkeit, Temperatur, " +
                "Düngen, Substrat) auf Deutsch. Da kein Foto vorliegt, setze health.status auf „unbekannt“ " +
                "und gib 2–3 allgemeine Vorsorge-Tipps unter health.instructions."
            val request = ChatCompletionRequest(
                model = settings.mistralModel.first(),
                temperature = 0.2,
                messages = listOf(
                    ChatMessage(
                        role = "user",
                        content = listOf(ContentPart.text(prompt))
                    )
                ),
                response_format = ResponseFormat(
                    type = "json_schema",
                    json_schema = JsonSchemaSpec(
                        name = "plant_analysis",
                        schema = json.parseToJsonElement(ANALYSIS_SCHEMA)
                    )
                )
            )
            val response = api.chatCompletions(request)
            val content = response.choices.firstOrNull()?.message?.content
                ?: throw IllegalStateException("Leere Antwort von Mistral")
            json.decodeFromString<PlantAnalysis>(content)
        }.recoverMistralErrors()

    suspend fun askPlantAdvisor(plant: Plant, question: String): Result<String> =
        runCatching {
            val season = PlantIntelligence.currentSeason().label
            val contextPrompt = buildString {
                appendLine("Du bist ein freundlicher, präziser Botaniker in der Android-App RömerPlant.")
                appendLine("Beantworte die Frage des Nutzers kurz, konkret und praxisnah auf Deutsch (max. 5 Sätze oder kurze Stichpunkte).")
                appendLine("Aktuelle Jahreszeit: $season")
                appendLine("Pflanzen-Kontext:")
                appendLine("- Name: ${plant.name.ifBlank { "Unbekannt" }}")
                if (plant.species.isNotBlank()) appendLine("- Art: ${plant.species}")
                if (plant.family.isNotBlank()) appendLine("- Familie: ${plant.family}")
                if (plant.careLight.isNotBlank()) appendLine("- Licht: ${plant.careLight}")
                if (plant.careWater.isNotBlank()) appendLine("- Gießen: ${plant.careWater}")
                if (plant.healthStatus.isNotBlank()) appendLine("- Gesundheitsstatus: ${plant.healthStatus}")
                if (plant.healthAnalysis.isNotBlank()) appendLine("- Letzte Analyse: ${plant.healthAnalysis}")
                appendLine()
                append("Frage: $question")
            }
            val request = ChatCompletionRequest(
                model = settings.mistralModel.first(),
                temperature = 0.4,
                messages = listOf(
                    ChatMessage(
                        role = "user",
                        content = listOf(ContentPart.text(contextPrompt))
                    )
                )
            )
            val response = api.chatCompletions(request)
            response.choices.firstOrNull()?.message?.content?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Leere Antwort von Mistral")
        }.recoverMistralErrors()

    private fun <T> Result<T>.recoverMistralErrors(): Result<T> = recoverCatching { error ->
        if (error is HttpException) {
            val body = error.response()?.errorBody()?.string().orEmpty()
            when (error.code()) {
                401 -> throw IllegalStateException(
                    "Ungültiger Mistral-API-Key (401). Bitte den Key im Profil prüfen."
                )
                404 -> throw IllegalStateException(
                    "Modell nicht gefunden (404). Bitte im Profil ein aktuelles KI-Modell wählen."
                )
                429 -> throw IllegalStateException(
                    "Anfragelimit bei Mistral erreicht (429). Bitte kurz warten und erneut versuchen."
                )
                else -> throw IllegalStateException("Mistral-Fehler ${error.code()}: $body")
            }
        }
        throw error
    }

    companion object {
        private const val HEALTH_CALIBRATION_GUIDANCE =
            "Bewertungsregeln für health.status: " +
                "Wähle standardmäßig 'gesund', wenn die Blätter vital, grün/sortentypisch und ohne deutliche Schäden wirken. " +
                "Ignoriere ungünstiges Fotolicht, Schatten, Staub oder einzelne ältere Blattspitzen und leite KEINEN Stress allein aus der Jahreszeit ab. " +
                "Wähle 'leicht gestresst' NUR bei klar sichtbaren Stresszeichen im Foto (z. B. hängende/welke Blätter, großflächige Vergilbung oder Bräunung, deutliche Vergeilung). " +
                "Wähle 'krank' bei Fäulnis, Pilzbefall oder starken Nekrosen und 'Schädlingsbefall' nur bei sichtbaren Schädlingen oder klaren Fraß-/Gespinstspuren. " +
                "Wähle 'unbekannt', wenn Bildqualität, Entfernung oder Beleuchtung keine verlässliche Einschätzung erlauben. " +
                "Bei 'gesund' darf health.instructions leer sein oder 1–2 kurze optionale Vorsorge-Tipps enthalten."

        private const val CARE_SCHEMA_BLOCK = """{
                    "type": "object",
                    "properties": {
                        "light": {"type": "string"},
                        "water": {"type": "string"},
                        "humidity": {"type": "string"},
                        "temperature": {"type": "string"},
                        "fertilizer": {"type": "string"},
                        "soil": {"type": "string"}
                    },
                    "required": ["light", "water", "humidity", "temperature", "fertilizer", "soil"],
                    "additionalProperties": false
                }"""

        private const val HEALTH_SCHEMA_BLOCK = """{
                    "type": "object",
                    "properties": {
                        "status": {
                            "type": "string",
                            "enum": ["gesund", "leicht gestresst", "krank", "Schädlingsbefall", "unbekannt"],
                            "description": "gesund = vitales, normales Laub ohne klare Schäden (Standard bei unauffälligen Pflanzen); leicht gestresst = nur bei klar sichtbarem Stress wie Welke, verbreiteter Vergilbung/Bräunung oder Vergeilung; krank = Fäulnis/Pilz/starke Schäden; Schädlingsbefall = sichtbare Schädlinge oder Gespinste; unbekannt = Foto zu unscharf/dunkel für eine Bewertung"
                        },
                        "analysis": {
                            "type": "string",
                            "description": "Kurze, objektive Begründung auf Basis sichtbarer Merkmale im Foto ohne Spekulation."
                        },
                        "instructions": {
                            "type": "array",
                            "items": {"type": "string"},
                            "description": "Konkrete Handlungsempfehlungen. Bei Status 'gesund' darf die Liste leer sein oder 1-2 kurze Vorsorge-Tipps enthalten."
                        }
                    },
                    "required": ["status", "analysis", "instructions"],
                    "additionalProperties": false
                }"""

        private const val ANALYSIS_SCHEMA = """{
            "type": "object",
            "properties": {
                "species": {"type": "string"},
                "commonName": {"type": "string"},
                "family": {"type": "string"},
                "description": {"type": "string"},
                "care": $CARE_SCHEMA_BLOCK,
                "health": $HEALTH_SCHEMA_BLOCK
            },
            "required": ["species", "commonName", "family", "description", "care", "health"],
            "additionalProperties": false
        }"""

        private const val MULTI_ANALYSIS_SCHEMA = """{
            "type": "object",
            "properties": {
                "plants": {
                    "type": "array",
                    "description": "Alle deutlich sichtbaren Pflanzen auf dem Foto, geordnet von links nach rechts.",
                    "items": {
                        "type": "object",
                        "properties": {
                            "species": {"type": "string"},
                            "commonName": {"type": "string"},
                            "family": {"type": "string"},
                            "description": {"type": "string"},
                            "care": $CARE_SCHEMA_BLOCK,
                            "health": $HEALTH_SCHEMA_BLOCK,
                            "boundingBox": {
                                "type": "object",
                                "description": "Normalisierter Bildausschnitt der einzelnen Pflanze (0.0 bis 1.0, Ursprung oben links).",
                                "properties": {
                                    "xMin": {"type": "number", "description": "Linke Kante (0.0 bis 1.0)"},
                                    "yMin": {"type": "number", "description": "Obere Kante (0.0 bis 1.0)"},
                                    "xMax": {"type": "number", "description": "Rechte Kante (0.0 bis 1.0)"},
                                    "yMax": {"type": "number", "description": "Untere Kante (0.0 bis 1.0)"}
                                },
                                "required": ["xMin", "yMin", "xMax", "yMax"],
                                "additionalProperties": false
                            },
                            "matchedPlantId": {
                                "type": "integer",
                                "description": "ID der passenden bestehenden Pflanze aus der Nutzer-Liste oder 0 wenn neu/unbekannt."
                            },
                            "positionLabel": {
                                "type": "string",
                                "description": "Kurze Positionsangabe im Foto, z. B. 'links vorne', 'Mitte', 'rechts'."
                            }
                        },
                        "required": [
                            "species",
                            "commonName",
                            "family",
                            "description",
                            "care",
                            "health",
                            "boundingBox",
                            "matchedPlantId",
                            "positionLabel"
                        ],
                        "additionalProperties": false
                    }
                }
            },
            "required": ["plants"],
            "additionalProperties": false
        }"""
    }
}

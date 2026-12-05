package com.example.pulseworkout.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.concurrent.Executors

@Serializable
private data class Backup(val format: String, val version: Int, val state: AppState)

/** Хранит состояние приложения в JSON-файле во внутреннем хранилище (аналог localStorage). */
class Repository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        encodeDefaults = true
    }
    private val file get() = File(context.filesDir, "pulse-workout-state-v1.json")

    val catalog: List<Exercise> by lazy {
        val text = context.assets.open("exercise-catalog.json").bufferedReader().use { it.readText() }
        json.decodeFromString(ListSerializer(Exercise.serializer()), text)
    }

    fun load(): AppState {
        val saved = runCatching { json.decodeFromString(AppState.serializer(), file.readText()) }.getOrNull()
        return normalize(saved ?: AppState())
    }

    fun exportBackup(state: AppState): String = json.encodeToString(
        Backup.serializer(), Backup("BETR-backup", 1, state)
    )

    fun readBackup(text: String): AppState {
        val strict = Json { ignoreUnknownKeys = false; explicitNulls = false }
        val root = strict.parseToJsonElement(text).jsonObject
        val data = root["state"]?.jsonObject ?: error("Missing state")
        require(listOf("profile", "workouts", "splits", "exercises").all { it in data })
        val backup = strict.decodeFromString(Backup.serializer(), text)
        require(backup.format == "BETR-backup" && backup.version == 1) { "Неподдерживаемый формат" }
        require(backup.state.workouts.all { runCatching { java.time.LocalDate.parse(it.date) }.isSuccess })
        require(backup.state.activeSession?.let { runCatching { java.time.LocalDate.parse(it.date) }.isSuccess } != false)
        return normalize(backup.state)
    }

    // Сериализуем на вызывающем потоке (модель меняется только там), пишем на диск в фоне по порядку.
    private val writer = Executors.newSingleThreadExecutor()

    fun save(state: AppState) {
        val text = json.encodeToString(AppState.serializer(), state)
        writer.execute {
            runCatching {
                val tmp = File(context.filesDir, "state.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            }
        }
    }

    /** Порт normalizeState() из app.js: подмешивает встроенный каталог, чинит категории и цвета сплитов. */
    private fun normalize(saved: AppState): AppState {
        val savedById = saved.exercises.associateBy { it.id }
        val catalogIds = catalog.map { it.id }.toSet()
        val custom = saved.exercises.filter { it.id !in catalogIds }.map { exercise ->
            val category = Catalog.normalizeCategory(exercise.category.ifBlank { exercise.muscle })
            exercise.copy(category = category, muscle = if (category == Catalog.UNCATEGORIZED) "" else category)
        }
        saved.exercises = (catalog.map { base ->
            val stored = savedById[base.id]
            base.copy(
                splitIds = stored?.splitIds?.toMutableList() ?: mutableListOf(),
                universal = stored?.universal ?: false,
                archived = stored?.archived ?: false,
            )
        } + custom).toMutableList()
        saved.catalogVersion = CATALOG_VERSION
        if (saved.otherName.isBlank()) saved.otherName = "Прочее"
        saved.cardioHiddenIds = saved.cardioHiddenIds.distinct().toMutableList()

        val used = mutableSetOf<String>()
        saved.splits.forEachIndexed { index, split ->
            var color = split.color
            if (color !in Catalog.colors || color in used) {
                color = Catalog.colors.firstOrNull { it !in used } ?: Catalog.colors[index % Catalog.colors.size]
            }
            split.color = color
            used += color
        }
        return saved
    }
}


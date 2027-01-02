package dev.cadence.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * The one place the shipped library is turned into [Exercise] records.
 *
 * It reads the library schema (`library/library.json`) and, because the older
 * bundled catalogue is still a useful test fixture, the MoveKit-shaped records
 * too. Every field name difference between the two vocabularies is handled here
 * and nowhere else.
 */
object Catalog {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): List<Exercise> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val array = root as? JsonArray ?: return emptyList()
        return array.mapNotNull { element -> (element as? JsonObject)?.let(::record) }
    }

    private fun record(o: JsonObject): Exercise? {
        val name = string(o, "name") ?: return null
        val slug = string(o, "id") ?: string(o, "slug") ?: return null
        val patterns = (strings(o, "patterns") + strings(o, "movementPattern"))
            .mapNotNull(Pattern::parse)
        // The shipped library is normalised to the twelve equipment strings. The older
        // MoveKit-shaped fixture carries terms like Chair and Wall, which mean something
        // to a bodyweight profile, so only library records get normalised.
        val librarySchema = o.containsKey("category") || o.containsKey("metSource")
        val equipment = strings(o, "equipment")
            .map { if (librarySchema) Equipment.parse(it) else it.trim() }
            .distinct()
            .ifEmpty { listOf(Equipment.Bodyweight) }
        val category = Category.parse(string(o, "category"))
            ?: Category.parse(string(o, "sourceCategory"))
            ?: deriveCategory(patterns, equipment)
        val metValue = number(o, "met")
        val metSource = when (string(o, "metSource")?.lowercase()) {
            "movekit" -> MetSource.Movekit
            "default" -> MetSource.Default
            else -> if (metValue == null) MetSource.Default else MetSource.Movekit
        }
        val timed = boolean(o, "timed") ?: derivesTimed(category, patterns)
        val mode = ConditioningMode.parse(string(o, "mode"))
        return Exercise(
            slug = slug,
            name = name,
            primary = muscles(o, "primary", "primaryMuscles"),
            secondary = muscles(o, "secondary", "secondaryMuscles"),
            equipment = equipment,
            patterns = patterns.distinct(),
            difficulty = Difficulty.parse(string(o, "level") ?: string(o, "difficulty")),
            met = metValue ?: defaultMet(category, patterns),
            mechanic = Mechanic.parse(string(o, "mechanic")),
            force = Force.parse(string(o, "force") ?: string(o, "forceType")),
            unilateral = boolean(o, "unilateral") ?: boolean(o, "isUnilateral") ?: false,
            category = category,
            timed = timed,
            images = strings(o, "images"),
            instructions = strings(o, "instructions"),
            note = string(o, "note") ?: "",
            metSource = metSource,
            mode = mode,
            artSource = when (string(o, "artSource")?.lowercase()) {
                "everkinetic" -> ArtSource.Everkinetic
                "everkinetic-similar", "everkinetic_similar" -> ArtSource.EverkineticSimilar
                else -> ArtSource.Setlist
            },
            sourceCategory = string(o, "sourceCategory") ?: "",
            sourceId = string(o, "sourceId") ?: ""
        )
    }

    private fun deriveCategory(patterns: List<Pattern>, equipment: List<String>): Category = when {
        Pattern.Cardio in patterns -> Category.Cardio
        patterns.any { it == Pattern.Mobility || it == Pattern.Stretch } -> Category.Mobility
        patterns.any { it == Pattern.Plyometric } -> Category.Calisthenics
        equipment.all { it == Equipment.Bodyweight } -> Category.Calisthenics
        else -> Category.Strength
    }

    private fun derivesTimed(category: Category, patterns: List<Pattern>): Boolean =
        category == Category.Cardio ||
            category == Category.Mobility ||
            patterns.any {
                it == Pattern.Cardio || it == Pattern.Mobility || it == Pattern.Stretch || it == Pattern.Carry
            }

    /**
     * A documented default for the library records that carry no MET of their own.
     * Mid-range values by category, so an estimate is never mistaken for a measurement
     * (the record says `metSource: default` and the app labels it).
     */
    private fun defaultMet(category: Category, patterns: List<Pattern>): Double = when {
        Pattern.Plyometric in patterns -> 8.0
        category == Category.Cardio -> 7.0
        category == Category.Mobility -> 2.5
        category == Category.Calisthenics -> 5.0
        else -> 5.0
    }

    private fun muscles(o: JsonObject, vararg keys: String): List<Muscle> =
        keys.flatMap { strings(o, it) }.mapNotNull(Muscle::parse).distinct()

    private fun string(o: JsonObject, key: String): String? =
        (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun number(o: JsonObject, key: String): Double? =
        (o[key] as? JsonPrimitive)?.doubleOrNull

    private fun boolean(o: JsonObject, key: String): Boolean? =
        (o[key] as? JsonPrimitive)?.booleanOrNull

    private fun strings(o: JsonObject, key: String): List<String> {
        val element = o[key] ?: return emptyList()
        return when (element) {
            is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf { s -> s.isNotBlank() } }
            is JsonPrimitive -> listOfNotNull(element.content.takeIf { it.isNotBlank() })
            else -> emptyList()
        }
    }

    /** The catalogue that ships inside the core module, used by the tests. */
    fun bundled(): List<Exercise> {
        val stream = Catalog::class.java.getResourceAsStream("/catalog.json")
            ?: error("catalog.json is missing from resources")
        return stream.bufferedReader().use { parse(it.readText()) }
    }
}

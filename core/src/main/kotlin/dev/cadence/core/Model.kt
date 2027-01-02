package dev.cadence.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A muscle group. The vocabulary is fixed here so volume maths can never miss a key. */
@Serializable
enum class Muscle {
    @SerialName("Quadriceps") Quadriceps,
    @SerialName("Glutes") Glutes,
    @SerialName("Shoulders") Shoulders,
    @SerialName("Back") Back,
    @SerialName("Chest") Chest,
    @SerialName("Core") Core,
    @SerialName("Hamstrings") Hamstrings,
    @SerialName("Trapezius") Trapezius,
    @SerialName("Triceps") Triceps,
    @SerialName("Biceps") Biceps,
    @SerialName("Calves") Calves,
    @SerialName("Forearms") Forearms,
    @SerialName("Lower Back") LowerBack,
    @SerialName("Adductors") Adductors,
    @SerialName("Neck") Neck;

    val label: String
        get() = when (this) {
            LowerBack -> "Lower back"
            else -> name
        }

    companion object {
        /**
         * Maps the source vocabularies onto this one. Free Exercise DB says
         * "abdominals", "lats", "middle back", "traps" and "abductors"; MoveKit
         * uses the names on the enum. Both land here, in one place.
         */
        fun parse(raw: String): Muscle? {
            val key = raw.lowercase().replace("_", " ").replace("-", " ").trim()
            return when (key) {
                "abdominals", "abs", "core", "obliques" -> Core
                "lats", "middle back", "back", "rhomboids" -> Back
                "traps", "trapezius" -> Trapezius
                "abductors", "glutes", "gluteus" -> Glutes
                "lower back", "lowerback", "erectors" -> LowerBack
                "quadriceps", "quads" -> Quadriceps
                "hamstrings" -> Hamstrings
                "calves", "calves " -> Calves
                "shoulders", "delts" -> Shoulders
                "chest", "pectorals" -> Chest
                "biceps" -> Biceps
                "triceps" -> Triceps
                "forearms" -> Forearms
                "adductors" -> Adductors
                "neck" -> Neck
                else -> entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
            }
        }
    }
}

@Serializable
enum class Difficulty {
    @SerialName("beginner") Beginner,
    @SerialName("intermediate") Intermediate,
    @SerialName("advanced") Advanced;

    /** True when this ceiling allows the given difficulty. */
    fun allows(other: Difficulty): Boolean = other.ordinal <= ordinal

    companion object {
        fun parse(raw: String?): Difficulty = when (raw?.lowercase()?.trim()) {
            "beginner", "novice" -> Beginner
            "advanced", "expert" -> Advanced
            else -> Intermediate
        }
    }
}

@Serializable
enum class Pattern {
    @SerialName("Push") Push,
    @SerialName("Pull") Pull,
    @SerialName("Squat") Squat,
    @SerialName("Hinge") Hinge,
    @SerialName("Lunge") Lunge,
    @SerialName("Core") Core,
    @SerialName("Isolation") Isolation,
    @SerialName("Mobility") Mobility,
    @SerialName("Stretch") Stretch,
    @SerialName("Cardio") Cardio,
    @SerialName("Plyometric") Plyometric,
    @SerialName("Rotation") Rotation,
    @SerialName("Hip Abduction") HipAbduction,
    @SerialName("Carry") Carry;

    companion object {
        fun parse(raw: String): Pattern? {
            val key = raw.lowercase().replace("_", " ").replace("-", " ").trim()
            return when (key) {
                "push" -> Push
                "pull" -> Pull
                "squat" -> Squat
                "hinge" -> Hinge
                "lunge" -> Lunge
                "core" -> Core
                "isolation" -> Isolation
                "mobility" -> Mobility
                "stretch", "stretching" -> Stretch
                "cardio", "conditioning" -> Cardio
                "plyometric", "plyometrics", "jump" -> Plyometric
                "rotation" -> Rotation
                "hip abduction", "abduction" -> HipAbduction
                "carry" -> Carry
                else -> entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
            }
        }
    }
}

@Serializable
enum class Force {
    @SerialName("push") Push,
    @SerialName("pull") Pull,
    @SerialName("hinge") Hinge,
    @SerialName("other") Other,
    @SerialName("static") Static;

    companion object {
        fun parse(raw: String?): Force = when (raw?.lowercase()?.trim()) {
            "push" -> Push
            "pull" -> Pull
            "hinge" -> Hinge
            "static" -> Static
            else -> Other
        }
    }
}

@Serializable
enum class Mechanic {
    @SerialName("compound") Compound,
    @SerialName("isolation") Isolation;

    companion object {
        fun parse(raw: String?): Mechanic? = when (raw?.lowercase()?.trim()) {
            "compound" -> Compound
            "isolation" -> Isolation
            else -> null
        }
    }
}

/** What kind of work an exercise is, in the words the app shows. */
enum class Category {
    Strength, Calisthenics, Cardio, Mobility;

    val label: String
        get() = when (this) {
            Strength -> "Strength"
            Calisthenics -> "Calisthenics"
            Cardio -> "Cardio"
            Mobility -> "Mobility"
        }

    companion object {
        fun parse(raw: String?): Category? = when (raw?.lowercase()?.trim()) {
            "strength", "powerlifting", "olympic weightlifting", "strongman" -> Strength
            "calisthenics", "plyometrics", "bodyweight" -> Calisthenics
            "cardio", "conditioning" -> Cardio
            "mobility", "stretching", "flexibility" -> Mobility
            else -> null
        }
    }
}

/** Where the MET number came from. Energy is only shown as a fact when it is measured. */
enum class MetSource {
    /** A real MET from MoveKit's index. */
    Movekit,

    /** A published MET from the Compendium of Physical Activities, for the built-in movements. */
    Compendium,

    /** A documented default by category, because the library carries no MET for this one. */
    Default;

    val label: String
        get() = when (this) {
            Movekit -> "MoveKit MET"
            Compendium -> "Compendium MET"
            Default -> "estimate"
        }
}

/**
 * Who drew the picture, and whether it is a drawing of this movement.
 *
 * The builder matches Everkinetic's plates to records by name and then asks whether the two names
 * are the same movement. 136 are; 30 are not, and the picture on the screen is of a movement that
 * resembles this one - the plate titled "Decline Chest Press" is what Incline Cable Chest Press
 * shows. Both kinds are Everkinetic's, under the same licence and the same credit line, so the
 * source alone does not say which is which; [EverkineticSimilar] is that difference and nothing
 * else.
 */
enum class ArtSource {
    /** An Everkinetic anatomical drawing of this movement, CC BY-SA 4.0. */
    Everkinetic,

    /**
     * Everkinetic's drawing of a movement like this one. The plate's name and the record's name
     * disagree about the movement, the kit or the position (Incline Cable Chest Press is drawn from
     * the plate titled "Decline Chest Press"), so the picture is not of this movement. CC BY-SA 4.0.
     */
    EverkineticSimilar,

    /** Setlist's own pictograms. */
    Setlist;

    val credit: String?
        get() = when (this) {
            Everkinetic, EverkineticSimilar -> "Everkinetic, CC BY-SA 4.0"
            Setlist -> null
        }
}

/** The twelve equipment strings the library is normalised to. */
object Equipment {
    const val Bodyweight = "Bodyweight"
    const val Barbell = "Barbell"
    const val Dumbbell = "Dumbbell"
    const val Kettlebell = "Kettlebell"
    const val Cable = "Cable"
    const val Machine = "Machine"
    const val Band = "Band"
    const val MedicineBall = "Medicine Ball"
    const val ExerciseBall = "Exercise Ball"
    const val FoamRoll = "Foam Roll"
    const val EzBar = "EZ Bar"
    const val Other = "Other"

    val all: List<String> = listOf(
        Bodyweight, Dumbbell, Kettlebell, Band, Barbell, Cable, Machine,
        MedicineBall, ExerciseBall, EzBar, FoamRoll, Other
    )

    /** Maps a source term onto the twelve. Unknown kit becomes [Other] rather than vanishing. */
    fun parse(raw: String): String {
        val key = raw.lowercase().replace("_", " ").replace("-", " ").trim()
        return when (key) {
            "bodyweight", "body only", "none", "" -> Bodyweight
            "barbell" -> Barbell
            "dumbbell", "dumbbells" -> Dumbbell
            "kettlebell", "kettlebells" -> Kettlebell
            "cable", "cables" -> Cable
            "machine", "machines" -> Machine
            "band", "bands", "resistance band" -> Band
            "medicine ball" -> MedicineBall
            "exercise ball", "stability ball" -> ExerciseBall
            "foam roll", "foam roller" -> FoamRoll
            "e z curl bar", "ez curl bar", "ez bar", "e z bar" -> EzBar
            else -> Other
        }
    }
}

/**
 * One exercise in the shipped library.
 *
 * Everything except [metSource], [artSource] and [timed] comes straight from the
 * dataset. Those three say where a number came from, who drew the picture, and
 * whether the work is measured in seconds rather than reps.
 */
data class Exercise(
    val slug: String,
    val name: String,
    val primary: List<Muscle>,
    val secondary: List<Muscle>,
    val equipment: List<String>,
    val patterns: List<Pattern>,
    val difficulty: Difficulty,
    val met: Double,
    val mechanic: Mechanic?,
    val force: Force,
    val unilateral: Boolean,
    val category: Category = Category.Strength,
    val timed: Boolean = false,
    val images: List<String> = emptyList(),
    val instructions: List<String> = emptyList(),
    /**
     * A short note where the record and its source disagree, so a reader meets the disagreement
     * instead of a silent merge. Empty for every exercise that needs none.
     */
    val note: String = "",
    val metSource: MetSource = MetSource.Movekit,
    val artSource: ArtSource = ArtSource.Setlist,
    val sourceCategory: String = "",
    /** How a cardio record is trained. Data from the library; null for everything else. */
    val mode: ConditioningMode? = null,
    /**
     * Free Exercise DB's own id for this record, when it came from there. The shipped id is
     * derived from it and can be renamed by the id lock, so the dataset's id is the only one that
     * addresses the dataset's file.
     */
    val sourceId: String = ""
) {
    /** The shipped id. Stable: the library locks it, so a program reference never drifts. */
    val id: String get() = slug

    /** Where the record came from, or null for the app's own movements, which have no dataset record. */
    val sourceUrl: String?
        get() = sourceId.takeIf { it.isNotBlank() }
            ?.let { "https://github.com/yuhonas/free-exercise-db/blob/main/exercises/$it.json" }

    /** True when the kcal figure is a documented estimate rather than a measured MET. */
    val energyEstimated: Boolean get() = metSource == MetSource.Default

    fun involves(muscle: Muscle): Boolean = muscle in primary || muscle in secondary

    /** The credit line that has to sit next to the drawing, when there is one. */
    val artCredit: String? get() = artSource.credit

    /**
     * What the exercise screen says under the two frames.
     *
     * It lives here, beside [artCredit], because it is a claim about the data rather than a
     * layout: whether this is a drawing of this movement, a drawing of a similar one, or a
     * pictogram that stands in for the pattern. The screen prints it and decides nothing.
     */
    val artLine: String
        get() = when {
            artSource == ArtSource.EverkineticSimilar ->
                "${artCredit ?: "Everkinetic"} · a movement like this one, not this exact movement"
            artCredit != null -> "$artCredit · drawing, not a photo of this exact exercise"
            images.isEmpty() -> "no art for this exercise"
            else -> "Cadence pictogram · the same figure stands in for similar movements"
        }
}

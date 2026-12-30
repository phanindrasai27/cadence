package dev.cadence.core

/**
 * The library as the app browses it: search, and filters for what he has and
 * what he wants to train.
 *
 * Search has to work for a person, not for a database: nobody types "3/4
 * sit-up", they type "sit up", "abs" or "core". So the query is matched against
 * the name, and a small alias table expands the words people actually use.
 */
class LibraryIndex(val all: List<Exercise>) {

    private val aliases: Map<String, List<String>> = mapOf(
        "abs" to listOf("crunch", "sit-up", "core", "plank"),
        "core" to listOf("plank", "crunch", "sit-up", "hollow"),
        "pushup" to listOf("push-up", "push up"),
        "pullup" to listOf("pull-up", "pull up", "chin"),
        "chinup" to listOf("chin-up", "chin up"),
        "squat" to listOf("squat"),
        "rdl" to listOf("romanian deadlift", "stiff leg"),
        "ohp" to listOf("shoulder press", "overhead press", "military"),
        "bp" to listOf("bench press"),
        "dip" to listOf("dip"),
        "row" to listOf("row"),
        "glutes" to listOf("glute", "hip thrust", "bridge"),
        "hams" to listOf("hamstring", "leg curl", "romanian"),
        "calves" to listOf("calf"),
        "lats" to listOf("lat", "pulldown", "pull-up"),
        "delts" to listOf("shoulder", "lateral raise", "press"),
        "run" to listOf("run", "jog", "treadmill"),
        "stretch" to listOf("stretch", "mobility"),
        "warmup" to listOf("mobility", "stretch", "circle"),
        "arms" to listOf("curl", "triceps", "bicep")
    )

    fun search(
        query: String,
        category: Category? = null,
        equipment: Set<String> = emptySet(),
        patterns: Set<Pattern> = emptySet(),
        muscles: Set<Muscle> = emptySet()
    ): List<Exercise> {
        val terms = expand(query)
        return all
            .asSequence()
            .filter { exercise ->
                (category == null || exercise.category == category) &&
                    (equipment.isEmpty() || exercise.equipment.all { it in equipment }) &&
                    (patterns.isEmpty() || exercise.patterns.any { it in patterns }) &&
                    (muscles.isEmpty() || exercise.primary.any { it in muscles } ||
                        exercise.secondary.any { it in muscles })
            }
            .map { exercise -> exercise to score(exercise, terms) }
            .filter { (_, score) -> terms.isEmpty() || score > 0 }
            .sortedWith(
                compareByDescending<Pair<Exercise, Int>> { it.second }
                    .thenBy { it.first.name }
            )
            .map { it.first }
            .toList()
    }

    /**
     * Everything that trains [muscle], primary hits first.
     *
     * The library has carried primary and secondary muscles since the first import, and until now
     * nothing in the app used them to answer "what trains my chest": the Library filters by kit,
     * kind and movement, and the Progress screen only counts sets per muscle after the fact. The
     * comparator this app is measured against lets a person click a muscle and see the exercises;
     * this is that function, without the body it is drawn on.
     *
     * Order is the answer, not decoration: an exercise that drives the muscle comes before one
     * that only helps, so the first screen of a list is what a person would actually pick. The
     * filter is deliberately independent of the profile - a muscle that shows nothing because the
     * user has not entered their kit would read as "nothing trains this".
     */
    fun byMuscle(muscle: Muscle): List<Exercise> = all
        .asSequence()
        .filter { muscle in it.primary || muscle in it.secondary }
        .sortedWith(
            compareByDescending<Exercise> { muscle in it.primary }
                .thenBy { it.name }
        )
        .toList()

    /**
     * The muscles a picker may offer: the ones the library actually has exercises for.
     *
     * Not `Muscle.entries`. One of the seventeen is unused by the shipped data - Tibialis: the only
     * two exercises that name it ("Anterior Tibialis-SMR" and "Posterior Tibialis Stretch") are
     * tagged Calves, so a picker listing the enum would offer a muscle that answers with nothing,
     * which reads to a person as "nothing trains this". The list comes from the data so a muscle
     * cannot be offered without something behind it.
     */
    fun musclesInUse(): List<Muscle> = Muscle.entries.filter { (muscleCounts()[it] ?: 0) > 0 }

    /** How many exercises each muscle has, primary and secondary together, for the picker. */
    fun muscleCounts(): Map<Muscle, Int> =
        Muscle.entries.associateWith { muscle ->
            all.count { muscle in it.primary || muscle in it.secondary }
        }

    /** Query words plus the words they usually mean. */
    private fun expand(query: String): List<String> {
        val words = query.lowercase().trim().split(" ", "/", ",", "-")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val expanded = words.toMutableList()
        words.forEach { word -> aliases[word]?.let { expanded += it } }
        return expanded.distinct()
    }

    private fun score(exercise: Exercise, terms: List<String>): Int {
        if (terms.isEmpty()) return 1
        val name = exercise.name.lowercase()
        var best = 0
        terms.forEach { term ->
            val hit = when {
                name == term -> 100
                name.startsWith(term) -> 60
                name.contains(" $term") -> 40
                name.contains(term) -> 25
                exercise.primary.any { it.name.lowercase().contains(term) } -> 12
                exercise.patterns.any { it.name.lowercase().contains(term) } -> 8
                exercise.equipment.any { it.lowercase().contains(term) } -> 5
                else -> 0
            }
            if (hit > best) best = hit
        }
        return best
    }

    /** Everything he can do with the kit he has. */
    fun available(equipment: Set<String>): List<Exercise> =
        all.filter { equipment.containsAll(it.equipment) }

    fun bySlug(slug: String): Exercise? = all.firstOrNull { it.slug == slug }

    /** The equipment strings actually used by the library, in the order the UI shows them. */
    fun equipmentInUse(): List<String> {
        val present = all.flatMap { it.equipment }.toSet()
        return Equipment.all.filter { it in present }
    }
}

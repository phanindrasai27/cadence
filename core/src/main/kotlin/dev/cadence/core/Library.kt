package dev.cadence.core

/**
 * The library as the app browses it: search, and filters for what he has and
 * what he wants to train.
 *
 * Search has to work for a person, not for a database: nobody types "3/4
 * sit-up", they type "sit up", "abs" or "core". So the query is matched against
 * the name, and a small alias table expands the words people actually use.
 *
 * A query of more than one word is a phrase, not a bag of words. Scoring each
 * word on its own and keeping the best hit made every multi-word query an OR:
 * "bench press" led with Bench Dips, "push up" with Push Press, and "lower back"
 * with Back Flyes ahead of all 26 exercises that train the lower back. The
 * record the query named was in the list every time and never near the top.
 * So the words are required (each one has to match the record, directly or
 * through its aliases), a muscle or a pattern named by the whole query pulls
 * its own exercises to the front, and a name that contains the phrase as typed
 * beats one that only contains its words. When the required words find nothing
 * at all the search falls back to the old loose match, because a typo should
 * still show something rather than an empty screen.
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

    /** A muscle or a movement pattern the whole query names, which ranks its own records first. */
    private sealed interface Field {
        data class MuscleField(val muscle: Muscle) : Field
        data class PatternField(val pattern: Pattern) : Field
    }

    fun search(
        query: String,
        category: Category? = null,
        equipment: Set<String> = emptySet(),
        patterns: Set<Pattern> = emptySet(),
        muscles: Set<Muscle> = emptySet()
    ): List<Exercise> {
        val pool = all.filter { exercise ->
            (category == null || exercise.category == category) &&
                (equipment.isEmpty() || exercise.equipment.all { it in equipment }) &&
                (patterns.isEmpty() || exercise.patterns.any { it in patterns })
        }
        val words = words(query)
        if (words.isEmpty()) return narrowed(pool.sortedBy { it.name }, muscles)

        val terms = expand(query)
        val field = fieldNamedBy(query)
        val loose = pool.filter { exercise -> score(exercise, terms) > 0 }
        val required = pool.filter { exercise -> words.all { matchesWord(exercise, it) } }
        val candidates = if (required.isNotEmpty()) {
            // The records that carry every word, plus the ones the query's muscle or pattern
            // names that the loose match already reached: "lower back" has to reach an
            // exercise called Hyperextension, and "core" has to stay the list it was.
            val reached = loose.map { it.slug }.toSet()
            (required + pool.filter { fieldRank(it, field) > 0 && it.slug in reached })
                .distinctBy { it.slug }
        } else {
            // Nothing carries every word: fall back to the loose match so a typo still answers.
            loose
        }

        val ranked = candidates
            .map { exercise ->
                exercise to (
                    fieldRank(exercise, field) * 1000 +
                        phraseRank(exercise, query) +
                        score(exercise, terms)
                    )
            }
            .sortedWith(
                compareByDescending<Pair<Exercise, Int>> { it.second }
                    .thenBy { it.first.name }
            )
            .map { it.first }
        return narrowed(ranked, muscles)
    }

    /**
     * A muscle narrows the answer; it never widens it.
     *
     * The chip used to be part of the pool the words were matched against, and that made it a
     * different query rather than a smaller one: "lower back" with the Back chip emptied the
     * "every word" set, the code fell to its single-word fallback, and "back" matched inside
     * "backstroke", so the chip turned 8 rows into 39 led by a swim and a band-assisted pull-up.
     * Applying it after the ranking makes `search(q, muscles = M)` a subset of `search(q)` by
     * construction, which is the property `LibraryMuscleSearchTest` pins: a chip can only remove
     * rows, for any query and any muscle.
     */
    private fun narrowed(results: List<Exercise>, muscles: Set<Muscle>): List<Exercise> =
        if (muscles.isEmpty()) results
        else results.filter { exercise ->
            exercise.primary.any { it in muscles } || exercise.secondary.any { it in muscles }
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
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        val expanded = words.toMutableList()
        words.forEach { word -> aliases[word]?.let { expanded += it } }
        return expanded.distinct()
    }

    /** The words as typed, lowercased, with the separators a person uses between them. */
    private fun words(query: String): List<String> =
        query.lowercase().trim().split(" ", "/", ",", "-")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /** The muscle or pattern the whole query names, when it names one. */
    private fun fieldNamedBy(query: String): Field? {
        val whole = query.lowercase().trim()
            .replace("_", " ").replace("-", " ").replace(Regex("\\s+"), " ")
        if (whole.isEmpty()) return null
        Muscle.parse(whole)?.let { return Field.MuscleField(it) }
        Pattern.parse(whole)?.let { return Field.PatternField(it) }
        return null
    }

    /** How strongly a record belongs to the muscle or pattern the query names: 0, 3 or 5. */
    private fun fieldRank(exercise: Exercise, field: Field?): Int = when (field) {
        null -> 0
        is Field.MuscleField -> when {
            field.muscle in exercise.primary -> 5
            field.muscle in exercise.secondary -> 3
            else -> 0
        }
        is Field.PatternField -> if (field.pattern in exercise.patterns) 5 else 0
    }

    /**
     * A name that contains the phrase as typed, not only its words. The phrase has to end at a
     * word boundary: "pushup" must not rank Pushups above Push-Up Wide on a prefix alone, because
     * the two are the same movement and the shorter name is the one the screen has always led with.
     */
    private fun phraseRank(exercise: Exercise, query: String): Int {
        val phrase = query.lowercase().trim()
        if (phrase.isEmpty()) return 0
        val name = exercise.name.lowercase()
        return when {
            name == phrase -> 200
            name.startsWith("$phrase ") -> 120
            name.contains(" $phrase ") -> 60
            name.endsWith(" $phrase") -> 60
            else -> 0
        }
    }

    /** True when one word of the query reaches the record, by itself or through its aliases. */
    private fun matchesWord(exercise: Exercise, word: String): Boolean =
        score(exercise, listOf(word) + aliases[word].orEmpty()) > 0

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

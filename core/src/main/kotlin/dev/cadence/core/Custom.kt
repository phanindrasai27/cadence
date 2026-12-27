package dev.cadence.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.UUID

/** One exercise in a plan he built himself. */
@Serializable
data class CustomItem(
    val slug: String,
    val name: String,
    val sets: Int = 3,
    val reps: Int = 0,
    val seconds: Int = 0,
    val restSeconds: Int = 60,
    /**
     * A hand-built item carries the same shape a generated conditioning block carries: an effort
     * with a warm-up before it and a cool-down after it. Without these a plan he writes himself
     * was a list of sets, while the plan the app wrote for him had a beginning, rounds and an end,
     * and the runner had nothing to walk in the first case. Both default to zero, so every plan
     * written before this change decodes unchanged and is walked exactly as it was.
     */
    val warmupSeconds: Int = 0,
    val cooldownSeconds: Int = 0
) {
    val timed: Boolean get() = seconds > 0
    val prescription: String
        get() {
            val work = if (timed) "$sets × ${seconds}s" else "$sets × $reps"
            val ends = listOf(
                if (warmupSeconds > 0) "warm-up ${warmupSeconds} s" else "",
                if (cooldownSeconds > 0) "cool-down ${cooldownSeconds} s" else ""
            ).filter { it.isNotBlank() }.joinToString(", ")
            return if (ends.isBlank()) work else "$work · $ends"
        }
}

/** One day of a custom plan. [weekday] is 0 for Monday, 6 for Sunday, -1 for "any day". */
@Serializable
data class CustomDay(
    val label: String = "Day",
    val weekday: Int = -1,
    val items: List<CustomItem> = emptyList()
)

@Serializable
data class CustomPlan(
    val id: String,
    val name: String,
    val days: List<CustomDay> = emptyList(),
    val createdAt: String = LocalDate.now().toString()
) {
    val totalItems: Int get() = days.sumOf { it.items.size }

    /** The day scheduled for a given date, if there is one. */
    fun dayFor(day: LocalDate): CustomDay? {
        val weekday = day.dayOfWeek.value - 1
        return days.firstOrNull { it.weekday == weekday } ?: days.firstOrNull { it.weekday < 0 }
    }
}

/**
 * The plan builder's rules, kept out of the UI so they can be tested.
 *
 * Every operation returns a new plan: nothing is edited in place, so a half-made
 * change can never be saved by accident.
 */
object CustomPlans {
    private val json = Json { ignoreUnknownKeys = true }

    fun newPlan(
        name: String,
        weekdays: List<Int> = listOf(0, 2, 4),
        newId: () -> String = { "plan-" + UUID.randomUUID() }
    ): CustomPlan = CustomPlan(
        id = newId(),
        name = name.ifBlank { "My plan" },
        days = weekdays.mapIndexed { index, weekday ->
            CustomDay(label = "Day ${index + 1}", weekday = weekday)
        }
    )

    fun addDay(plan: CustomPlan, weekday: Int = -1): CustomPlan {
        // From the highest number already on the plan, not from the count: remove a middle day
        // and the count reuses a number another day still carries, which is two cards headed
        // "Day 3" with remove on the same row and no undo.
        val next = (plan.days.mapNotNull { it.label.removePrefix("Day ").toIntOrNull() }.maxOrNull()
            ?: plan.days.size) + 1
        return plan.copy(days = plan.days + CustomDay(label = "Day $next", weekday = weekday))
    }

    fun removeDay(plan: CustomPlan, dayIndex: Int): CustomPlan =
        plan.copy(days = plan.days.filterIndexed { index, _ -> index != dayIndex })

    fun setWeekday(plan: CustomPlan, dayIndex: Int, weekday: Int): CustomPlan =
        plan.copy(days = plan.days.mapIndexed { index, day ->
            if (index == dayIndex) day.copy(weekday = weekday) else day
        })

    fun addItem(plan: CustomPlan, dayIndex: Int, item: CustomItem): CustomPlan =
        plan.copy(days = plan.days.mapIndexed { index, day ->
            if (index != dayIndex) day
            else day.copy(items = day.items + item)
        })

    fun removeItem(plan: CustomPlan, dayIndex: Int, itemIndex: Int): CustomPlan =
        plan.copy(days = plan.days.mapIndexed { index, day ->
            if (index != dayIndex) day
            else day.copy(items = day.items.filterIndexed { i, _ -> i != itemIndex })
        })

    fun updateItem(plan: CustomPlan, dayIndex: Int, itemIndex: Int, item: CustomItem): CustomPlan =
        plan.copy(days = plan.days.mapIndexed { index, day ->
            if (index != dayIndex) day
            else day.copy(items = day.items.mapIndexed { i, existing -> if (i == itemIndex) item else existing })
        })

    fun rename(plan: CustomPlan, name: String): CustomPlan = plan.copy(name = name.ifBlank { plan.name })

    /** A day of a custom plan as a trainable session. Unknown slugs are reported, not invented. */
    fun resolve(
        plan: CustomPlan,
        day: CustomDay,
        library: List<Exercise>,
        profile: Profile,
        date: LocalDate
    ): ResolvedDay {
        val bySlug = library.associateBy { it.slug }
        val blocks = day.items.mapNotNull { item ->
            bySlug[item.slug]?.let { exercise ->
                PlannedBlock(
                    exercise = exercise,
                    sets = item.sets,
                    reps = item.reps,
                    restSeconds = item.restSeconds,
                    seconds = item.seconds,
                    // The two ends he set are the block's two ends, so the runner walks them
                    // rather than printing them on a card it does not follow. The role stays
                    // empty: CONDITIONING_ROLE is what the day caption keys on to say "this
                    // session ends with a conditioning block", and it belongs to the block the
                    // generator adds, not to a set of push-ups that happens to have a warm-up.
                    // A role invented from the two ends would label a strength block Conditioning
                    // on the day screen and describe a shape that block does not have.
                    warmupSeconds = item.warmupSeconds,
                    cooldownSeconds = item.cooldownSeconds,
                    structure = listOf(
                        if (item.warmupSeconds > 0) "warm-up ${item.warmupSeconds} s" else "",
                        if (item.cooldownSeconds > 0) "cool-down ${item.cooldownSeconds} s" else ""
                    ).filter { it.isNotBlank() }.joinToString(", ")
                )
            }
        }
        val work = blocks.sumOf { it.workSeconds }
        val clock = blocks.sumOf { it.clockSeconds }
        val kcal = blocks.sumOf {
            Energy.kcal(it.exercise.met, profile.weightKg, it.workSeconds, it.clockSeconds - it.workSeconds)
        }
        val missing = day.items.count { it.slug !in bySlug }
        return ResolvedDay(
            session = Session(
                day = date,
                blocks = blocks,
                workSeconds = work,
                clockSeconds = clock,
                kcal = kcal,
                source = SessionSource.Custom,
                title = "${plan.name} · ${day.label}",
                programId = "",
                week = 0
            ),
            unresolved = List(missing) { Slot(role = "missing exercise") }
        )
    }

    fun encode(plans: List<CustomPlan>): String =
        json.encodeToString(ListSerializer(CustomPlan.serializer()), plans)

    fun decode(text: String): List<CustomPlan> =
        if (text.isBlank()) emptyList()
        else runCatching { json.decodeFromString<List<CustomPlan>>(text) }.getOrDefault(emptyList())
}

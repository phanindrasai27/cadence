package dev.cadence.core

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rules `CustomPlans` states in its own documentation, tested as written.
 *
 * Two of these tests pin behaviour that the class does not say out loud, because a reader of the
 * code would otherwise have to guess: labels are not renumbered when a day is removed, and a
 * weekday of -1 means "any day" and wins only when no day matches exactly.
 */
class CustomPlansRulesTest {

    private val monday = LocalDate.of(2026, 12, 21)
    private val tuesday = LocalDate.of(2026, 12, 22)

    private fun exercise(slug: String = "push-up", name: String = "Push-Up") = Exercise(
        slug = slug,
        name = name,
        primary = listOf(Muscle.Chest),
        secondary = listOf(Muscle.Triceps),
        equipment = listOf(Equipment.Bodyweight),
        patterns = listOf(Pattern.Push),
        difficulty = Difficulty.Beginner,
        met = 5.0,
        mechanic = Mechanic.Compound,
        force = Force.Push,
        unilateral = false
    )

    private fun item(slug: String = "push-up") = CustomItem(slug = slug, name = "Push-Up", sets = 3, reps = 10)

    private fun plan() = CustomPlans.newPlan("Mine")

    // The class says: "Every operation returns a new plan: nothing is edited in place, so a
    // half-made change can never be saved by accident." These assert the first half, which is
    // the half a caller relies on.

    @Test
    fun `addDay leaves the plan it was given unchanged`() {
        val before = plan()
        val snapshot = before.copy()
        val after = CustomPlans.addDay(before)
        assertEquals(snapshot, before)
        assertTrue(after !== before)
        assertEquals(before.days.size + 1, after.days.size)
    }

    @Test
    fun `removeDay leaves the plan it was given unchanged`() {
        val before = plan()
        val snapshot = before.copy()
        val after = CustomPlans.removeDay(before, 0)
        assertEquals(snapshot, before)
        assertEquals(before.days.size - 1, after.days.size)
    }

    @Test
    fun `setWeekday leaves the plan it was given unchanged`() {
        val before = plan()
        val snapshot = before.copy()
        CustomPlans.setWeekday(before, 0, 5)
        assertEquals(snapshot, before)
    }

    @Test
    fun `addItem leaves the plan it was given unchanged`() {
        val before = plan()
        val snapshot = before.copy()
        val after = CustomPlans.addItem(before, 0, item())
        assertEquals(snapshot, before)
        assertEquals(1, after.days[0].items.size)
    }

    @Test
    fun `removeItem leaves the plan it was given unchanged`() {
        val withItem = CustomPlans.addItem(plan(), 0, item())
        val snapshot = withItem.copy()
        val after = CustomPlans.removeItem(withItem, 0, 0)
        assertEquals(snapshot, withItem)
        assertEquals(0, after.days[0].items.size)
    }

    @Test
    fun `updateItem leaves the plan it was given unchanged`() {
        val withItem = CustomPlans.addItem(plan(), 0, item())
        val snapshot = withItem.copy()
        val after = CustomPlans.updateItem(withItem, 0, 0, item().copy(sets = 5))
        assertEquals(snapshot, withItem)
        assertEquals(5, after.days[0].items[0].sets)
    }

    @Test
    fun `rename leaves the plan it was given unchanged`() {
        val before = plan()
        val snapshot = before.copy()
        val after = CustomPlans.rename(before, "Renamed")
        assertEquals(snapshot, before)
        assertEquals("Renamed", after.name)
    }

    // newPlan

    @Test
    fun `a new plan has three days on Monday, Wednesday and Friday`() {
        val p = CustomPlans.newPlan("Mine")
        assertEquals(listOf(0, 2, 4), p.days.map { it.weekday })
        assertEquals(listOf("Day 1", "Day 2", "Day 3"), p.days.map { it.label })
        assertTrue(p.days.all { it.items.isEmpty() })
    }

    @Test
    fun `a new plan numbers its days by the weekdays it was given`() {
        val p = CustomPlans.newPlan("Mine", weekdays = listOf(1))
        assertEquals(1, p.days.size)
        assertEquals(1, p.days[0].weekday)
        assertEquals("Day 1", p.days[0].label)
    }

    @Test
    fun `a new plan with no weekdays has no days`() {
        assertTrue(CustomPlans.newPlan("Mine", weekdays = emptyList()).days.isEmpty())
    }

    @Test
    fun `an unnamed plan is called My plan`() {
        assertEquals("My plan", CustomPlans.newPlan("").name)
        assertEquals("My plan", CustomPlans.newPlan("   ").name)
    }

    @Test
    fun `a named plan keeps its name`() {
        assertEquals("Legs and pull", CustomPlans.newPlan("Legs and pull").name)
    }

    @Test
    fun `a new plan records today as its creation date`() {
        assertEquals(LocalDate.now().toString(), CustomPlans.newPlan("Mine").createdAt)
    }

    // addDay, removeDay, setWeekday

    @Test
    fun `addDay numbers the new day by the number of days already there`() {
        val after = CustomPlans.addDay(plan())
        assertEquals("Day 4", after.days.last().label)
    }

    @Test
    fun `addDay defaults to an any-day entry`() {
        assertEquals(-1, CustomPlans.addDay(plan()).days.last().weekday)
    }

    @Test
    fun `addDay keeps the day it was asked for`() {
        assertEquals(6, CustomPlans.addDay(plan(), weekday = 6).days.last().weekday)
    }

    @Test
    fun `removeDay drops only the day at that index`() {
        val after = CustomPlans.removeDay(plan(), 1)
        assertEquals(listOf(0, 4), after.days.map { it.weekday })
    }

    /**
     * Pinned because the class does not say which way it goes: after removing the first day the
     * remaining days still read "Day 2" and "Day 3". Renumbering would be the other plausible
     * rule, and this test is here so a change to it is a decision rather than a side effect.
     */
    @Test
    fun `removeDay does not renumber the days that remain`() {
        val after = CustomPlans.removeDay(plan(), 0)
        assertEquals(listOf("Day 2", "Day 3"), after.days.map { it.label })
    }

    @Test
    fun `setWeekday changes one day and leaves the rest`() {
        val after = CustomPlans.setWeekday(plan(), 2, 5)
        assertEquals(listOf(0, 2, 5), after.days.map { it.weekday })
    }

    // Items

    @Test
    fun `addItem appends to the day it names`() {
        val after = CustomPlans.addItem(plan(), 1, item())
        assertEquals(0, after.days[0].items.size)
        assertEquals(1, after.days[1].items.size)
    }

    @Test
    fun `updateItem replaces the item at that position and keeps the others`() {
        val two = CustomPlans.addItem(CustomPlans.addItem(plan(), 0, item("a")), 0, item("b"))
        val after = CustomPlans.updateItem(two, 0, 1, item("b").copy(sets = 4))
        assertEquals("a", after.days[0].items[0].slug)
        assertEquals(4, after.days[0].items[1].sets)
    }

    @Test
    fun `an index past the end changes nothing and throws nothing`() {
        val p = plan()
        assertEquals(p, CustomPlans.removeDay(p, 99))
        assertEquals(p, CustomPlans.setWeekday(p, 99, 3))
        assertEquals(p, CustomPlans.addItem(p, 99, item()))
        assertEquals(p, CustomPlans.removeItem(p, 99, 0))
        assertEquals(p, CustomPlans.updateItem(p, 99, 0, item()))
        assertEquals(p, CustomPlans.removeItem(p, 0, 99))
        assertEquals(p, CustomPlans.updateItem(p, 0, 99, item()))
    }

    @Test
    fun `renaming to a blank name keeps the old one`() {
        assertEquals("Mine", CustomPlans.rename(plan(), "  ").name)
    }

    @Test
    fun `totalItems counts every item in every day`() {
        val p = CustomPlans.addItem(CustomPlans.addItem(plan(), 0, item()), 2, item())
        assertEquals(2, p.totalItems)
    }

    // dayFor

    @Test
    fun `the date used in these tests is a Monday`() {
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
    }

    @Test
    fun `dayFor returns the day scheduled on that weekday`() {
        assertEquals(2, plan().dayFor(LocalDate.of(2026, 12, 23))?.weekday)
    }

    @Test
    fun `dayFor returns null when no day matches and none is any-day`() {
        assertNull(plan().dayFor(tuesday))
    }

    @Test
    fun `dayFor falls back to an any-day entry`() {
        val p = CustomPlans.addDay(plan())
        assertEquals(-1, p.dayFor(tuesday)?.weekday)
    }

    @Test
    fun `dayFor prefers an exact weekday over an any-day entry`() {
        val p = CustomPlans.addDay(plan())
        assertEquals(0, p.dayFor(monday)?.weekday)
    }

    @Test
    fun `dayFor takes the first any-day entry when there are several`() {
        val p = CustomPlans.addDay(CustomPlans.addDay(plan()), weekday = -1)
        val anyDays = p.days.filter { it.weekday < 0 }
        assertEquals(2, anyDays.size)
        assertEquals(anyDays.first(), p.dayFor(tuesday))
    }

    // resolve

    @Test
    fun `resolve reports unknown slugs instead of inventing them`() {
        val day = CustomDay(weekday = 0, items = listOf(item("push-up"), item("not-in-the-library")))
        val resolved = CustomPlans.resolve(plan(), day, listOf(exercise()), Profile(), monday)
        assertEquals(1, resolved.session.blocks.size)
        assertEquals(1, resolved.unresolved.size)
    }

    @Test
    fun `resolve carries the plan's prescription onto the block`() {
        val day = CustomDay(weekday = 0, items = listOf(item().copy(sets = 4, reps = 6, restSeconds = 90)))
        val block = CustomPlans.resolve(plan(), day, listOf(exercise()), Profile(), monday).session.blocks.single()
        assertEquals(4, block.sets)
        assertEquals(6, block.reps)
        assertEquals(90, block.restSeconds)
        assertEquals("", block.role)
    }

    @Test
    fun `resolve sums the work and the clock over the known items`() {
        val day = CustomDay(weekday = 0, items = listOf(item(), item()))
        val session = CustomPlans.resolve(plan(), day, listOf(exercise()), Profile(), monday).session
        assertEquals(session.blocks.sumOf { it.workSeconds }, session.workSeconds)
        assertEquals(session.blocks.sumOf { it.clockSeconds }, session.clockSeconds)
        assertTrue(session.workSeconds > 0)
    }

    @Test
    fun `resolve titles the session with the plan and the day`() {
        val day = CustomDay(label = "Push day", weekday = 0, items = listOf(item()))
        val session = CustomPlans.resolve(CustomPlans.newPlan("Mine"), day, listOf(exercise()), Profile(), monday).session
        assertEquals("Mine · Push day", session.title)
        assertEquals(SessionSource.Custom, session.source)
    }

    @Test
    fun `resolve on a day with no items is an empty session`() {
        val resolved = CustomPlans.resolve(plan(), CustomDay(weekday = 0), listOf(exercise()), Profile(), monday)
        assertTrue(resolved.session.isEmpty)
        assertTrue(resolved.unresolved.isEmpty())
    }

    // encode and decode

    @Test
    fun `a plan with items survives a round trip`() {
        val p = CustomPlans.addItem(CustomPlans.addDay(plan()), 3, item())
        val back = CustomPlans.decode(CustomPlans.encode(listOf(p)))
        assertEquals(listOf(p), back)
    }

    @Test
    fun `blank text decodes to no plans`() {
        assertTrue(CustomPlans.decode("").isEmpty())
        assertTrue(CustomPlans.decode("   ").isEmpty())
    }

    /**
     * Pinned because it is a rule with a cost: unreadable text becomes "no plans" rather than an
     * error, so a corrupt store looks the same as an empty one to every caller.
     */
    @Test
    fun `unreadable text decodes to no plans rather than throwing`() {
        assertTrue(CustomPlans.decode("{not json").isEmpty())
        assertTrue(CustomPlans.decode("""[{"id":"x","name":"y","days":[{"weekday":"nope"}]}]""").isEmpty())
    }

    @Test
    fun `remove then add leaves two days with the same heading`() {
        // The ambiguity the class documents is only harmless in one direction. Remove a middle
        // day, add one, and the new day takes its number from days.size + 1, which another day
        // already carries: two cards headed "Day 3", remove on the same row, and no undo.
        val start = plan()
        val removed = CustomPlans.removeDay(start, 1)
        val after = CustomPlans.addDay(removed)
        val labels = after.days.map { it.label }
        assertEquals(labels.size, labels.toSet().size, "two days share a heading: $labels")
    }
}

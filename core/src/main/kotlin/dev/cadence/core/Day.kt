package dev.cadence.core

import java.time.LocalTime

/** What the day is built from. Nothing here comes from a wearable or a food diary. */
data class DayInputs(
    /** The wake time the app holds for today. */
    val wake: LocalTime = LocalTime.of(7, 0),
    /** Tonight's bedtime target. */
    val bed: LocalTime = LocalTime.of(23, 0),
    /**
     * Sunset where he is, used to clamp the afternoon light. Null when the app has no
     * location fix, in which case the light window falls back to the wake anchor rather
     * than to a sunset the app made up.
     */
    val sunset: LocalTime? = null,
    /** When he last ate, for the post-meal walk. Null means the lunch default. */
    val lastMeal: LocalTime? = null,
    /** The day's heat branch: outdoor slots move or drop. */
    val heat: Boolean = false,
    /** One tap in the morning. */
    val shortNight: Boolean = false,
    /** True once he has said late training costs him sleep. */
    val lateTraining: Boolean = false,
    /** Whether yesterday actually had a hard session, which the sentence names. */
    val yesterdayHard: Boolean = false,
    /** The session the training engine planned, if there is one today. */
    val training: TrainingWindow? = null,
    /** Protocols he has already marked done today. */
    val done: Set<String> = emptySet(),
    /**
     * Slots the app put in front of him today and whose window has closed, which is what
     * decides the minimal day. A slot he was never shown was never missed.
     */
    val missedShown: Int = 0,
    /** Slots the app actually displayed as open while its window was open. */
    val shown: Set<String> = emptySet(),
    /** Where the day is now, for deciding which slot is current. */
    val now: LocalTime = LocalTime.NOON
)

data class TrainingWindow(val start: LocalTime, val end: LocalTime, val hard: Boolean = true)

enum class SlotRole { Anchor, Core, Optional }

/** Slots that say "by this minute". They move earlier and never later; see the collision rules. */
private val DEADLINES = setOf("caffeine.cutoff", "food.window")

/**
 * One thing the day asks for.
 *
 * Its times are held as whole minutes from midnight of the wake date, not as a
 * LocalTime: LocalTime has no idea that 00:00 is later than 22:00, and every bug this
 * day has had came from that. A slot at 00:10 on a 23:00 bedtime is minute 1450 here,
 * which is simply later than 1320. [start] and [end] are what the screen prints.
 */
data class DaySlot(
    val protocolId: String,
    val title: String,
    /** One line, in the library's own words. */
    val line: String,
    val why: String,
    /** What the button says when it is done. */
    val doneLabel: String,
    val startMinute: Int,
    val endMinute: Int,
    val role: SlotRole,
    /** True for the at most three slots the app actually prompts about. */
    val prompted: Boolean,
    val done: Boolean,
    /**
     * A label on the timeline, not an appointment: the wake time, the caffeine cut-off,
     * the eating window, the bedtime rules. Nobody does them, they take no room, and they
     * never compete with a real slot for a minute.
     */
    val isMarker: Boolean = false
) {
    val start: LocalTime get() = clockOf(startMinute)
    val end: LocalTime get() = clockOf(endMinute)
    val minutes: Int get() = endMinute - startMinute
}

data class Day(
    val slots: List<DaySlot>,
    /** One sentence naming what today is for. */
    val sentence: String,
    /** True when the day collapsed to the three things that still move sleep. */
    val minimal: Boolean,
    /** Where the clock was when this day was assembled, in day minutes. */
    val nowMinute: Int = 12 * 60,
    /** The wake time this day is anchored to, in minutes from midnight. */
    val wakeMinute: Int = 7 * 60,
    /**
     * The bedtime this day is anchored to, in the same minutes. The day is over at this
     * minute: a card whose window runs past it is not the thing to do now.
     */
    val bedMinute: Int = 24 * 60,
    /**
     * Slots the day wanted and could not place before lights down. Empty on any normal
     * day; a test asserts that the placed slots plus these equal what the day asked for,
     * so a slot can never be dropped silently again.
     */
    val unplaced: List<String> = emptyList(),
    /** The same slots, by the name the screen shows. */
    val unplacedTitles: List<String> = emptyList(),
    /**
     * Why a slot the day wanted is not on it, by protocol id. A refusal is a decision the app
     * made and the screen can only say something useful if it knows the reason: "cold does not
     * fit today" is a state, "the window closes before the wait ends" is something he can act on.
     */
    val unplacedReasons: Map<String, String> = emptyMap(),
    /** How many slots the day wanted to place. */
    val wanted: Int = slots.size,
    /**
     * True when the app had no sunset for today and used the wake time instead. The
     * screen says so, because a default light time is not the same as a real one.
     */
    val usingDefaultLightTimes: Boolean = false
) {
    val prompts: List<DaySlot> get() = slots.filter { it.prompted }
    val now: LocalTime get() = clockOf(nowMinute)

    /** A time of day as day minutes, counting past midnight as later, not earlier. */
    fun absolute(time: LocalTime): Int {
        val minute = time.hour * 60 + time.minute
        return if (minute < wakeMinute) minute + 24 * 60 else minute
    }

    /**
     * The one open card. It is the prompted slot whose window contains the clock, and
     * otherwise the next prompted slot ahead. A window that has closed is not the thing
     * to do now, and when every prompt is behind him there is no card at all.
     *
     * Nothing here checks the bedtime, and the reason is a property of placement rather
     * than a missing rule: every slot is placed inside the day, so no slot ends after
     * [bedMinute], and a slot ending exactly at it is a boundary rather than an activity,
     * so it is never prompted. A guard here could not fire.
     *
     * `no slot is placed outside the day` in DayPropertyTest holds the property this
     * comment relies on: it fails if placement ever lets a slot end after the bedtime.
     * This comment used to quote a measurement of how many slots end at the boundary; it
     * is gone because nothing recomputed it, and an argument nothing checks is worth less
     * than the test that does.
     */
    val current: DaySlot?
        get() {
            val open = slots.filter { !it.done && it.prompted }
            return open.firstOrNull { nowMinute in it.startMinute..it.endMinute }
                ?: open.firstOrNull { it.startMinute > nowMinute }
        }

    /**
     * Whether the clock is at or past this day's bedtime.
     *
     * On the day's own minute scale, never by comparing wall-clock times: a 09:30-to-01:30
     * day carries its bedtime at minute 1530, and comparing two [LocalTime]s calls 01:30
     * later than 12:00, which closes the whole day. The screen asked it that way and showed
     * "Today is closed." from 01:30 until midnight on every schedule whose bedtime is after
     * it. [bed] is the screen's override; absent, the day's own bedtime is used.
     */
    fun pastBedtime(now: LocalTime = this.now, bed: LocalTime? = null): Boolean =
        absolute(now) >= if (bed == null) bedMinute else absolute(bed)

    /**
     * True when he actually did something today and nothing the day still asks is open.
     * The screen needs this to tell a finished day from one whose windows closed under
     * him: the first is a day done, the second is not a day to congratulate him about.
     */
    val everythingDone: Boolean
        get() = slots.any { it.done } && slots.none { it.prompted && !it.done }

    val upcoming: List<DaySlot> get() = slots.filter { !it.done }
}

internal fun clockOf(minute: Int): LocalTime {
    val wrapped = ((minute % (24 * 60)) + 24 * 60) % (24 * 60)
    return LocalTime.of(wrapped / 60, wrapped % 60)
}

private fun minutesBetween(start: LocalTime, end: LocalTime): Int {
    val raw = (end.toSecondOfDay() - start.toSecondOfDay()) / 60
    return if (raw < 0) raw + 24 * 60 else raw
}

/**
 * Assembles today from the protocol library and two anchors.
 *
 * Every offset is from the wake time or the bedtime, never from the clock, so the
 * same template works for a 6am riser and a 9am one. The rules implemented here
 * are the ones in `protocols/DAY-DESIGN.md`, in the order that file gives them.
 */
object DayPlanner {

    /** The three things that still move sleep when a day falls apart. */
    private val minimalIds = listOf("light.morning", "caffeine.cutoff", "light.evening-dim")

    /**
     * Anchors that are boundaries rather than tasks: a wake time, a cut-off, a bedtime
     * rule. Nobody does their wake time, so it cannot be missed, so it must not count
     * toward the collapse. Only anchors a person can act on and tick are counted.
     */
    private val boundaries = setOf("sleep.consistency", "caffeine.cutoff", "sleep.environment", "food.window")

    /**
     * Slots missed today: everything the app actually showed him while its window was
     * open, still unticked, with the window now closed. Boundaries are excluded because
     * nobody can do a cut-off, and optional slots because an offer is not an obligation.
     * The screen and the tests both read this, so neither can hold a different idea of
     * how far behind the day is.
     */
    /**
     * The day as the app builds it: assemble once, count the slots he was shown and did not
     * do, then assemble the day that follows from the count. Both the screen and the tests
     * call this, so the count has one implementation and a test cannot mirror it wrongly.
     */
    fun assembleToday(library: ProtocolLibrary, inputs: DayInputs): Day {
        val provisional = assemble(library, inputs)
        val missed = missedShownSlots(provisional, inputs.now, inputs.shown)
        return assemble(library, inputs.copy(missedShown = missed))
    }

    fun missedShownSlots(day: Day, now: LocalTime, shown: Set<String>): Int {
        val at = day.absolute(now)
        return day.slots.count { slot ->
            slot.protocolId !in boundaries &&
                slot.role != SlotRole.Optional &&
                slot.protocolId in shown &&
                !slot.done &&
                at >= slot.endMinute
        }
    }

    fun assemble(library: ProtocolLibrary, inputs: DayInputs): Day {
        if (inputs.missedShown >= 3) return minimalDay(library, inputs)

        val wake = inputs.wake.hour * 60 + inputs.wake.minute
        val bed = wake + minutesBetween(inputs.wake, inputs.bed)
        fun absolute(time: LocalTime): Int {
            val minute = time.hour * 60 + time.minute
            return if (minute < wake) minute + 24 * 60 else minute
        }
        fun bedOffset(offset: Int) = bed + offset

        val candidates = mutableListOf<DaySlot>()
        fun add(id: String, start: Int, end: Int, role: SlotRole = SlotRole.Core) {
            val protocol = library.byId(id) ?: return
            // Nothing the day asks for can start before he woke up. On a day too short for
            // its own shape a bed-relative marker would otherwise land in the morning of
            // the same date, before the wake marker, and read as the first thing to do.
            val from = maxOf(start, wake)
            candidates += slot(protocol, from, maxOf(end, from), role, inputs)
        }

        // 1-2. The morning, pinned to the wake time.
        add("sleep.consistency", wake, wake, SlotRole.Anchor)
        // Light sits just after the wake marker rather than on top of it: two anchors at
        // the same minute would collide, and the wake time is the marker.
        add("light.morning", wake + 5, wake + 5 + lightMinutes(library), SlotRole.Anchor)

        val training = inputs.training
        val trainingStart = training?.let { absolute(it.start) }
        val trainingEnd = training?.let { trainingStart!! + minutesBetween(it.start, it.end) }
        val trainingIsFirstThing = trainingStart != null && trainingStart - wake in 0..90
        // A workout that is already first thing satisfies the morning movement slot.
        if (!trainingIsFirstThing) add("move.morning", wake + 10, wake + 20)
        add("caffeine.delay", wake + 90, wake + 120)

        // 3. The first block, 1 to 4 hours after waking.
        add("focus.block", wake + 120, wake + 210)

        // 4. The middle: the cut-off is a marker, the dip is a slot, lunch has a walk.
        // The offset is the entry's own window start, not a literal: the library states the
        // number and where it came from, and a marker anchored on a constant drifts from the
        // data the first time the data moves.
        val cutoff = bedOffset(windowStart(library, "caffeine.cutoff", -600))
        add("caffeine.cutoff", cutoff, cutoff, SlotRole.Anchor)
        // The meal default is six hours after waking, not 13:00 on a clock: someone who
        // wakes at 18:00 does not have lunch at one in the afternoon.
        val lunch = inputs.lastMeal?.let { absolute(it) } ?: (wake + 360)
        val walkStart = lunch + windowStart(library, "food.post-meal-walk", 15)
        // The walk's length comes from the entry, not from this file. The entry declares a
        // 5-to-30-minute range and says in its own details that "Ten minutes is enough to
        // count", so the number it means is declared as a condition row and read here: a
        // literal here was a number the data declared and the code ignored (#193).
        val walkMinutes = declaredMinutes(library, "food.post-meal-walk", 10)
        add(
            "food.post-meal-walk",
            walkStart,
            walkStart + walkMinutes,
            if (inputs.heat) SlotRole.Optional else SlotRole.Core
        )
        // The dip is a duration inside a window, not the window itself. The entry declares a
        // 360-to-540-minute window and a 10-to-30-minute duration; blocking the window as one
        // appointment made a ninety-minute rest that began on the same minute as the meal and
        // pushed the walk ninety minutes after eating, outside its own 0-to-30-minute window.
        // It follows the walk, so the walk keeps its window, and it lasts the entry's own short
        // duration rather than the app's window.
        val dipLength = library.byId("rest.nsdr")?.practice?.durationMin?.first ?: 10
        val dipWindowStart = wake + windowStart(library, "rest.nsdr", 360)
        val dipWindowEnd = wake + (library.byId("rest.nsdr")?.practice?.windowMin?.last ?: 540)
        // After the walk when the window allows it, and never outside the window the entry
        // declares: a late meal would otherwise carry the dip past its own end.
        val dipStart = (lunch + 30)
            .coerceIn(dipWindowStart, maxOf(dipWindowStart, dipWindowEnd - dipLength))
        add("rest.nsdr", dipStart, dipStart + dipLength)

        // 5. Afternoon light, clamped to before sunset, and dropped in heat. With no
        // sunset it is anchored to the wake time instead of being left out: the first run
        // has no location fix, and the first run is the one that has to work.
        if (!inputs.heat) {
            val sunset = inputs.sunset?.let { absolute(it) }
            val start = wake + 540
            val latest = sunset?.minus(45) ?: (wake + 720)
            if (start < latest) add("light.afternoon", start, minOf(wake + 600, latest))
        }

        // 6. The evening, built backwards from bed.
        // The eating window closes three hours before bed. It is never dropped: with no
        // sunset it is the one marker that tells him the kitchen is closed.
        add("food.window", bedOffset(-180), bedOffset(-180))
        // The shower is one to two hours before bed, which is what the library's own entry
        // says: "Ten to twenty minutes of warm water, one to two hours before bed". The note
        // here used to say an hour, which put the shower fifty minutes too late.
        add("sleep.winddown", bedOffset(-115), bedOffset(-105))
        // Lights down is a state that begins two hours before bed, not a two-hour block. Drawn
        // as a block it occupied the whole of the shower's window, so collision placement pushed
        // the shower back to the last possible minute; drawn as a minute it frees the hour.
        add("light.evening-dim", bedOffset(-120), bedOffset(-120), SlotRole.Anchor)
        add("sleep.environment", bedOffset(-30), bedOffset(-30), SlotRole.Anchor)

        // The training session, and the cold-exposure rule around it.
        if (training != null && trainingStart != null && trainingEnd != null) {
            val start = when {
                // A short night moves the session, never the morning.
                inputs.shortNight && training.hard -> maxOf(trainingStart, wake + 300)
                // A hard session is not placed inside three hours of bed.
                inputs.lateTraining && training.hard -> minOf(trainingStart, bedOffset(-200))
                else -> trainingStart
            }
            add("train.timing", start, start + (trainingEnd - trainingStart))
        }
        // A refusal is kept, not dropped: the slot still counts as one the day wanted, so the
        // invariant that placed plus unplaced equals wanted can see it, and the screen can say why.
        var coldRefusal: String? = null
        if (!inputs.heat) {
            // The window comes from the entry rather than from a literal here: the rule below is
            // allowed to refuse a placement, never to place outside the number the data states.
            val coldWindowEnd = library.byId("cold.exposure")?.practice?.windowMin?.last
            val cold = coldWindow(wake, bed, trainingStart, trainingEnd, coldWindowEnd)
            if (cold != null) {
                add("cold.exposure", cold, cold + 3, SlotRole.Optional)
            } else if (library.byId("cold.exposure") != null) {
                coldRefusal = "the window closes before the wait after training ends"
            }
        }

        // 7. Resolve collisions: fixed beats flexible, anchor beats core, earlier beats later.
        //
        // A marker is a label on the timeline, not an appointment. It stays out of the collision
        // rules and is appended at the minute it was built, so it takes no room and cannot be
        // knocked off the day. That is what fixed the defect this comment used to describe: a
        // marker used to be placed like a slot and could end up in [Day.unplaced], and now it is
        // never placed at all. The other half of that sentence, that a marker "moves", was never
        // true of this code: a marker whose minute a session covers stays where it is.
        //
        // The markers are the ids in [boundaries]: sleep.consistency, caffeine.cutoff,
        // sleep.environment and food.window. light.evening-dim is not one of them; it is a
        // zero-length anchor at two hours before bed, and drawing it as a minute is what freed
        // the hour the shower's window needs.
        //
        // A deadline is a marker too, so the [earlierOnly] rule below - a cut-off may move
        // earlier and never later - is applied by nothing today: both ids in DEADLINES are
        // markers, and no marker reaches an anchor move. The guard stays for the day markers can
        // move; until then the honest statement is that a deadline does not move at all.
        // Anchors are placed first and hold their minute, but two anchors on the same
        // minute is a contradiction in the inputs, so the later one is recorded as
        // unplaced rather than stacked. A collision never deletes a core slot: it moves it
        // to the next free window of its own length, and if nothing fits before lights down
        // the slot is reported in [Day.unplaced] instead of disappearing.
        val kept = mutableListOf<DaySlot>()
        val unplaced = mutableListOf<String>()
        val coldReasons = mutableMapOf<String, String>()
        // Markers are labels on the timeline, not appointments. They take no room, so they
        // are not placed and cannot be knocked off by a session.
        val markers = candidates.filter { it.isMarker }
        val placed = mutableListOf<DaySlot>()

        // The session he set comes first. A protocol slot is something the app suggests;
        // the session is something he chose, so when they collide the suggestion moves.
        candidates.firstOrNull { it.protocolId == "train.timing" }?.let { session ->
            if (inBounds(session, wake, bed) && clashOf(placed, session) == null) {
                placed += session
            } else {
                val moved = moveToFreeWindow(placed, session, wake, bed)
                if (moved != null) placed += moved else unplaced += session.protocolId
            }
        }
        candidates
            .filter { it.role == SlotRole.Anchor && !it.isMarker && it.protocolId != "train.timing" }
            .sortedBy { it.startMinute }
            .forEach { anchor ->
                if (inBounds(anchor, wake, bed) && clashOf(placed, anchor) == null) {
                    placed += anchor
                } else {
                    val earlierOnly = anchor.protocolId in DEADLINES
                    val moved = moveToFreeWindow(placed, anchor, wake, bed, earlierOnly)
                    if (moved != null) placed += moved else unplaced += anchor.protocolId
                }
            }
        candidates
            .filter { !it.isMarker && it.role != SlotRole.Anchor && it.protocolId != "train.timing" }
            .sortedBy { it.startMinute }
            .forEach { candidate ->
                if (inBounds(candidate, wake, bed) && clashOf(placed, candidate) == null) {
                    placed += candidate
                } else {
                    val moved = moveToFreeWindow(placed, candidate, wake, bed)
                    if (moved != null) placed += moved else unplaced += candidate.protocolId
                }
            }
        kept += placed
        kept += markers
        val ordered = kept.sortedBy { it.startMinute }
        coldRefusal?.let { reason ->
            unplaced += "cold.exposure"
            coldReasons += "cold.exposure" to reason
        }

        // 8. Cap the day at three prompts, and none of them after lights down.
        val titles = unplaced.mapNotNull { id -> candidates.firstOrNull { it.protocolId == id }?.title }
        // A refused slot is one the day wanted: counting it keeps placed plus unplaced equal to
        // wanted, which is the assertion that stops a slot disappearing without being reported.
        val wanted = candidates.count { !it.isMarker } + if (coldRefusal != null) 1 else 0
        val reasons = coldReasons.toMap()
        val wantedTitles = unplaced.mapNotNull { id ->
            candidates.firstOrNull { it.protocolId == id }?.title
                ?: library.byId(id)?.name
        }
        return cap(ordered, inputs, wake, bed, unplaced, wantedTitles, wanted, inputs.sunset == null, reasons)
    }

    private fun inBounds(slot: DaySlot, wake: Int, bed: Int): Boolean =
        slot.startMinute >= wake && slot.endMinute <= bed
    private fun clashOf(kept: List<DaySlot>, candidate: DaySlot): DaySlot? =
        kept.firstOrNull { existing ->
            candidate.startMinute < existing.endMinute && existing.startMinute < candidate.endMinute ||
                existing.startMinute == candidate.startMinute
        }

    /**
     * The next window of this slot's own length, searched forward from the slot's minute and then
     * backward, in five-minute steps. The only bound is the day itself: a slot may not start
     * before the wake or end after the bedtime. Looking forward alone left a 20:00 session on a
     * 22:00 bed with nowhere to go even though the whole afternoon was empty. Null means it does
     * not fit anywhere.
     *
     * [earlierOnly] is the deadline rule: a cut-off may move earlier, because earlier is
     * stricter, but never later, because a cut-off that slides later is no longer the thing it
     * says it is. Nothing reaches it today, for the reason given where the anchors are placed, so
     * the forward search is always taken. It stays because it is the rule that will matter the
     * day markers can move.
     */
    private fun moveToFreeWindow(
        kept: List<DaySlot>,
        slot: DaySlot,
        wake: Int,
        bed: Int,
        earlierOnly: Boolean = false
    ): DaySlot? {
        val length = slot.minutes
        fun free(start: Int): DaySlot? {
            val end = start + length
            if (start < wake || end > bed) return null
            val blocked = kept.any { existing ->
                start < existing.endMinute && existing.startMinute < end ||
                    existing.startMinute == start
            }
            return if (blocked) null else slot.copy(startMinute = start, endMinute = end)
        }
        if (!earlierOnly) {
            var forward = slot.startMinute
            while (forward + length <= bed) {
                free(forward)?.let { return it }
                forward += 5
            }
        }
        var backward = slot.startMinute
        while (backward >= wake) {
            free(backward)?.let { return it }
            backward -= 5
        }
        return null
    }

    private fun minimalDay(library: ProtocolLibrary, inputs: DayInputs): Day {
        val wake = inputs.wake.hour * 60 + inputs.wake.minute
        val bed = wake + minutesBetween(inputs.wake, inputs.bed)
        val nowMinute = if (inputs.now.hour * 60 + inputs.now.minute < wake) {
            inputs.now.hour * 60 + inputs.now.minute + 24 * 60
        } else {
            inputs.now.hour * 60 + inputs.now.minute
        }
        // Where each of the three wants to be. The cut-off is ten hours before bed, lights
        // down two hours before it, and the morning light just after waking.
        val wanted = minimalIds.mapNotNull { id ->
            val protocol = library.byId(id) ?: return@mapNotNull null
            val start = when (id) {
                "caffeine.cutoff" -> bed - 600
                "light.evening-dim" -> bed - 120
                "sleep.environment" -> bed - 30
                else -> wake + 5
            }
            Triple(id, protocol, start)
        }.sortedBy { it.third }

        // Placed in order, each one after the one before it, never before the wake and
        // never past the bedtime. A day with no room keeps the ones that fit and reports
        // the rest: three cards stacked on one minute is not a day, it is a pile.
        val slots = mutableListOf<DaySlot>()
        val unplaced = mutableListOf<String>()
        var cursor = wake
        wanted.forEach { (id, protocol, raw) ->
            val start = maxOf(raw, cursor, wake)
            val end = minOf(start + 10, bed)
            if (start >= bed) {
                unplaced += id
            } else {
                slots += slot(protocol, start, end, SlotRole.Anchor, inputs)
                cursor = end
            }
        }
        // One of the three is open, so the short day still says what to do next. At three
        // in the afternoon that is the cut-off or the evening light, never the morning
        // light with a button on it hours after its window closed.
        val ahead = slots.filter { !it.done && it.endMinute >= nowMinute }
        val open = ahead.firstOrNull() ?: slots.lastOrNull { !it.done }
        val titles = unplaced.mapNotNull { id -> wanted.firstOrNull { it.first == id }?.second?.name }
        return Day(
            slots = slots.map { if (it == open) it.copy(prompted = true) else it },
            // Three misses are not mentioned: the screen shows only what is still ahead.
            sentence = "Today is the short version: light, the caffeine cut-off, and an early night.",
            minimal = true,
            nowMinute = nowMinute,
            wakeMinute = wake,
            bedMinute = bed,
            unplaced = unplaced,
            unplacedTitles = titles,
            // Only the real slots count as wanted: the cut-off in the short day is a label.
            wanted = slots.count { !it.isMarker } + unplaced.size
        )
    }

    private fun cap(
        slots: List<DaySlot>,
        inputs: DayInputs,
        wake: Int,
        bed: Int,
        unplaced: List<String>,
        unplacedTitles: List<String>,
        wanted: Int,
        defaultLight: Boolean,
        unplacedReasons: Map<String, String> = emptyMap()
    ): Day {
        val lightsDown = slots.firstOrNull { it.protocolId == "light.evening-dim" }?.startMinute
        val promptable = slots.filter { slot ->
            !slot.isMarker &&
                (lightsDown == null || slot.startMinute < lightsDown ||
                    slot.protocolId == "light.evening-dim")
        }
        val morning = promptable.firstOrNull { it.protocolId == "light.morning" }
        val evening = promptable.firstOrNull { it.protocolId == "light.evening-dim" }
        // The open slot is the earliest undone slot that is due now or next. A morning that
        // was missed collapses instead of holding the card all day.
        val nowMinute = if (inputs.now.hour * 60 + inputs.now.minute < wake) {
            inputs.now.hour * 60 + inputs.now.minute + 24 * 60
        } else {
            inputs.now.hour * 60 + inputs.now.minute
        }
        val undone = promptable.filter { !it.done }
        val next = undone.firstOrNull { it.startMinute >= nowMinute }
        val morningStillRelevant = morning != null && !morning.done && nowMinute - wake <= 120
        val chosen = buildSet {
            next?.let { add(it.protocolId) }
            if (morningStillRelevant) add(morning!!.protocolId)
            evening?.let { if (!it.done) add(it.protocolId) }
        }
        val capped = slots.map { it.copy(prompted = it.protocolId in chosen) }
        return Day(
            slots = capped,
            sentence = sentence(inputs),
            minimal = false,
            nowMinute = nowMinute,
            wakeMinute = wake,
            bedMinute = bed,
            unplaced = unplaced,
            unplacedTitles = unplacedTitles,
            unplacedReasons = unplacedReasons,
            wanted = wanted,
            usingDefaultLightTimes = defaultLight
        )
    }

    private fun sentence(inputs: DayInputs): String {
        val parts = mutableListOf<String>()
        if (inputs.shortNight) parts += "a short night"
        if (inputs.yesterdayHard) parts += "a hard session"
        val start = when {
            parts.isEmpty() && inputs.heat -> "It is hot today"
            parts.isEmpty() -> "Nothing is owed from yesterday"
            else -> "Yesterday was " + parts.joinToString(" and ")
        }
        // "Today is light, the session, and the cut-off" reads as three predicates: today is
        // light, today is the session, today is the cut-off. The list was concatenated where a
        // sentence was needed, so "light" now has the noun it was always qualifying and the
        // list explains it rather than pretending to be a second verb.
        val what = when {
            inputs.heat -> "Today is a light day: water, and the coolest hours you can find."
            inputs.shortNight -> "Today is a light day: an easy session, and an early night."
            inputs.training?.hard == true -> "Today is a light day: the session, and the cut-off."
            else -> "Today is a light day: one block of work, and an early night."
        }
        return "$start. $what"
    }

    /**
     * Light minutes from the library's own duration for a clear sky, which is the
     * ordinary case. Cloud and overcast numbers are in the library for a later pass;
     * the app has no weather source to choose between them yet.
     */
    /**
     * A bed-relative marker's offset, read from the entry that states it. The fallback keeps the
     * first run working if the library is missing the entry, and is the one place the old literal
     * still lives.
     */
    private fun windowStart(library: ProtocolLibrary, id: String, fallback: Int): Int =
        library.byId(id)?.practice?.windowMin?.first ?: fallback

    /**
     * The length of a slot, from the entry that declares it.
     *
     * A single condition row is the entry saying which number it means when the range is wide
     * enough that the app has to pick inside it: `food.post-meal-walk` declares 5 to 30 minutes
     * and says in its details that ten is enough to count, and that is the row this reads.
     *
     * More than one row is a number per condition, not a default. `light.morning` carries one
     * row per sky, and this app has no sky input, so taking the first row would silently answer
     * clear-sky minutes on a rainy morning. Those entries fall back to the shortest declared
     * duration, which is the rule the rest of this file follows, and the fallback is the only
     * thing left for an entry that declares neither.
     */
    private fun declaredMinutes(library: ProtocolLibrary, id: String, fallback: Int): Int {
        val practice = library.byId(id)?.practice ?: return fallback
        val rows = practice.durationByCondition
        return if (rows.size == 1) {
            rows.first().second
        } else {
            practice.durationMin?.first ?: fallback
        }
    }

    private fun lightMinutes(library: ProtocolLibrary): Int {
        val practice = library.byId("light.morning")?.practice ?: return 10
        // The clear-sky row by name, not duration_min's first value: that value is the floor of
        // the declared range, five minutes, and the entry's own card line - which the same card
        // prints above this window - says ten. The row is the entry stating the number it means
        // for the ordinary sky. A rename falls back to the shortest declared duration and the
        // DayTest case fails, which is the reminder to decide again rather than to drift back.
        return practice.durationByCondition
            .firstOrNull { it.first.contains("clear", ignoreCase = true) }
            ?.second
            ?: practice.durationMin?.first
            ?: 10
    }

    /**
     * Where the cold exposure goes, or null when the day has no place for it.
     *
     * Cold exposure never follows resistance work within four hours: it goes before training, or
     * six to eight hours after it.
     *
     * Two numbers govern this and on some days they cannot both hold. The window is the entry's
     * own construction - thirty minutes to five hours after waking, which its window_note says is
     * the app's number rather than a tested dose - and the wait is the practice the entry's prose
     * states: six to eight hours after training. Six hours after a morning session lands past the
     * window's end, and the only placement inside the window is immediately after training, which
     * is what the wait exists to avoid.
     *
     * Where they cannot both be met the day reports the practice as unplaced rather than placing it
     * at a time that breaks one of them. Before this it placed the session plus six hours wherever
     * that fell, which put the cold exposure at 13:45 against a window that closes at noon: a wrong
     * instruction, delivered quietly. [windowEnd] is read from the entry so the rule can refuse a
     * placement but never invent a bound.
     */
    private fun coldWindow(
        wake: Int,
        bed: Int,
        trainingStart: Int?,
        trainingEnd: Int?,
        windowEnd: Int?
    ): Int? {
        val earliest = wake + 30
        if (trainingStart == null || trainingEnd == null) return earliest
        val latest = windowEnd?.let { wake + it }
        val beforeTraining = trainingStart - 30
        val afterTraining = trainingEnd + 360
        val insideTheWindow = latest == null || afterTraining + 3 <= latest
        return when {
            beforeTraining >= earliest -> earliest
            insideTheWindow && afterTraining < bed - 120 -> afterTraining
            else -> null
        }
    }

    private fun slot(protocol: Protocol, start: Int, end: Int, role: SlotRole, inputs: DayInputs): DaySlot {
        val card = protocol.card
        return DaySlot(
            protocolId = protocol.id,
            title = card?.title?.takeIf { it.isNotBlank() } ?: protocol.name,
            line = card?.line?.takeIf { it.isNotBlank() } ?: protocol.oneLiner,
            why = card?.why?.takeIf { it.isNotBlank() } ?: "",
            doneLabel = card?.done?.takeIf { it.isNotBlank() } ?: "Done",
            startMinute = start,
            endMinute = end,
            role = role,
            prompted = false,
            done = protocol.id in inputs.done,
            isMarker = protocol.id in boundaries
        )
    }

    /** The count the weekly view keeps: mornings that had the anchor, in words. */
    fun morningsInWords(morningsDone: Int, days: Int = 14): String {
        val words = listOf(
            "no", "one", "two", "three", "four", "five", "six", "seven",
            "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen"
        )
        val count = morningsDone.coerceIn(0, days)
        // A sentence, not a fragment: the count word opens it, so it is capitalised, and the
        // sentence ends with a stop. Fixing the zero case alone left every non-zero count
        // starting lowercase with no full stop, which is the case almost every user renders.
        val countWord = if (count == 0) "none" else words.getOrElse(count) { "$count" }
        val sentence = "$countWord of the last $days mornings had the morning anchor"
        return sentence.replaceFirstChar { it.uppercase() } + "."
    }
}

package dev.cadence.app

import android.content.Context
import dev.cadence.core.ActiveProgram
import dev.cadence.core.CustomPlan
import dev.cadence.core.CustomPlans
import dev.cadence.core.Difficulty
import dev.cadence.core.Equipment
import dev.cadence.core.LoggedSession
import dev.cadence.core.Profile
import dev.cadence.core.SessionLog
import dev.cadence.core.TrainingState

/**
 * Everything the app keeps on the phone: the profile, the log, the program he is
 * running and the plans he built. No account, no server, nothing leaves the device.
 */
class Store(context: Context) {

    private val prefs = context.getSharedPreferences("cadence", Context.MODE_PRIVATE)

    var weightKg: Double
        get() = prefs.getFloat("weight", 72f).toDouble()
        set(value) {
            prefs.edit().putFloat("weight", value.toFloat()).apply()
        }

    /** False until he sets it, so the app never shows energy from a number he never gave. */
    val hasWeight: Boolean
        get() = prefs.contains("weight")

    var minutes: Int
        get() = prefs.getInt("minutes", 20)
        set(value) {
            prefs.edit().putInt("minutes", value).apply()
        }

    var difficulty: Difficulty
        get() = runCatching {
            Difficulty.valueOf(prefs.getString("difficulty", Difficulty.Intermediate.name)!!)
        }.getOrDefault(Difficulty.Intermediate)
        set(value) {
            prefs.edit().putString("difficulty", value.name).apply()
        }

    var kit: Set<String>
        get() = prefs.getStringSet("kit", null)?.toSet() ?: DEFAULT_KIT
        set(value) {
            prefs.edit().putStringSet("kit", value.toMutableSet()).apply()
        }

    val profile: Profile
        get() = Profile(weightKg = weightKg, minutes = minutes, maxDifficulty = difficulty, equipment = kit)

    /**
     * Today's sunset, in minutes after midnight, worked out once from the phone's last
     * known location and then kept on its own. The latitude and longitude are never
     * written anywhere: the day only ever needs the minute, so nothing about where he is
     * exists on the device to be backed up or read. Nothing leaves the phone.
     */
    fun sunsetOn(date: String): Int? =
        if (prefs.contains("sunset:$date")) prefs.getInt("sunset:$date", 0) else null

    fun setSunset(date: String, minuteOfDay: Int) {
        prefs.edit().putInt("sunset:$date", minuteOfDay).apply()
    }

    fun forgetSunset(date: String) {
        prefs.edit().remove("sunset:$date").apply()
    }

    /**
     * The slots the app put in front of him today. A miss only counts when the app
     * actually asked, so a day he never opened can never collapse to the short version.
     */
    fun markShown(date: String, id: String) {
        val key = "shown:$date"
        val seen = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (seen.add(id)) prefs.edit().putStringSet(key, seen).apply()
    }

    fun shownOn(date: String): Set<String> =
        prefs.getStringSet("shown:$date", emptySet())?.toSet() ?: emptySet()

    // ---------------------------------------------------------------- the day

    var wakeHour: Int
        get() = prefs.getInt("wakeHour", 7)
        set(value) {
            prefs.edit().putInt("wakeHour", value).apply()
        }

    var wakeMinute: Int
        get() = prefs.getInt("wakeMinute", 0)
        set(value) {
            prefs.edit().putInt("wakeMinute", value).apply()
        }

    var bedHour: Int
        get() = prefs.getInt("bedHour", 23)
        set(value) {
            prefs.edit().putInt("bedHour", value).apply()
        }

    var bedMinute: Int
        get() = prefs.getInt("bedMinute", 0)
        set(value) {
            prefs.edit().putInt("bedMinute", value).apply()
        }

    /** When he actually trains, which is what the day schedules around. */
    var trainingHour: Int
        get() = prefs.getInt("trainingHour", 18)
        set(value) {
            prefs.edit().putInt("trainingHour", value).apply()
        }

    var trainingMinute: Int
        get() = prefs.getInt("trainingMinute", 0)
        set(value) {
            prefs.edit().putInt("trainingMinute", value).apply()
        }

    /** True once he has said late training costs him sleep. */
    var lateTraining: Boolean
        get() = prefs.getBoolean("lateTraining", false)
        set(value) {
            prefs.edit().putBoolean("lateTraining", value).apply()
        }

    /** One tap in the morning. Keyed by date. */
    fun shortNightOn(date: String): Boolean = prefs.getBoolean("shortNight:$date", false)

    fun setShortNight(date: String, short: Boolean) {
        prefs.edit().putBoolean("shortNight:$date", short).apply()
    }

    /** One tap when the day is hot, which moves the outdoor slots. */
    fun hotDayOn(date: String): Boolean = prefs.getBoolean("hotDay:$date", false)

    fun setHotDay(date: String, hot: Boolean) {
        prefs.edit().putBoolean("hotDay:$date", hot).apply()
    }

    /** Protocols marked done, keyed by date so yesterday's do not count today. */
    fun doneOn(date: String): Set<String> =
        prefs.getStringSet("done:$date", null)?.toSet() ?: emptySet()

    fun setDone(date: String, protocolId: String, done: Boolean) {
        val current = doneOn(date).toMutableSet()
        if (done) current += protocolId else current -= protocolId
        prefs.edit().putStringSet("done:$date", current).apply()
    }

    /** How many of the last fourteen mornings had the morning anchor. */
    fun morningsWithLight(today: java.time.LocalDate): Int = (0 until 14).count { back ->
        "light.morning" in doneOn(today.minusDays(back.toLong()).toString())
    }

    // ---------------------------------------------------------------- the log

    fun sessions(): List<LoggedSession> = SessionLog.decode(prefs.getString("log", "") ?: "")

    /**
     * True when the stored log cannot be read in full, which is why nothing is shown and no save is
     * written over it.
     *
     * This is a condition, not an event: the unreadable log is still there on the next launch, so
     * the screen that explains it has to be derived from the store rather than from the moment a
     * save was refused. An event flag shows the explanation once and then leaves the person with an
     * empty history and nothing saying why.
     */
    fun logUnreadable(): Boolean = SessionLog.read(prefs.getString("log", "") ?: "").dropped

    /**
     * One session per day: logging again replaces that day.
     *
     * Returns true when the record was written and false when it was refused. The refusal is the
     * trade this build makes - a log it cannot read in full is not one it may write over, because
     * the save would keep only the records that read and the rest would be gone for good, silently -
     * but a caller that cannot tell a write from a refusal leaves the person believing a session was
     * saved when it was not, so the answer comes back rather than being swallowed here.
     */
    fun log(session: LoggedSession): Boolean {
        val stored = prefs.getString("log", "") ?: ""
        val read = SessionLog.read(stored)
        if (read.dropped) return false
        val kept = read.sessions.filter { it.date != session.date } + session
        prefs.edit().putString("log", SessionLog.encode(kept.sortedBy { it.date })).apply()
        return true
    }

    // ---------------------------------------------------------------- programs and plans

    var active: ActiveProgram?
        get() = prefs.getString("active", null)?.let { raw ->
            runCatching {
                val parts = raw.split("|")
                ActiveProgram(
                    programId = parts[0],
                    startedOn = parts[1],
                    weekdays = parts[2].split(",").filter { it.isNotBlank() }.map { it.toInt() },
                    sessionsDone = parts.getOrNull(3)?.toIntOrNull() ?: 0
                )
            }.getOrNull()
        }
        set(value) {
            prefs.edit().putString(
                "active",
                value?.let { "${it.programId}|${it.startedOn}|${it.weekdays.joinToString(",")}|${it.sessionsDone}" }
            ).apply()
        }

    fun startProgram(programId: String, startedOn: String, weekdays: List<Int>) {
        active = ActiveProgram(programId = programId, startedOn = startedOn, weekdays = weekdays, sessionsDone = 0)
    }

    fun leaveProgram() {
        active = null
    }

    /** Called when a program session is logged, which moves the program on by a day. */
    fun advanceProgram(programId: String) {
        val current = active ?: return
        if (current.programId != programId) return
        active = current.copy(sessionsDone = current.sessionsDone + 1)
    }

    var savedPlans: List<CustomPlan>
        get() = CustomPlans.decode(prefs.getString("plans", "") ?: "")
        set(value) {
            prefs.edit().putString("plans", CustomPlans.encode(value)).apply()
        }

    fun plans(): List<CustomPlan> = savedPlans

    var selectedPlanId: String?
        get() = prefs.getString("selectedPlan", null)
        set(value) {
            prefs.edit().putString("selectedPlan", value).apply()
        }

    fun savePlan(plan: CustomPlan) {
        savedPlans = savedPlans.filter { it.id != plan.id } + plan
    }

    fun deletePlan(planId: String) {
        savedPlans = savedPlans.filter { it.id != planId }
        if (selectedPlanId == planId) selectedPlanId = null
    }

    val training: TrainingState
        get() = TrainingState(
            active = active,
            plans = savedPlans,
            selectedPlanId = selectedPlanId,
            sessions = sessions()
        )

    companion object {
        val DEFAULT_KIT = setOf(Equipment.Bodyweight, Equipment.Dumbbell, Equipment.Band, Equipment.Other)

        /** The kit options the setup screen offers, in the order a person thinks of them. */
        val KIT_OPTIONS = listOf(
            Equipment.Dumbbell,
            Equipment.Band,
            Equipment.Kettlebell,
            Equipment.Barbell,
            Equipment.ExerciseBall,
            Equipment.MedicineBall,
            Equipment.EzBar,
            Equipment.Cable,
            Equipment.Machine,
            Equipment.FoamRoll,
            Equipment.Other
        )
    }
}

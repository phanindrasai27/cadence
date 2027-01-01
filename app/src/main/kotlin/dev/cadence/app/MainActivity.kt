package dev.cadence.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List as ListIcon
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.cadence.core.ActiveProgram
import dev.cadence.core.CustomPlan
import dev.cadence.core.Exercise
import dev.cadence.core.LoggedSession
import dev.cadence.core.Program
import dev.cadence.core.Programs
import dev.cadence.core.Profile
import dev.cadence.core.Schedule
import dev.cadence.core.Session
import dev.cadence.core.SessionRun
import dev.cadence.core.TrainingState
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CadenceTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    CadenceApp()
                }
            }
        }
    }
}

/** Every place the app can be. Run is not here: a session takes over the screen. */
sealed interface Screen {
    data object Today : Screen
    data object Plans : Screen
    data object Progress : Screen
    data object Library : Screen
    data object Setup : Screen
    data class ProgramDetail(val id: String) : Screen
    data class PlanEditor(val planId: String) : Screen
    data class ExerciseDetail(val slug: String) : Screen
    data class ProtocolDetail(val id: String) : Screen
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Today("Today", Icons.Filled.Home),
    Plans("Plans", Icons.Filled.ListIcon),
    Progress("Progress", Icons.Filled.DateRange)
}

/**
 * How deep a screen is, so the step between screens moves in the right direction: forward
 * into a detail, back out of one. A screen that is neither deeper nor shallower than the
 * one before it is a sibling, and a sibling should not slide sideways as if it were a step.
 */
private fun Screen.depth(): Int = when (this) {
    Screen.Today -> 0
    Screen.Plans, Screen.Progress, Screen.Library -> 1
    else -> 2
}

@Composable
internal fun CadenceApp() {
    val context = LocalContext.current
    val store = remember { Store(context) }
    var screen by remember { mutableStateOf<Screen>(Screen.Today) }
    var version by remember { mutableIntStateOf(0) }
    var profile by remember { mutableStateOf(store.profile) }
    var running by remember { mutableStateOf<SessionRun?>(null) }

    // Parsing 900 records and merging the built-ins is not first-frame work: it runs
    // off the main thread and the screens render their loading state until it lands.
    val protocols by produceState<dev.cadence.core.ProtocolLibrary?>(null, Unit) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                dev.cadence.core.Protocols.parse(
                    context.assets.open("protocols.json").bufferedReader().use { it.readText() }
                )
            }.getOrNull()
        }
    }
    val records by produceState(emptyList<Exercise>(), Unit) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Library.load(context) }
    }
    val index = remember(records) { Library.index(records) }

    // The day is only true for one instant. Read the clock as state and move it on the
    // minute, so the open card and the missed-anchor count advance while the app is open
    // instead of freezing at the moment it was opened.
    val clock by produceState(initialValue = LocalDateTime.now()) {
        while (true) {
            val moment = LocalDateTime.now()
            value = moment
            delay(60_000L - (moment.second * 1_000L + moment.nano / 1_000_000L))
        }
    }
    val today = clock.toLocalDate()
    val nowTime = clock.toLocalTime()
    val sessions = remember(version) { store.sessions() }
    // The log that cannot be read is a state of the store, not a moment that has passed: it is still
    // there next launch, so Today is told about it from the store and says so for as long as it is.
    val logUnreadable = remember(version) { store.logUnreadable() }
    val training: TrainingState = remember(version) { store.training }
    val activeProgram: Program? = remember(training) { training.active?.let { a -> Programs.byId(a.programId) } }
    val session: Session? = remember(training, records, profile, today, version) {
        if (records.isEmpty()) null else Schedule.today(training, Programs.all, records, profile, today)
    }
    val loggedToday: LoggedSession? = sessions.firstOrNull { it.day == today }

    // Worked out at launch from whatever fix the phone already has, then remembered as a
    // time. Tapping the button in Setup only bumps the version to recompute it.
    var sunset by remember(today) {
        mutableStateOf(store.sunsetOn(today.toString())?.let { java.time.LocalTime.of(it / 60, it % 60) })
    }
    LaunchedEffect(version, today) {
        dev.cadence.app.Sunset.forToday(store, context, today)?.let { sunset = it }
    }
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            // The fix is used by Sunset and thrown away: only the minute it implies is kept.
            if (granted) version += 1
        }
    }

    // The day is assembled from the two anchors and what the training engine planned.
    // Everything adaptive comes from something the app already knows or one tap.
    val shortNight = store.shortNightOn(today.toString())
    // Heat is a toggle he sets for today. Nothing decides for him that a month is hot.
    val hotDay = store.hotDayOn(today.toString())
    // Yesterday was hard when the plan he ran was advanced, not when a set count crossed
    // a number nothing in the library defines.
    val yesterdayHard = sessions.any {
        it.day == today.minusDays(1) && it.difficulty >= dev.cadence.core.Difficulty.Advanced
    }
    val trainingStart = java.time.LocalTime.of(store.trainingHour, store.trainingMinute)
    val minute = nowTime.withSecond(0).withNano(0)
    val shown = remember(today, version) { store.shownOn(today.toString()) }
    val day = remember(protocols, training, profile, version, today, minute, shortNight, hotDay, yesterdayHard, sessions, sunset, shown) {
        val library = protocols ?: return@remember null
        if (!library.valid) return@remember null
        val trainingWindow = session?.takeIf { !it.isEmpty }?.let {
            dev.cadence.core.TrainingWindow(
                start = trainingStart,
                end = trainingStart.plusMinutes(it.minutes.toLong()),
                hard = it.source == dev.cadence.core.SessionSource.Program || it.minutes >= 25
            )
        }
        fun assemble(missed: Int) = dev.cadence.core.DayPlanner.assemble(
            library,
            dev.cadence.core.DayInputs(
                wake = java.time.LocalTime.of(store.wakeHour, store.wakeMinute),
                bed = java.time.LocalTime.of(store.bedHour, store.bedMinute),
                sunset = sunset,
                heat = hotDay,
                shortNight = shortNight,
                lateTraining = store.lateTraining,
                yesterdayHard = yesterdayHard,
                training = trainingWindow,
                done = store.doneOn(today.toString()),
                missedShown = missed,
                shown = shown,
                now = minute
            )
        )
        // Two passes: the first says how many of the slots he was shown are already
        // behind him, the second builds the day that follows from it. The count lives in
        // the planner so the screen cannot drift from what the tests prove.
        val provisional = assemble(0)
        assemble(dev.cadence.core.DayPlanner.missedShownSlots(provisional, minute, shown))
    }

    // What the app actually asked for, recorded so a miss means "asked and not done".
    // Every prompted slot whose window holds the clock counts as asked, not only the one
    // card that happens to be in front: the open card is one thing on screen, the day's
    // asks are all the slots in their window.
    // Only a slot that carries a done label can be missed. A marker (the wake time, the
    // cut-off) is a boundary on the timeline and not a task: counting it as asked is what
    // collapsed the afternoon into a short day the person had nothing to tick in.
    val askedNow = day?.slots?.filter {
        it.prompted && !it.isMarker && it.doneLabel.isNotBlank() &&
            !minute.isBefore(it.start) && !minute.isAfter(it.end)
    }?.map { it.protocolId } ?: emptyList()
    LaunchedEffect(minute, askedNow) {
        askedNow.forEach { store.markShown(today.toString(), it) }
    }

    // A minute tick must not rebuild thirteen rows. The day is reassembled on the minute
    // because it is pure and cheap, but the tree only sees a new day when the open slot
    // or the shape of the day actually changes.
    val dayKey = day?.let { "${it.current?.protocolId}|${it.minimal}|" + it.prompts.joinToString(",") { p -> p.protocolId } }
    var shownDay by remember { mutableStateOf(day) }
    LaunchedEffect(dayKey) { if (day != null) shownDay = day }
    val screenDay = shownDay ?: day

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val current = running
    if (current != null) {
        RunScreen(
            run = current,
            profile = profile,
            alternatives = { exercise -> swapOptions(exercise, records, profile) },
            hasWeight = store.hasWeight,
            onFinish = {
                endSession(store, current, profile)
                running = null
                version += 1
                screen = Screen.Today
            },
            onQuit = {
                running = null
                screen = Screen.Today
            }
        )
        return
    }

    // Back goes up one level, not out of the app. Before this, system back from Plans
    // closed Cadence, which is the one thing a phone app must never do.
    BackHandler(enabled = screen != Screen.Today) {
        screen = when (screen) {
            is Screen.ProgramDetail -> Screen.Plans
            is Screen.PlanEditor -> Screen.Plans
            is Screen.ExerciseDetail -> Screen.Library
            else -> Screen.Today
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            // A step, not a page turn: the next screen fades in and moves a little in the
            // direction of travel. Depth decides the direction, so back feels like back.
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    val forward = targetState.depth() >= initialState.depth()
                    val enter = fadeIn(tween(Motion.standard, easing = Motion.ease)) +
                        slideInHorizontally(tween(Motion.standard, easing = Motion.ease)) { width ->
                            if (forward) width / 8 else -width / 8
                        }
                    enter togetherWith fadeOut(tween(Motion.quick, easing = Motion.ease))
                },
                label = "screen"
            ) { place ->
            when (place) {
                Screen.Today -> if (screenDay != null) DayScreen(
                    day = screenDay,
                    date = today,
                    logUnreadable = logUnreadable,
                    training = session?.takeIf { !it.isEmpty },
                    version = protocols?.version ?: "",
                    shortNight = shortNight,
                    hotDay = hotDay,
                    onShortNight = { on ->
                        store.setShortNight(today.toString(), on)
                        version += 1
                    },
                    onHotDay = { on ->
                        store.setHotDay(today.toString(), on)
                        version += 1
                    },
                    onDone = { id ->
                        store.setDone(today.toString(), id, true)
                        version += 1
                    },
                    onUndo = { id ->
                        store.setDone(today.toString(), id, false)
                        version += 1
                    },
                    onOpenProtocol = { id -> screen = Screen.ProtocolDetail(id) },
                    onStartTraining = {
                        session?.let {
                            askForNotifications()
                            running = SessionRun(it)
                        }
                    },
                    onPlans = { screen = Screen.Plans },
                    onProgress = { screen = Screen.Progress },
                    onLibrary = { screen = Screen.Library },
                    now = minute,
                    bed = java.time.LocalTime.of(store.bedHour, store.bedMinute),
                    onSetup = { screen = Screen.Setup }
                ) else TodaySkeleton()

                Screen.Plans -> PlansScreen(
                    store = store,
                    active = training.active,
                    onOpenProgram = { id -> screen = Screen.ProgramDetail(id) },
                    onEditPlan = { id -> screen = Screen.PlanEditor(id) },
                    onNewPlan = {
                        val plan = dev.cadence.core.CustomPlans.newPlan("My plan")
                        store.savePlan(plan)
                        store.selectedPlanId = plan.id
                        version += 1
                        screen = Screen.PlanEditor(plan.id)
                    },
                    onChanged = { version += 1 }
                )

                Screen.Progress -> ProgressScreen(
                    sessions = sessions,
                    today = today,
                    active = training.active,
                    program = activeProgram,
                    mornings = store.morningsWithLight(today),
                    hasWeight = store.hasWeight,
                    onBack = { screen = Screen.Today }
                )

                Screen.Library -> LibraryScreen(
                    index = index,
                    profile = profile,
                    onOpen = { slug -> screen = Screen.ExerciseDetail(slug) }
                )

                is Screen.ProtocolDetail -> {
                    val protocol = protocols?.byId(place.id)
                    if (protocol != null) {
                        ProtocolSheet(protocol, protocols?.version ?: "", onClose = { screen = Screen.Today })
                    } else {
                        TodayScreen(
                            session = session, loggedToday = loggedToday, profile = profile,
                            activeProgram = activeProgram, active = training.active,
                            librarySize = records.size, needsWeight = !store.hasWeight,
                            logUnreadable = logUnreadable,
                            onSetWeight = {}, onStart = {}, onSetup = { screen = Screen.Setup },
                            onPlans = { screen = Screen.Plans }, onLibrary = { screen = Screen.Library }
                        )
                    }
                }

                is Screen.ExerciseDetail -> ExerciseDetailScreen(
                    exercise = index.bySlug(place.slug),
                    onBack = { screen = Screen.Library }
                )

                is Screen.ProgramDetail -> ProgramDetailScreen(
                    program = Programs.byId(place.id),
                    library = records,
                    profile = profile,
                    active = training.active,
                    onStart = { program, weekdays ->
                        store.startProgram(program.id, today.toString(), weekdays)
                        store.selectedPlanId = null
                        version += 1
                        screen = Screen.Today
                    },
                    onLeave = {
                        store.leaveProgram()
                        version += 1
                        screen = Screen.Plans
                    },
                    onBack = { screen = Screen.Plans }
                )

                is Screen.PlanEditor -> PlanEditorScreen(
                    store = store,
                    planId = place.planId,
                    index = index,
                    profile = profile,
                    onChanged = { version += 1 },
                    onBack = {
                        version += 1
                        screen = Screen.Plans
                    }
                )

                Screen.Setup -> SetupScreen(
                    profile = profile,
                    equipmentOptions = remember(records) {
                        index.equipmentInUse().filter { it != dev.cadence.core.Equipment.Bodyweight }
                    },
                    trainingHour = store.trainingHour,
                    lateTraining = store.lateTraining,
                    wake = java.time.LocalTime.of(store.wakeHour, store.wakeMinute),
                    bed = java.time.LocalTime.of(store.bedHour, store.bedMinute),
                    sunset = sunset,
                    hasSunset = sunset != null,
                    onUseLocation = { locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                    onForgetSunset = {
                        store.forgetSunset(today.toString())
                        version += 1
                    },
                    onTrainingHour = { hour ->
                        store.trainingHour = hour
                        version += 1
                    },
                    onLateTraining = { late ->
                        store.lateTraining = late
                        version += 1
                    },
                    onWake = { time ->
                        store.wakeHour = time.hour
                        store.wakeMinute = time.minute
                        version += 1
                    },
                    onBed = { time ->
                        store.bedHour = time.hour
                        store.bedMinute = time.minute
                        version += 1
                    },
                    onSave = { updated ->
                        profile = updated
                        store.weightKg = updated.weightKg
                        store.minutes = updated.minutes
                        store.difficulty = updated.maxDifficulty
                        store.kit = updated.equipment
                        version += 1
                        screen = Screen.Today
                    },
                    onBack = { screen = Screen.Today }
                )
            }
            }
        }

        BottomBar(
            current = when (screen) {
                Screen.Today -> Tab.Today
                Screen.Plans, is Screen.ProgramDetail, is Screen.PlanEditor -> Tab.Plans
                Screen.Progress -> Tab.Progress
                Screen.Library, is Screen.ExerciseDetail, is Screen.ProtocolDetail -> Tab.Today
                Screen.Setup -> Tab.Today
            },
            onSelect = { tab ->
                screen = when (tab) {
                    Tab.Today -> Screen.Today
                    Tab.Plans -> Screen.Plans
                    Tab.Progress -> Screen.Progress
                }
            }
        )
    }
}

/**
 * The app's one navigation. There used to be two: this bar, and a second row of
 * Progress/Plans/Setup text links in the Today header, both live at once and neither
 * saying which was the real one.
 */
@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Column {
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Ink.surface)
                .padding(horizontal = Space.s, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tab.entries.forEach { tab ->
                val selected = tab == current
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(Radius.control))
                        .pressable { onSelect(tab) }
                        .padding(vertical = Space.s),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) Ink.accent else Ink.faint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        tab.label,
                        style = Type.micro,
                        color = if (selected) Ink.accent else Ink.faint
                    )
                }
            }
        }
    }
}

/** What Today looks like while the library parses: the shape, without the words. */
@Composable
private fun TodaySkeleton() {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = Space.xl)
    ) {
        Spacer(Modifier.height(Space.l))
        Skeleton(28, fraction = 0.32f)
        Spacer(Modifier.height(Space.s))
        Skeleton(14, fraction = 0.5f)
        Spacer(Modifier.height(Space.xxl))
        Skeleton(64, fraction = 0.95f)
        Spacer(Modifier.height(Space.s))
        Skeleton(46, fraction = 0.95f)
        Spacer(Modifier.height(Space.l))
        Skeleton(176)
        Spacer(Modifier.height(Space.m))
        Skeleton(56, fraction = 0.7f)
    }
}

/** Three other movements for the same job, for the swap button mid-session. */
private fun swapOptions(exercise: Exercise, library: List<Exercise>, profile: Profile): List<Exercise> =
    library
        .asSequence()
        .filter { it.slug != exercise.slug }
        .filter { profile.equipment.containsAll(it.equipment) }
        .filter { it.timed == exercise.timed }
        .filter { candidate -> candidate.primary.any { it in exercise.primary } }
        .sortedByDescending { candidate -> candidate.patterns.count { it in exercise.patterns } }
        .take(4)
        .toList()

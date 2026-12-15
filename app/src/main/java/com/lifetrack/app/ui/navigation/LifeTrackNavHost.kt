package com.lifetrack.app.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Row
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lifetrack.app.ui.screens.analytics.AnalyticsScreen
import com.lifetrack.app.ui.screens.habits.HabitDetailScreen
import com.lifetrack.app.ui.screens.habits.HabitEditScreen
import com.lifetrack.app.ui.screens.habits.HabitsScreen
import com.lifetrack.app.ui.screens.home.HomeScreen
import com.lifetrack.app.ui.screens.missed.MissedScreen
import com.lifetrack.app.ui.screens.settings.SettingsScreen
import com.lifetrack.app.ui.screens.tasks.TaskEditScreen
import com.lifetrack.app.ui.screens.tasks.TasksScreen
import com.lifetrack.app.ui.screens.study.StudyScreen
import com.lifetrack.app.ui.screens.study.CourseDetailScreen
import com.lifetrack.app.ui.screens.study.StudyTasksScreen
import com.lifetrack.app.ui.screens.study.AssignmentsScreen
import com.lifetrack.app.ui.screens.study.ExamsScreen
import com.lifetrack.app.ui.screens.study.ExamDetailScreen
import com.lifetrack.app.ui.screens.study.ProgrammingScreen
import com.lifetrack.app.ui.screens.study.StudyAnalyticsScreen
import com.lifetrack.app.ui.screens.trackers.TrackersScreen
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.outlined.School

object Routes {
    const val HOME = "home"
    const val HABITS = "habits"
    const val TASKS = "tasks"
    const val ANALYTICS = "analytics"
    const val SETTINGS = "settings"
    const val MISSED = "missed"
    const val HABIT_DETAIL = "habit/{id}"
    const val HABIT_EDIT = "habit-edit?id={id}"
    const val TASK_EDIT = "task-edit?id={id}&kind={kind}&course={course}"
    const val STUDY = "study"
    const val COURSE = "course/{id}"
    const val TRACKERS = "trackers"
    const val STUDY_TASKS = "study-tasks"
    const val ASSIGNMENTS = "assignments"
    const val EXAMS = "exams"
    const val EXAM = "exam/{id}"
    const val PROGRAMMING = "programming"
    const val STUDY_ANALYTICS = "study-analytics"
    const val TIMETABLE = "timetable"
    const val GRADES = "grades"

    fun exam(id: Long) = "exam/$id"
    fun newItem(kind: String, course: Long? = null) = "task-edit?kind=$kind" + (course?.let { "&course=$it" } ?: "")

    fun course(id: Long) = "course/$id"
    fun studyItem(course: Long? = null) = "task-edit?kind=ASSIGNMENT" + (course?.let { "&course=$it" } ?: "")

    fun habitDetail(id: Long) = "habit/$id"
    fun habitEdit(id: Long? = null) = if (id == null) "habit-edit" else "habit-edit?id=$id"
    fun taskEdit(id: Long? = null) = if (id == null) "task-edit" else "task-edit?id=$id"
}

private data class TopLevel(val route: String, val label: String, val selected: ImageVector, val unselected: ImageVector)

private val topLevel = listOf(
    TopLevel(Routes.HOME, "Home", Icons.Filled.Home, Icons.Outlined.Home),
    TopLevel(Routes.HABITS, "Habits", Icons.Filled.Repeat, Icons.Outlined.Repeat),
    TopLevel(Routes.TASKS, "Tasks", Icons.Filled.Checklist, Icons.Outlined.Checklist),
    TopLevel(Routes.STUDY, "Study", Icons.Filled.School, Icons.Outlined.School)
)

private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/**
 * App navigation. Uses a bottom bar on phones and a navigation rail on wide screens
 * (tablets / landscape) so layouts stay comfortable on every screen size.
 */
@Composable
fun LifeTrackNavHost(deepLink: String?, onDeepLinkHandled: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = topLevel.any { it.route == route }
    val wide = LocalConfiguration.current.screenWidthDp >= 600

    LaunchedEffect(deepLink) {
        when {
            deepLink == null -> Unit
            deepLink.startsWith("habit/") -> deepLink.removePrefix("habit/").toLongOrNull()?.let { nav.navigate(Routes.habitDetail(it)) }
            deepLink.startsWith("task/") -> deepLink.removePrefix("task/").toLongOrNull()?.let { nav.navigate(Routes.taskEdit(it)) }
            deepLink == "task-new" -> nav.navigate(Routes.taskEdit())
            deepLink == "habit-new" -> nav.navigate(Routes.habitEdit())
            deepLink == Routes.MISSED -> nav.navigate(Routes.MISSED)
            deepLink == Routes.ANALYTICS || deepLink == Routes.SETTINGS || deepLink == Routes.TRACKERS || deepLink == Routes.TIMETABLE -> nav.navigate(deepLink) { launchSingleTop = true }
            topLevel.any { it.route == deepLink } -> nav.switchTab(deepLink)
        }
        if (deepLink != null) onDeepLinkHandled()
    }

    val content: @Composable (Modifier) -> Unit = { modifier ->
        NavHost(
            navController = nav,
            startDestination = Routes.HOME,
            modifier = modifier,
            enterTransition = { fadeIn() + slideInHorizontally { it / 12 } },
            exitTransition = { fadeOut() },
            popEnterTransition = { fadeIn() },
            popExitTransition = { fadeOut() + slideOutHorizontally { it / 12 } }
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onAddHabit = { nav.navigate(Routes.habitEdit()) },
                    onAddTask = { nav.navigate(Routes.taskEdit()) },
                    onOpenHabit = { nav.navigate(Routes.habitDetail(it)) },
                    onOpenTask = { nav.navigate(Routes.taskEdit(it)) },
                    onOpenTasks = { nav.switchTab(Routes.TASKS) },
                    onOpenMissed = { nav.navigate(Routes.MISSED) },
                    onOpen = { r -> if (topLevel.any { it.route == r }) nav.switchTab(r) else nav.navigate(r) { launchSingleTop = true } }
                )
            }
            val open: (String) -> Unit = { r -> if (topLevel.any { it.route == r }) nav.switchTab(r) else nav.navigate(r) { launchSingleTop = true } }
            composable(Routes.STUDY) {
                StudyScreen(onAddItem = { nav.navigate(Routes.studyItem(it)) }, onOpenTask = { nav.navigate(Routes.taskEdit(it)) }, onOpenCourse = { nav.navigate(Routes.course(it)) }, onOpen = open)
            }
            composable(Routes.STUDY_TASKS) { StudyTasksScreen(onBack = { nav.popBackStack() }, onAdd = { nav.navigate(Routes.newItem("STUDY")) }, onOpenTask = { nav.navigate(Routes.taskEdit(it)) }) }
            composable(Routes.ASSIGNMENTS) { AssignmentsScreen(onBack = { nav.popBackStack() }, onAdd = { nav.navigate(Routes.newItem("ASSIGNMENT")) }, onOpenTask = { nav.navigate(Routes.taskEdit(it)) }) }
            composable(Routes.EXAMS) { ExamsScreen(onBack = { nav.popBackStack() }, onAdd = { nav.navigate(Routes.newItem("EXAM")) }, onOpenExam = { nav.navigate(Routes.exam(it)) }) }
            composable(Routes.EXAM, arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                val id = e.arguments?.getLong("id") ?: return@composable
                ExamDetailScreen(id, onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.taskEdit(it)) })
            }
            composable(Routes.PROGRAMMING) { ProgrammingScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.STUDY_ANALYTICS) { StudyAnalyticsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.TIMETABLE) { com.lifetrack.app.ui.screens.study.TimetableScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.GRADES) { com.lifetrack.app.ui.screens.study.GradesScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.COURSE, arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                val id = e.arguments?.getLong("id") ?: return@composable
                CourseDetailScreen(id, onBack = { nav.popBackStack() }, onAddItem = { nav.navigate(Routes.studyItem(it)) }, onOpenTask = { nav.navigate(Routes.taskEdit(it)) })
            }
            composable(Routes.TRACKERS) { TrackersScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.HABITS) { HabitsScreen(onAdd = { nav.navigate(Routes.habitEdit()) }, onOpen = { nav.navigate(Routes.habitDetail(it)) }) }
            composable(Routes.TASKS) { TasksScreen(onAdd = { nav.navigate(Routes.taskEdit()) }, onEdit = { nav.navigate(Routes.taskEdit(it)) }) }
            composable(Routes.ANALYTICS) { AnalyticsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.SETTINGS) { SettingsScreen(onOpenMissed = { nav.navigate(Routes.MISSED) }, onBack = { nav.popBackStack() }) }
            composable(Routes.MISSED) { MissedScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.HABIT_DETAIL, arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
                val id = e.arguments?.getLong("id") ?: return@composable
                HabitDetailScreen(id, onBack = { nav.popBackStack() }, onEdit = { nav.navigate(Routes.habitEdit(it)) })
            }
            composable(Routes.HABIT_EDIT, arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = -1L })) { e ->
                val id = e.arguments?.getLong("id")?.takeIf { it > 0 }
                HabitEditScreen(id, onDone = { nav.popBackStack() })
            }
            composable(
                Routes.TASK_EDIT,
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("kind") { type = NavType.StringType; defaultValue = "GENERAL" },
                    navArgument("course") { type = NavType.LongType; defaultValue = -1L }
                )
            ) { e ->
                val id = e.arguments?.getLong("id")?.takeIf { it > 0 }
                val kind = runCatching { com.lifetrack.app.data.db.TaskKind.valueOf(e.arguments?.getString("kind") ?: "GENERAL") }.getOrDefault(com.lifetrack.app.data.db.TaskKind.GENERAL)
                val course = e.arguments?.getLong("course")?.takeIf { it > 0 }
                TaskEditScreen(id, onDone = { nav.popBackStack() }, initialKind = kind, initialCourse = course)
            }
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            if (showBar) NavigationRail {
                topLevel.forEach { t ->
                    val sel = route == t.route
                    NavigationRailItem(
                        selected = sel, onClick = { nav.switchTab(t.route) },
                        icon = { Icon(if (sel) t.selected else t.unselected, null) }, label = { Text(t.label) }
                    )
                }
            }
            content(Modifier.weight(1f))
        }
    } else {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showBar) NavigationBar {
                    topLevel.forEach { t ->
                        val sel = route == t.route
                        NavigationBarItem(
                            selected = sel, onClick = { nav.switchTab(t.route) },
                            icon = { Icon(if (sel) t.selected else t.unselected, null) }, label = { Text(t.label) }
                        )
                    }
                }
            }
        ) { padding -> content(Modifier.padding(padding)) }
    }
}

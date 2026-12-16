package com.openschedule.core.model

import kotlinx.serialization.Serializable

const val MAX_NAV_SLOTS = 5

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class NavSlot(
    val id: String,
    val label: String = "",
    val visible: Boolean = true,
    val order: Int = 0,
    val iconKey: String = "",
)

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** ISO day the week starts on. */
    val weekStartDay: Int = 1,
    val showWeekend: Boolean = true,
    /** Height of one period row, in dp. */
    val cellHeight: Int = 64,
    val nav: List<NavSlot> = emptyList(),
    /** Built-in plugins the user has removed from the app. */
    val disabledPlugins: Set<String> = emptySet(),
    /** 0.55–1.0, how solid the floating nav looks over the page. */
    val navOpacity: Float = 0.92f,
    val homeLayout: HomeLayout = HomeLayout(),
    /** File name in filesDir, used on every page without an override. */
    val appWallpaper: String? = null,
    /** Page id -> file name in filesDir; overrides [appWallpaper] for that page. */
    val pageWallpapers: Map<String, String> = emptyMap(),
    /** Scale applied to course card text in the timetable grid. */
    val courseTextScale: Float = 1f,
    /** Corner radius of course cards in dp (shiguang-style customization). */
    val courseCornerRadius: Int = 10,
    /** Opacity of course cards (0.45..1.0). */
    val courseOpacity: Float = 0.90f,
    /** Whether to draw horizontal/vertical grid dividers. */
    val showGridLines: Boolean = true,
    /** Whether to faintly show courses from other weeks in the grid. */
    val showNonCurrentWeekCourses: Boolean = false,
    /** Whether to show start/end clock times under period numbers. */
    val showPeriodTime: Boolean = true,
    /** Whether to show teacher names inside course cards. */
    val showCourseTeacher: Boolean = true,
    /** Whether to show classroom locations inside course cards. */
    val showCourseLocation: Boolean = true,
    /** Course card rendering preset: GLASS | SOLID | OUTLINE. */
    val courseCardStyle: String = CARD_STYLE_GLASS,
    /** Home page layout mode: widgets | launcher | dial | compact. */
    val homeStyle: String = HOME_STYLE_WIDGETS,
    /** Whether the first-launch onboarding walkthrough has been finished or skipped. */
    val onboardingCompleted: Boolean = false,
    /** Whether to automatically update installed upgradable plugins (on app update / startup). */
    val autoUpdatePlugins: Boolean = true,
) {
    companion object {
        const val MIN_CELL_HEIGHT = 44
        const val MAX_CELL_HEIGHT = 112
        const val MIN_NAV_OPACITY = 0.55f
        const val MIN_COURSE_TEXT_SCALE = 0.75f
        const val MAX_COURSE_TEXT_SCALE = 1.4f
        const val MIN_COURSE_CORNER_RADIUS = 4
        const val MAX_COURSE_CORNER_RADIUS = 20
        const val MIN_COURSE_OPACITY = 0.45f
        const val CARD_STYLE_GLASS = "GLASS"
        const val CARD_STYLE_SOLID = "SOLID"
        const val CARD_STYLE_OUTLINE = "OUTLINE"
        const val HOME_STYLE_WIDGETS = "widgets"
        const val HOME_STYLE_LAUNCHER = "launcher"
        const val HOME_STYLE_DIAL = "dial"
        const val HOME_STYLE_COMPACT = "compact"
    }
}

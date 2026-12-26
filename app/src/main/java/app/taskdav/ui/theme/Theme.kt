package app.taskdav.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.taskdav.TaskDavApp
import app.taskdav.data.AppearanceStore
import app.taskdav.data.DateOrderPreference
import app.taskdav.data.FontPreference
import app.taskdav.data.ThemeModePreference
import app.taskdav.ui.common.DateFormats
import app.taskdav.ui.common.LocalDateOrder

@Composable
fun TaskDavTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as? TaskDavApp
    val seedArgb by if (app?.appearanceStore != null) {
        app.appearanceStore.seedColorArgb.collectAsState(initial = AppearanceStore.DEFAULT_SEED_COLOR)
    } else {
        remember { mutableStateOf(AppearanceStore.DEFAULT_SEED_COLOR) }
    }
    val dateOrderId by if (app?.appearanceStore != null) {
        app.appearanceStore.dateOrder.collectAsState(initial = AppearanceStore.DEFAULT_DATE_ORDER)
    } else {
        remember {
            mutableStateOf(AppearanceStore.DEFAULT_DATE_ORDER)
        }
    }
    val fontId by if (app?.appearanceStore != null) {
        app.appearanceStore.fontPreference.collectAsState(initial = AppearanceStore.DEFAULT_FONT)
    } else {
        remember { mutableStateOf(AppearanceStore.DEFAULT_FONT) }
    }
    val dateOrder = DateOrderPreference.fromId(dateOrderId)
    SideEffect {
        DateFormats.setOrderPreference(dateOrder)
    }
    val themeModeId by if (app?.appearanceStore != null) {
        app.appearanceStore.themeMode.collectAsState(initial = ThemeModePreference.SYSTEM.id)
    } else {
        remember { mutableStateOf(ThemeModePreference.SYSTEM.id) }
    }
    val systemDark = isSystemInDarkTheme()
    val dark = when (ThemeModePreference.fromId(themeModeId)) {
        ThemeModePreference.LIGHT -> false
        ThemeModePreference.DARK -> true
        ThemeModePreference.SYSTEM -> systemDark
    }
    // Keep status / navigation bar icons readable when the app theme differs from the system theme
    val view = androidx.compose.ui.platform.LocalView.current
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    val (light, darkScheme) = remember(seedArgb) {
        schemesFromSeed(Color(seedArgb))
    }
    SideEffect { TypeColors.update(Color(seedArgb), dark) }
    val typography = remember(fontId) {
        taskDavTypography(useSystemFont = FontPreference.fromId(fontId) == FontPreference.SYSTEM)
    }
    CompositionLocalProvider(LocalDateOrder provides dateOrder) {
        MaterialTheme(
            colorScheme = if (dark) darkScheme else light,
            typography = typography,
            shapes = TaskDavShapes,
            content = content,
        )
    }
}

fun collectionColorOrDefault(argb: Int?, fallback: Color = Color(DEFAULT_SEED_ARGB)): Color {
    return if (argb != null) Color(argb) else fallback
}

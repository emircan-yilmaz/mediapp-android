package app.mediapp

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.mediapp.calendar.CalendarScreen
import app.mediapp.doses.DoseEventDao
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.MedicationEditScreen
import app.mediapp.medications.MedicationsScreen
import app.mediapp.profile.ProfileScreen
import app.mediapp.today.TodayScreen
import app.mediapp.ui.theme.MediAppTheme
import app.mediapp.ui.theme.ThemeMode
import app.mediapp.ui.theme.isDark
import java.util.Locale
import kotlinx.serialization.Serializable

private const val THEME_KEY = "theme_mode"

// enableEdgeToEdge's own defaults. The theme can be picked in the app, so the system bars get them
// again based on that choice instead of the phone's setting.
private val LightScrim = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    // The app is Turkish only, so the date and time pickers are too, whatever the phone's language is.
    override fun attachBaseContext(newBase: Context) {
        val turkish = Configuration(newBase.resources.configuration).apply { setLocale(Locale.forLanguageTag("tr")) }
        super.attachBaseContext(newBase.createConfigurationContext(turkish))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MediApp
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val saved = savedThemeMode(this)

        setContent {
            var themeMode by remember { mutableStateOf(saved) }
            AppTheme(themeMode) {
                Screens(app, themeMode) {
                    themeMode = it
                    prefs.edit { putString(THEME_KEY, it.name) }
                }
            }
        }
    }
}

/** The theme picked in the app; the phone's until one is. */
fun savedThemeMode(context: Context): ThemeMode {
    val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(THEME_KEY, null)
    return ThemeMode.entries.find { it.name == saved } ?: ThemeMode.System
}

/** The app's theme, with system bars that follow it rather than the phone's setting. The alarm screen uses it too. */
@Composable
fun ComponentActivity.AppTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val dark = themeMode.isDark()
    DisposableEffect(dark) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { dark },
        )
        onDispose {}
    }
    MediAppTheme(darkTheme = dark, content = content)
}

private enum class Tab(@StringRes val label: Int, @DrawableRes val selectedIcon: Int, @DrawableRes val icon: Int) {
    Today(R.string.tab_today, R.drawable.ic_house_fill, R.drawable.ic_house_bold),
    Calendar(R.string.tab_calendar, R.drawable.ic_calendar_fill, R.drawable.ic_calendar_bold),
    Medications(R.string.tab_medications, R.drawable.ic_pill_fill, R.drawable.ic_pill_bold),
    Profile(R.string.tab_profile, R.drawable.ic_user_fill, R.drawable.ic_user_bold),
}

/** The screens the app can show. The back stack is a plain list of these; the last one is on screen. */
@Serializable
data object HomeRoute : NavKey

/** Adds a medication when [id] is null, edits it otherwise. */
@Serializable
data class MedicationRoute(val id: String?) : NavKey

@Composable
private fun Screens(app: MediApp, themeMode: ThemeMode, onThemeModeChange: (ThemeMode) -> Unit) {
    // Kept across turning the phone and the app being stopped in the background.
    val backStack = rememberNavBackStack(HomeRoute)
    val dao = app.database.medicationDao()
    val doseEvents = app.database.doseEventDao()
    NavDisplay(
        backStack = backStack,
        entryProvider = entryProvider {
            entry<HomeRoute> {
                Home(app.profileId, themeMode, onThemeModeChange, dao, doseEvents) { id -> backStack.add(MedicationRoute(id)) }
            }
            entry<MedicationRoute> { route ->
                MedicationEditScreen(dao, doseEvents, app.profileId, route.id) { backStack.removeLastOrNull() }
            }
        },
    )
}

// Tabs switch on a single state value: they are not screens stacked on each other, so they stay out of the back stack.
@Composable
private fun Home(
    profileId: String,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dao: MedicationDao,
    doseEvents: DoseEventDao,
    onOpenMedication: (String?) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    val snackbar = remember { SnackbarHostState() }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = { tab = t },
                        icon = { Icon(painterResource(if (t == tab) t.selectedIcon else t.icon), contentDescription = null) },
                        label = { Text(stringResource(t.label)) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == Tab.Medications) {
                ExtendedFloatingActionButton(
                    onClick = { onOpenMedication(null) },
                    icon = { Icon(painterResource(R.drawable.ic_plus_bold), contentDescription = null) },
                    text = { Text(stringResource(R.string.add_medication)) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 24.dp)) {
            // Today puts its title under the date.
            if (tab != Tab.Today) Text(stringResource(tab.label), style = MaterialTheme.typography.headlineMedium)
            when (tab) {
                Tab.Today -> TodayScreen(dao, doseEvents, snackbar)
                Tab.Calendar -> CalendarScreen(profileId, dao, doseEvents, snackbar)
                Tab.Profile -> Column(Modifier.padding(top = 24.dp)) { ProfileScreen(themeMode, onThemeModeChange) }
                Tab.Medications -> MedicationsScreen(dao, snackbar, onOpenMedication)
            }
        }
    }
}

package app.mediapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import app.mediapp.account.AccountFormScreen
import app.mediapp.account.AccountState
import app.mediapp.appointments.AppointmentDao
import app.mediapp.appointments.AppointmentEditScreen
import app.mediapp.appointments.AppointmentsScreen
import app.mediapp.calendar.CalendarScreen
import app.mediapp.doses.DoseEventDao
import app.mediapp.medications.MedicationDao
import app.mediapp.medications.MedicationEditScreen
import app.mediapp.medications.MedicationsScreen
import app.mediapp.profile.ProfileScreen
import app.mediapp.today.TodayScreen
import app.mediapp.ui.AddButton
import app.mediapp.ui.theme.MediAppTheme
import app.mediapp.ui.theme.ThemeMode
import app.mediapp.ui.theme.isDark
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

private const val THEME_KEY = "theme_mode"

// enableEdgeToEdge's defaults, applied by the in-app theme instead of the system one.
private val LightScrim = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    // Turkish only, so pickers stay Turkish on phones set to another language.
    override fun attachBaseContext(newBase: Context) {
        val turkish = Configuration(newBase.resources.configuration).apply { setLocale(Locale.forLanguageTag("tr")) }
        super.attachBaseContext(newBase.createConfigurationContext(turkish))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MediApp
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val saved = savedThemeMode(this)
        // Debug builds reach the Mac's API over the home network, which Android 17 allows only with this permission.
        if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= 37) {
            val localNetwork = Manifest.permission.ACCESS_LOCAL_NETWORK
            if (checkSelfPermission(localNetwork) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(localNetwork), 0)
        }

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

    override fun onStart() {
        super.onStart()
        (application as MediApp).sync.request()
    }
}

fun savedThemeMode(context: Context): ThemeMode {
    val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(THEME_KEY, null)
    return ThemeMode.entries.find { it.name == saved } ?: ThemeMode.System
}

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

@Serializable
data object HomeRoute : NavKey

// null id adds a new medication.
@Serializable
data class MedicationRoute(val id: String?) : NavKey

@Serializable
data object AppointmentsRoute : NavKey

// null id adds a new appointment, on the date if there is one.
@Serializable
data class AppointmentRoute(val id: String?, val date: String? = null) : NavKey

@Serializable
data class AccountRoute(val register: Boolean) : NavKey

@Composable
private fun Screens(app: MediApp, themeMode: ThemeMode, onThemeModeChange: (ThemeMode) -> Unit) {
    // Survives rotation and process death.
    val backStack = rememberNavBackStack(HomeRoute)
    val dao = app.database.medicationDao()
    val doseEvents = app.database.doseEventDao()
    val appointments = app.database.appointmentDao()
    val account by app.account.state.collectAsState()
    NavDisplay(
        backStack = backStack,
        entryProvider = entryProvider {
            entry<HomeRoute> {
                Home(
                    app.profileId, themeMode, onThemeModeChange, dao, doseEvents, appointments,
                    onOpenMedication = { id -> backStack.add(MedicationRoute(id)) },
                    onAddAppointment = { date -> backStack.add(AppointmentRoute(id = null, date.toString())) },
                    onOpenAppointment = { id -> backStack.add(AppointmentRoute(id)) },
                    onAllAppointments = { backStack.add(AppointmentsRoute) },
                    account = account,
                    onRegister = { backStack.add(AccountRoute(register = true)) },
                    onSignIn = { backStack.add(AccountRoute(register = false)) },
                    // The app's scope, so leaving the screen doesn't stop the last push.
                    onSignOut = { app.scope.launch { app.sync.signOut() } },
                )
            }
            entry<MedicationRoute> { route ->
                MedicationEditScreen(dao, doseEvents, app.profileId, route.id) { backStack.removeLastOrNull() }
            }
            entry<AppointmentsRoute> {
                AppointmentsScreen(
                    appointments,
                    onBack = { backStack.removeLastOrNull() },
                    onAdd = { backStack.add(AppointmentRoute(id = null)) },
                    onOpen = { id -> backStack.add(AppointmentRoute(id)) },
                )
            }
            entry<AppointmentRoute> { route ->
                AppointmentEditScreen(appointments, app.profileId, route.id, route.date?.let(LocalDate::parse)) { backStack.removeLastOrNull() }
            }
            entry<AccountRoute> { route ->
                AccountFormScreen(app, route.register) { backStack.removeLastOrNull() }
            }
        },
    )
}

// Tabs are a state value, not back stack entries.
@Composable
private fun Home(
    profileId: String,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dao: MedicationDao,
    doseEvents: DoseEventDao,
    appointments: AppointmentDao,
    onOpenMedication: (String?) -> Unit,
    onAddAppointment: (LocalDate) -> Unit,
    onOpenAppointment: (String) -> Unit,
    onAllAppointments: () -> Unit,
    account: AccountState,
    onRegister: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    // The calendar's picked day, here so the add button can use it; null means today.
    var calendarDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    // Keeps each tab's month, open archive and scroll while another tab is shown.
    val tabStates = rememberSaveableStateHolder()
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
            when (tab) {
                Tab.Calendar -> AddButton(R.string.add_appointment) { onAddAppointment(calendarDay ?: LocalDate.now()) }
                Tab.Medications -> AddButton(R.string.add_medication) { onOpenMedication(null) }
                Tab.Today, Tab.Profile -> {}
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 24.dp)) {
            // Today puts its title under the date.
            if (tab != Tab.Today) Text(stringResource(tab.label), style = MaterialTheme.typography.headlineMedium)
            tabStates.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.Today -> TodayScreen(dao, doseEvents, appointments, snackbar, onOpenAppointment, onAllAppointments)
                    Tab.Calendar -> CalendarScreen(
                        profileId, dao, doseEvents, appointments, snackbar, calendarDay,
                        onSelect = { calendarDay = it }, onOpenAppointment,
                    )
                    Tab.Profile -> Column(Modifier.padding(top = 24.dp)) {
                        ProfileScreen(themeMode, onThemeModeChange, account, onRegister, onSignIn, onSignOut)
                    }
                    Tab.Medications -> MedicationsScreen(dao, snackbar, onOpenMedication)
                }
            }
        }
    }
}

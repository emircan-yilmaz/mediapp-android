package app.mediapp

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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.mediapp.profile.ProfileScreen
import app.mediapp.ui.theme.MediAppTheme
import app.mediapp.ui.theme.ThemeMode
import app.mediapp.ui.theme.isDark

private const val THEME_KEY = "theme_mode"

// enableEdgeToEdge's own defaults. The theme can be picked in the app, so the system bars get them
// again based on that choice instead of the phone's setting.
private val LightScrim = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val saved = ThemeMode.entries.find { it.name == prefs.getString(THEME_KEY, null) } ?: ThemeMode.System

        setContent {
            var themeMode by remember { mutableStateOf(saved) }
            val dark = themeMode.isDark()
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { dark },
                )
                onDispose {}
            }
            MediAppTheme(darkTheme = dark) {
                App(themeMode) {
                    themeMode = it
                    prefs.edit { putString(THEME_KEY, it.name) }
                }
            }
        }
    }
}

private enum class Tab(@StringRes val label: Int, @DrawableRes val selectedIcon: Int, @DrawableRes val icon: Int) {
    Today(R.string.tab_today, R.drawable.ic_house_fill, R.drawable.ic_house_bold),
    Calendar(R.string.tab_calendar, R.drawable.ic_calendar_fill, R.drawable.ic_calendar_bold),
    Medications(R.string.tab_medications, R.drawable.ic_pill_fill, R.drawable.ic_pill_bold),
    Profile(R.string.tab_profile, R.drawable.ic_user_fill, R.drawable.ic_user_bold),
}

// shortcut: tabs switch on a single state value, no Navigation library; add it once screens link to each other (medication details).
@Composable
private fun App(themeMode: ThemeMode, onThemeModeChange: (ThemeMode) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    Scaffold(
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
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 24.dp)) {
            Text(stringResource(tab.label), style = MaterialTheme.typography.headlineMedium)
            if (tab == Tab.Profile) {
                Column(Modifier.padding(top = 24.dp)) { ProfileScreen(themeMode, onThemeModeChange) }
            } else {
                Text(
                    stringResource(R.string.not_ready),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Preview(name = "Açık")
@Preview(name = "Koyu", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AppPreview() {
    MediAppTheme { App(ThemeMode.System) {} }
}

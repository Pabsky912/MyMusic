package app.mymusic

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Brightness(val label: Int) { PHONE(R.string.brightness_phone), LIGHT(R.string.brightness_light), DARK(R.string.brightness_dark) }

/** Remembers whether you want Harmony light, dark or the same as the phone. */
class Appearance(private val context: Context) {
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val _brightness = MutableStateFlow(Brightness.entries.firstOrNull { it.name == prefs.getString("brightness", null) } ?: Brightness.PHONE)
    val brightness = _brightness.asStateFlow()

    fun choose(brightness: Brightness) {
        prefs.edit { putString("brightness", brightness.name) }
        _brightness.value = brightness
        // So the empty screen Android shows while Harmony starts matches too.
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (brightness) {
                Brightness.PHONE -> UiModeManager.MODE_NIGHT_AUTO
                Brightness.LIGHT -> UiModeManager.MODE_NIGHT_NO
                Brightness.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }
}

@Composable
fun isDark(): Boolean {
    val brightness by (LocalContext.current.applicationContext as HarmonyApp).appearance.brightness.collectAsStateWithLifecycle()
    return when (brightness) {
        Brightness.PHONE -> isSystemInDarkTheme()
        Brightness.LIGHT -> false
        Brightness.DARK -> true
    }
}

@Composable
fun BrightnessButton() {
    val appearance = (LocalContext.current.applicationContext as HarmonyApp).appearance
    val now by appearance.brightness.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_brightness), stringResource(R.string.brightness)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Brightness.entries.forEach {
                DropdownMenuItem(text = { Text(stringResource(it.label)) }, leadingIcon = { RadioButton(now == it, onClick = null) }, onClick = {
                    open = false
                    appearance.choose(it)
                })
            }
        }
    }
}

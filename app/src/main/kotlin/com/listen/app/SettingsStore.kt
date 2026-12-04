package com.listen.app

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.listen.domain.Brightness
import com.listen.domain.SchemeId
import com.listen.domain.ThemeChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

class SettingsStore(context: Context, scope: CoroutineScope) {
    private val store = context.applicationContext.settingsDataStore

    /** Null until the first read, so the first frame already uses the saved theme. */
    val theme: StateFlow<ThemeChoice?> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            ThemeChoice(
                scheme = SchemeId.entries.firstOrNull { it.name == prefs[SCHEME] } ?: SchemeId.Classic,
                brightness = Brightness.entries.firstOrNull { it.name == prefs[BRIGHTNESS] } ?: Brightness.System,
            )
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun setTheme(choice: ThemeChoice) {
        store.edit {
            it[SCHEME] = choice.scheme.name
            it[BRIGHTNESS] = choice.brightness.name
        }
    }

    private companion object {
        val SCHEME = stringPreferencesKey("theme_scheme")
        val BRIGHTNESS = stringPreferencesKey("theme_brightness")
    }
}

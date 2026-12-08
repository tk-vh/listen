package com.listen.app

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.listen.domain.Brightness
import com.listen.domain.SchemeId
import com.listen.domain.SortKey
import com.listen.domain.ThemeChoice
import com.listen.domain.TrackSort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Theme and sort arrive together, so the first frame never shows a default sort. */
data class StoredSettings(val theme: ThemeChoice, val sort: TrackSort)

class SettingsStore(context: Context, scope: CoroutineScope) {
    private val store = context.applicationContext.settingsDataStore

    private val data = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    /** Null until the first read, so the first frame already uses the saved theme and sort. */
    val settings: StateFlow<StoredSettings?> = data
        .map { prefs ->
            StoredSettings(
                theme = ThemeChoice(
                    scheme = SchemeId.entries.firstOrNull { it.name == prefs[SCHEME] } ?: SchemeId.Classic,
                    brightness = Brightness.entries.firstOrNull { it.name == prefs[BRIGHTNESS] } ?: Brightness.System,
                ),
                sort = TrackSort(
                    key = SortKey.entries.firstOrNull { it.name == prefs[SORT_KEY] } ?: SortKey.Title,
                    descending = prefs[SORT_DESCENDING] ?: false,
                ),
            )
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    val theme: StateFlow<ThemeChoice?> = settings
        .map { it?.theme }
        .stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun setTheme(choice: ThemeChoice) {
        store.edit {
            it[SCHEME] = choice.scheme.name
            it[BRIGHTNESS] = choice.brightness.name
        }
    }

    suspend fun setSort(sort: TrackSort) {
        store.edit {
            it[SORT_KEY] = sort.key.name
            it[SORT_DESCENDING] = sort.descending
        }
    }

    private companion object {
        val SCHEME = stringPreferencesKey("theme_scheme")
        val BRIGHTNESS = stringPreferencesKey("theme_brightness")
        val SORT_KEY = stringPreferencesKey("sort_key")
        val SORT_DESCENDING = booleanPreferencesKey("sort_descending")
    }
}

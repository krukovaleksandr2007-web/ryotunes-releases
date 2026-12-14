/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.settings

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import org.spotube.spotube.core.db.Database
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import org.spotube.spotube.modules.lyrics.applyLocalLyricsEdit

/** Narrow read-only view over the current [UserSettings], for consumers (like
 * [org.spotube.spotube.core.server.StreamingUrlRepository]) that only need to read the
 * user's streaming preferences without depending on the full [SettingsRepository]. */
interface UserSettingsSource {
    val loadedSettings: Flow<UserSettings> get() = userSettings
    val userSettings: StateFlow<UserSettings>
}

/** [UserSettingsSource] that can also save, for consumers that update a setting or two. */
interface UserSettingsStore : UserSettingsSource {
    suspend fun updateSettings(newSettings: UserSettings)
}

class SettingsRepository(private val database: Database) : UserSettingsStore {
    companion object {
        private val SETTINGS_KEY = stringPreferencesKey("user_settings")
        private val LOCAL_LYRICS_KEY = stringPreferencesKey("device_local_lyrics_v1")

        /**
         * Lenient so settings written by older builds (which stored `accentColor` /
         * `surfaceTheme` instead of the Millennium `palette`) still decode, and so a
         * missing field falls back to its default.
         */
        private val settingsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val diskSettings: StateFlow<UserSettings?> = database.settingsDataStore.data.map { it[SETTINGS_KEY] }.distinctUntilChanged().map { json ->
        if (json != null) {
            try { settingsJson.decodeFromString<UserSettings>(json) } catch (_: kotlinx.serialization.SerializationException) { UserSettings() }
        } else {
            UserSettings() // Default value
        }
    }.stateIn(
        scope,
        started = SharingStarted.Eagerly,
        initialValue = null
    )

    override val loadedSettings: Flow<UserSettings> = diskSettings.filterNotNull()
    override val userSettings: StateFlow<UserSettings> = loadedSettings.stateIn(scope, SharingStarted.Eagerly, UserSettings())

    override suspend fun updateSettings(newSettings: UserSettings) {
        database.settingsDataStore.edit { prefs ->
            prefs[SETTINGS_KEY] = settingsJson.encodeToString(newSettings)
        }
    }

    internal suspend fun editSettings(transform: (UserSettings) -> UserSettings) {
        database.settingsDataStore.edit { prefs ->
            val current = prefs[SETTINGS_KEY]?.let { settingsJson.decodeFromString<UserSettings>(it) }
                ?: UserSettings()
            prefs[SETTINGS_KEY] = settingsJson.encodeToString(transform(current))
        }
    }

    internal val localLyrics = database.settingsDataStore.data
        .map { preferences -> preferences[LOCAL_LYRICS_KEY] }
        .distinctUntilChanged()
        .map(::decodeLocalLyrics)

    private fun decodeLocalLyrics(value: String?): Map<String, String> =
        value?.let { runCatching { settingsJson.decodeFromString<Map<String, String>>(it) }.getOrNull() }
            ?: emptyMap()

    internal suspend fun saveLocalLyrics(key: String, text: String) {
        database.settingsDataStore.edit { preferences ->
            val old = decodeLocalLyrics(preferences[LOCAL_LYRICS_KEY])
            preferences[LOCAL_LYRICS_KEY] = settingsJson.encodeToString((old - key) + (key to text))
        }
    }

    internal suspend fun updateLocalLyrics(key: String, text: String): Boolean {
        var changed = false
        database.settingsDataStore.edit { preferences ->
            val old = decodeLocalLyrics(preferences[LOCAL_LYRICS_KEY])
            val updated = applyLocalLyricsEdit(old, key, text) ?: return@edit
            preferences[LOCAL_LYRICS_KEY] = settingsJson.encodeToString(updated)
            changed = true
        }
        return changed
    }

    suspend fun getCurrentSettings(): UserSettings {
        val preferences = database.settingsDataStore.data.first()
        val storedJson = preferences[SETTINGS_KEY] ?: return UserSettings()
        return settingsJson.decodeFromString<UserSettings>(storedJson)
    }
}

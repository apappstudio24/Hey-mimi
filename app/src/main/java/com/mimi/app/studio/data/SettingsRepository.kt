package com.mimi.app.studio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.mimiDataStore: DataStore<Preferences> by preferencesDataStore(name = "mimi_settings")

data class MimiSettings(
    val active: Boolean = false,
    val chipFileName: String = "",
    val chipUri: String = "",
    val sensitivity: String = "normal",
    val greetingText: String = "சொல்லுங்க பாஸ்",
    val voiceLanguage: String = "Tanglish",
    val ttsSpeed: Float = 1.0f,
    val onlineMode: Boolean = false,
    val handsFree: Boolean = false,
    val capsuleShown: Boolean = false,
    val capsuleShownOnLockScreen: Boolean = false,
    val capsulePositionReset: Boolean = false,
    val capsuleX: Int = Int.MIN_VALUE,
    val capsuleY: Int = Int.MIN_VALUE,
    val capsulePermissionHintShown: Boolean = false,
    val onboardingDone: Boolean = false,
    val pocoAutostartConfirmed: Boolean = false,
)

class SettingsRepository(context: Context) {
    private val dataStore = context.applicationContext.mimiDataStore

    private object Keys {
        val active = booleanPreferencesKey("active")
        val chipFileName = stringPreferencesKey("chip_file_name")
        val chipUri = stringPreferencesKey("chip_uri")
        val sensitivity = stringPreferencesKey("sensitivity")
        val greetingText = stringPreferencesKey("greeting_text")
        val voiceLanguage = stringPreferencesKey("voice_language")
        val ttsSpeed = floatPreferencesKey("tts_speed")
        val onlineMode = booleanPreferencesKey("online_mode")
        val handsFree = booleanPreferencesKey("hands_free")
        val capsuleShown = booleanPreferencesKey("capsule_shown")
        val capsuleShownOnLockScreen = booleanPreferencesKey("capsule_shown_on_lock_screen")
        val capsulePositionReset = booleanPreferencesKey("capsule_position_reset")
        val capsuleX = intPreferencesKey("capsule_x")
        val capsuleY = intPreferencesKey("capsule_y")
        val capsulePermissionHintShown = booleanPreferencesKey("capsule_permission_hint_shown")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val pocoAutostartConfirmed = booleanPreferencesKey("poco_autostart_confirmed")
    }

    val settings: Flow<MimiSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { preferences ->
            MimiSettings(
                active = preferences[Keys.active] ?: false,
                chipFileName = preferences[Keys.chipFileName] ?: "",
                chipUri = preferences[Keys.chipUri] ?: "",
                sensitivity = preferences[Keys.sensitivity] ?: "normal",
                greetingText = preferences[Keys.greetingText] ?: "சொல்லுங்க பாஸ்",
                voiceLanguage = preferences[Keys.voiceLanguage] ?: "Tanglish",
                ttsSpeed = preferences[Keys.ttsSpeed] ?: 1.0f,
                onlineMode = preferences[Keys.onlineMode] ?: false,
                handsFree = preferences[Keys.handsFree] ?: false,
                capsuleShown = preferences[Keys.capsuleShown] ?: false,
                capsuleShownOnLockScreen = preferences[Keys.capsuleShownOnLockScreen] ?: false,
                capsulePositionReset = preferences[Keys.capsulePositionReset] ?: false,
                capsuleX = preferences[Keys.capsuleX] ?: Int.MIN_VALUE,
                capsuleY = preferences[Keys.capsuleY] ?: Int.MIN_VALUE,
                capsulePermissionHintShown = preferences[Keys.capsulePermissionHintShown] ?: false,
                onboardingDone = preferences[Keys.onboardingDone] ?: false,
                pocoAutostartConfirmed = preferences[Keys.pocoAutostartConfirmed] ?: false,
            )
        }

    suspend fun setActive(value: Boolean) = dataStore.edit { it[Keys.active] = value }

    suspend fun setSensitivity(value: String) = dataStore.edit { it[Keys.sensitivity] = value }

    suspend fun setGreetingText(value: String) = dataStore.edit { it[Keys.greetingText] = value }

    suspend fun setVoiceLanguage(value: String) = dataStore.edit { it[Keys.voiceLanguage] = value }

    suspend fun setTtsSpeed(value: Float) = dataStore.edit { it[Keys.ttsSpeed] = value }

    suspend fun setOnlineMode(value: Boolean) = dataStore.edit { it[Keys.onlineMode] = value }

    suspend fun setHandsFree(value: Boolean) = dataStore.edit { it[Keys.handsFree] = value }

    suspend fun setCapsuleShown(value: Boolean) = dataStore.edit { it[Keys.capsuleShown] = value }

    suspend fun setCapsuleShownOnLockScreen(value: Boolean) =
        dataStore.edit { it[Keys.capsuleShownOnLockScreen] = value }

    suspend fun setCapsulePositionReset(value: Boolean) =
        dataStore.edit { it[Keys.capsulePositionReset] = value }

    suspend fun setCapsulePosition(x: Int, y: Int) = dataStore.edit {
        it[Keys.capsuleX] = x
        it[Keys.capsuleY] = y
    }

    suspend fun setCapsulePermissionHintShown(value: Boolean) =
        dataStore.edit { it[Keys.capsulePermissionHintShown] = value }

    suspend fun setOnboardingDone(value: Boolean) =
        dataStore.edit { it[Keys.onboardingDone] = value }

    suspend fun setPocoAutostartConfirmed(value: Boolean) =
        dataStore.edit { it[Keys.pocoAutostartConfirmed] = value }

    suspend fun setModel(fileName: String, uri: String) = dataStore.edit { preferences ->
        preferences[Keys.chipFileName] = fileName
        preferences[Keys.chipUri] = uri
    }

    suspend fun clearModel() = dataStore.edit { preferences ->
        preferences.remove(Keys.chipFileName)
        preferences.remove(Keys.chipUri)
    }

    suspend fun resetAll() = dataStore.edit { it.clear() }
}

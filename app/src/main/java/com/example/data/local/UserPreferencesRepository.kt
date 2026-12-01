package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.BufferProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "satlink_prefs")

data class AppSettings(
    val bufferProfile: BufferProfile = BufferProfile.ANTI_FREEZE,
    val autoReconnect: Boolean = true,
    val highPerfWifiLock: Boolean = true,
    val signalPollIntervalMs: Long = 450L,
    val signalBeeperEnabled: Boolean = false,
    val rooftopHighContrast: Boolean = false,
    val selectedCityName: String = "تهران",
    val selectedSatelliteId: String = "yahsat_52e",
    val lastReceiverId: Long = -1L,
    val lastStreamUrl: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val BUFFER_PROFILE = stringPreferencesKey("buffer_profile")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val HIGH_PERF_WIFI_LOCK = booleanPreferencesKey("high_perf_wifi_lock")
        val SIGNAL_POLL_MS = longPreferencesKey("signal_poll_ms")
        val SIGNAL_BEEPER = booleanPreferencesKey("signal_beeper")
        val ROOFTOP_MODE = booleanPreferencesKey("rooftop_mode")
        val SELECTED_CITY = stringPreferencesKey("selected_city")
        val SELECTED_SATELLITE = stringPreferencesKey("selected_satellite")
        val LAST_RECEIVER_ID = longPreferencesKey("last_receiver_id")
        val LAST_STREAM_URL = stringPreferencesKey("last_stream_url")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val profile = prefs[Keys.BUFFER_PROFILE]?.let {
            runCatching { BufferProfile.valueOf(it) }.getOrNull()
        } ?: BufferProfile.ANTI_FREEZE

        AppSettings(
            bufferProfile = profile,
            autoReconnect = prefs[Keys.AUTO_RECONNECT] ?: true,
            highPerfWifiLock = prefs[Keys.HIGH_PERF_WIFI_LOCK] ?: true,
            signalPollIntervalMs = prefs[Keys.SIGNAL_POLL_MS] ?: 450L,
            signalBeeperEnabled = prefs[Keys.SIGNAL_BEEPER] ?: false,
            rooftopHighContrast = prefs[Keys.ROOFTOP_MODE] ?: false,
            selectedCityName = prefs[Keys.SELECTED_CITY] ?: "تهران",
            selectedSatelliteId = prefs[Keys.SELECTED_SATELLITE] ?: "yahsat_52e",
            lastReceiverId = prefs[Keys.LAST_RECEIVER_ID] ?: -1L,
            lastStreamUrl = prefs[Keys.LAST_STREAM_URL] ?: ""
        )
    }

    suspend fun setBufferProfile(profile: BufferProfile) {
        context.dataStore.edit { it[Keys.BUFFER_PROFILE] = profile.name }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun setHighPerfWifiLock(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIGH_PERF_WIFI_LOCK] = enabled }
    }

    suspend fun setSignalPollIntervalMs(intervalMs: Long) {
        context.dataStore.edit { it[Keys.SIGNAL_POLL_MS] = intervalMs }
    }

    suspend fun setSignalBeeperEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SIGNAL_BEEPER] = enabled }
    }

    suspend fun setRooftopHighContrast(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ROOFTOP_MODE] = enabled }
    }

    suspend fun setSelectedCity(cityName: String) {
        context.dataStore.edit { it[Keys.SELECTED_CITY] = cityName }
    }

    suspend fun setSelectedSatellite(satId: String) {
        context.dataStore.edit { it[Keys.SELECTED_SATELLITE] = satId }
    }

    suspend fun setLastReceiverId(id: Long) {
        context.dataStore.edit { it[Keys.LAST_RECEIVER_ID] = id }
    }

    suspend fun setLastStreamUrl(url: String) {
        context.dataStore.edit { it[Keys.LAST_STREAM_URL] = url }
    }
}

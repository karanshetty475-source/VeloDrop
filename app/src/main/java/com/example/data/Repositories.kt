package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.storage.DeviceNameHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.alterSendDataStore by preferencesDataStore(name = "altersend_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val AVATAR_ID = intPreferencesKey("avatar_id")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTO_ACCEPT_TRUSTED = booleanPreferencesKey("auto_accept_trusted")
        val DOWNLOAD_TREE_URI = stringPreferencesKey("download_tree_uri")
        val DOWNLOAD_FOLDER_LABEL = stringPreferencesKey("download_folder_label")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val CHUNK_SIZE_KB = intPreferencesKey("chunk_size_kb")
    }

    private fun defaultDeviceName(): String = DeviceNameHelper.getSystemDeviceName(context)

    val preferencesFlow: Flow<AppPreferences> = context.alterSendDataStore.data.map { prefs ->
        val rawTheme = prefs[Keys.THEME_MODE] ?: ThemeMode.LIGHT.name
        val theme = runCatching { ThemeMode.valueOf(rawTheme) }.getOrDefault(ThemeMode.LIGHT)
        AppPreferences(
            deviceName = prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() } ?: defaultDeviceName(),
            avatarId = prefs[Keys.AVATAR_ID] ?: 0,
            themeMode = theme,
            autoAcceptTrustedOnly = prefs[Keys.AUTO_ACCEPT_TRUSTED] ?: false,
            downloadTreeUri = prefs[Keys.DOWNLOAD_TREE_URI],
            downloadFolderLabel = prefs[Keys.DOWNLOAD_FOLDER_LABEL] ?: "VeloDrop / Received",
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            chunkSizeKb = (prefs[Keys.CHUNK_SIZE_KB] ?: 64).coerceIn(16, 256),
        )
    }

    suspend fun setDeviceName(name: String) {
        val sanitized = DeviceNameHelper.sanitize(name) ?: return
        context.alterSendDataStore.edit { it[Keys.DEVICE_NAME] = sanitized }
    }

    suspend fun resetDeviceNameToSystem() {
        context.alterSendDataStore.edit { it.remove(Keys.DEVICE_NAME) }
    }

    suspend fun setAvatarId(id: Int) {
        context.alterSendDataStore.edit { it[Keys.AVATAR_ID] = id.coerceIn(0, 5) }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.alterSendDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAutoAcceptTrustedOnly(enabled: Boolean) {
        context.alterSendDataStore.edit { it[Keys.AUTO_ACCEPT_TRUSTED] = enabled }
    }

    suspend fun setDownloadLocation(uri: String?, label: String) {
        context.alterSendDataStore.edit { prefs ->
            if (uri == null) {
                prefs.remove(Keys.DOWNLOAD_TREE_URI)
            } else {
                prefs[Keys.DOWNLOAD_TREE_URI] = uri
            }
            prefs[Keys.DOWNLOAD_FOLDER_LABEL] = label.ifBlank { "VeloDrop / Received" }
        }
    }

    suspend fun setOnboardingCompleted(done: Boolean) {
        context.alterSendDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = done }
    }

    suspend fun setChunkSizeKb(kb: Int) {
        context.alterSendDataStore.edit { it[Keys.CHUNK_SIZE_KB] = kb.coerceIn(16, 256) }
    }
}

class AlterSendRepository(
    private val historyDao: TransferHistoryDao,
    private val trustedDao: TrustedDeviceDao,
) {
    val allHistory: Flow<List<TransferRecordEntity>> = historyDao.observeAll()
    val recentHistory: Flow<List<TransferRecordEntity>> = historyDao.observeRecent(5)
    val trustedDevices: Flow<List<TrustedDeviceEntity>> = trustedDao.observeAll()

    suspend fun recordTransfer(record: TransferRecordEntity): Long = historyDao.insert(record)
    suspend fun deleteHistoryItem(id: Long) = historyDao.deleteById(id)
    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun isDeviceTrusted(fingerprint: String): Boolean = trustedDao.isTrusted(fingerprint)
    suspend fun trustDevice(device: TrustedDeviceEntity) = trustedDao.upsert(device)
    suspend fun removeTrustedDevice(fingerprint: String) = trustedDao.delete(fingerprint)
}

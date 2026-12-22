package com.example.core.storage

import android.content.Context
import android.os.Build
import android.provider.Settings

/**
 * Resolves the user's real Android device name (e.g. "Karan's Galaxy S24", "Pixel 8 Pro")
 * without requiring Bluetooth or phone-state permissions.
 */
object DeviceNameHelper {

    fun getSystemDeviceName(context: Context): String {
        val resolver = context.contentResolver

        // 1. User-configured Android system device name (API 25+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            val globalName = runCatching {
                Settings.Global.getString(resolver, Settings.Global.DEVICE_NAME)
            }.getOrNull()
            sanitize(globalName)?.let { return it }
        }

        // 2. OEM/legacy Bluetooth friendly name stored in Settings.Secure (no permission required)
        val secureBtName = runCatching {
            Settings.Secure.getString(resolver, "bluetooth_name")
        }.getOrNull()
        sanitize(secureBtName)?.let { return it }

        // 3. Clean formatted hardware manufacturer + model fallback
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty().replace('_', ' ')
        val hardwareName = when {
            model.isNotEmpty() && manufacturer.isNotEmpty() &&
                model.startsWith(manufacturer, ignoreCase = true) -> model
            manufacturer.isNotEmpty() && model.isNotEmpty() ->
                "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
            model.isNotEmpty() -> model
            manufacturer.isNotEmpty() -> manufacturer.replaceFirstChar { it.uppercase() }
            else -> "Android Phone"
        }
        return sanitize(hardwareName) ?: "Android Phone"
    }

    fun sanitize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(Regex("[\\r\\n\\t\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(28)
        return cleaned.ifBlank { null }
    }
}

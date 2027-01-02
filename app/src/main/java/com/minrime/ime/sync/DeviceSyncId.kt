package com.minrime.ime.sync

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.minrime.ime.rime.UserDictSyncManager
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Generates a readable, collision-resistant, zero-permission device folder name for multi-device
 * GitHub Private Repo sync (e.g. "pixel-9-pro-a3f9c1").
 */
object DeviceSyncId {

    private const val MAX_MODEL_LEN = 20
    private const val SHORT_ID_LEN = 6
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

    @SuppressLint("HardwareIds")
    fun generateForDevice(context: Context, userDir: File): String {
        val model = Build.MODEL.orEmpty()
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val rawId = androidId
            .ifBlank { UserDictSyncManager.readInstallationId(userDir).orEmpty() }
            .ifBlank { UUID.randomUUID().toString() }
        return buildDeviceDirName(model, rawId)
    }

    internal fun buildDeviceDirName(model: String, rawId: String): String {
        val cleanModel = model
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_REGEX, "-")
            .trim('-')
            .take(MAX_MODEL_LEN)
            .trimEnd('-')
            .ifEmpty { "android" }

        val hexOnly = rawId
            .lowercase(Locale.ROOT)
            .filter { it in 'a'..'z' || it in '0'..'9' }
        val shortId = if (hexOnly.length >= SHORT_ID_LEN) {
            hexOnly.take(SHORT_ID_LEN)
        } else {
            (hexOnly + UUID.randomUUID().toString().replace("-", "")).take(SHORT_ID_LEN)
        }
        return "$cleanModel-$shortId"
    }
}

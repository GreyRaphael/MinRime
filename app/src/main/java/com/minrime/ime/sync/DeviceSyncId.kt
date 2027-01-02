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
 * GitHub Private Repo sync (prefers Settings.Global.DEVICE_NAME, e.g. "xiaomi-13-a3f9c1").
 */
object DeviceSyncId {

    private const val MAX_NAME_LEN = 24
    private const val SHORT_ID_LEN = 6
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val VALID_DIR_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,39}$")

    @SuppressLint("HardwareIds")
    fun generateForDevice(context: Context, userDir: File): String {
        val deviceName = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull().orEmpty()
        val model = Build.MODEL.orEmpty()
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val rawId = androidId
            .ifBlank { UserDictSyncManager.readInstallationId(userDir).orEmpty() }
            .ifBlank { UUID.randomUUID().toString() }
        return buildDeviceDirName(deviceName = deviceName, fallbackModel = model, rawId = rawId)
    }

    internal fun buildDeviceDirName(
        deviceName: String,
        fallbackModel: String,
        rawId: String,
    ): String {
        val preferred = slugify(deviceName).takeIf { slug -> slug.any { it in 'a'..'z' } }
        val base = preferred
            ?: slugify(fallbackModel).ifEmpty { "android" }

        val hexOnly = rawId
            .lowercase(Locale.ROOT)
            .filter { it in 'a'..'z' || it in '0'..'9' }
        val shortId = if (hexOnly.length >= SHORT_ID_LEN) {
            hexOnly.take(SHORT_ID_LEN)
        } else {
            (hexOnly + UUID.randomUUID().toString().replace("-", "")).take(SHORT_ID_LEN)
        }
        return "$base-$shortId"
    }

    fun normalizeCustomDirName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
        return if (VALID_DIR_REGEX.matches(trimmed)) trimmed else null
    }

    private fun slugify(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(NON_ALNUM_REGEX, "-")
            .trim('-')
            .take(MAX_NAME_LEN)
            .trimEnd('-')
}

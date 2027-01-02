package com.minrime.ime.rime

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class UserDictSyncSummary(
    val dictNames: List<String>,
    val appPrefsJson: String? = null,
) {
    val count: Int get() = dictNames.size
    val hasAppPrefs: Boolean get() = !appPrefsJson.isNullOrBlank()
}

data class StagedBackup(
    val snapshots: List<File>,
    val appPrefsJson: String? = null,
)

/**
 * Pure JVM helper for native librime user dictionary backup/sync (.userdb.txt & .zip),
 * plus optional MinRime portable app preferences (`minrime-prefs.json`) for local backups.
 * Works uniformly across all Rime schemas (Wanxiang, rime-ice, rime-frost, etc.) and desktop
 * Rime sync exports without requiring any storage permissions (SAF stream-based).
 */
object UserDictSyncManager {

    const val APP_PREFS_ENTRY_NAME = "minrime-prefs.json"
    private const val SNAPSHOT_SUFFIX = ".userdb.txt"
    private const val MAX_PREFS_JSON_BYTES = 1024 * 1024
    private val INSTALLATION_ID_REGEX = Regex("""^\s*installation_id\s*:\s*["']?([^"'\s#]+)["']?""")
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    fun defaultBackupFileName(date: LocalDate = LocalDate.now()): String =
        "minrime-backup-${date.format(DateTimeFormatter.BASIC_ISO_DATE)}.zip"

    internal fun readInstallationId(userDir: File): String? {
        val file = File(userDir, "installation.yaml")
        if (!file.isFile) return null
        return runCatching {
            file.readLines(Charsets.UTF_8).firstNotNullOfOrNull { line ->
                INSTALLATION_ID_REGEX.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    /**
     * Locates exported `*.userdb.txt` snapshots produced by `RimeSyncUserData()`.
     * Prefers `<userDir>/sync/<installation_id>/`; falls back to newest snapshots across sync subdirs.
     */
    fun findSyncedUserDictFiles(userDir: File): List<File> {
        val syncRoot = File(userDir, "sync")
        if (!syncRoot.isDirectory) return emptyList()

        val installId = readInstallationId(userDir)
        if (!installId.isNullOrBlank()) {
            val activeDir = File(syncRoot, installId)
            val activeFiles = activeDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(SNAPSHOT_SUFFIX, ignoreCase = true) && it.length() > 0L }
                ?.sortedBy { it.name }
                .orEmpty()
            if (activeFiles.isNotEmpty()) return activeFiles
        }

        // Fallback: pick newest snapshot per dict filename across all sync subdirs.
        val newestByName = LinkedHashMap<String, File>()
        syncRoot.walkTopDown()
            .filter { it.isFile && it.name.endsWith(SNAPSHOT_SUFFIX, ignoreCase = true) && it.length() > 0L }
            .forEach { file ->
                val existing = newestByName[file.name]
                if (existing == null || file.lastModified() > existing.lastModified()) {
                    newestByName[file.name] = file
                }
            }
        return newestByName.values.sortedBy { it.name }
    }

    fun writeUserDictZip(
        snapshotFiles: List<File>,
        outputStream: OutputStream,
        appPrefsJson: String? = null,
    ): UserDictSyncSummary {
        val includePrefs = !appPrefsJson.isNullOrBlank()
        require(snapshotFiles.isNotEmpty() || includePrefs) {
            "No user dictionary snapshots available to export"
        }
        val names = mutableListOf<String>()
        ZipOutputStream(outputStream.buffered()).use { zos ->
            for (file in snapshotFiles) {
                val entryName = file.name
                zos.putNextEntry(ZipEntry(entryName))
                file.inputStream().buffered().use { input ->
                    input.copyTo(zos)
                }
                zos.closeEntry()
                names += entryName.removeSuffix(SNAPSHOT_SUFFIX)
            }
            if (includePrefs) {
                zos.putNextEntry(ZipEntry(APP_PREFS_ENTRY_NAME))
                zos.write(appPrefsJson!!.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return UserDictSyncSummary(
            dictNames = names,
            appPrefsJson = if (includePrefs) appPrefsJson else null,
        )
    }

    /**
     * Extracts `*.userdb.txt` snapshots and optional `minrime-prefs.json` from either:
     * - A ZIP archive (MinRime local backup, GitHub sync archive, or desktop Rime `sync/` archive)
     * - A standalone plain-text `*.userdb.txt` file exported by Rime.
     */
    fun extractBackupToStaging(
        inputStream: InputStream,
        fileName: String,
        stagingDir: File,
        allowPrefsOnly: Boolean = false,
    ): StagedBackup {
        stagingDir.mkdirs()
        val buffered = BufferedInputStream(inputStream)
        val isZip = hasZipSignature(buffered)

        return if (isZip) {
            extractZipBackup(buffered, stagingDir, allowPrefsOnly)
        } else {
            StagedBackup(snapshots = extractPlainSnapshot(buffered, fileName, stagingDir))
        }
    }

    fun extractSnapshotsToStaging(
        inputStream: InputStream,
        fileName: String,
        stagingDir: File,
    ): List<File> = extractBackupToStaging(inputStream, fileName, stagingDir, allowPrefsOnly = false).snapshots

    private fun hasZipSignature(input: BufferedInputStream): Boolean {
        input.mark(ZIP_MAGIC.size)
        val header = ByteArray(ZIP_MAGIC.size)
        val read = input.read(header)
        input.reset()
        return read == ZIP_MAGIC.size && header.contentEquals(ZIP_MAGIC)
    }

    private fun extractZipBackup(
        input: InputStream,
        stagingDir: File,
        allowPrefsOnly: Boolean,
    ): StagedBackup {
        val canonicalRoot = stagingDir.canonicalFile
        val extracted = mutableListOf<File>()
        var prefsJson: String? = null
        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val rawName = entry.name.replace('\\', '/').trimStart('/')
                if (rawName.isBlank() || rawName.startsWith("__MACOSX/") || entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val baseName = rawName.substringAfterLast('/')
                if (baseName.startsWith(".")) {
                    zis.closeEntry()
                    continue
                }
                val outFile = File(canonicalRoot, rawName).canonicalFile
                if (!outFile.path.startsWith(canonicalRoot.path + File.separator)) {
                    throw SecurityException("Invalid ZIP entry path: $rawName")
                }

                when {
                    baseName.equals(APP_PREFS_ENTRY_NAME, ignoreCase = true) -> {
                        val bytes = readBytesBounded(zis, MAX_PREFS_JSON_BYTES)
                        if (bytes != null && bytes.isNotEmpty()) {
                            prefsJson = bytes.toString(Charsets.UTF_8)
                        }
                    }

                    baseName.endsWith(SNAPSHOT_SUFFIX, ignoreCase = true) -> {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out -> zis.copyTo(out) }
                        if (isValidRimeUserDictSnapshot(outFile)) {
                            extracted += outFile
                        } else {
                            outFile.delete()
                        }
                    }
                }
                zis.closeEntry()
            }
        }
        val hasPrefs = !prefsJson.isNullOrBlank()
        require(extracted.isNotEmpty() || (allowPrefsOnly && hasPrefs)) {
            "No valid Rime *.userdb.txt snapshot found in archive"
        }
        return StagedBackup(
            snapshots = extracted.sortedBy { it.path },
            appPrefsJson = prefsJson,
        )
    }

    private fun readBytesBounded(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun extractPlainSnapshot(
        input: InputStream,
        fileName: String,
        stagingDir: File,
    ): List<File> {
        val safeBase = File(fileName).name
            .takeIf { it.isNotBlank() && it != "." && it != ".." }
            ?: "imported$SNAPSHOT_SUFFIX"
        val finalName = if (safeBase.endsWith(SNAPSHOT_SUFFIX, ignoreCase = true)) {
            safeBase
        } else {
            "$safeBase$SNAPSHOT_SUFFIX"
        }
        val outFile = File(stagingDir, finalName)
        outFile.outputStream().use { out -> input.copyTo(out) }
        if (!isValidRimeUserDictSnapshot(outFile)) {
            outFile.delete()
            throw IllegalArgumentException("Selected file is not a valid Rime user dictionary snapshot")
        }
        return listOf(outFile)
    }

    internal fun isValidRimeUserDictSnapshot(file: File): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        return runCatching {
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                var sawRimeHeader = false
                repeat(20) {
                    val line = reader.readLine()?.trimStart('\uFEFF') ?: return@repeat
                    if (line.startsWith("# Rime user dictionary") ||
                        line.startsWith("#@/db_type\tuserdb") ||
                        line.startsWith("#@/db_name\t")
                    ) {
                        sawRimeHeader = true
                        return@use true
                    }
                }
                sawRimeHeader
            }
        }.getOrDefault(false)
    }

    internal fun extractDbName(snapshotFile: File): String {
        runCatching {
            snapshotFile.bufferedReader(Charsets.UTF_8).use { reader ->
                repeat(20) {
                    val line = reader.readLine()?.trimStart('\uFEFF') ?: return@repeat
                    if (line.startsWith("#@/db_name\t")) {
                        val name = line.removePrefix("#@/db_name\t").trim()
                        if (name.isNotBlank()) return name
                    }
                }
            }
        }
        return snapshotFile.name.removeSuffix(SNAPSHOT_SUFFIX)
    }
}

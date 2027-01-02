package com.minrime.ime.rime

import java.io.BufferedInputStream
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
) {
    val count: Int get() = dictNames.size
}

/**
 * Pure JVM helper for native librime user dictionary backup/sync (.userdb.txt & .zip).
 * Works uniformly across all Rime schemas (Wanxiang, rime-ice, rime-frost, etc.) and desktop
 * Rime sync exports without requiring any storage permissions (SAF stream-based).
 */
object UserDictSyncManager {

    private const val SNAPSHOT_SUFFIX = ".userdb.txt"
    private val INSTALLATION_ID_REGEX = Regex("""^\s*installation_id\s*:\s*["']?([^"'\s#]+)["']?""")
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    fun defaultBackupFileName(date: LocalDate = LocalDate.now()): String =
        "minrime-userdict-${date.format(DateTimeFormatter.BASIC_ISO_DATE)}.zip"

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
     * Prefers `<userDir>/sync/<installation_id>/`; falls back to newest snapshots across `<userDir>/sync/*/`.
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

    fun writeUserDictZip(snapshotFiles: List<File>, outputStream: OutputStream): UserDictSyncSummary {
        require(snapshotFiles.isNotEmpty()) { "No user dictionary snapshots available to export" }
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
        }
        return UserDictSyncSummary(dictNames = names)
    }

    /**
     * Extracts one or more `*.userdb.txt` snapshots from either:
     * - A ZIP archive (MinRime backup or desktop Rime `sync/` archive, even with multiple device subfolders)
     * - A standalone plain-text `*.userdb.txt` file exported by Rime.
     */
    fun extractSnapshotsToStaging(
        inputStream: InputStream,
        fileName: String,
        stagingDir: File,
    ): List<File> {
        stagingDir.mkdirs()
        val buffered = BufferedInputStream(inputStream)
        val isZip = hasZipSignature(buffered)

        return if (isZip) {
            extractZipSnapshots(buffered, stagingDir)
        } else {
            extractPlainSnapshot(buffered, fileName, stagingDir)
        }
    }

    private fun hasZipSignature(input: BufferedInputStream): Boolean {
        input.mark(ZIP_MAGIC.size)
        val header = ByteArray(ZIP_MAGIC.size)
        val read = input.read(header)
        input.reset()
        return read == ZIP_MAGIC.size && header.contentEquals(ZIP_MAGIC)
    }

    private fun extractZipSnapshots(input: InputStream, stagingDir: File): List<File> {
        val canonicalRoot = stagingDir.canonicalFile
        val extracted = mutableListOf<File>()
        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val rawName = entry.name.replace('\\', '/').trimStart('/')
                if (rawName.isBlank() || rawName.startsWith("__MACOSX/") || entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val baseName = rawName.substringAfterLast('/')
                if (!baseName.endsWith(SNAPSHOT_SUFFIX, ignoreCase = true) || baseName.startsWith(".")) {
                    zis.closeEntry()
                    continue
                }
                val outFile = File(canonicalRoot, rawName).canonicalFile
                if (!outFile.path.startsWith(canonicalRoot.path + File.separator)) {
                    throw SecurityException("Invalid ZIP entry path: $rawName")
                }
                outFile.parentFile?.mkdirs()
                outFile.outputStream().use { out -> zis.copyTo(out) }
                if (isValidRimeUserDictSnapshot(outFile)) {
                    extracted += outFile
                } else {
                    outFile.delete()
                }
                zis.closeEntry()
            }
        }
        require(extracted.isNotEmpty()) { "No valid Rime *.userdb.txt snapshot found in archive" }
        return extracted.sortedBy { it.path }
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

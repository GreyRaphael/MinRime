package com.minrime.ime.rime

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class CustomPhraseEntry(
    val word: String,
    val code: String,
    val weight: Int = 100,
)

/**
 * Manages user-added custom phrases (supporting both custom_phrase.dict.yaml for wanxiang
 * and custom_phrase.txt for rime-ice/rime-frost) and portable ZIP backup/restore of userdb sync files.
 */
object UserDictManager {

    fun resolveCustomPhraseFile(userDir: File): File {
        val wanxiangDict = File(userDir, "custom_phrase.dict.yaml")
        if (wanxiangDict.exists()) return wanxiangDict
        val txtDict = File(userDir, "custom_phrase.txt")
        if (txtDict.exists()) return txtDict
        return if (File(userDir, "wanxiang_lite.schema.yaml").exists() ||
            File(userDir, "wanxiang.schema.yaml").exists()
        ) {
            wanxiangDict
        } else {
            txtDict
        }
    }

    fun readCustomPhrases(userDir: File): List<CustomPhraseEntry> {
        val file = resolveCustomPhraseFile(userDir)
        if (!file.isFile) return emptyList()
        val isYamlDict = file.name.endsWith(".dict.yaml")
        var inBody = !isYamlDict
        val entries = mutableListOf<CustomPhraseEntry>()

        file.readLines(Charsets.UTF_8).forEach { raw ->
            val line = raw.trim()
            if (isYamlDict && !inBody) {
                if (line == "...") inBody = true
                return@forEach
            }
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val parts = line.split('\t')
            if (parts.size >= 2) {
                val word = parts[0].trim()
                val code = parts[1].trim()
                val weight = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 100
                if (word.isNotEmpty() && code.isNotEmpty()) {
                    entries += CustomPhraseEntry(word, code, weight)
                }
            }
        }
        return entries
    }

    fun addCustomPhrase(userDir: File, entry: CustomPhraseEntry) {
        userDir.mkdirs()
        val file = resolveCustomPhraseFile(userDir)
        val isYamlDict = file.name.endsWith(".dict.yaml")
        if (!file.exists()) {
            val header = if (isYamlDict) {
                """
                # Rime dictionary
                ---
                name: custom_phrase
                version: "1.0"
                sort: by_weight
                ...
                """.trimIndent() + "\n"
            } else {
                "# Rime custom phrase table\n# word\tcode\tweight\n"
            }
            file.writeText(header, Charsets.UTF_8)
        }
        val cleanWord = entry.word.replace("\t", " ").replace("\n", " ").trim()
        val cleanCode = entry.code.replace("\t", " ").replace("\n", " ").trim()
        if (cleanWord.isEmpty() || cleanCode.isEmpty()) return

        val existing = readCustomPhrases(userDir)
        if (existing.any { it.word == cleanWord && it.code == cleanCode }) return
        file.appendText("$cleanWord\t$cleanCode\t${entry.weight}\n", Charsets.UTF_8)
    }

    fun deleteCustomPhrase(userDir: File, target: CustomPhraseEntry) {
        val file = resolveCustomPhraseFile(userDir)
        if (!file.isFile) return
        val isYamlDict = file.name.endsWith(".dict.yaml")
        var inBody = !isYamlDict
        val keptLines = mutableListOf<String>()

        file.readLines(Charsets.UTF_8).forEach { raw ->
            val trimmed = raw.trim()
            if (isYamlDict && !inBody) {
                keptLines += raw
                if (trimmed == "...") inBody = true
                return@forEach
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                keptLines += raw
                return@forEach
            }
            val parts = trimmed.split('\t')
            val same = parts.size >= 2 &&
                parts[0].trim() == target.word &&
                parts[1].trim() == target.code
            if (!same) keptLines += raw
        }
        file.writeText(keptLines.joinToString("\n") + "\n", Charsets.UTF_8)
    }

    fun exportBackupZip(userDir: File, outputStream: OutputStream): Int {
        var count = 0
        ZipOutputStream(outputStream.buffered()).use { zos ->
            val filesToBackup = mutableListOf<Pair<String, File>>()

            listOf("custom_phrase.txt", "custom_phrase.dict.yaml", "installation.yaml").forEach { name ->
                val f = File(userDir, name)
                if (f.isFile) filesToBackup += name to f
            }

            val syncDir = File(userDir, "sync")
            if (syncDir.isDirectory) {
                syncDir.walkTopDown()
                    .filter { it.isFile && (it.name.endsWith(".userdb.txt") || it.name.endsWith(".yaml")) }
                    .forEach { f ->
                        val rel = f.relativeTo(userDir).path.replace('\\', '/')
                        filesToBackup += rel to f
                    }
            }

            for ((entryName, file) in filesToBackup) {
                zos.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
                count++
            }
        }
        return count
    }

    fun importBackupZip(userDir: File, inputStream: InputStream): Int {
        userDir.mkdirs()
        val canonicalUser = userDir.canonicalFile
        var restored = 0
        ZipInputStream(inputStream.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val rawName = entry.name.replace('\\', '/').trimStart('/')
                if (entry.isDirectory || rawName.isBlank()) {
                    zis.closeEntry()
                    continue
                }
                val allowed = rawName == "custom_phrase.txt" ||
                    rawName == "custom_phrase.dict.yaml" ||
                    rawName == "installation.yaml" ||
                    rawName.startsWith("sync/")
                if (!allowed) {
                    zis.closeEntry()
                    continue
                }
                val outFile = File(canonicalUser, rawName).canonicalFile
                if (!outFile.path.startsWith(canonicalUser.path + File.separator)) {
                    throw SecurityException("Invalid backup entry path: $rawName")
                }
                outFile.parentFile?.mkdirs()
                outFile.outputStream().use { out -> zis.copyTo(out) }
                restored++
                zis.closeEntry()
            }
        }
        return restored
    }
}

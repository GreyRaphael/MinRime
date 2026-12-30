package com.minrime.ime.rime

import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

data class DictImportResult(
    val schemaId: String,
    val extractedFiles: Int,
    val grammarModelName: String? = null,
)

/**
 * Imports community Rime release ZIPs (first-class support for rime-wanxiang-lite.zip,
 * plus rime-wanxiang-base, rime-ice, rime-frost, oh-my-rime) and standalone .gram files
 * while preserving user learning data (*.userdb, sync/, custom_phrase.*).
 */
object DictImporter {

    private val PREFERRED_FULL_PINYIN_SCHEMAS = listOf(
        "wanxiang_lite",
        "wanxiang",
        "rime_ice",
        "rime_frost",
        "rime_mint",
        "clover",
        "pinyin_simp",
        "luna_pinyin_simp",
        "luna_pinyin",
    )

    private val PREFERRED_ENGLISH_SCHEMAS = listOf(
        "wanxiang_english",
        "melt_eng",
        "easy_en",
    )

    private val AUXILIARY_SCHEMA_PATTERNS = listOf(
        "_reverse", "_english", "_t9", "_abbrev", "_mixedcode", "_phrase",
        "radical_", "stroke", "wubi", "double_pinyin", "melt_eng", "easy_en",
    )

    fun importGram(inputStream: InputStream, fileName: String, userDir: File): String {
        userDir.mkdirs()
        val safeName = File(fileName).name
        require(safeName.endsWith(".gram", ignoreCase = true)) { "Expected a .gram model file" }
        val target = File(userDir, safeName)
        target.outputStream().use { out -> inputStream.copyTo(out) }
        return safeName.removeSuffix(".gram")
    }

    fun importZip(
        inputStream: InputStream,
        userDir: File,
        fuzzy: FuzzyPinyinConfig = FuzzyPinyinConfig(),
        features: RimeFeatureOptions = RimeFeatureOptions(),
    ): DictImportResult {
        userDir.mkdirs()

        // Extract to a staging folder first so a broken ZIP never corrupts the live user directory.
        val staging = File(userDir.parentFile, "import_staging_${System.currentTimeMillis()}")
        if (staging.exists()) staging.deleteRecursively()
        staging.mkdirs()

        try {
            var count = 0
            val canonicalStaging = staging.canonicalFile
            ZipInputStream(inputStream.buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val rawName = entry.name.replace('\\', '/').trimStart('/')
                    if (rawName.isBlank() || rawName.startsWith("__MACOSX/")) {
                        zis.closeEntry()
                        continue
                    }
                    val outFile = File(canonicalStaging, rawName).canonicalFile
                    if (!outFile.path.startsWith(canonicalStaging.path + File.separator)) {
                        throw SecurityException("Invalid ZIP entry path: $rawName")
                    }
                    if (entry.isDirectory) {
                        if (!DictPruner.shouldSkipZipEntry(rawName)) {
                            outFile.mkdirs()
                        }
                    } else if (!DictPruner.shouldSkipZipEntry(rawName)) {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out -> zis.copyTo(out) }
                        count++
                    }
                    zis.closeEntry()
                }
            }

            if (count == 0) {
                throw IllegalArgumentException("ZIP archive is empty")
            }

            val payloadRoot = findSchemaRoot(staging)
                ?: throw IllegalArgumentException("No Rime schema (*.schema.yaml) found in ZIP")

            val schemaId = detectPrimaryFullPinyinSchema(payloadRoot)
                ?: throw IllegalArgumentException("No supported Pinyin schema found in ZIP")
            val englishSchemaId = detectEnglishSchema(payloadRoot)

            cleanOldSchemeFilesPreservingUserData(userDir)
            copyPreservingUserData(payloadRoot, userDir)

            val existingGram = userDir.listFiles()
                ?.firstOrNull { it.isFile && it.name.endsWith(".gram") }
                ?.nameWithoutExtension

            writeDefaultCustomYaml(userDir, schemaId, englishSchemaId)
            FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, schemaId, fuzzy, existingGram, features)
            DictPruner.pruneUnusedSchemasAndDicts(userDir, schemaId)

            return DictImportResult(
                schemaId = schemaId,
                extractedFiles = count,
                grammarModelName = existingGram,
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    /**
     * Strips single-folder wrappers (e.g. oh-my-rime-main/, rime-wanxiang-lite/) by locating
     * the shallowest directory that directly contains *.schema.yaml or default.yaml.
     */
    internal fun findSchemaRoot(dir: File): File? {
        val queue = ArrayDeque<File>()
        queue.add(dir)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val children = current.listFiles() ?: continue
            val hasSchema = children.any { it.isFile && it.name.endsWith(".schema.yaml") }
            if (hasSchema) return current
            children.filter { it.isDirectory && !it.name.startsWith(".") }
                .sortedBy { it.name }
                .forEach { queue.addLast(it) }
        }
        return null
    }

    internal fun detectPrimaryFullPinyinSchema(root: File): String? {
        val availableSchemas = root.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
            ?.map { it.name.removeSuffix(".schema.yaml") }
            ?.toSet()
            .orEmpty()

        if (availableSchemas.isEmpty()) return null

        // 1. Prefer well-known full-pinyin schemas in priority order (wanxiang_lite first).
        for (preferred in PREFERRED_FULL_PINYIN_SCHEMAS) {
            if (preferred in availableSchemas) return preferred
        }

        // 2. Check active entries in default.yaml if present.
        val defaultYaml = File(root, "default.yaml")
        if (defaultYaml.isFile) {
            val schemaRegex = Regex("^\\s*-\\s*schema:\\s*([A-Za-z0-9_\\-]+)")
            defaultYaml.readLines().forEach { line ->
                val trimmed = line.trimStart()
                if (!trimmed.startsWith("#")) {
                    val match = schemaRegex.find(line)
                    val id = match?.groupValues?.getOrNull(1)
                    if (id != null && id in availableSchemas) return id
                }
            }
        }

        // 3. Fallback to first non-auxiliary schema.
        return availableSchemas
            .sorted()
            .firstOrNull { id -> AUXILIARY_SCHEMA_PATTERNS.none { id.contains(it, ignoreCase = true) } }
            ?: availableSchemas.sorted().first()
    }

    internal fun detectEnglishSchema(root: File): String? {
        val availableSchemas = root.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
            ?.map { it.name.removeSuffix(".schema.yaml") }
            ?.toSet()
            .orEmpty()
        return PREFERRED_ENGLISH_SCHEMAS.firstOrNull { it in availableSchemas }
    }

    private fun isProtectedUserEntry(name: String): Boolean {
        return name.endsWith(".userdb") ||
            name == "sync" ||
            name == "installation.yaml" ||
            name == "user.yaml" ||
            name == "custom_phrase.txt" ||
            name == "custom_phrase.dict.yaml" ||
            name.endsWith(".gram")
    }

    private fun cleanOldSchemeFilesPreservingUserData(userDir: File) {
        userDir.listFiles()?.forEach { child ->
            if (!isProtectedUserEntry(child.name)) {
                child.deleteRecursively()
            }
        }
    }

    private fun copyPreservingUserData(srcDir: File, dstDir: File) {
        srcDir.listFiles()?.forEach { src ->
            val dst = File(dstDir, src.name)
            // Keep existing user custom phrase files if user already created/edited them.
            if (isProtectedUserEntry(src.name) && dst.exists()) {
                return@forEach
            }
            if (src.isDirectory) {
                dst.mkdirs()
                copyPreservingUserData(src, dst)
            } else {
                dst.parentFile?.mkdirs()
                src.copyTo(dst, overwrite = true)
            }
        }
    }

    fun writeDefaultCustomYaml(
        userDir: File,
        schemaId: String,
        englishSchemaId: String? = null,
    ) {
        val file = File(userDir, "default.custom.yaml")
        val content = buildString {
            appendLine("# Auto-managed by MinRime")
            appendLine("patch:")
            appendLine("  schema_list:")
            appendLine("    - schema: $schemaId")
            if (!englishSchemaId.isNullOrBlank() && englishSchemaId != schemaId) {
                appendLine("    - schema: $englishSchemaId")
            }
            appendLine("  menu/page_size: 9")
        }
        if (!file.isFile || file.readText(Charsets.UTF_8) != content) {
            file.writeText(content, Charsets.UTF_8)
        }
    }
}

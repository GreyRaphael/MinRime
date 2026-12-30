package com.minrime.ime.rime

import java.io.File

data class PruneStats(
    val deletedFiles: Int = 0,
    val freedBytes: Long = 0L,
)

/**
 * Keeps on-device Rime storage minimal without sacrificing reliability:
 * 1. Import-time pruning skips non-runtime junk (docs/images/desktop configs) and drops
 *    schemas + dictionaries unreachable from the selected 26-key Full Pinyin schema.
 * 2. Post-deploy auto-cleanup removes compiled source *.dict.yaml files once their
 *    binary artifacts (build/<dict>.table.bin & .reverse.bin) are verified on disk,
 *    while preserving custom_phrase.* and any .dict.yaml directly opened by Lua scripts.
 */
object DictPruner {

    private val SKIPPED_DIR_NAMES = setOf(
        ".git",
        ".github",
        ".ide",
        "__macosx",
        "build",
        "trash",
        "others",
        "preview",
        "tools",
        "scripts",
        "plum",
        "docs",
        "doc",
        "images",
        "img",
    )

    private val SKIPPED_EXACT_FILE_NAMES = setOf(
        "weasel.yaml",
        "weasel.custom.yaml",
        "squirrel.yaml",
        "squirrel.custom.yaml",
        "ibus_rime.yaml",
        "ibus_rime.custom.yaml",
        "fcitx.yaml",
        "fcitx5.yaml",
        "recipe.yaml",
        "recipe.toml",
        "license",
        "license.txt",
        "license.md",
        ".gitignore",
        ".gitattributes",
        ".cnb.yml",
        ".ds_store",
        "thumbs.db",
    )

    private val SKIPPED_EXTENSIONS = setOf(
        ".md",
        ".jpg",
        ".jpeg",
        ".png",
        ".gif",
        ".webp",
        ".svg",
        ".bmp",
        ".ico",
        ".pdf",
        ".zip",
        ".7z",
        ".tar",
        ".gz",
    )

    private val PROTECTED_DICT_NAMES = setOf(
        "custom_phrase",
    )

    private val LUA_DICT_REF_REGEX = Regex("""([A-Za-z0-9_./-]+\.dict\.yaml)""")
    private val INCLUDE_PATCH_REGEX = Regex("""^\s*(?:__include|__patch):\s*["']?([A-Za-z0-9_./-]+)""")
    private val DICTIONARY_KEY_REGEX = Regex("""^\s*dictionary:\s*([^\n#]+)""")
    private val PACKS_KEY_REGEX = Regex("""^\s*packs:\s*(.*)""")

    /**
     * Returns true if a normalized slash-separated ZIP entry path is non-runtime junk
     * (docs, images, desktop frontend configs, repo metadata, prebuilt build/ folder).
     */
    fun shouldSkipZipEntry(relativePath: String): Boolean {
        val normalized = relativePath.replace('\\', '/').trim('/')
        if (normalized.isEmpty()) return true
        val segments = normalized.split('/')
        for (i in 0 until segments.lastIndex) {
            if (segments[i].lowercase() in SKIPPED_DIR_NAMES) return true
        }
        val fileName = segments.last().lowercase()
        if (fileName in SKIPPED_DIR_NAMES) return true
        if (fileName in SKIPPED_EXACT_FILE_NAMES) return true
        return SKIPPED_EXTENSIONS.any { fileName.endsWith(it) }
    }

    /**
     * Removes non-runtime junk files (useful when upgrading existing v0.1.2 installs),
     * unused *.schema.yaml files not reachable from [primarySchemaId], and unused
     * *.dict.yaml files not referenced by any kept schema or Lua script.
     */
    fun pruneUnusedSchemasAndDicts(userDir: File, primarySchemaId: String): PruneStats {
        if (!userDir.isDirectory || primarySchemaId.isBlank()) return PruneStats()

        var deletedFiles = 0
        var freedBytes = 0L

        fun deleteTracked(file: File) {
            if (file.isFile) {
                val len = file.length()
                if (file.delete()) {
                    deletedFiles++
                    freedBytes += len
                }
            } else if (file.isDirectory) {
                val size = file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                val count = file.walkTopDown().count { it.isFile }
                if (file.deleteRecursively()) {
                    deletedFiles += count
                    freedBytes += size
                }
            }
        }

        // 1. Remove any non-runtime junk already sitting in userDir (except protected runtime dirs).
        userDir.listFiles()?.forEach { child ->
            if (isRuntimeProtectedTopEntry(child.name)) return@forEach
            val lower = child.name.lowercase()
            if (child.isDirectory && lower in SKIPPED_DIR_NAMES) {
                deleteTracked(child)
            } else if (child.isFile && shouldSkipZipEntry(child.name)) {
                deleteTracked(child)
            }
        }
        // Also clean image/doc junk inside subdirectories like custom/*.jpg.
        userDir.walkTopDown()
            .onEnter { dir -> dir == userDir || !isRuntimeProtectedTopEntry(dir.name) }
            .filter { it.isFile }
            .forEach { file ->
                val rel = file.relativeTo(userDir).path.replace('\\', '/')
                if (shouldSkipZipEntry(rel)) {
                    deleteTracked(file)
                }
            }

        // 2. Compute transitive closure of active schemas starting from primarySchemaId.
        val keptSchemas = collectReachableSchemas(userDir, primarySchemaId)

        // Delete unreachable *.schema.yaml files.
        userDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
            ?.forEach { schemaFile ->
                val id = schemaFile.name.removeSuffix(".schema.yaml")
                if (id !in keptSchemas) {
                    deleteTracked(schemaFile)
                }
            }

        // 3. Collect dictionaries declared by kept schemas (+ their __include/__patch YAML files).
        val declaredDicts = collectDeclaredDictionaries(userDir, keptSchemas)
        val existingRootDicts = declaredDicts.filter { dictName ->
            File(userDir, "$dictName.dict.yaml").isFile
        }

        // Safety guard: only prune *.dict.yaml files if kept schemas actually resolved to at least
        // one existing dictionary on disk (avoids over-pruning synthetic/minimal layouts).
        if (existingRootDicts.isNotEmpty()) {
            val requiredDictPaths = collectTransitiveDictFiles(userDir, existingRootDicts + PROTECTED_DICT_NAMES)
            val luaReferencedDictPaths = collectLuaReferencedDictPaths(userDir)

            allSourceDictFiles(userDir).forEach { dictFile ->
                val rel = dictFile.relativeTo(userDir).path.replace('\\', '/')
                val baseName = dictFile.name.removeSuffix(".dict.yaml")
                val keep = baseName in PROTECTED_DICT_NAMES ||
                    rel in requiredDictPaths ||
                    rel in luaReferencedDictPaths
                if (!keep) {
                    deleteTracked(dictFile)
                }
            }
        }

        removeEmptyDirectories(userDir)
        return PruneStats(deletedFiles = deletedFiles, freedBytes = freedBytes)
    }

    /**
     * Automatically deletes compiled source *.dict.yaml files after librime deployment succeeds.
     *
     * Safety invariant (matching librime 1.19.0 DictCompiler::Compile):
     * - Never deletes custom_phrase.dict.yaml or any *.dict.yaml directly opened by Lua scripts.
     * - Only deletes a root <dict>.dict.yaml if build/<dict>.table.bin (>0 bytes) AND
     *   build/<dict>.reverse.bin (>0 bytes) exist (or build/<dict>.table.bin for pack-only dicts).
     * - Keeps every sub-table still referenced by any remaining root *.dict.yaml so subsequent
     *   deploys (fuzzy pinyin toggles, custom phrase edits, grammar model imports) always succeed.
     */
    fun cleanupCompiledDictSources(userDir: File, primarySchemaId: String): PruneStats {
        if (!userDir.isDirectory) return PruneStats()
        val buildDir = File(userDir, "build")
        if (!buildDir.isDirectory) return PruneStats()

        var deletedFiles = 0
        var freedBytes = 0L

        // First prune any leftover unused schemas/junk (important for existing v0.1.2 upgrades).
        if (primarySchemaId.isNotBlank()) {
            val preStats = pruneUnusedSchemasAndDicts(userDir, primarySchemaId)
            deletedFiles += preStats.deletedFiles
            freedBytes += preStats.freedBytes
        }

        val luaReferencedDictPaths = collectLuaReferencedDictPaths(userDir)
        val keptSchemas = if (primarySchemaId.isNotBlank()) {
            collectReachableSchemas(userDir, primarySchemaId)
        } else {
            userDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
                ?.map { it.name.removeSuffix(".schema.yaml") }
                ?.toSet()
                .orEmpty()
        }
        val (primaryDicts, packDicts) = collectPrimaryAndPackDictionaries(userDir, keptSchemas)
        val packOnlyDicts = packDicts - primaryDicts

        val hasAnyCompiledTable = buildDir.listFiles()
            ?.any { it.isFile && it.name.endsWith(".table.bin") && it.length() > 0L } == true
        if (!hasAnyCompiledTable) {
            return PruneStats(deletedFiles = deletedFiles, freedBytes = freedBytes)
        }

        // Step 1: Delete compiled root <dictName>.dict.yaml files whose binaries are verified.
        val deletedRootImports = mutableSetOf<String>()
        val rootDictFiles = userDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".dict.yaml") }
            .orEmpty()

        for (rootFile in rootDictFiles) {
            val rel = rootFile.name
            val dictName = rootFile.name.removeSuffix(".dict.yaml")
            if (dictName in PROTECTED_DICT_NAMES || rel in luaReferencedDictPaths) continue

            val tableBin = File(buildDir, "$dictName.table.bin")
            val reverseBin = File(buildDir, "$dictName.reverse.bin")
            val hasTable = tableBin.isFile && tableBin.length() > 0L
            val hasReverse = reverseBin.isFile && reverseBin.length() > 0L
            val compiledOk = hasTable && (hasReverse || dictName in packOnlyDicts)

            if (compiledOk) {
                deletedRootImports += collectTransitiveDictFiles(userDir, setOf(dictName))
                val len = rootFile.length()
                if (rootFile.delete()) {
                    deletedFiles++
                    freedBytes += len
                }
            }
        }

        // Step 2: Recompute every *.dict.yaml still required by any REMAINING root *.dict.yaml.
        val remainingRootNames = userDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".dict.yaml") }
            ?.map { it.name.removeSuffix(".dict.yaml") }
            ?.toSet()
            .orEmpty()
        val stillRequiredPaths = collectTransitiveDictFiles(userDir, remainingRootNames + PROTECTED_DICT_NAMES)

        // Step 3: Delete subdirectory *.dict.yaml files that are no longer needed by any remaining root
        // dictionary and not opened by any Lua script.
        allSourceDictFiles(userDir)
            .filter { it.parentFile != userDir }
            .forEach { subDictFile ->
                val rel = subDictFile.relativeTo(userDir).path.replace('\\', '/')
                val baseName = subDictFile.name.removeSuffix(".dict.yaml")
                val protected = baseName in PROTECTED_DICT_NAMES ||
                    rel in stillRequiredPaths ||
                    rel in luaReferencedDictPaths
                if (!protected && (rel in deletedRootImports || remainingRootNames.all { it in PROTECTED_DICT_NAMES })) {
                    val len = subDictFile.length()
                    if (subDictFile.delete()) {
                        deletedFiles++
                        freedBytes += len
                    }
                }
            }

        removeEmptyDirectories(userDir)
        return PruneStats(deletedFiles = deletedFiles, freedBytes = freedBytes)
    }

    internal fun collectReachableSchemas(userDir: File, primarySchemaId: String): Set<String> {
        val visited = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(primarySchemaId)
        visited.add(primarySchemaId)
        DictImporter.detectEnglishSchema(userDir)?.let { eng ->
            if (visited.add(eng)) queue.add(eng)
        }

        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            val schemaFile = File(userDir, "$id.schema.yaml")
            if (!schemaFile.isFile) continue
            for (dep in parseSchemaDependencies(schemaFile)) {
                if (dep.isNotBlank() && visited.add(dep)) {
                    queue.addLast(dep)
                }
            }
        }
        return visited
    }

    internal fun parseSchemaDependencies(schemaFile: File): List<String> {
        val lines = runCatching { schemaFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
        val result = mutableListOf<String>()
        var inSchemaBlock = false
        var schemaIndent = -1
        var inDepsBlock = false
        var depsIndent = -1

        for (rawLine in lines) {
            val stripped = stripYamlComment(rawLine)
            if (stripped.isBlank()) continue
            val indent = rawLine.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0)
            val trimmed = stripped.trim()

            if (!inSchemaBlock) {
                if (trimmed == "schema:" && indent == 0) {
                    inSchemaBlock = true
                    schemaIndent = indent
                }
                continue
            }

            if (indent <= schemaIndent && !trimmed.startsWith("-")) {
                break
            }

            if (!inDepsBlock) {
                if (trimmed.startsWith("dependencies:")) {
                    val rest = trimmed.removePrefix("dependencies:").trim()
                    if (rest.startsWith("[") && rest.endsWith("]")) {
                        result += parseInlineList(rest)
                        return result
                    }
                    inDepsBlock = true
                    depsIndent = indent
                }
            } else {
                if (indent < depsIndent || (indent == depsIndent && !trimmed.startsWith("-"))) {
                    inDepsBlock = false
                    continue
                }
                if (trimmed.startsWith("-")) {
                    val value = cleanYamlScalar(trimmed.removePrefix("-"))
                    if (value.isNotEmpty()) result += value
                }
            }
        }
        return result
    }

    private fun collectDeclaredDictionaries(userDir: File, keptSchemas: Set<String>): Set<String> {
        val (primary, packs) = collectPrimaryAndPackDictionaries(userDir, keptSchemas)
        return primary + packs
    }

    private fun collectPrimaryAndPackDictionaries(
        userDir: File,
        keptSchemas: Set<String>,
    ): Pair<Set<String>, Set<String>> {
        val primary = LinkedHashSet<String>()
        val packs = LinkedHashSet<String>()
        val yamlQueue = ArrayDeque<File>()
        val seenYaml = HashSet<String>()

        for (schemaId in keptSchemas) {
            listOf("$schemaId.schema.yaml", "$schemaId.custom.yaml").forEach { name ->
                val f = File(userDir, name)
                if (f.isFile && seenYaml.add(f.canonicalPath)) {
                    yamlQueue.add(f)
                }
            }
        }

        while (yamlQueue.isNotEmpty()) {
            val file = yamlQueue.removeFirst()
            val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            var inPacksBlock = false
            var packsIndent = -1

            for (rawLine in lines) {
                val stripped = stripYamlComment(rawLine)
                if (stripped.isBlank()) continue
                val indent = rawLine.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0)
                val trimmed = stripped.trim()

                if (inPacksBlock) {
                    if (indent < packsIndent || (indent == packsIndent && !trimmed.startsWith("-"))) {
                        inPacksBlock = false
                    } else if (trimmed.startsWith("-")) {
                        val value = cleanYamlScalar(trimmed.removePrefix("-"))
                        if (value.isNotEmpty()) packs += value
                        continue
                    }
                }

                DICTIONARY_KEY_REGEX.find(stripped)?.let { match ->
                    val value = cleanYamlScalar(match.groupValues[1])
                    if (value.isNotEmpty() && !value.startsWith("{") && !value.startsWith("[")) {
                        primary += value
                    }
                }

                PACKS_KEY_REGEX.find(stripped)?.let { match ->
                    val rest = match.groupValues[1].trim()
                    when {
                        rest.isEmpty() -> {
                            inPacksBlock = true
                            packsIndent = indent
                        }
                        rest.startsWith("[") && rest.endsWith("]") -> {
                            packs += parseInlineList(rest)
                        }
                        else -> {
                            val value = cleanYamlScalar(rest)
                            if (value.isNotEmpty()) packs += value
                        }
                    }
                }

                INCLUDE_PATCH_REGEX.find(stripped)?.let { match ->
                    val target = match.groupValues[1].substringBefore(':')
                    if (target.isNotBlank() && !target.startsWith("/")) {
                        val candidate = if (target.endsWith(".yaml")) {
                            File(userDir, target)
                        } else {
                            File(userDir, "$target.yaml")
                        }
                        if (candidate.isFile && seenYaml.add(candidate.canonicalPath)) {
                            yamlQueue.addLast(candidate)
                        }
                    }
                }
            }
        }
        return primary to packs
    }

    internal fun collectTransitiveDictFiles(userDir: File, rootDictNames: Collection<String>): Set<String> {
        val visitedPaths = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()

        fun enqueueDict(rawName: String) {
            val normalized = rawName.replace('\\', '/').trimStart('/').removeSuffix(".dict.yaml")
            if (normalized.isBlank()) return
            val relPath = "$normalized.dict.yaml"
            if (visitedPaths.add(relPath)) {
                queue.addLast(relPath)
            }
        }

        rootDictNames.forEach(::enqueueDict)

        while (queue.isNotEmpty()) {
            val relPath = queue.removeFirst()
            val file = File(userDir, relPath)
            if (!file.isFile) continue
            parseDictImportTables(file).forEach(::enqueueDict)
        }
        return visitedPaths
    }

    internal fun parseDictImportTables(dictFile: File): List<String> {
        val result = mutableListOf<String>()
        var inImportTables = false
        var importIndent = -1

        runCatching {
            dictFile.bufferedReader(Charsets.UTF_8).use { reader ->
                var lineCount = 0
                while (lineCount < 400) {
                    val rawLine = reader.readLine()?.removePrefix("\uFEFF") ?: break
                    lineCount++
                    val trimmedFull = rawLine.trim()
                    if (trimmedFull == "...") break

                    val stripped = stripYamlComment(rawLine)
                    if (stripped.isBlank()) continue
                    val indent = rawLine.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0)
                    val trimmed = stripped.trim()

                    if (!inImportTables) {
                        if (trimmed.startsWith("import_tables:")) {
                            val rest = trimmed.removePrefix("import_tables:").trim()
                            if (rest.startsWith("[") && rest.endsWith("]")) {
                                result += parseInlineList(rest)
                                break
                            }
                            inImportTables = true
                            importIndent = indent
                        }
                    } else {
                        if (indent < importIndent || (indent == importIndent && !trimmed.startsWith("-"))) {
                            break
                        }
                        if (trimmed.startsWith("-")) {
                            val value = cleanYamlScalar(trimmed.removePrefix("-"))
                            if (value.isNotEmpty()) result += value
                        }
                    }
                }
            }
        }
        return result
    }

    internal fun collectLuaReferencedDictPaths(userDir: File): Set<String> {
        val luaDir = File(userDir, "lua")
        val files = buildList {
            if (luaDir.isDirectory) {
                luaDir.walkTopDown().filter { it.isFile && it.name.endsWith(".lua") }.forEach(::add)
            }
            val rootLua = File(userDir, "rime.lua")
            if (rootLua.isFile) add(rootLua)
        }
        val refs = HashSet<String>()
        for (luaFile in files) {
            val content = runCatching { luaFile.readText(Charsets.UTF_8) }.getOrDefault("")
            LUA_DICT_REF_REGEX.findAll(content).forEach { match ->
                val rel = match.groupValues[1].replace('\\', '/').trimStart('/')
                if (rel.isNotEmpty()) refs += rel
            }
        }
        return refs
    }

    private fun allSourceDictFiles(userDir: File): List<File> {
        return userDir.walkTopDown()
            .onEnter { dir -> dir == userDir || !isRuntimeProtectedTopEntry(dir.name) }
            .filter { it.isFile && it.name.endsWith(".dict.yaml") }
            .toList()
    }

    private fun isRuntimeProtectedTopEntry(name: String): Boolean {
        return name == "build" || name == "sync" || name.endsWith(".userdb")
    }

    private fun removeEmptyDirectories(userDir: File) {
        val dirs = userDir.walkBottomUp()
            .filter { it.isDirectory && it != userDir }
            .toList()
        for (dir in dirs) {
            if (dir.parentFile == userDir && isRuntimeProtectedTopEntry(dir.name)) continue
            if (dir.listFiles().isNullOrEmpty()) {
                dir.delete()
            }
        }
    }

    private fun stripYamlComment(line: String): String {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            when (val ch = line[i]) {
                '\'' -> if (!inDouble) inSingle = !inSingle
                '"' -> if (!inSingle) inDouble = !inDouble
                '#' -> if (!inSingle && !inDouble && (i == 0 || line[i - 1].isWhitespace())) {
                    return line.substring(0, i)
                }
            }
        }
        return line
    }

    private fun parseInlineList(bracketed: String): List<String> {
        return bracketed
            .removePrefix("[")
            .removeSuffix("]")
            .split(',')
            .map(::cleanYamlScalar)
            .filter { it.isNotEmpty() }
    }

    private fun cleanYamlScalar(raw: String): String {
        return raw.trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .trim()
    }
}

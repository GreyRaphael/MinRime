package com.minrime.ime.sync

import com.minrime.ime.rime.UserDictSyncSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64

enum class GitHubSyncErrorKind {
    INVALID_REPO,
    INVALID_TOKEN,
    UNAUTHORIZED,
    FORBIDDEN,
    REPO_NOT_FOUND,
    CONFLICT,
    NO_DATA,
    NETWORK,
    HTTP_ERROR,
}

class GitHubSyncException(
    val kind: GitHubSyncErrorKind,
    val httpStatus: Int = 0,
    override val message: String,
) : Exception(message)

data class GitHubSyncOutcome(
    val mergedRemoteFiles: Int,
    val mergedDictNames: List<String>,
    val skippedUnchangedFiles: Int,
    val uploadedDictNames: List<String>,
    val updatedMergedShas: Map<String, String>,
    val syncedAtEpochMs: Long,
)

data class HttpResponseData(
    val statusCode: Int,
    val body: ByteArray,
)

interface GitHubHttpTransport {
    fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray? = null,
    ): HttpResponseData
}

object DefaultGitHubHttpTransport : GitHubHttpTransport {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    override fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
    ): HttpResponseData {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            HttpResponseData(statusCode = code, body = bytes)
        } finally {
            conn.disconnect()
        }
    }
}

@Serializable
internal data class GitTreeResponse(
    val sha: String = "",
    val tree: List<GitTreeEntry> = emptyList(),
    val truncated: Boolean = false,
)

@Serializable
internal data class GitTreeEntry(
    val path: String = "",
    val type: String = "",
    val sha: String = "",
)

@Serializable
internal data class ContentMetaResponse(
    val sha: String = "",
)

@Serializable
internal data class PutContentRequest(
    val message: String,
    val content: String,
    val sha: String? = null,
)

@Serializable
internal data class GitHubErrorResponse(
    val message: String = "",
)

/**
 * Zero-dependency GitHub Private Repo multi-device sync engine for Rime user dictionaries.
 *
 * Repository layout:
 *   <device-a>/userdict.zip
 *   <device-b>/userdict.zip
 *   <pc-linux>/userdict.zip   (or standalone .userdb.txt under <pc-linux>)
 *
 * Each device exclusively writes its own `<deviceId>/userdict.zip` and pulls + merges every
 * other device's snapshots via librime's idempotent `UserDictManager::Restore`, skipping remote
 * files whose Git blob SHA has already been merged locally.
 */
class GitHubSyncClient(
    private val transport: GitHubHttpTransport = DefaultGitHubHttpTransport,
    private val apiBaseUrl: String = "https://api.github.com",
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    suspend fun sync(
        repo: String,
        token: String,
        deviceId: String,
        previouslyMergedShas: Map<String, String>,
        importBackup: suspend (InputStream, String) -> Result<UserDictSyncSummary>,
        exportBackup: suspend (OutputStream) -> Result<UserDictSyncSummary>,
    ): Result<GitHubSyncOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedRepo = normalizeRepo(repo)
                ?: throw GitHubSyncException(GitHubSyncErrorKind.INVALID_REPO, message = "Invalid repository format")
            val trimmedToken = token.trim()
            if (trimmedToken.isEmpty()) {
                throw GitHubSyncException(GitHubSyncErrorKind.INVALID_TOKEN, message = "Missing GitHub token")
            }
            val safeDeviceId = sanitizePathSegment(deviceId)
            val ownPath = "$safeDeviceId/$REMOTE_ARCHIVE_NAME"

            // 1. Discover all device snapshots in a single Git Trees API call.
            val treeResult = fetchRepositoryTree(normalizedRepo, trimmedToken)
            val remoteEntries = treeResult.tree.filter { entry ->
                entry.type == "blob" && isMergeableRemoteEntry(entry.path, safeDeviceId)
            }

            // 2. Pull and losslessly merge only remote snapshots whose blob SHA changed.
            val updatedMergedShas = LinkedHashMap<String, String>()
            val mergedDictNames = LinkedHashSet<String>()
            var mergedRemoteFiles = 0
            var skippedUnchangedFiles = 0

            for (entry in remoteEntries) {
                if (previouslyMergedShas[entry.path] == entry.sha) {
                    updatedMergedShas[entry.path] = entry.sha
                    skippedUnchangedFiles++
                    continue
                }
                val rawBytes = downloadRawContent(normalizedRepo, trimmedToken, entry.path)
                val fileName = entry.path.substringAfterLast('/')
                val summary = importBackup(ByteArrayInputStream(rawBytes), fileName).getOrElse { err ->
                    throw GitHubSyncException(
                        kind = GitHubSyncErrorKind.HTTP_ERROR,
                        message = "Merge ${entry.path} failed: ${err.message ?: "error"}",
                    )
                }
                mergedDictNames += summary.dictNames
                mergedRemoteFiles++
                updatedMergedShas[entry.path] = entry.sha
            }

            // 3. Export local user dictionaries (now including any newly merged remote words).
            val zipOut = ByteArrayOutputStream()
            val exportResult = exportBackup(zipOut)
            val exportSummary = exportResult.getOrElse { err ->
                if (err is IllegalArgumentException) {
                    throw GitHubSyncException(
                        kind = GitHubSyncErrorKind.NO_DATA,
                        message = err.message ?: "No user dictionary data available",
                    )
                }
                throw err
            }

            // 4. Resolve existing blob SHA for our own device file and PUT the updated archive.
            val ownShaFromTree = treeResult.tree
                .firstOrNull { it.type == "blob" && it.path == ownPath }
                ?.sha
            val currentOwnSha = ownShaFromTree ?: if (treeResult.truncated) {
                fetchExistingFileSha(normalizedRepo, trimmedToken, ownPath)
            } else {
                null
            }

            putArchiveContent(
                repo = normalizedRepo,
                token = trimmedToken,
                remotePath = ownPath,
                deviceId = safeDeviceId,
                zipBytes = zipOut.toByteArray(),
                existingSha = currentOwnSha,
            )

            GitHubSyncOutcome(
                mergedRemoteFiles = mergedRemoteFiles,
                mergedDictNames = mergedDictNames.toList(),
                skippedUnchangedFiles = skippedUnchangedFiles,
                uploadedDictNames = exportSummary.dictNames,
                updatedMergedShas = updatedMergedShas,
                syncedAtEpochMs = clockMs(),
            )
        }
    }

    private fun fetchRepositoryTree(repo: String, token: String): GitTreeResponse {
        val url = "$apiBaseUrl/repos/$repo/git/trees/HEAD?recursive=1"
        val resp = executeRequest("GET", url, jsonHeaders(token))
        return when (resp.statusCode) {
            200 -> json.decodeFromString(GitTreeResponse.serializer(), resp.body.toString(Charsets.UTF_8))
            // 409 ("Git Repository is empty.") occurs for newly created empty repos; reject non-empty 409 conflicts.
            409 -> {
                val msg = runCatching {
                    json.decodeFromString(GitHubErrorResponse.serializer(), resp.body.toString(Charsets.UTF_8)).message
                }.getOrDefault("")
                if (msg.contains("empty", ignoreCase = true)) {
                    GitTreeResponse()
                } else {
                    throw mapHttpError(resp)
                }
            }
            404 -> {
                // Distinguish nonexistent repo/no permission vs empty repo without HEAD.
                val repoResp = executeRequest("GET", "$apiBaseUrl/repos/$repo", jsonHeaders(token))
                if (repoResp.statusCode == 200) {
                    GitTreeResponse()
                } else {
                    throw mapHttpError(repoResp)
                }
            }
            else -> throw mapHttpError(resp)
        }
    }

    private fun downloadRawContent(repo: String, token: String, path: String): ByteArray {
        val url = "$apiBaseUrl/repos/$repo/contents/${encodeRepoPath(path)}"
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "Accept" to "application/vnd.github.raw+json",
            "X-GitHub-Api-Version" to GITHUB_API_VERSION,
            "User-Agent" to USER_AGENT,
        )
        val resp = executeRequest("GET", url, headers)
        if (resp.statusCode != 200) {
            throw mapHttpError(resp)
        }
        return resp.body
    }

    private fun fetchExistingFileSha(repo: String, token: String, path: String): String? {
        val url = "$apiBaseUrl/repos/$repo/contents/${encodeRepoPath(path)}"
        val resp = executeRequest("GET", url, jsonHeaders(token))
        return when (resp.statusCode) {
            200 -> json.decodeFromString(ContentMetaResponse.serializer(), resp.body.toString(Charsets.UTF_8))
                .sha.ifBlank { null }
            404 -> null
            else -> throw mapHttpError(resp)
        }
    }

    private fun putArchiveContent(
        repo: String,
        token: String,
        remotePath: String,
        deviceId: String,
        zipBytes: ByteArray,
        existingSha: String?,
    ) {
        val url = "$apiBaseUrl/repos/$repo/contents/${encodeRepoPath(remotePath)}"
        val timestamp = LocalDateTime.now().format(COMMIT_TIME_FORMATTER)
        val payload = PutContentRequest(
            message = "sync: $deviceId ($timestamp)",
            content = Base64.getEncoder().encodeToString(zipBytes),
            sha = existingSha,
        )
        val bodyBytes = json.encodeToString(PutContentRequest.serializer(), payload).toByteArray(Charsets.UTF_8)
        val headers = jsonHeaders(token) + ("Content-Type" to "application/json; charset=utf-8")
        val resp = executeRequest("PUT", url, headers, bodyBytes)
        if (resp.statusCode != 200 && resp.statusCode != 201) {
            throw mapHttpError(resp)
        }
    }

    private fun executeRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray? = null,
    ): HttpResponseData {
        return try {
            transport.request(method, url, headers, body)
        } catch (t: Throwable) {
            if (t is GitHubSyncException) throw t
            throw GitHubSyncException(
                kind = GitHubSyncErrorKind.NETWORK,
                message = t.message ?: "Network error",
            )
        }
    }

    private fun jsonHeaders(token: String): Map<String, String> = mapOf(
        "Authorization" to "Bearer $token",
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to GITHUB_API_VERSION,
        "User-Agent" to USER_AGENT,
    )

    private fun mapHttpError(resp: HttpResponseData): GitHubSyncException {
        val apiMsg = runCatching {
            json.decodeFromString(GitHubErrorResponse.serializer(), resp.body.toString(Charsets.UTF_8)).message
        }.getOrDefault("").ifBlank { "HTTP ${resp.statusCode}" }

        val kind = when (resp.statusCode) {
            401 -> GitHubSyncErrorKind.UNAUTHORIZED
            403 -> GitHubSyncErrorKind.FORBIDDEN
            404 -> GitHubSyncErrorKind.REPO_NOT_FOUND
            409 -> GitHubSyncErrorKind.CONFLICT
            else -> GitHubSyncErrorKind.HTTP_ERROR
        }
        return GitHubSyncException(kind = kind, httpStatus = resp.statusCode, message = apiMsg)
    }

    companion object {
        const val REMOTE_ARCHIVE_NAME = "userdict.zip"
        private const val GITHUB_API_VERSION = "2022-11-28"
        private const val USER_AGENT = "MinRime-Android"
        private val COMMIT_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val REPO_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

        /**
         * Accepts "owner/repo", "https://github.com/owner/repo", or "https://github.com/owner/repo.git".
         */
        fun normalizeRepo(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty()) return null
            s = s.removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .trim('/')
                .removeSuffix(".git")
            return if (REPO_REGEX.matches(s)) s else null
        }

        internal fun isMergeableRemoteEntry(path: String, ownDeviceId: String): Boolean {
            val slash = path.indexOf('/')
            if (slash <= 0) return false
            val topDir = path.substring(0, slash)
            if (topDir == ownDeviceId || topDir.startsWith(".")) return false
            val fileName = path.substringAfterLast('/')
            if (fileName.startsWith(".")) return false
            return fileName.equals(REMOTE_ARCHIVE_NAME, ignoreCase = true) ||
                fileName.endsWith(".userdb.txt", ignoreCase = true)
        }

        private fun sanitizePathSegment(raw: String): String =
            raw.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "-")
                .trim('-')
                .ifEmpty { "android" }

        private fun encodeRepoPath(path: String): String =
            path.split('/').joinToString("/") { segment ->
                URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
    }
}

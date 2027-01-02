package com.minrime.ime

import com.minrime.ime.rime.UserDictSyncSummary
import com.minrime.ime.sync.DeviceSyncId
import com.minrime.ime.sync.GitHubHttpTransport
import com.minrime.ime.sync.GitHubSyncClient
import com.minrime.ime.sync.GitHubSyncErrorKind
import com.minrime.ime.sync.GitHubSyncException
import com.minrime.ime.sync.HttpResponseData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class GitHubSyncClientTest {

    private class RecordedCall(
        val method: String,
        val url: String,
        val headers: Map<String, String>,
        val bodyText: String?,
    )

    private class FakeTransport(
        private val handler: (RecordedCall) -> HttpResponseData,
    ) : GitHubHttpTransport {
        val calls = mutableListOf<RecordedCall>()

        override fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: ByteArray?,
        ): HttpResponseData {
            val call = RecordedCall(method, url, headers, body?.toString(Charsets.UTF_8))
            calls += call
            return handler(call)
        }
    }

    @Test
    fun normalizesRepoUrlsAndBuildsSafeDeviceDirName() {
        assertEquals("GreyRaphael/rime-sync", GitHubSyncClient.normalizeRepo("GreyRaphael/rime-sync"))
        assertEquals("GreyRaphael/rime-sync", GitHubSyncClient.normalizeRepo("https://github.com/GreyRaphael/rime-sync"))
        assertEquals("GreyRaphael/rime-sync", GitHubSyncClient.normalizeRepo("https://github.com/GreyRaphael/rime-sync.git/"))
        assertNull(GitHubSyncClient.normalizeRepo("not-a-valid-repo"))
        assertNull(GitHubSyncClient.normalizeRepo("owner/repo/extra"))

        assertEquals("xiaomi-13-a3f9c1", DeviceSyncId.buildDeviceDirName("Xiaomi 13", "2211133C", "A3F9C1998877"))
        assertEquals("2211133c-a3f9c1", DeviceSyncId.buildDeviceDirName("小米13", "2211133C", "A3F9C1998877"))
        assertEquals("android-deadbe", DeviceSyncId.buildDeviceDirName("", "   ", "deadbeef1234"))
        assertEquals("xiaomi13", DeviceSyncId.normalizeCustomDirName("  xiaomi13  "))
        assertNull(DeviceSyncId.normalizeCustomDirName("../bad"))
        assertNull(DeviceSyncId.normalizeCustomDirName("a/b"))
    }

    @Test
    fun multiDeviceSyncSkipsUnchangedDevicesMergesChangedAndPushesWithExistingSha() = runTest {
        val remotePcBytes = "PC_ZIP_PAYLOAD".toByteArray()
        val remotePadBytes = "PAD_PLAIN_SNAPSHOT".toByteArray()

        val transport = FakeTransport { call ->
            when {
                call.method == "GET" && call.url.endsWith("/git/trees/HEAD?recursive=1") -> {
                    HttpResponseData(
                        200,
                        """
                        {
                          "sha": "root-sha",
                          "truncated": false,
                          "tree": [
                            {"path": "README.md", "type": "blob", "sha": "readme-sha"},
                            {"path": "pixel-9-a1b2c3/userdict.zip", "type": "blob", "sha": "own-old-sha"},
                            {"path": "pc-linux/userdict.zip", "type": "blob", "sha": "pc-sha-v2"},
                            {"path": "pad-pro/wanxiang_lite.userdb.txt", "type": "blob", "sha": "pad-sha-v1"},
                            {"path": "pc-win/userdict.zip", "type": "blob", "sha": "win-sha-unchanged"}
                          ]
                        }
                        """.trimIndent().toByteArray(),
                    )
                }

                call.method == "GET" && call.url.endsWith("/contents/pc-linux/userdict.zip") -> {
                    assertEquals("application/vnd.github.raw+json", call.headers["Accept"])
                    HttpResponseData(200, remotePcBytes)
                }

                call.method == "GET" && call.url.endsWith("/contents/pad-pro/wanxiang_lite.userdb.txt") -> {
                    HttpResponseData(200, remotePadBytes)
                }

                call.method == "PUT" && call.url.endsWith("/contents/pixel-9-a1b2c3/userdict.zip") -> {
                    assertTrue(call.bodyText!!.contains("\"sha\":\"own-old-sha\""))
                    val expectedB64 = Base64.getEncoder().encodeToString("LOCAL_MERGED_ZIP".toByteArray())
                    assertTrue(call.bodyText.contains(expectedB64))
                    HttpResponseData(200, """{"content":{"sha":"own-new-sha"}}""".toByteArray())
                }

                else -> error("Unexpected HTTP call: ${call.method} ${call.url}")
            }
        }

        val importedFiles = mutableListOf<Pair<String, String>>()
        val client = GitHubSyncClient(transport = transport, clockMs = { 1700000000000L })

        val result = client.sync(
            repo = "https://github.com/GreyRaphael/rime-sync.git",
            token = "github_pat_test",
            deviceId = "pixel-9-a1b2c3",
            previouslyMergedShas = mapOf("pc-win/userdict.zip" to "win-sha-unchanged"),
            importBackup = { stream, name ->
                importedFiles += name to stream.readBytes().toString(Charsets.UTF_8)
                Result.success(UserDictSyncSummary(listOf("wanxiang_lite")))
            },
            exportBackup = { out ->
                out.write("LOCAL_MERGED_ZIP".toByteArray())
                Result.success(UserDictSyncSummary(listOf("wanxiang_lite")))
            },
        ).getOrThrow()

        assertEquals(2, result.mergedRemoteFiles)
        assertEquals(1, result.skippedUnchangedFiles)
        assertEquals(listOf("wanxiang_lite"), result.mergedDictNames)
        assertEquals(listOf("wanxiang_lite"), result.uploadedDictNames)
        assertEquals(
            mapOf(
                "pc-linux/userdict.zip" to "pc-sha-v2",
                "pad-pro/wanxiang_lite.userdb.txt" to "pad-sha-v1",
                "pc-win/userdict.zip" to "win-sha-unchanged",
            ),
            result.updatedMergedShas,
        )
        assertEquals(
            listOf(
                "userdict.zip" to "PC_ZIP_PAYLOAD",
                "wanxiang_lite.userdb.txt" to "PAD_PLAIN_SNAPSHOT",
            ),
            importedFiles,
        )
        // Verify pc-win was NOT downloaded because its SHA matched previouslyMergedShas.
        assertTrue(transport.calls.none { it.url.contains("pc-win") })
    }

    @Test
    fun brandNewEmptyRepositorySucceedsOnFirstPushWithoutSha() = runTest {
        val transport = FakeTransport { call ->
            when {
                call.method == "GET" && call.url.endsWith("/git/trees/HEAD?recursive=1") -> {
                    HttpResponseData(409, """{"message":"Git Repository is empty."}""".toByteArray())
                }
                call.method == "PUT" && call.url.endsWith("/contents/pixel-9-112233/userdict.zip") -> {
                    // Initial creation must NOT include a null/empty sha field.
                    assertTrue(!call.bodyText!!.contains("\"sha\""))
                    HttpResponseData(201, """{"content":{"sha":"first-sha"}}""".toByteArray())
                }
                else -> error("Unexpected call: ${call.method} ${call.url}")
            }
        }

        val client = GitHubSyncClient(transport = transport, clockMs = { 123456L })
        val outcome = client.sync(
            repo = "GreyRaphael/rime-sync",
            token = "pat_ok",
            deviceId = "pixel-9-112233",
            previouslyMergedShas = emptyMap(),
            importBackup = { _, _ -> Result.success(UserDictSyncSummary(emptyList())) },
            exportBackup = { out ->
                out.write("FIRST_ZIP".toByteArray())
                Result.success(UserDictSyncSummary(listOf("rime_ice")))
            },
        ).getOrThrow()

        assertEquals(0, outcome.mergedRemoteFiles)
        assertEquals(listOf("rime_ice"), outcome.uploadedDictNames)
        assertEquals(123456L, outcome.syncedAtEpochMs)
    }

    @Test
    fun mapsUnauthorizedAndForbiddenErrorsCleanly() = runTest {
        val unauthTransport = FakeTransport {
            HttpResponseData(401, """{"message":"Bad credentials"}""".toByteArray())
        }
        val err1 = GitHubSyncClient(transport = unauthTransport).sync(
            repo = "GreyRaphael/rime-sync",
            token = "bad_pat",
            deviceId = "pixel-9-112233",
            previouslyMergedShas = emptyMap(),
            importBackup = { _, _ -> Result.success(UserDictSyncSummary(emptyList())) },
            exportBackup = { Result.success(UserDictSyncSummary(emptyList())) },
        ).exceptionOrNull() as GitHubSyncException
        assertEquals(GitHubSyncErrorKind.UNAUTHORIZED, err1.kind)
        assertEquals(401, err1.httpStatus)

        val forbiddenTransport = FakeTransport {
            HttpResponseData(403, """{"message":"Resource not accessible by personal access token"}""".toByteArray())
        }
        val err2 = GitHubSyncClient(transport = forbiddenTransport).sync(
            repo = "GreyRaphael/rime-sync",
            token = "readonly_pat",
            deviceId = "pixel-9-112233",
            previouslyMergedShas = emptyMap(),
            importBackup = { _, _ -> Result.success(UserDictSyncSummary(emptyList())) },
            exportBackup = { Result.success(UserDictSyncSummary(emptyList())) },
        ).exceptionOrNull() as GitHubSyncException
        assertEquals(GitHubSyncErrorKind.FORBIDDEN, err2.kind)

        val conflictTransport = FakeTransport {
            HttpResponseData(409, """{"message":"Reference update conflict"}""".toByteArray())
        }
        val err3 = GitHubSyncClient(transport = conflictTransport).sync(
            repo = "GreyRaphael/rime-sync",
            token = "pat_ok",
            deviceId = "pixel-9-112233",
            previouslyMergedShas = emptyMap(),
            importBackup = { _, _ -> Result.success(UserDictSyncSummary(emptyList())) },
            exportBackup = { Result.success(UserDictSyncSummary(emptyList())) },
        ).exceptionOrNull() as GitHubSyncException
        assertEquals(GitHubSyncErrorKind.CONFLICT, err3.kind)
    }
}

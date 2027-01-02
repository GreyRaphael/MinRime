package com.minrime.ime

import com.minrime.ime.data.AppBackupPrefs
import com.minrime.ime.data.UsageEntry
import com.minrime.ime.rime.UserDictSyncManager
import com.minrime.ime.rime.UserDictSyncSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UserDictSyncManagerTest {

    private val sampleWanxiangSnapshot = """
        # Rime user dictionary
        #@/db_name	wanxiang_lite
        #@/db_type	userdb
        #@/rime_version	1.19.0
        #@/tick	12
        #@/user_id	device-a
        ni hao 	你好	c=3 d=1 t=12
    """.trimIndent()

    private val sampleIceSnapshot = """
        # Rime user dictionary
        #@/db_name	rime_ice
        #@/db_type	userdb
        #@/rime_version	1.19.0
        #@/tick	8
        #@/user_id	desktop-pc
        ce shi 	测试	c=5 d=1 t=8
    """.trimIndent()

    @Test
    fun findsSnapshotsFromActiveInstallationIdDirectory() {
        val userDir = Files.createTempDirectory("minrime_sync_active").toFile()
        try {
            File(userDir, "installation.yaml").writeText(
                """
                distribution_code_name: MinRime
                installation_id: "phone-uuid-123"
                """.trimIndent(),
            )
            val activeSync = File(userDir, "sync/phone-uuid-123").apply { mkdirs() }
            val otherSync = File(userDir, "sync/old-device").apply { mkdirs() }
            File(activeSync, "wanxiang_lite.userdb.txt").writeText(sampleWanxiangSnapshot)
            File(activeSync, "default.custom.yaml").writeText("patch: {}")
            File(otherSync, "rime_ice.userdb.txt").writeText(sampleIceSnapshot)

            assertEquals("phone-uuid-123", UserDictSyncManager.readInstallationId(userDir))
            val files = UserDictSyncManager.findSyncedUserDictFiles(userDir)
            assertEquals(listOf("wanxiang_lite.userdb.txt"), files.map { it.name })
        } finally {
            userDir.deleteRecursively()
        }
    }

    @Test
    fun exportsZipAndRoundTripsSnapshotsCleanly() {
        val root = Files.createTempDirectory("minrime_sync_zip").toFile()
        try {
            val srcDir = File(root, "src").apply { mkdirs() }
            val f1 = File(srcDir, "wanxiang_lite.userdb.txt").apply { writeText(sampleWanxiangSnapshot) }
            val f2 = File(srcDir, "rime_ice.userdb.txt").apply { writeText(sampleIceSnapshot) }

            val zipOut = ByteArrayOutputStream()
            val summary = UserDictSyncManager.writeUserDictZip(listOf(f1, f2), zipOut)
            assertEquals(listOf("wanxiang_lite", "rime_ice"), summary.dictNames)

            val staging = File(root, "staging")
            val extracted = UserDictSyncManager.extractBackupToStaging(
                ByteArrayInputStream(zipOut.toByteArray()),
                "minrime-userdict-20270101.zip",
                staging,
            ).snapshots
            assertEquals(2, extracted.size)
            assertEquals(
                setOf("wanxiang_lite", "rime_ice"),
                extracted.map { UserDictSyncManager.extractDbName(it) }.toSet(),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun extractsMultiDeviceDesktopSyncZipWithoutOverwriting() {
        val root = Files.createTempDirectory("minrime_sync_multi").toFile()
        try {
            val zipBytes = ByteArrayOutputStream().apply {
                ZipOutputStream(this).use { zos ->
                    zos.putNextEntry(ZipEntry("mac/rime_ice.userdb.txt"))
                    zos.write(sampleIceSnapshot.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("linux/rime_ice.userdb.txt"))
                    zos.write(sampleIceSnapshot.replace("desktop-pc", "linux-pc").toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("mac/notes.txt"))
                    zos.write("ignored".toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }.toByteArray()

            val staging = File(root, "staging")
            val extracted = UserDictSyncManager.extractBackupToStaging(
                ByteArrayInputStream(zipBytes),
                "desktop-sync.zip",
                staging,
            ).snapshots
            assertEquals(2, extracted.size)
            assertTrue(extracted.all { UserDictSyncManager.extractDbName(it) == "rime_ice" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun importsStandalonePlainUserdbTxtAndRejectsGarbage() {
        val root = Files.createTempDirectory("minrime_sync_plain").toFile()
        try {
            val staging = File(root, "staging")
            val extracted = UserDictSyncManager.extractBackupToStaging(
                ByteArrayInputStream(sampleWanxiangSnapshot.toByteArray(Charsets.UTF_8)),
                "wanxiang_lite.userdb.txt",
                staging,
            ).snapshots
            assertEquals(1, extracted.size)
            assertEquals("wanxiang_lite", UserDictSyncManager.extractDbName(extracted.first()))

            assertThrows(IllegalArgumentException::class.java) {
                UserDictSyncManager.extractBackupToStaging(
                    ByteArrayInputStream("hello world not a rime dict".toByteArray(Charsets.UTF_8)),
                    "random.txt",
                    File(root, "bad_staging"),
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun blocksZipSlipEntriesAndFormatsDefaultBackupName() {
        val root = Files.createTempDirectory("minrime_sync_slip").toFile()
        try {
            val badZip = ByteArrayOutputStream().apply {
                ZipOutputStream(this).use { zos ->
                    zos.putNextEntry(ZipEntry("../../evil.userdb.txt"))
                    zos.write(sampleIceSnapshot.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }.toByteArray()

            assertThrows(SecurityException::class.java) {
                UserDictSyncManager.extractBackupToStaging(
                    ByteArrayInputStream(badZip),
                    "bad.zip",
                    File(root, "staging"),
                )
            }
            assertEquals(
                "minrime-backup-20270101.zip",
                UserDictSyncManager.defaultBackupFileName(LocalDate.of(2027, 1, 1)),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun bundlesAndRestoresAppPrefsAlongsideUserDictsInLocalBackupZip() {
        val root = Files.createTempDirectory("minrime_sync_prefs").toFile()
        try {
            val dictFile = File(root, "wanxiang_lite.userdb.txt").apply {
                writeText(sampleWanxiangSnapshot)
            }
            val originalPrefs = AppBackupPrefs(
                keyboardHeightDp = 305,
                fuzzyEnabled = true,
                fuzzyRuleIds = listOf("z_zh", "an_ang"),
                englishCandidatesEnabled = true,
                emojiSuggestionEnabled = false,
                keyCorrectionEnabled = true,
                contextPredictMode = "reorder",
                autoEncodeWordsEnabled = true,
                swipeBackspaceClearEnabled = true,
                preeditPosition = "inline_left",
                emojiUsage = listOf(UsageEntry("😄", 5, 10)),
                symbolUsage = listOf(UsageEntry("()", 3, 7)),
                phrases = listOf("我的常用语1", "Custom phrase 2"),
            )

            val zipOut = ByteArrayOutputStream()
            val summary = UserDictSyncManager.writeUserDictZip(
                snapshotFiles = listOf(dictFile),
                outputStream = zipOut,
                appPrefsJson = originalPrefs.encodeToJson(),
            )
            assertEquals(listOf("wanxiang_lite"), summary.dictNames)
            assertTrue(summary.hasAppPrefs)

            val staged = UserDictSyncManager.extractBackupToStaging(
                inputStream = ByteArrayInputStream(zipOut.toByteArray()),
                fileName = "minrime-backup-20270101.zip",
                stagingDir = File(root, "staging"),
                allowPrefsOnly = true,
            )
            assertEquals(1, staged.snapshots.size)
            val decoded = AppBackupPrefs.decodeFromJson(staged.appPrefsJson!!)
            assertNotNull(decoded)
            assertEquals(originalPrefs, decoded)

            // Prefs-only local backup succeeds when allowPrefsOnly=true, rejected when false (cloud sync).
            val prefsOnlyZip = ByteArrayOutputStream()
            val prefsOnlySummary = UserDictSyncManager.writeUserDictZip(
                snapshotFiles = emptyList(),
                outputStream = prefsOnlyZip,
                appPrefsJson = originalPrefs.encodeToJson(),
            )
            assertEquals(0, prefsOnlySummary.count)
            assertTrue(prefsOnlySummary.hasAppPrefs)

            val prefsOnlyStaged = UserDictSyncManager.extractBackupToStaging(
                inputStream = ByteArrayInputStream(prefsOnlyZip.toByteArray()),
                fileName = "prefs-only.zip",
                stagingDir = File(root, "staging_prefs_only"),
                allowPrefsOnly = true,
            )
            assertTrue(prefsOnlyStaged.snapshots.isEmpty())
            assertEquals(originalPrefs, AppBackupPrefs.decodeFromJson(prefsOnlyStaged.appPrefsJson!!))

            assertThrows(IllegalArgumentException::class.java) {
                UserDictSyncManager.extractBackupToStaging(
                    inputStream = ByteArrayInputStream(prefsOnlyZip.toByteArray()),
                    fileName = "prefs-only.zip",
                    stagingDir = File(root, "staging_strict"),
                    allowPrefsOnly = false,
                )
            }

            // Plain .userdb.txt remains backward-compatible with null appPrefsJson.
            val plainStaged = UserDictSyncManager.extractBackupToStaging(
                inputStream = ByteArrayInputStream(sampleIceSnapshot.toByteArray(Charsets.UTF_8)),
                fileName = "rime_ice.userdb.txt",
                stagingDir = File(root, "staging_plain"),
                allowPrefsOnly = true,
            )
            assertEquals(1, plainStaged.snapshots.size)
            assertNull(plainStaged.appPrefsJson)
            assertFalse(UserDictSyncSummary(listOf("rime_ice")).hasAppPrefs)
        } finally {
            root.deleteRecursively()
        }
    }
}

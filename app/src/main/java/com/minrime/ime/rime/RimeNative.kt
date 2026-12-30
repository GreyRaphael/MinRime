package com.minrime.ime.rime

/**
 * Thin JNI bridge to librime-build/jni/rime_jni.cc.
 * Loading failure is caught so the lightweight shell APK can still boot in English direct mode.
 */
object RimeNative {

    val isLibraryLoaded: Boolean

    init {
        isLibraryLoaded = try {
            System.loadLibrary("rime_jni")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun nativeStartup(sharedDir: String, userDir: String, appName: String): Boolean
    external fun nativeFinalize()
    external fun nativeDeploy(): Boolean
    external fun nativeSyncUserData(): Boolean
    external fun nativeCreateSession(): Long
    external fun nativeDestroySession(sessionId: Long)
    external fun nativeProcessKey(sessionId: Long, keycode: Int, mask: Int): Boolean
    external fun nativeClearComposition(sessionId: Long)
    external fun nativeGetCommit(sessionId: Long): String?
    external fun nativeGetContextJson(sessionId: Long, maxCandidates: Int): String?
    external fun nativeSelectCandidate(sessionId: Long, index: Int): Boolean
    external fun nativeDeleteCandidate(sessionId: Long, index: Int): Boolean
    external fun nativeSelectSchema(sessionId: Long, schemaId: String): Boolean
    external fun nativeGetCurrentSchema(sessionId: Long): String?
    external fun nativeGetSchemaListJson(): String
    external fun nativeSetOption(sessionId: Long, option: String, value: Boolean)
    external fun nativeGetOption(sessionId: Long, option: String): Boolean
}

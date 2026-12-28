package com.npreplica.manager.filemanager

import java.io.File
import java.security.MessageDigest

/**
 * SHA-256 hex for a file. Uses the JNI C++ implementation in
 * `src/main/cpp/native_sha256.cpp` when the library loaded, otherwise an
 * equivalent streaming MessageDigest pass. Both paths produce the same digest;
 * the native path avoids per-byte JVM overhead on multi-GB files.
 */
object NativeHash {
    private val loaded: Boolean = try {
        System.loadLibrary("npreplica")
        true
    } catch (t: Throwable) {
        false
    }

    @JvmStatic
    external fun nativeSha256Hex(path: String): String?

    fun isNativeAvailable(): Boolean = loaded

    fun sha256Hex(file: File): String {
        if (loaded) {
            try {
                val nativeResult = nativeSha256Hex(file.absolutePath)
                if (!nativeResult.isNullOrEmpty()) return nativeResult
            } catch (t: Throwable) {
                // fall through to the JVM streaming digest below
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

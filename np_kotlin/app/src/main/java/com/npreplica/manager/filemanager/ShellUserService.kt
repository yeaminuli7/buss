package com.npreplica.manager.filemanager

import com.npreplica.manager.shizuku.IShellService
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.system.exitProcess

/**
 * Shizuku user service. Runs inside the privileged Shizuku process, so the
 * shell it spawns inherits Shizuku's uid (adb/shell or root, depending on how
 * Shizuku was started). That is what gives the file manager read/write access
 * to /Android/data and /Android/obb of other apps.
 *
 * Protocol: exec() returns "EXIT:<code>\n" followed by merged stdout+stderr.
 */
class ShellUserService : IShellService.Stub() {
    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = StringBuilder()
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val buffer = CharArray(8192)
            while (true) {
                val read = reader.read(buffer)
                if (read <= 0) break
                output.append(buffer, 0, read)
            }
            val code = process.waitFor()
            "EXIT:$code\n$output"
        } catch (t: Throwable) {
            "EXIT:-1\n${t.message ?: t.toString()}"
        }
    }

    override fun destroy() {
        exitProcess(0)
    }
}

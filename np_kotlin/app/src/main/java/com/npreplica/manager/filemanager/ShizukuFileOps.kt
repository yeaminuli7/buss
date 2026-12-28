package com.npreplica.manager.filemanager

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.npreplica.manager.shizuku.IShellService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class ShellResult(val exitCode: Int, val output: String)

object ShizukuFileOps {

    private val binderDeferred = CompletableDeferred<IShellService>()

    @Volatile
    private var bound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null) {
                binderDeferred.complete(IShellService.Stub.asInterface(binder))
                bound = true
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bound = false
        }
    }

    fun isBinderAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (t: Throwable) {
        false
    }

    fun hasPermission(): Boolean = isBinderAlive() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun requestPermission(requestCode: Int) {
        try {
            Shizuku.requestPermission(requestCode)
        } catch (t: Throwable) {
            // Binder not present — the UI surfaces isBinderAlive() to the user.
        }
    }

    fun addPermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        try {
            Shizuku.addRequestPermissionResultListener(listener)
        } catch (t: Throwable) {
            // see requestPermission
        }
    }

    fun removePermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        try {
            Shizuku.removeRequestPermissionResultListener(listener)
        } catch (t: Throwable) {
            // nothing to clean up server-side
        }
    }

    fun isProtectedPath(path: String): Boolean =
        path.contains("/Android/data/") || path.contains("/Android/obb/")

    private fun ensureBound(context: Context) {
        if (bound || binderDeferred.isCompleted) return
        val component = ComponentName(context.packageName, ShellUserService::class.java.name)
        val args = Shizuku.UserServiceArgs(component)
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(true)
            .version(1)
        try {
            Shizuku.bindUserService(args, serviceConnection)
        } catch (t: Throwable) {
            binderDeferred.completeExceptionally(t)
        }
    }

    suspend fun exec(context: Context, command: String): ShellResult = withContext(Dispatchers.IO) {
        ensureBound(context.applicationContext)
        val service = binderDeferred.await()
        val raw = service.exec(command)
        val newline = raw.indexOf('\n')
        if (newline < 0) {
            ShellResult(-1, raw)
        } else {
            val code = raw.substring(5, newline).toIntOrNull() ?: -1
            ShellResult(code, raw.substring(newline + 1))
        }
    }

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    /**
     * Copies (or moves) [sourcePath] into [destDirPath] through the privileged
     * shell. Returns true when the operation was handled by Shizuku, false when
     * the caller should use plain java.io (no binder / no permission).
     */
    suspend fun privilegedCopy(context: Context, sourcePath: String, destDirPath: String, move: Boolean): Boolean {
        if (!hasPermission()) return false
        val destPath = if (destDirPath.endsWith("/")) destDirPath + sourcePath.substringAfterLast('/') else "$destDirPath/${sourcePath.substringAfterLast('/')}"
        val command = if (move) {
            "mv -f -- ${shellQuote(sourcePath)} ${shellQuote(destPath)}"
        } else {
            "mkdir -p -- ${shellQuote(destDirPath)} && cp -rf -- ${shellQuote(sourcePath)} ${shellQuote(destPath)}"
        }
        val result = runCatching { exec(context, command) }.getOrNull() ?: return false
        return result.exitCode == 0
    }

    suspend fun privilegedDelete(context: Context, path: String): Boolean {
        if (!hasPermission()) return false
        val result = runCatching { exec(context, "rm -rf -- ${shellQuote(path)}") }.getOrNull() ?: return false
        return result.exitCode == 0
    }

    fun openShizukuApp(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            ?: Intent(Intent.ACTION_MAIN).setClassName("moe.shizuku.privileged.api", "moe.shizuku.manager.MainActivity")
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }
}

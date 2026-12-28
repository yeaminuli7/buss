package com.npreplica.manager.filemanager

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * All filesystem mutations for the dual-pane manager. Every operation first
 * tries the privileged Shizuku shell for protected locations
 * (/Android/data, /Android/obb) and falls back to plain java.io otherwise.
 */
class FileRepository(private val context: Context) {

    fun internalRoot(): File = Environment.getExternalStorageDirectory()

    fun storageRoots(): List<StorageRoot> {
        val roots = mutableListOf<StorageRoot>()
        val internal = internalRoot()
        roots += StorageRoot("Internal storage", internal.absolutePath, RootKind.INTERNAL)
        // Secondary volumes (SD card / USB OTG) appear as siblings of
        // /storage/emulated and of "self".
        val storageDir = File("/storage")
        storageDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name != "emulated" && child.name != "self" && child.canRead()) {
                val kind = if (child.name.contains('-')) RootKind.SD_CARD else RootKind.USB_OTG
                roots += StorageRoot(
                    label = if (kind == RootKind.SD_CARD) "SD card (${child.name})" else "USB / volume (${child.name})",
                    path = child.absolutePath,
                    kind = kind
                )
            }
        }
        context.getExternalFilesDirs(null).mapNotNull { it?.absoluteFile }
            .forEach { externalFilesDir ->
                // externalFilesDir is .../Android/data/<pkg>/files — walk up to the volume root.
                var root: File? = externalFilesDir
                while (root != null && root.name != "Android") root = root.parentFile
                val volume = root?.parentFile
                if (volume != null && roots.none { it.path == volume.absolutePath }) {
                    roots += StorageRoot("External volume", volume.absolutePath, RootKind.SD_CARD)
                }
            }
        return roots.distinctBy { it.path }
    }

    suspend fun list(path: String, sort: SortMode): List<FileItem> = withContext(Dispatchers.IO) {
        val dir = File(path)
        val files = dir.listFiles()?.toList().orEmpty()
        files.map { FileItem.from(it) }.sortedWith(sort.comparator())
    }

    private fun copyFileLocal(source: File, dest: File) {
        dest.parentFile?.mkdirs()
        FileInputStream(source).use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
        dest.setLastModified(source.lastModified())
    }

    private fun copyLocal(source: File, destDir: File): File {
        val dest = File(destDir, source.name)
        if (source.isDirectory) {
            dest.mkdirs()
            source.listFiles()?.forEach { child -> copyLocal(child, dest) }
        } else {
            copyFileLocal(source, dest)
        }
        return dest
    }

    suspend fun copyTo(sourcePath: String, destDirPath: String): Boolean = withContext(Dispatchers.IO) {
        val source = File(sourcePath)
        val destDir = File(destDirPath)
        if (ShizukuFileOps.isProtectedPath(sourcePath) || ShizukuFileOps.isProtectedPath(destDirPath)) {
            if (ShizukuFileOps.privilegedCopy(context, sourcePath, destDirPath, move = false)) return@withContext true
        }
        try {
            if (source.isDirectory) copyLocal(source, destDir) else copyFileLocal(source, File(destDir, source.name))
            true
        } catch (t: Throwable) {
            false
        }
    }

    suspend fun moveTo(sourcePath: String, destDirPath: String): Boolean = withContext(Dispatchers.IO) {
        val source = File(sourcePath)
        val destDir = File(destDirPath)
        if (ShizukuFileOps.isProtectedPath(sourcePath) || ShizukuFileOps.isProtectedPath(destDirPath)) {
            if (ShizukuFileOps.privilegedCopy(context, sourcePath, destDirPath, move = true)) return@withContext true
        }
        try {
            val dest = File(destDir, source.name)
            if (source.renameTo(dest)) {
                true
            } else {
                copyLocal(source, destDir)
                source.deleteRecursively()
                true
            }
        } catch (t: Throwable) {
            false
        }
    }

    suspend fun delete(paths: Collection<String>): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        for (path in paths) {
            val file = File(path)
            val done = if (ShizukuFileOps.isProtectedPath(path) && ShizukuFileOps.hasPermission()) {
                ShizukuFileOps.privilegedDelete(context, path)
            } else {
                runCatching { file.deleteRecursively() }.getOrDefault(false)
            }
            if (done || !file.exists()) deleted++
        }
        deleted
    }

    suspend fun rename(path: String, newName: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(path)
        val dest = File(file.parentFile, newName)
        if (dest.exists()) return@withContext false
        try {
            file.renameTo(dest)
        } catch (t: Throwable) {
            false
        }
    }

    suspend fun createFolder(parentPath: String, name: String): File? = withContext(Dispatchers.IO) {
        val dir = File(File(parentPath), name)
        if (dir.mkdirs()) dir else null
    }

    suspend fun createFile(parentPath: String, name: String): File? = withContext(Dispatchers.IO) {
        val file = File(File(parentPath), name)
        try {
            file.parentFile?.mkdirs()
            if (file.createNewFile()) file else null
        } catch (t: Throwable) {
            null
        }
    }

    suspend fun extractArchive(archivePath: String, destDirPath: String): Int = withContext(Dispatchers.IO) {
        ArchiveUtil.extract(File(archivePath), File(destDirPath))
    }

    suspend fun compressToZip(sourcePaths: List<String>, destZipPath: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ArchiveUtil.compressZip(sourcePaths.map { File(it) }, File(destZipPath))
            true
        }.getOrDefault(false)
    }

    suspend fun sha256(path: String): String = withContext(Dispatchers.IO) {
        NativeHash.sha256Hex(File(path))
    }

    /** Byte-wise comparison with SHA-256 cross-check (native hash when available). */
    suspend fun compare(pathA: String, pathB: String): CompareResult = withContext(Dispatchers.IO) {
        val a = File(pathA)
        val b = File(pathB)
        val sizeA = a.length()
        val sizeB = b.length()
        var compared = 0L
        var differing = 0L
        var firstDiff = -1L
        FileInputStream(a).use { inputA ->
            FileInputStream(b).use { inputB ->
                val bufferA = ByteArray(64 * 1024)
                val bufferB = ByteArray(64 * 1024)
                var offset = 0L
                while (true) {
                    val readA = inputA.read(bufferA)
                    val readB = inputB.read(bufferB)
                    if (readA <= 0 && readB <= 0) break
                    val n = maxOf(readA, readB)
                    for (i in 0 until n) {
                        val byteA = if (i < readA) bufferA[i] else 0
                        val byteB = if (i < readB) bufferB[i] else 0
                        if (byteA != byteB) {
                            differing++
                            if (firstDiff < 0) firstDiff = offset + i
                        }
                    }
                    compared += n
                    offset += n
                    if (readA <= 0 || readB <= 0) {
                        differing += kotlin.math.abs(readA - readB).toLong().coerceAtLeast(0)
                        break
                    }
                }
            }
        }
        val shaA = NativeHash.sha256Hex(a)
        val shaB = NativeHash.sha256Hex(b)
        CompareResult(
            fileA = pathA,
            fileB = pathB,
            identical = sizeA == sizeB && differing == 0L && shaA == shaB,
            sizeA = sizeA,
            sizeB = sizeB,
            comparedBytes = compared,
            differingBytes = differing,
            firstDifferenceOffset = firstDiff,
            sha256A = shaA,
            sha256B = shaB
        )
    }
}

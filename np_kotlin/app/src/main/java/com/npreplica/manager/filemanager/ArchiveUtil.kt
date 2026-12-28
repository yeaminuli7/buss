package com.npreplica.manager.filemanager

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import kotlin.io.path.absolutePathString

/**
 * Archive listing / extraction / compression built on Apache Commons Compress
 * (ZIP, TAR, TAR.GZ/BZ2/XZ, 7Z) plus Junrar for RAR. Extraction always verifies
 * the canonical destination stays under the target directory (zip-slip guard).
 */
object ArchiveUtil {

    fun isArchive(name: String): Boolean {
        val e = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return e in setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar")
    }

    private fun entryKind(name: String): String {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".7z") -> "7z"
            lower.endsWith(".rar") -> "rar"
            lower.endsWith(".zip") -> "zip"
            lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ||
                lower.endsWith(".tar.bz2") || lower.endsWith(".tar.xz") || lower.endsWith(".gz") ||
                lower.endsWith(".bz2") || lower.endsWith(".xz") -> "tar"
            else -> "zip"
        }
    }

    private fun wrapTar(input: InputStream, name: String): InputStream {
        val lower = name.lowercase(Locale.ROOT)
        val buffered = BufferedInputStream(input)
        return when {
            lower.endsWith(".gz") || lower.endsWith(".tgz") -> GzipCompressorInputStream(buffered)
            lower.endsWith(".bz2") -> BZip2CompressorInputStream(buffered)
            lower.endsWith(".xz") -> XZCompressorInputStream(buffered)
            else -> buffered
        }
    }

    private fun safeTarget(destDir: File, entryName: String): File? {
        val target = File(destDir, entryName)
        val destCanonical = destDir.canonicalPath
        val targetCanonical = target.canonicalPath
        return if (targetCanonical.startsWith(destCanonical)) target else null
    }

    /** Returns entry names available in the archive without extracting. */
    fun listEntries(archive: File): List<String> {
        val out = mutableListOf<String>()
        when (entryKind(archive.name)) {
            "7z" -> SevenZFile(archive).use { sevenZ ->
                var entry = sevenZ.nextEntry
                while (entry != null) {
                    out += entry.name
                    entry = sevenZ.nextEntry
                }
            }
            "rar" -> {
                val rar = com.github.junrar.Archive(archive)
                rar.fileHeaders.forEach { out += it.fileName }
                rar.close()
            }
            "tar" -> TarArchiveInputStream(wrapTar(FileInputStream(archive), archive.name)).use { tar ->
                var entry: TarArchiveEntry? = tar.nextTarEntry
                while (entry != null) {
                    out += entry.name
                    entry = tar.nextTarEntry
                }
            }
            else -> ZipArchiveInputStream(FileInputStream(archive)).use { zip ->
                var entry: ZipArchiveEntry? = zip.nextZipEntry
                while (entry != null) {
                    out += entry.name
                    entry = zip.nextZipEntry
                }
            }
        }
        return out
    }

    /** Extracts [archive] into [destDir]; returns the number of files written. */
    fun extract(archive: File, destDir: File): Int {
        destDir.mkdirs()
        var written = 0
        val buffer = ByteArray(64 * 1024)
        when (entryKind(archive.name)) {
            "7z" -> SevenZFile(archive).use { sevenZ ->
                var entry = sevenZ.nextEntry
                while (entry != null) {
                    val target = safeTarget(destDir, entry.name)
                    if (target != null) {
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().use { out ->
                                while (true) {
                                    val read = sevenZ.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                }
                            }
                            written++
                        }
                    }
                    entry = sevenZ.nextEntry
                }
            }
            "rar" -> {
                val rar = com.github.junrar.Archive(archive)
                rar.fileHeaders.forEach { header ->
                    val target = safeTarget(destDir, header.fileName)
                    if (target != null && !header.isDirectory) {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out -> rar.extractFile(header, out) }
                        written++
                    }
                }
                rar.close()
            }
            "tar" -> TarArchiveInputStream(wrapTar(FileInputStream(archive), archive.name)).use { tar ->
                var entry: TarArchiveEntry? = tar.nextTarEntry
                while (entry != null) {
                    val target = safeTarget(destDir, entry.name)
                    if (target != null) {
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().use { out ->
                                var read = tar.read(buffer)
                                while (read > 0) {
                                    out.write(buffer, 0, read)
                                    read = tar.read(buffer)
                                }
                            }
                            target.setLastModified(entry.lastModifiedDate.time)
                            written++
                        }
                    }
                    entry = tar.nextTarEntry
                }
            }
            else -> ZipArchiveInputStream(FileInputStream(archive)).use { zip ->
                var entry: ZipArchiveEntry? = zip.nextZipEntry
                while (entry != null) {
                    val target = safeTarget(destDir, entry.name)
                    if (target != null) {
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().use { out ->
                                var read = zip.read(buffer)
                                while (read > 0) {
                                    out.write(buffer, 0, read)
                                    read = zip.read(buffer)
                                }
                            }
                            target.setLastModified(entry.time)
                            written++
                        }
                    }
                    entry = zip.nextZipEntry
                }
            }
        }
        return written
    }

    /** Creates a ZIP containing [sources] (directories are added recursively). */
    fun compressZip(sources: List<File>, destZip: File): Long {
        destZip.parentFile?.mkdirs()
        ZipArchiveOutputStream(destZip).use { zipOut ->
            zipOut.setLevel(6)
            for (source in sources) {
                if (source.isDirectory) {
                    source.walkTopDown().filter { it.isFile }.forEach { file ->
                        val rel = file.path.substringAfter(source.path).trimStart('/', '\\')
                        val entry = ZipArchiveEntry(file, rel)
                        entry.time = file.lastModified()
                        zipOut.putArchiveEntry(entry)
                        file.inputStream().use { it.copyTo(zipOut) }
                        zipOut.closeArchiveEntry()
                    }
                } else if (source.isFile) {
                    val entry = ZipArchiveEntry(source, source.name)
                    entry.time = source.lastModified()
                    zipOut.putArchiveEntry(entry)
                    source.inputStream().use { it.copyTo(zipOut) }
                    zipOut.closeArchiveEntry()
                }
            }
        }
        return destZip.length()
    }
}

package com.npreplica.manager.filemanager

import java.io.File
import java.util.Locale

data class FileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val extension: String
) {
    val isArchive: Boolean
        get() = extension in setOf("zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar")

    companion object {
        fun from(file: File): FileItem = FileItem(
            name = file.name.ifEmpty { file.path },
            path = file.absolutePath,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isFile) file.length() else file.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L,
            modifiedMs = file.lastModified(),
            extension = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        )
    }
}

enum class SortMode(val label: String) {
    NAME("Name"),
    NAME_DESC("Name ↓"),
    SIZE_DESC("Size ↓"),
    SIZE_ASC("Size ↑"),
    MODIFIED_DESC("Modified ↓"),
    MODIFIED_ASC("Modified ↑"),
    TYPE("Type");

    fun comparator(): Comparator<FileItem> = when (this) {
        NAME -> compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) })
        NAME_DESC -> compareByDescending<FileItem> { it.isDirectory }.thenByDescending { it.name.lowercase(Locale.ROOT) }
        SIZE_DESC -> compareByDescending<FileItem> { it.sizeBytes }
        SIZE_ASC -> compareBy<FileItem> { it.sizeBytes }
        MODIFIED_DESC -> compareByDescending<FileItem> { it.modifiedMs }
        MODIFIED_ASC -> compareBy<FileItem> { it.modifiedMs }
        TYPE -> compareBy({ it.extension }, { it.name.lowercase(Locale.ROOT) })
    }
}

data class StorageRoot(val label: String, val path: String, val kind: RootKind)

enum class RootKind { INTERNAL, SD_CARD, USB_OTG, APP_PRIVATE }

data class PaneTab(val path: String, val title: String)

data class Bookmark(val name: String, val path: String)

data class CompareResult(
    val fileA: String,
    val fileB: String,
    val identical: Boolean,
    val sizeA: Long,
    val sizeB: Long,
    val comparedBytes: Long,
    val differingBytes: Long,
    val firstDifferenceOffset: Long,
    val sha256A: String,
    val sha256B: String
)

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var i = -1
    while (value >= 1024 && i < units.lastIndex) {
        value /= 1024
        i++
    }
    return String.format(Locale.ROOT, "%.2f %s", value, units[i])
}

package com.npreplica.manager.filemanager

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Persistent pane bookmarks backed by SharedPreferences (written by the dual-pane UI). */
class BookmarksStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("dual_pane_bookmarks", Context.MODE_PRIVATE)

    private val _bookmarks = MutableStateFlow(load())
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks

    private fun load(): List<Bookmark> {
        val raw = prefs.getString(KEY, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val parts = line.split('|', limit = 2)
            if (parts.size == 2) Bookmark(parts[0], parts[1]) else null
        }
    }

    fun add(bookmark: Bookmark) {
        val current = _bookmarks.value.filterNot { it.path == bookmark.path } + bookmark
        save(current)
    }

    fun remove(path: String) {
        save(_bookmarks.value.filterNot { it.path == path })
    }

    private fun save(list: List<Bookmark>) {
        _bookmarks.value = list
        prefs.edit().putString(KEY, list.joinToString("\n") { "${it.name}|${it.path}" }).apply()
    }

    companion object {
        private const val KEY = "bookmarks_v1"
    }
}

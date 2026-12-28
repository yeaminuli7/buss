package com.npreplica.manager.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.npreplica.manager.apktools.ApkTools
import com.npreplica.manager.filemanager.Bookmark
import com.npreplica.manager.filemanager.BookmarksStore
import com.npreplica.manager.filemanager.FileItem
import com.npreplica.manager.filemanager.FileRepository
import com.npreplica.manager.filemanager.PaneTab
import com.npreplica.manager.filemanager.ShizukuFileOps
import com.npreplica.manager.filemanager.SortMode
import com.npreplica.manager.filemanager.StorageRoot
import com.npreplica.manager.filemanager.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Mutable state for one file-manager pane (tabs, history, selection, sort). */
class PaneState(initialPath: String) {
    var tabs by mutableStateOf(listOf(PaneTab(initialPath, File(initialPath).name.ifEmpty { initialPath })))
    var activeIndex by mutableIntStateOf(0)
    var history by mutableStateOf<List<String>>(emptyList())
    var selected by mutableStateOf<Set<String>>(emptySet())
    var sortMode by mutableStateOf(SortMode.NAME)
    var refreshTick by mutableIntStateOf(0)

    val currentPath: String get() = tabs.getOrElse(activeIndex) { tabs.first() }.path

    fun navigate(path: String) {
        if (path == currentPath) return
        history = history + currentPath
        val updated = tabs.toMutableList()
        updated[activeIndex] = PaneTab(path, File(path).name.ifEmpty { path })
        tabs = updated
        selected = emptySet()
    }

    fun goBack(): Boolean {
        val previous = history.lastOrNull() ?: return false
        history = history.dropLast(1)
        val updated = tabs.toMutableList()
        updated[activeIndex] = PaneTab(previous, File(previous).name.ifEmpty { previous })
        tabs = updated
        selected = emptySet()
        return true
    }

    fun jumpToHistoryIndex(index: Int) {
        if (index !in tabs.indices) return
        activeIndex = index
        selected = emptySet()
    }

    fun openNewTab(path: String = currentPath) {
        tabs = tabs + PaneTab(path, File(path).name.ifEmpty { path })
        activeIndex = tabs.lastIndex
        selected = emptySet()
    }

    fun closeTab(index: Int) {
        if (tabs.size <= 1 || index !in tabs.indices) return
        val updated = tabs.toMutableList()
        updated.removeAt(index)
        tabs = updated
        activeIndex = when {
            activeIndex > index -> activeIndex - 1
            activeIndex > tabs.lastIndex -> tabs.lastIndex
            else -> activeIndex
        }
        selected = emptySet()
    }

    fun toggleSelected(path: String) {
        selected = if (path in selected) selected - path else selected + path
    }

    fun refresh() {
        refreshTick++
    }
}

private data class DragPayload(val item: FileItem, val sourcePane: Int)
private data class PendingRename(val pane: Int, val item: FileItem)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DualPaneFileManager(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repository = remember { FileRepository(context.applicationContext) }
    val bookmarksStore = remember { BookmarksStore(context.applicationContext) }
    val bookmarks by bookmarksStore.bookmarks.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp >= configuration.screenHeightDp

    val internalPath = remember { repository.internalRoot().absolutePath }
    val leftPane = remember { PaneState(internalPath) }
    val rightPane = remember { PaneState(internalPath) }
    val panes = remember(leftPane, rightPane) { listOf(leftPane, rightPane) }

    var roots by remember { mutableStateOf<List<StorageRoot>>(emptyList()) }
    var portraitPane by remember { mutableIntStateOf(0) }
    var filterQuery by remember { mutableStateOf("") }
    var shizukuGranted by remember { mutableStateOf(ShizukuFileOps.hasPermission()) }
    var shizukuAlive by remember { mutableStateOf(ShizukuFileOps.isBinderAlive()) }
    var dragPayload by remember { mutableStateOf<DragPayload?>(null) }
    var dragPosition by remember { mutableStateOf(Offset.Zero) }
    var leftBounds by remember { mutableStateOf<Rect?>(null) }
    var rightBounds by remember { mutableStateOf<Rect?>(null) }
    var renameTarget by remember { mutableStateOf<PendingRename?>(null) }
    var newFolderPane by remember { mutableStateOf<Int?>(null) }
    var newFilePane by remember { mutableStateOf<Int?>(null) }
    var propertiesItem by remember { mutableStateOf<FileItem?>(null) }
    var deleteTargets by remember { mutableStateOf<Pair<Int, List<String>>?>(null) }
    var compareText by remember { mutableStateOf<String?>(null) }
    var toolRequest by remember { mutableStateOf<ToolRequest?>(null) }
    var showToolsHub by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        roots = repository.storageRoots()
        while (true) {
            shizukuAlive = ShizukuFileOps.isBinderAlive()
            shizukuGranted = ShizukuFileOps.hasPermission()
            delay(3000)
        }
    }

    val permissionListener = remember {
        object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                shizukuGranted = grantResult == PackageManager.PERMISSION_GRANTED
            }
        }
    }
    DisposableEffect(Unit) {
        ShizukuFileOps.addPermissionListener(permissionListener)
        onDispose { ShizukuFileOps.removePermissionListener(permissionListener) }
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun copySelected(sourceIndex: Int, move: Boolean) {
        val source = panes[sourceIndex]
        val dest = panes[1 - sourceIndex]
        val paths = source.selected.toList()
        if (paths.isEmpty()) {
            toast("No selection in source pane")
            return
        }
        scope.launch {
            var ok = 0
            for (path in paths) {
                val success = if (move) repository.moveTo(path, dest.currentPath) else repository.copyTo(path, dest.currentPath)
                if (success) ok++
            }
            toast("$ok/${paths.size} ${if (move) "moved" else "copied"}")
            source.selected = emptySet()
            source.refresh()
            dest.refresh()
        }
    }

    fun compareSelected() {
        val a = leftPane.selected.firstOrNull()
        val b = rightPane.selected.firstOrNull()
        if (a == null || b == null) {
            toast("Select one file in each pane, then Compare")
            return
        }
        scope.launch {
            val result = repository.compare(a, b)
            compareText = buildString {
                appendLine(if (result.identical) "IDENTICAL" else "DIFFERENT")
                appendLine()
                appendLine("A: ${result.fileA}")
                appendLine("B: ${result.fileB}")
                appendLine("Size A: ${formatBytes(result.sizeA)}")
                appendLine("Size B: ${formatBytes(result.sizeB)}")
                appendLine("Compared: ${formatBytes(result.comparedBytes)}")
                appendLine("Differing bytes: ${result.differingBytes}")
                if (result.firstDifferenceOffset >= 0) appendLine("First difference at offset ${result.firstDifferenceOffset}")
                appendLine()
                appendLine("SHA-256 A: ${result.sha256A}")
                appendLine("SHA-256 B: ${result.sha256B}")
            }
        }
    }

    fun activePaneIndex(): Int = if (isLandscape) 0 else portraitPane

    fun firstSelectedFile(paneIndex: Int): File? =
        panes[paneIndex].selected.firstOrNull()?.let { File(it) }

    fun firstFileWithExtension(paneIndex: Int, extension: String): File? =
        File(panes[paneIndex].currentPath).listFiles()
            ?.firstOrNull { it.isFile && it.extension.equals(extension, ignoreCase = true) }

    fun resolveToolFile(paneIndex: Int, extensions: List<String>): File? {
        firstSelectedFile(paneIndex)?.let { selected ->
            if (extensions.any { selected.extension.equals(it, ignoreCase = true) }) return selected
        }
        for (ext in extensions) {
            firstFileWithExtension(paneIndex, ext)?.let { return it }
        }
        return null
    }

    fun openTool(kind: ToolKind, paneOverride: Int? = null) {
        val paneIndex = paneOverride ?: activePaneIndex()
        when (kind) {
            ToolKind.APK_INFO, ToolKind.APK_EDITOR, ToolKind.AXML_VIEWER, ToolKind.SIGN_APK -> {
                val target = resolveToolFile(paneIndex, listOf("apk"))
                if (target == null) {
                    toast("No APK selected or found in current folder")
                    return
                }
                toolRequest = ToolRequest(kind, file = target, paneIndex = paneIndex)
            }
            ToolKind.CONVERT_BUNDLE -> {
                val target = resolveToolFile(paneIndex, listOf("apks", "xapk"))
                if (target == null) {
                    toast("No .apks/.xapk selected or found in current folder")
                    return
                }
                toolRequest = ToolRequest(kind, file = target, paneIndex = paneIndex)
            }
            ToolKind.APK_COMPARE -> {
                val a = resolveToolFile(0, listOf("apk"))
                val b = resolveToolFile(1, listOf("apk"))
                if (a == null || b == null || a.absolutePath == b.absolutePath) {
                    toast("Select one APK in each pane, then APK Compare")
                    return
                }
                toolRequest = ToolRequest(kind, file = a, secondFile = b, paneIndex = 0)
            }
            ToolKind.DEX_TOOLS -> {
                toolRequest = ToolRequest(kind, file = firstSelectedFile(paneIndex), paneIndex = paneIndex)
            }
            ToolKind.TOOLBOX, ToolKind.DEVICE_INFO -> {
                toolRequest = ToolRequest(kind, paneIndex = paneIndex)
            }
        }
        showToolsHub = false
    }

    fun extractApkFile(target: File) {
        scope.launch(Dispatchers.IO) {
            try {
                val dest = ApkTools.extractApk(target)
                toast("Extracted to ${dest.name}")
            } catch (t: Throwable) {
                toast("Extract failed: ${t.message}")
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = modifier.fillMaxSize()
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("NP Manager Replica", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(if (isLandscape) "Dual pane" else if (portraitPane == 0) "Left pane" else "Right pane",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    OutlinedButton(onClick = { showToolsHub = true }) {
                        Icon(AppIcons.Archive, contentDescription = "Tools", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tools")
                    }
                }

                // Storage roots + filter
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    roots.forEach { root ->
                        AssistChip(
                            onClick = {
                                panes[if (isLandscape) 0 else portraitPane].navigate(root.path)
                            },
                            label = { Text(root.label) },
                            leadingIcon = { Icon(AppIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    placeholder = { Text("Filter files in both panes") },
                    leadingIcon = { Icon(AppIcons.Search, contentDescription = "Filter") },
                    singleLine = true
                )

                // Permission / Shizuku status band
                PermissionBand(
                    shizukuAlive = shizukuAlive,
                    shizukuGranted = shizukuGranted,
                    onRequestShizuku = {
                        ShizukuFileOps.requestPermission(1001)
                        scope.launch { snackbar.showSnackbar("Shizuku permission requested — approve in Shizuku") }
                    },
                    onOpenShizuku = {
                        if (!ShizukuFileOps.openShizukuApp(context)) toast("Shizuku manager not found")
                    }
                )

                // Cross-pane action bar
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ActionButton("Copy L→R", AppIcons.ContentCopy, enabled = leftPane.selected.isNotEmpty()) { copySelected(0, move = false) }
                    ActionButton("Copy R→L", AppIcons.ContentCopy, enabled = rightPane.selected.isNotEmpty()) { copySelected(1, move = false) }
                    ActionButton("Move L→R", AppIcons.ContentCut, enabled = leftPane.selected.isNotEmpty()) { copySelected(0, move = true) }
                    ActionButton("Move R→L", AppIcons.ContentCut, enabled = rightPane.selected.isNotEmpty()) { copySelected(1, move = true) }
                    ActionButton("Compare", AppIcons.CompareArrows, enabled = leftPane.selected.isNotEmpty() && rightPane.selected.isNotEmpty()) { compareSelected() }
                    ActionButton("Delete", AppIcons.Delete, enabled = leftPane.selected.isNotEmpty() || rightPane.selected.isNotEmpty()) {
                        if (leftPane.selected.isNotEmpty()) deleteTargets = 0 to leftPane.selected.toList()
                        else deleteTargets = 1 to rightPane.selected.toList()
                    }
                    ActionButton("Folder", AppIcons.CreateNewFolder) {
                        newFolderPane = if (isLandscape) 0 else portraitPane
                    }
                    ActionButton("File", AppIcons.InsertDriveFile) {
                        newFilePane = if (isLandscape) 0 else portraitPane
                    }
                    ActionButton("ZIP", AppIcons.Archive, enabled = leftPane.selected.isNotEmpty() || rightPane.selected.isNotEmpty()) {
                        val sourcePane = if (leftPane.selected.isNotEmpty()) leftPane else rightPane
                        val sourceIndex = if (leftPane.selected.isNotEmpty()) 0 else 1
                        val destPane = panes[1 - sourceIndex]
                        val first = File(sourcePane.selected.first())
                        val destZip = File(destPane.currentPath, "${first.name.substringBeforeLast('.')}.zip")
                        scope.launch {
                            val ok = repository.compressToZip(sourcePane.selected.toList(), destZip.absolutePath)
                            toast(if (ok) "ZIP created: ${destZip.name}" else "ZIP failed")
                            destPane.refresh()
                        }
                    }
                    ActionButton("APK Tools", AppIcons.InsertDriveFile) { openTool(ToolKind.APK_INFO) }
                    ActionButton("DEX", AppIcons.Archive) { openTool(ToolKind.DEX_TOOLS) }
                }

                // Bookmarks row
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(AppIcons.Bookmark, contentDescription = "Bookmarks", tint = MaterialTheme.colorScheme.primary)
                    bookmarks.forEach { bookmark ->
                        AssistChip(
                            onClick = { panes[if (isLandscape) 0 else portraitPane].navigate(bookmark.path) },
                            label = { Text(bookmark.name, maxLines = 1) }
                        )
                    }
                    TextButton(onClick = {
                        val pane = panes[if (isLandscape) 0 else portraitPane]
                        bookmarksStore.add(Bookmark(File(pane.currentPath).name.ifEmpty { pane.currentPath }, pane.currentPath))
                        toast("Bookmark added")
                    }) {
                        Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Bookmark")
                    }
                }

                if (!isLandscape) {
                    TabRow(selectedTabIndex = portraitPane) {
                        Tab(selected = portraitPane == 0, onClick = { portraitPane = 0 }, text = { Text("Left") })
                        Tab(selected = portraitPane == 1, onClick = { portraitPane = 1 }, text = { Text("Right") })
                    }
                }
                HorizontalDivider()

                // Panes
                if (isLandscape) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxSize()
                                .onGloballyPositioned { leftBounds = it.boundsInRoot() }
                        ) {
                            PaneContent(
                                pane = leftPane, paneIndex = 0,
                                repository = repository,
                                filterQuery = filterQuery,
                                onDragPayload = { payload, startOffset ->
                                    dragPayload = payload
                                    dragPosition = startOffset
                                },
                                onDragMoved = { dragPosition = it },
                                onDragEnd = { endOffset ->
                                    val payload = dragPayload
                                    dragPayload = null
                                    if (payload != null && payload.sourcePane == 0) {
                                        val target = rightBounds
                                        if (target != null && target.contains(endOffset)) {
                                            scope.launch {
                                                val ok = repository.copyTo(payload.item.path, rightPane.currentPath)
                                                toast(if (ok) "Copied ${payload.item.name}" else "Drag copy failed")
                                                rightPane.refresh()
                                            }
                                        }
                                    }
                                },
                                onRename = { renameTarget = PendingRename(0, it) },
                                onProperties = { propertiesItem = it },
                                onDeleteRequest = { path -> deleteTargets = 0 to listOf(path) },
                                onExtract = { item ->
                                    scope.launch {
                                        val count = repository.extractArchive(item.path, leftPane.currentPath)
                                        toast("Extracted $count files")
                                        leftPane.refresh()
                                    }
                                },
                                onTool = { kind, item ->
                                    toolRequest = ToolRequest(kind, file = File(item.path), paneIndex = 0)
                                },
                                onExtractApk = { target -> extractApkFile(target) }
                            )
                        }
                        VerticalDivider()
                        Box(
                            modifier = Modifier.weight(1f).fillMaxSize()
                                .onGloballyPositioned { rightBounds = it.boundsInRoot() }
                        ) {
                            PaneContent(
                                pane = rightPane, paneIndex = 1,
                                repository = repository,
                                filterQuery = filterQuery,
                                onDragPayload = { payload, startOffset ->
                                    dragPayload = payload
                                    dragPosition = startOffset
                                },
                                onDragMoved = { dragPosition = it },
                                onDragEnd = { endOffset ->
                                    val payload = dragPayload
                                    dragPayload = null
                                    if (payload != null && payload.sourcePane == 1) {
                                        val target = leftBounds
                                        if (target != null && target.contains(endOffset)) {
                                            scope.launch {
                                                val ok = repository.copyTo(payload.item.path, leftPane.currentPath)
                                                toast(if (ok) "Copied ${payload.item.name}" else "Drag copy failed")
                                                leftPane.refresh()
                                            }
                                        }
                                    }
                                },
                                onRename = { renameTarget = PendingRename(1, it) },
                                onProperties = { propertiesItem = it },
                                onDeleteRequest = { path -> deleteTargets = 1 to listOf(path) },
                                onExtract = { item ->
                                    scope.launch {
                                        val count = repository.extractArchive(item.path, rightPane.currentPath)
                                        toast("Extracted $count files")
                                        rightPane.refresh()
                                    }
                                },
                                onTool = { kind, item ->
                                    toolRequest = ToolRequest(kind, file = File(item.path), paneIndex = 1)
                                },
                                onExtractApk = { target -> extractApkFile(target) }
                            )
                        }
                    }
                } else {
                    val activePane = panes[portraitPane]
                    Box(modifier = Modifier.fillMaxSize()) {
                        PaneContent(
                            pane = activePane, paneIndex = portraitPane,
                            repository = repository,
                            filterQuery = filterQuery,
                            onDragPayload = { payload, startOffset ->
                                dragPayload = payload
                                dragPosition = startOffset
                            },
                            onDragMoved = { dragPosition = it },
                            onDragEnd = {
                                dragPayload = null
                                // In portrait the other pane is one tab away; cross-pane
                                // copy is available from the action bar instead.
                            },
                            onRename = { renameTarget = PendingRename(portraitPane, it) },
                            onProperties = { propertiesItem = it },
                            onDeleteRequest = { path -> deleteTargets = portraitPane to listOf(path) },
                            onExtract = { item ->
                                scope.launch {
                                    val count = repository.extractArchive(item.path, activePane.currentPath)
                                    toast("Extracted $count files")
                                    activePane.refresh()
                                }
                            },
                            onTool = { kind, item ->
                                toolRequest = ToolRequest(kind, file = File(item.path), paneIndex = portraitPane)
                            },
                            onExtractApk = { target -> extractApkFile(target) }
                        )
                    }
                }
            }

            // Drag ghost following the finger
            dragPayload?.let { payload ->
                Card(
                    modifier = Modifier
                        .offset { IntOffset(dragPosition.x.toInt(), dragPosition.y.toInt()) }
                        .padding(8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Text(
                        text = payload.item.name,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
            }

            // ---- Tool screens overlay ----
            if (showToolsHub && toolRequest == null) {
                ToolsHubScreen(onBack = { showToolsHub = false }, onPick = { kind -> openTool(kind) })
            }
            toolRequest?.let { request ->
                val paneForTool = panes[request.paneIndex]
                when (request.kind) {
                    ToolKind.APK_INFO -> {
                        val target = request.file
                        if (target != null) {
                            ApkInfoScreen(
                                file = target,
                                onBack = { toolRequest = null },
                                onEditManifest = { edited ->
                                    toolRequest = ToolRequest(ToolKind.APK_EDITOR, file = edited, paneIndex = request.paneIndex)
                                },
                                onViewManifest = { viewed ->
                                    toolRequest = ToolRequest(ToolKind.AXML_VIEWER, file = viewed, paneIndex = request.paneIndex)
                                }
                            )
                        }
                    }
                    ToolKind.APK_EDITOR -> request.file?.let { target ->
                        ApkEditorScreen(file = target, onBack = { toolRequest = null }, onFinished = { paneForTool.refresh() })
                    }
                    ToolKind.AXML_VIEWER -> request.file?.let { target ->
                        AxmlViewerScreen(file = target, onBack = { toolRequest = null })
                    }
                    ToolKind.SIGN_APK -> request.file?.let { target ->
                        SignApkScreen(file = target, onBack = { toolRequest = null }, onFinished = { paneForTool.refresh() })
                    }
                    ToolKind.APK_COMPARE -> {
                        val first = request.file
                        val second = request.secondFile
                        if (first != null && second != null) {
                            ApkCompareScreen(fileA = first, fileB = second, onBack = { toolRequest = null })
                        }
                    }
                    ToolKind.CONVERT_BUNDLE -> request.file?.let { target ->
                        ConvertBundleScreen(file = target, onBack = { toolRequest = null }, onFinished = { paneForTool.refresh() })
                    }
                    ToolKind.DEX_TOOLS -> {
                        DexToolsScreen(
                            file = request.file,
                            currentDir = File(paneForTool.currentPath),
                            selectedPaths = paneForTool.selected,
                            onBack = { toolRequest = null },
                            onFinished = { paneForTool.refresh() }
                        )
                    }
                    ToolKind.TOOLBOX -> ToolboxScreen(onBack = { toolRequest = null })
                    ToolKind.DEVICE_INFO -> DeviceInfoScreen(onBack = { toolRequest = null })
                }
            }
        }
    }

    // ---- Dialogs ----
    renameTarget?.let { target ->
        var name by remember(target.item.path) { mutableStateOf(target.item.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("New name") })
            },
            confirmButton = {
                TextButton(onClick = {
                    val pane = panes[target.pane]
                    scope.launch {
                        val ok = repository.rename(target.item.path, name.trim())
                        toast(if (ok) "Renamed" else "Rename failed")
                        pane.refresh()
                    }
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    newFolderPane?.let { paneIndex ->
        var name by remember(paneIndex) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFolderPane = null },
            title = { Text("New folder") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Folder name") }) },
            confirmButton = {
                TextButton(onClick = {
                    val pane = panes[paneIndex]
                    scope.launch {
                        val created = repository.createFolder(pane.currentPath, name.trim())
                        toast(if (created != null) "Folder created" else "Create failed")
                        pane.refresh()
                    }
                    newFolderPane = null
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newFolderPane = null }) { Text("Cancel") } }
        )
    }

    newFilePane?.let { paneIndex ->
        var name by remember(paneIndex) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFilePane = null },
            title = { Text("New file") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("File name") }) },
            confirmButton = {
                TextButton(onClick = {
                    val pane = panes[paneIndex]
                    scope.launch {
                        val created = repository.createFile(pane.currentPath, name.trim())
                        toast(if (created != null) "File created" else "Create failed")
                        pane.refresh()
                    }
                    newFilePane = null
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newFilePane = null }) { Text("Cancel") } }
        )
    }

    propertiesItem?.let { item ->
        val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT) }
        AlertDialog(
            onDismissRequest = { propertiesItem = null },
            title = { Text(item.name) },
            text = {
                Text(
                    buildString {
                        appendLine("Path: ${item.path}")
                        appendLine("Type: ${if (item.isDirectory) "Folder" else item.extension.uppercase(Locale.ROOT).ifEmpty { "File" }}")
                        appendLine("Size: ${formatBytes(item.sizeBytes)}")
                        appendLine("Modified: ${dateFormat.format(Date(item.modifiedMs))}")
                    }
                )
            },
            confirmButton = { TextButton(onClick = { propertiesItem = null }) { Text("OK") } }
        )
    }

    deleteTargets?.let { (paneIndex, paths) ->
        AlertDialog(
            onDismissRequest = { deleteTargets = null },
            title = { Text("Delete ${paths.size} item(s)?") },
            text = { Text(paths.joinToString("\n")) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val count = repository.delete(paths)
                        toast("Deleted $count item(s)")
                        panes[paneIndex].selected = emptySet()
                        panes[paneIndex].refresh()
                    }
                    deleteTargets = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTargets = null }) { Text("Cancel") } }
        )
    }

    compareText?.let { text ->
        AlertDialog(
            onDismissRequest = { compareText = null },
            title = { Text("Compare result") },
            text = {
                Box(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                    LazyColumn {
                        items(text.lines()) { line -> Text(line, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { compareText = null }) { Text("OK") } }
        )
    }
}

@Composable
private fun ActionButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, maxLines = 1)
    }
}

@Composable
private fun PermissionBand(
    shizukuAlive: Boolean,
    shizukuGranted: Boolean,
    onRequestShizuku: () -> Unit,
    onOpenShizuku: () -> Unit
) {
    val context = LocalContext.current
    val allFilesGranted = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
    if (allFilesGranted && shizukuGranted) return
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!allFilesGranted) {
                Text("All-files access is off — file listing is limited to app-visible storage.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                        context.startActivity(intent)
                    } catch (t: Throwable) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }) { Text("Grant all-files access") }
            }
            Text(
                when {
                    !shizukuAlive -> "Shizuku: not running. Start Shizuku (wireless debugging/adb), then authorize this app for /Android/data access."
                    !shizukuGranted -> "Shizuku: running, permission not granted to this app."
                    else -> "Shizuku: authorized — privileged file operations active."
                },
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRequestShizuku, enabled = shizukuAlive && !shizukuGranted) { Text("Request Shizuku") }
                OutlinedButton(onClick = onOpenShizuku) { Text("Open Shizuku") }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneContent(
    pane: PaneState,
    paneIndex: Int,
    repository: FileRepository,
    filterQuery: String,
    onDragPayload: (DragPayload, Offset) -> Unit,
    onDragMoved: (Offset) -> Unit,
    onDragEnd: (Offset) -> Unit,
    onRename: (FileItem) -> Unit,
    onProperties: (FileItem) -> Unit,
    onDeleteRequest: (String) -> Unit,
    onExtract: (FileItem) -> Unit,
    onTool: (ToolKind, FileItem) -> Unit = { _, _ -> },
    onExtractApk: (File) -> Unit = {}
) {
    val context = LocalContext.current
    var items by remember(paneIndex) { mutableStateOf<List<FileItem>>(emptyList()) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(pane.currentPath, pane.sortMode, pane.refreshTick) {
        items = repository.list(pane.currentPath, pane.sortMode)
    }

    val visibleItems = remember(items, filterQuery) {
        if (filterQuery.isBlank()) items else items.filter { it.name.contains(filterQuery, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Tabs for this pane
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(pane.tabs.indices.toList(), key = { "tab-$paneIndex-$it-${pane.tabs.getOrNull(it)?.path}" }) { index ->
                val tab = pane.tabs[index]
                AssistChip(
                    onClick = { pane.jumpToHistoryIndex(index) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (index == pane.activeIndex) "▸ ${tab.title}" else tab.title,
                                fontWeight = if (index == pane.activeIndex) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1
                            )
                            if (pane.tabs.size > 1) {
                                Icon(
                                    AppIcons.Close,
                                    contentDescription = "Close tab",
                                    modifier = Modifier.size(14.dp).padding(start = 4.dp)
                                )
                            }
                        }
                    },
                    trailingIcon = if (pane.tabs.size > 1) {
                        {
                            IconButton(onClick = { pane.closeTab(index) }, modifier = Modifier.size(20.dp)) {
                                Icon(AppIcons.Close, contentDescription = "Close tab", modifier = Modifier.size(14.dp))
                            }
                        }
                    } else null
                )
            }
            item {
                IconButton(onClick = { pane.openNewTab() }) {
                    Icon(AppIcons.Add, contentDescription = "New tab")
                }
            }
        }

        // Path bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { pane.goBack() }, enabled = pane.history.isNotEmpty()) {
                Icon(AppIcons.ArrowBack, contentDescription = "Back")
            }
            IconButton(onClick = {
                val parent = File(pane.currentPath).parent
                if (parent != null) pane.navigate(parent)
            }) {
                Icon(AppIcons.ArrowUpward, contentDescription = "Up")
            }
            Text(
                text = pane.currentPath,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box {
                IconButton(onClick = { sortMenuOpen = true }) {
                    Icon(AppIcons.MoreVert, contentDescription = "Sort: ${pane.sortMode.label}")
                }
                DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                    SortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            leadingIcon = if (mode == pane.sortMode) { { Icon(AppIcons.Check, contentDescription = null) } } else null,
                            onClick = {
                                pane.sortMode = mode
                                sortMenuOpen = false
                            }
                        )
                    }
                }
            }
        }
        HorizontalDivider()

        if (visibleItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Empty folder (or filter has no matches)", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(visibleItems, key = { it.path }) { item ->
                    var itemOrigin by remember(item.path) { mutableStateOf(Offset.Zero) }
                    val isSelected = item.path in pane.selected
                    var rowMenuOpen by remember(item.path) { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .onGloballyPositioned { itemOrigin = it.positionInRoot() }
                            .pointerInput(item.path) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { offset ->
                                        onDragPayload(DragPayload(item, paneIndex), itemOrigin + offset)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        onDragMoved(itemOrigin + change.position)
                                    },
                                    onDragEnd = { onDragEnd(itemOrigin) },
                                    onDragCancel = { onDragEnd(itemOrigin) }
                                )
                            }
                            .combinedClickable(
                                onClick = {
                                    when {
                                        pane.selected.isNotEmpty() -> pane.toggleSelected(item.path)
                                        item.isDirectory -> pane.navigate(item.path)
                                        !item.isDirectory && item.extension == "apk" -> onTool(ToolKind.APK_INFO, item)
                                        !item.isDirectory && item.extension == "dex" -> onTool(ToolKind.DEX_TOOLS, item)
                                        !item.isDirectory && (item.extension == "apks" || item.extension == "xapk") -> onTool(ToolKind.CONVERT_BUNDLE, item)
                                        else -> openWithDefault(context, File(item.path))
                                    }
                                },
                                onLongClick = { pane.toggleSelected(item.path) }
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (pane.selected.isNotEmpty() || isSelected) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { pane.toggleSelected(item.path) }
                            )
                        } else {
                            Spacer(modifier = Modifier.width(40.dp))
                        }
                        Icon(
                            imageVector = if (item.isDirectory) AppIcons.Folder else AppIcons.InsertDriveFile,
                            contentDescription = if (item.isDirectory) "Folder" else "File",
                            tint = if (item.isDirectory) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                when (item.extension) {
                                    "apk" -> Color(0xFF4ADE80)
                                    "dex", "jar", "class" -> Color(0xFFFACC15)
                                    "zip", "7z", "rar", "tar", "gz", "xz", "bz2", "apks", "xapk" -> Color(0xFFFB923C)
                                    "jpg", "jpeg", "png", "gif", "webp", "bmp" -> Color(0xFFF472B6)
                                    "mp3", "wav", "flac", "ogg", "aac", "m4a" -> Color(0xFFA78BFA)
                                    "mp4", "mkv", "webm", "avi" -> Color(0xFFF87171)
                                    "pdf" -> Color(0xFFFCA5A5)
                                    "json", "xml", "smali", "txt", "md" -> Color(0xFF7DD3FC)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            },
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val dateFormat = remember(item.modifiedMs) { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT) }
                            Text(
                                text = buildString {
                                    if (item.isDirectory) append("Folder")
                                    else append(formatBytes(item.sizeBytes))
                                    append(" • ")
                                    append(dateFormat.format(Date(item.modifiedMs)))
                                    if (!item.isDirectory && item.extension.isNotEmpty()) {
                                        append(" • ${item.extension.uppercase(Locale.ROOT)}")
                                    }
                                    if (item.isArchive) append(" • archive")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Box {
                            IconButton(onClick = { rowMenuOpen = true }) {
                                Icon(AppIcons.MoreVert, contentDescription = "File actions for ${item.name}")
                            }
                            DropdownMenu(expanded = rowMenuOpen, onDismissRequest = { rowMenuOpen = false }) {
                                DropdownMenuItem(text = { Text("Open") }, onClick = {
                                    rowMenuOpen = false
                                    if (item.isDirectory) pane.navigate(item.path) else openWithDefault(context, File(item.path))
                                })
                                DropdownMenuItem(text = { Text("Select") }, onClick = {
                                    rowMenuOpen = false
                                    pane.toggleSelected(item.path)
                                })
                                DropdownMenuItem(text = { Text("Rename") }, onClick = {
                                    rowMenuOpen = false
                                    onRename(item)
                                })
                                DropdownMenuItem(text = { Text("Details") }, onClick = {
                                    rowMenuOpen = false
                                    onProperties(item)
                                })
                                if (item.isArchive) {
                                    DropdownMenuItem(text = { Text("Extract here") }, onClick = {
                                        rowMenuOpen = false
                                        onExtract(item)
                                    })
                                }
                                if (!item.isDirectory && item.extension == "apk") {
                                    DropdownMenuItem(text = { Text("APK Info") }, onClick = {
                                        rowMenuOpen = false
                                        onTool(ToolKind.APK_INFO, item)
                                    })
                                    DropdownMenuItem(text = { Text("APK Editor") }, onClick = {
                                        rowMenuOpen = false
                                        onTool(ToolKind.APK_EDITOR, item)
                                    })
                                    DropdownMenuItem(text = { Text("View Manifest (AXML)") }, onClick = {
                                        rowMenuOpen = false
                                        onTool(ToolKind.AXML_VIEWER, item)
                                    })
                                    DropdownMenuItem(text = { Text("Sign APK") }, onClick = {
                                        rowMenuOpen = false
                                        onTool(ToolKind.SIGN_APK, item)
                                    })
                                    DropdownMenuItem(text = { Text("Install APK") }, onClick = {
                                        rowMenuOpen = false
                                        if (!ApkTools.installApk(context, File(item.path))) {
                                            Toast.makeText(context, "Installer could not be opened", Toast.LENGTH_SHORT).show()
                                        }
                                    })
                                    DropdownMenuItem(text = { Text("Extract APK") }, onClick = {
                                        rowMenuOpen = false
                                        onExtractApk(File(item.path))
                                    })
                                }
                                if (!item.isDirectory && item.extension == "dex") {
                                    DropdownMenuItem(text = { Text("DEX Tools") }, onClick = {
                                        rowMenuOpen = false
                                        onTool(ToolKind.DEX_TOOLS, item)
                                    })
                                }
                                if (item.isDirectory) {
                                    DropdownMenuItem(text = { Text("DEX Tools (assemble smali in folder)") }, onClick = {
                                        rowMenuOpen = false
                                        onTool(ToolKind.DEX_TOOLS, item)
                                    })
                                }
                                if (!item.isDirectory && (item.extension == "apks" || item.extension == "xapk")) {
                                    DropdownMenuItem(text = { Text("Convert to APK") }, onClick = {
                                        rowMenuOpen = false
                                        onTool(ToolKind.CONVERT_BUNDLE, item)
                                    })
                                }
                                DropdownMenuItem(text = { Text("Share") }, onClick = {
                                    rowMenuOpen = false
                                    shareFile(context, File(item.path))
                                })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = {
                                    rowMenuOpen = false
                                    onDeleteRequest(item.path)
                                })
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }
}

private fun mimeForExtension(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
    "pdf" -> "application/pdf"
    "zip" -> "application/zip"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "mp4", "mkv", "webm" -> "video/*"
    "mp3", "wav", "flac", "ogg", "aac", "m4a" -> "audio/*"
    "txt", "log", "md", "json", "xml", "html", "htm", "csv" -> "text/plain"
    "apk" -> "application/vnd.android.package-archive"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "epub" -> "application/epub+zip"
    else -> "application/octet-stream"
}

private fun contentUriFor(context: Context, file: File): Uri =
    try {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } catch (t: Throwable) {
        Uri.fromFile(file)
    }

private fun openWithDefault(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUriFor(context, file), mimeForExtension(file.extension))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Open ${file.name}"))
    } catch (t: Throwable) {
        Toast.makeText(context, "No app can open ${file.name}", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        putExtra(Intent.EXTRA_STREAM, contentUriFor(context, file))
        type = mimeForExtension(file.extension)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
}

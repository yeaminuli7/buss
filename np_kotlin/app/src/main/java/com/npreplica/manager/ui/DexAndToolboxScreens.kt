package com.npreplica.manager.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.npreplica.manager.apktools.ApkInfoData
import com.npreplica.manager.apktools.ApkTools
import com.npreplica.manager.dexengine.ClassDetail
import com.npreplica.manager.dexengine.DexEngine
import com.npreplica.manager.filemanager.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jf.dexlib2.DexFileFactory
import org.jf.dexlib2.Opcodes
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

// ---------------------------------------------------------------------------
// DEX Tools
// ---------------------------------------------------------------------------

@Composable
fun DexToolsScreen(
    file: File?,
    currentDir: File,
    selectedPaths: Collection<String>,
    onBack: () -> Unit,
    onFinished: (File) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var classQuery by remember { mutableStateOf("") }
    var classResults by remember { mutableStateOf<List<ClassDetail>>(emptyList()) }
    var stringQuery by remember { mutableStateOf("") }
    var stringResults by remember { mutableStateOf<List<String>>(emptyList()) }
    var stringsTotal by remember { mutableStateOf<Int?>(null) }
    var selectedClass by remember { mutableStateOf<ClassDetail?>(null) }
    var splitChunkText by remember { mutableStateOf("2000") }

    val dexFile: File? = file?.takeIf { it.isFile && it.extension.equals("dex", ignoreCase = true) }
    val smaliDir: File? = when {
        file != null && file.isDirectory -> file
        file != null && file.extension.equals("smali", ignoreCase = true) -> file.parentFile
        else -> currentDir
    }
    val mergeInputs: List<File> = remember(selectedPaths, currentDir.path) {
        val selectedDex = selectedPaths.map { File(it) }.filter { it.isFile && it.extension.equals("dex", true) }
        if (selectedDex.isNotEmpty()) {
            selectedDex
        } else {
            currentDir.listFiles()?.filter { it.isFile && it.extension.equals("dex", true) }.orEmpty()
        }
    }

    fun runAction(label: String, block: () -> String) {
        working = true
        status = "$label…"
        scope.launch(Dispatchers.IO) {
            try {
                status = block()
            } catch (t: Throwable) {
                status = "Failed: ${t.message ?: t.toString()}"
            } finally {
                working = false
            }
        }
    }

    ToolScreenShell("DEX Tools", onBack) {
        ToolSection("Target") {
            InfoLine("DEX file", dexFile?.absolutePath ?: "— (open/select a .dex file)")
            InfoLine("Current folder", currentDir.absolutePath)
            InfoLine("Smali folder", smaliDir?.absolutePath ?: "—")
            InfoLine("Merge inputs", if (mergeInputs.isEmpty()) "none selected/found" else mergeInputs.joinToString(", ") { it.name })
        }

        ToolSection("Inspect & Search") {
            OutlinedButton(
                enabled = dexFile != null && !working,
                onClick = {
                    val target = dexFile!!
                    runAction("Inspecting ${target.name}") {
                        val summary = DexEngine.inspect(target)
                        "Classes: ${summary.classes}\n" +
                            summary.classTypes.take(20).joinToString("\n") +
                            if (summary.classTypes.size > 20) "\n… and ${summary.classTypes.size - 20} more" else ""
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Inspect DEX") }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = classQuery,
                onValueChange = { classQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search classes / methods / fields") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                enabled = dexFile != null && !working && classQuery.isNotBlank(),
                onClick = {
                    val target = dexFile!!
                    working = true
                    scope.launch(Dispatchers.IO) {
                        try {
                            classResults = DexEngine.searchClasses(target, classQuery.trim())
                            status = "Found ${classResults.size} matching class(es). Tap one for details."
                        } catch (t: Throwable) {
                            status = "Search failed: ${t.message}"
                        } finally {
                            working = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Search Classes") }
            classResults.take(200).forEach { detail ->
                TextButton(onClick = { selectedClass = detail }, modifier = Modifier.fillMaxWidth()) {
                    Text(detail.type, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = stringQuery,
                onValueChange = { stringQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search DEX string constants") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                enabled = dexFile != null && !working,
                onClick = {
                    val target = dexFile!!
                    working = true
                    scope.launch(Dispatchers.IO) {
                        try {
                            val all = readDexStrings(target)
                            stringsTotal = all.size
                            val q = stringQuery.trim()
                            stringResults = if (q.isEmpty()) all.take(500) else all.filter { it.contains(q, ignoreCase = true) }.take(500)
                            status = "DEX strings total: ${all.size}. Showing ${stringResults.size}."
                        } catch (t: Throwable) {
                            status = "String search failed: ${t.message}"
                        } finally {
                            working = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("List / Search Strings") }
            stringsTotal?.let { Text("Total strings in DEX: $it", style = MaterialTheme.typography.bodySmall) }
            stringResults.forEach { s ->
                SelectionContainer {
                    Text(s, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        ToolSection("Disassemble / Assemble") {
            Button(
                enabled = dexFile != null && !working,
                onClick = {
                    val target = dexFile!!
                    val parent = target.parentFile ?: currentDir
                    val outDir = File(parent, target.nameWithoutExtension + "_smali")
                    runAction("Disassembling ${target.name} with baksmali") {
                        val count = DexEngine.disassemble(target, outDir)
                        onFinished(outDir)
                        "Disassembled $count smali file(s) to:\n${outDir.absolutePath}"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("DEX → Smali (baksmali)") }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                enabled = smaliDir != null && !working,
                onClick = {
                    val dir = smaliDir!!
                    runAction("Assembling smali in ${dir.name}") {
                        val base = dir.name.removeSuffix("_smali").removeSuffix("-smali").ifBlank { "assembled" }
                        val parent = dir.parentFile ?: currentDir
                        var out = File(parent, "$base.dex")
                        if (out.exists()) out = File(parent, "${base}_assembled.dex")
                        val ok = DexEngine.assembleDirectory(dir, out)
                        check(ok) { "smali assembly returned failure" }
                        onFinished(out)
                        "Assembled DEX:\n${out.absolutePath}\n(${formatBytes(out.length())})"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Smali Folder → DEX (smali)") }
        }

        ToolSection("Merge / Split") {
            Button(
                enabled = mergeInputs.size >= 2 && !working,
                onClick = {
                    val inputs = mergeInputs
                    runAction("Merging ${inputs.size} DEX files") {
                        val out = ApkTools.outputBeside(inputs.first(), "_merged", "dex")
                        val count = DexEngine.mergeDex(inputs, out)
                        onFinished(out)
                        "Merged ${inputs.size} DEX file(s), $count unique classes:\n${out.absolutePath}"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Merge Selected DEX (${mergeInputs.size})") }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = splitChunkText,
                onValueChange = { splitChunkText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Classes per split DEX") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                enabled = dexFile != null && !working,
                onClick = {
                    val target = dexFile!!
                    val perFile = splitChunkText.trim().toIntOrNull()?.coerceAtLeast(1) ?: 2000
                    val parent = target.parentFile ?: currentDir
                    val outDir = File(parent, target.nameWithoutExtension + "_split")
                    runAction("Splitting ${target.name}") {
                        val outputs = DexEngine.splitDex(target, outDir, perFile)
                        outputs.firstOrNull()?.let { onFinished(it) }
                        "Split into ${outputs.size} DEX file(s) in:\n${outDir.absolutePath}"
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Split DEX") }
        }

        status?.let {
            ToolSection("Result") {
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    selectedClass?.let { detail ->
        val detailText = buildString {
            appendLine("Type: ${detail.type}")
            appendLine("Superclass: ${detail.superclass ?: "—"}")
            appendLine("Source: ${detail.sourceFile ?: "—"}")
            appendLine("Access flags: 0x${detail.accessFlags.toString(16)}")
            if (detail.fieldNames.isNotEmpty()) {
                appendLine()
                appendLine("Fields (${detail.fieldNames.size}):")
                detail.fieldNames.forEach { appendLine("  $it") }
            }
            if (detail.methods.isNotEmpty()) {
                appendLine()
                appendLine("Methods (${detail.methods.size}):")
                detail.methods.forEach { appendLine("  $it") }
            }
        }
        AlertDialog(
            onDismissRequest = { selectedClass = null },
            title = { Text(detail.type, style = MaterialTheme.typography.titleSmall) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                    items(detailText.lines()) { line ->
                        SelectionContainer {
                            Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedClass = null }) { Text("Close") } }
        )
    }
}

// ---------------------------------------------------------------------------
// APK Compare
// ---------------------------------------------------------------------------

@Composable
fun ApkCompareScreen(fileA: File, fileB: File, onBack: () -> Unit) {
    val context = LocalContext.current
    var infoA by remember(fileA.path) { mutableStateOf<ApkInfoData?>(null) }
    var infoB by remember(fileB.path) { mutableStateOf<ApkInfoData?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(fileA.path, fileB.path) {
        try {
            val pair = withContext(Dispatchers.IO) {
                ApkTools.readApkInfo(context, fileA) to ApkTools.readApkInfo(context, fileB)
            }
            infoA = pair.first
            infoB = pair.second
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
        }
    }

    ToolScreenShell("APK Compare", onBack) {
        if (error != null) {
            ToolSection("Error") { Text(error!!, color = MaterialTheme.colorScheme.error) }
            return@ToolScreenShell
        }
        val a = infoA
        val b = infoB
        if (a == null || b == null) {
            ToolSection("Loading") { Text("Reading both APKs…") }
            return@ToolScreenShell
        }
        ToolSection("Left vs Right") {
            CompareLine("File", a.file.name, b.file.name)
            CompareLine("App label", a.appLabel ?: "—", b.appLabel ?: "—")
            CompareLine("Package", a.packageName ?: "—", b.packageName ?: "—")
            CompareLine("Version", "${a.versionCode ?: "—"} (${a.versionName ?: "—"})", "${b.versionCode ?: "—"} (${b.versionName ?: "—"})")
            CompareLine("Min/Target SDK", "${a.minSdk ?: "—"}/${a.targetSdk ?: "—"}", "${b.minSdk ?: "—"}/${b.targetSdk ?: "—"}")
            CompareLine("Size", formatBytes(a.fileSizeBytes), formatBytes(b.fileSizeBytes))
            CompareLine("Signature valid", a.verify?.verified?.toString() ?: "?", b.verify?.verified?.toString() ?: "?")
            CompareLine(
                "Certificate SHA-256",
                a.verify?.signerFingerprints?.firstOrNull() ?: "—",
                b.verify?.signerFingerprints?.firstOrNull() ?: "—"
            )
            CompareLine("DEX files", a.dexFiles.joinToString(", ") { it.first }, b.dexFiles.joinToString(", ") { it.first })
            CompareLine("Native ABIs", a.nativeAbis.joinToString(", ").ifEmpty { "none" }, b.nativeAbis.joinToString(", ").ifEmpty { "none" })
            CompareLine("File SHA-256 equal", if (a.fileSha256 == b.fileSha256) "identical file" else "different file", "")
            CompareLine("Permissions count", a.permissions.size.toString(), b.permissions.size.toString())
        }
        ToolSection("Permission diff") {
            val onlyA = a.permissions.toSet() - b.permissions.toSet()
            val onlyB = b.permissions.toSet() - a.permissions.toSet()
            if (onlyA.isEmpty() && onlyB.isEmpty()) {
                Text("Same permission set.")
            } else {
                if (onlyA.isNotEmpty()) {
                    Text("Only in LEFT:", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    onlyA.sorted().forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (onlyB.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Only in RIGHT:", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    onlyB.sorted().forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

@Composable
private fun CompareLine(label: String, left: String, right: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(left, style = MaterialTheme.typography.bodyMedium)
            }
            Text("│", color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(right, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (left != right) {
            Text("≠ different", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

// ---------------------------------------------------------------------------
// APKS / XAPK conversion
// ---------------------------------------------------------------------------

@Composable
fun ConvertBundleScreen(file: File, onBack: () -> Unit, onFinished: (File) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember(file.path) { mutableStateOf<List<String>>(emptyList()) }
    var status by remember(file.path) { mutableStateOf<String?>(null) }
    var working by remember(file.path) { mutableStateOf(false) }

    LaunchedEffect(file.path) {
        try {
            entries = withContext(Dispatchers.IO) { ApkTools.listBundleEntries(file) }
        } catch (t: Throwable) {
            status = "Could not open bundle: ${t.message}"
        }
    }

    ToolScreenShell("Convert APKS/XAPK", onBack) {
        ToolSection("Bundle contents") {
            InfoLine("File", file.absolutePath)
            if (entries.any { it.substringAfterLast('/') == "base.apk" }) {
                Text("✓ Contains base.apk — it will be extracted as a single APK.")
            } else {
                Text("No base.apk entry found. Only a bundle with exactly one .apk entry can be converted here.")
            }
            Spacer(modifier = Modifier.height(6.dp))
            entries.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        }
        ToolSection("Convert") {
            Button(
                enabled = !working,
                onClick = {
                    working = true
                    status = "Converting…"
                    scope.launch(Dispatchers.IO) {
                        try {
                            val out = ApkTools.convertBundle(file, context)
                            status = "Converted APK:\n${out.absolutePath}\n(${formatBytes(out.length())})"
                            onFinished(out)
                        } catch (t: Throwable) {
                            status = "Failed: ${t.message}"
                        } finally {
                            working = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (working) "Working…" else "Extract base APK") }
            status?.let {
                Spacer(modifier = Modifier.height(10.dp))
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// String toolbox
// ---------------------------------------------------------------------------

private fun hexOfBytes(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

/**
 * Reads every string constant from a DEX file's string_ids table
 * (header: string_ids_size @0x38, string_ids_off @0x3C; each entry points to
 * uleb128-length + MUTF-8 bytes). Used instead of a dexlib2 strings API so
 * the viewer works regardless of library version quirks.
 */
private fun readDexStrings(dexFile: File): List<String> {
    val bytes = dexFile.readBytes()
    fun u32(offset: Int): Int {
        if (offset < 0 || offset + 4 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
    val count = u32(0x38)
    val idsOffset = u32(0x3C)
    if (count <= 0 || idsOffset <= 0) return emptyList()
    val out = ArrayList<String>(count.coerceAtMost(200_000))
    for (i in 0 until count) {
        val dataOffset = u32(idsOffset + i * 4)
        if (dataOffset <= 0 || dataOffset >= bytes.size) {
            out += ""
            continue
        }
        var pos = dataOffset
        // Skip uleb128 utf16_size.
        while (pos < bytes.size && (bytes[pos].toInt() and 0x80) != 0) pos++
        pos++
        val start = pos
        var end = start
        while (end < bytes.size && bytes[end].toInt() != 0) end++
        out += if (end > start) String(bytes, start, end - start, Charsets.UTF_8) else ""
    }
    return out
}

private fun digestHex(algorithm: String, input: String): String =
    hexOfBytes(MessageDigest.getInstance(algorithm).digest(input.toByteArray(Charsets.UTF_8)))

@Composable
fun ToolboxScreen(onBack: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun apply(transform: () -> String) {
        try {
            output = transform()
            error = null
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
        }
    }

    ToolScreenShell("String Toolbox", onBack) {
        ToolSection("Input") {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth().height(140.dp),
                label = { Text("Text") }
            )
        }
        ToolSection("Convert") {
            @Composable
            fun ToolButton(label: String, modifier: Modifier, action: () -> String) {
                OutlinedButton(onClick = { apply(action) }, modifier = modifier) { Text(label, maxLines = 1) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ToolButton("Base64 ↑", Modifier.weight(1f)) { Base64.encodeToString(input.toByteArray(Charsets.UTF_8), Base64.NO_WRAP) }
                ToolButton("Base64 ↓", Modifier.weight(1f)) { String(Base64.decode(input.trim(), Base64.DEFAULT), Charsets.UTF_8) }
                ToolButton("HEX ↑", Modifier.weight(1f)) { hexOfBytes(input.toByteArray(Charsets.UTF_8)) }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ToolButton("HEX ↓", Modifier.weight(1f)) {
                    val cleaned = input.replace(Regex("\\s"), "")
                    require(cleaned.length % 2 == 0) { "HEX length must be even" }
                    val bytes = ByteArray(cleaned.length / 2) { i ->
                        cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                    }
                    String(bytes, Charsets.UTF_8)
                }
                ToolButton("URL ↑", Modifier.weight(1f)) { URLEncoder.encode(input, "UTF-8") }
                ToolButton("URL ↓", Modifier.weight(1f)) { URLDecoder.decode(input, "UTF-8") }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ToolButton("MD5", Modifier.weight(1f)) { digestHex("MD5", input) }
                ToolButton("SHA-1", Modifier.weight(1f)) { digestHex("SHA-1", input) }
                ToolButton("SHA-256", Modifier.weight(1f)) { digestHex("SHA-256", input) }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ToolButton("Unicode", Modifier.weight(1f)) {
                    buildString {
                        input.forEach { c ->
                            if (c.code in 32..126 && c != '\\') append(c) else append("\\u%04x".format(c.code))
                        }
                    }
                }
                ToolButton("Reverse", Modifier.weight(1f)) { input.reversed() }
                ToolButton("Length", Modifier.weight(1f)) { "chars=${input.length}, bytes(UTF-8)=${input.toByteArray(Charsets.UTF_8).size}" }
            }
        }
        ToolSection("Output") {
            if (error != null) {
                Text("Error: $error", color = MaterialTheme.colorScheme.error)
            }
            SelectionContainer {
                Text(output.ifEmpty { "—" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { input = output },
                enabled = output.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Use output as input") }
        }
    }
}

// ---------------------------------------------------------------------------
// Device info
// ---------------------------------------------------------------------------

@Composable
fun DeviceInfoScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current

    val batteryText = remember {
        try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1
            val percent = if (level >= 0 && scale > 0) (level * 100 / scale).toString() + "%" else "—"
            val statusText = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not charging"
                BatteryManager.BATTERY_STATUS_FULL -> "full"
                else -> "unknown"
            }
            "$percent ($statusText${if (plugged != 0 && plugged != -1) ", plugged" else ""})"
        } catch (t: Throwable) {
            "—"
        }
    }

    val memoryText = remember {
        try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(info)
            "Total ${formatBytes(info.totalMem)}, available ${formatBytes(info.availMem)}" +
                if (info.lowMemory) " (low memory!)" else ""
        } catch (t: Throwable) {
            "—"
        }
    }

    val storageText = remember {
        try {
            val stat = StatFs(Environment.getExternalStorageDirectory().path)
            "Total ${formatBytes(stat.totalBytes)}, free ${formatBytes(stat.availableBytes)}"
        } catch (t: Throwable) {
            "—"
        }
    }

    val appVersion = remember {
        try {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            "${pkg.versionName}"
        } catch (t: Throwable) {
            "—"
        }
    }

    ToolScreenShell("Device Info", onBack) {
        ToolSection("Android") {
            InfoLine("Android version", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            InfoLine("Security patch", Build.VERSION.SECURITY_PATCH ?: "—")
        }
        ToolSection("Device") {
            InfoLine("Manufacturer / Brand", "${Build.MANUFACTURER} / ${Build.BRAND}")
            InfoLine("Model / Device", "${Build.MODEL} / ${Build.DEVICE}")
            InfoLine("Board / Hardware", "${Build.BOARD} / ${Build.HARDWARE}")
            InfoLine("ABIs", Build.SUPPORTED_ABIS.joinToString(", "))
            InfoLine("Fingerprint", Build.FINGERPRINT ?: "—")
        }
        ToolSection("Display & Resources") {
            InfoLine("Screen (dp)", "${configuration.screenWidthDp} x ${configuration.screenHeightDp} dp @ ${configuration.densityDpi} dpi")
            InfoLine("RAM", memoryText)
            InfoLine("Internal storage", storageText)
            InfoLine("Battery", batteryText)
        }
        ToolSection("This app") {
            InfoLine("Package", context.packageName)
            InfoLine("Version", appVersion)
        }
    }
}

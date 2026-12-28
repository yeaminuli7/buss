package com.npreplica.manager.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.npreplica.manager.apktools.ApkInfoData
import com.npreplica.manager.apktools.ApkTools
import com.npreplica.manager.apktools.AxmlTool
import com.npreplica.manager.filemanager.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class ToolKind {
    APK_INFO,
    APK_EDITOR,
    AXML_VIEWER,
    SIGN_APK,
    APK_COMPARE,
    CONVERT_BUNDLE,
    DEX_TOOLS,
    TOOLBOX,
    DEVICE_INFO
}

data class ToolRequest(
    val kind: ToolKind,
    val file: File? = null,
    val secondFile: File? = null,
    val paneIndex: Int = 0
)

// ---------------------------------------------------------------------------
// Shared building blocks for tool screens
// ---------------------------------------------------------------------------

@Composable
fun ToolScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(AppIcons.ArrowBack, contentDescription = "Back")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
    HorizontalDivider()
}

@Composable
fun ToolSection(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
fun InfoLine(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer {
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun ToolScreenShell(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
    ) {
        ToolScreenHeader(title, onBack)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            content()
        }
    }
}

// ---------------------------------------------------------------------------
// Tools hub
// ---------------------------------------------------------------------------

private data class HubEntry(val kind: ToolKind, val symbol: String, val title: String, val subtitle: String)

@Composable
fun ToolsHubScreen(onBack: () -> Unit, onPick: (ToolKind) -> Unit) {
    val groups: List<Pair<String, List<HubEntry>>> = listOf(
        "APK Tools" to listOf(
            HubEntry(ToolKind.APK_INFO, "📦", "APK Info", "Package, version, permissions, signature, contents"),
            HubEntry(ToolKind.APK_EDITOR, "✏️", "APK Editor", "Edit versionCode / versionName in manifest, re-sign"),
            HubEntry(ToolKind.AXML_VIEWER, "🔍", "AXML Viewer", "Decompile AndroidManifest.xml to readable XML"),
            HubEntry(ToolKind.SIGN_APK, "🔑", "Sign APK", "Sign with your own PKCS12 / JKS keystore"),
            HubEntry(ToolKind.APK_COMPARE, "⚖️", "APK Compare", "Compare APK selected in left vs right pane"),
            HubEntry(ToolKind.CONVERT_BUNDLE, "🔄", "Convert APKS/XAPK", "Bundle (.apks/.xapk) → single APK")
        ),
        "DEX Tools" to listOf(
            HubEntry(ToolKind.DEX_TOOLS, "🧬", "DEX Tools", "Inspect, disassemble, assemble/smali, merge, split, strings")
        ),
        "Toolbox" to listOf(
            HubEntry(ToolKind.TOOLBOX, "🧰", "String Toolbox", "Base64, HEX, MD5/SHA, URL, Unicode conversions"),
            HubEntry(ToolKind.DEVICE_INFO, "📱", "Device Info", "Android version, RAM, storage, battery")
        )
    )
    ToolScreenShell("Tools", onBack) {
        groups.forEach { (groupTitle, entries) ->
            Text(
                groupTitle,
                modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            entries.forEach { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                        .clickable { onPick(entry.kind) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(entry.symbol, style = MaterialTheme.typography.titleLarge)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(entry.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Text(
            "Tip: long-press any file for more actions (APK Info, DEX Tools, Extract APK…).",
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ---------------------------------------------------------------------------
// APK Info
// ---------------------------------------------------------------------------

@Composable
fun ApkInfoScreen(
    file: File,
    onBack: () -> Unit,
    onEditManifest: (File) -> Unit,
    onViewManifest: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember(file.path) { mutableStateOf<ApkInfoData?>(null) }
    var error by remember(file.path) { mutableStateOf<String?>(null) }
    var status by remember(file.path) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.path) {
        try {
            info = withContext(Dispatchers.IO) { ApkTools.readApkInfo(context, file) }
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
        }
    }

    ToolScreenShell("APK Info", onBack) {
        if (error != null) {
            ToolSection("Error") { Text(error!!, color = MaterialTheme.colorScheme.error) }
            return@ToolScreenShell
        }
        val data = info
        if (data == null) {
            ToolSection("Loading") { Text("Reading APK (manifest, entries, signature)…") }
            return@ToolScreenShell
        }

        ToolSection("Application") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                data.iconBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "App icon",
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column {
                    Text(data.appLabel ?: file.nameWithoutExtension, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(file.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            InfoLine("Package", data.packageName ?: "—")
            InfoLine("Version name", data.versionName ?: "—")
            InfoLine("Version code", data.versionCode?.toString() ?: "—")
            InfoLine("Min SDK / Target SDK", "${data.minSdk ?: "—"} / ${data.targetSdk ?: "—"}")
            InfoLine("APK size", formatBytes(data.fileSizeBytes))
            InfoLine("SHA-256 (file)", data.fileSha256)
        }

        ToolSection("Signature") {
            val verify = data.verify
            if (verify == null) {
                Text("Signature verification could not run on this APK.")
            } else {
                Text(
                    if (verify.verified) "✓ Signature valid" else "✗ Signature INVALID",
                    color = if (verify.verified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                fun mark(ok: Boolean) = if (ok) "✓" else "—"
                Text("Schemes: V1 ${mark(verify.verifiedUsingV1)} · V2 ${mark(verify.verifiedUsingV2)} · V3 ${mark(verify.verifiedUsingV3)} · V3.1 ${mark(verify.verifiedUsingV31)} · V4 ${mark(verify.verifiedUsingV4)}")
                verify.signerCertificates.forEachIndexed { index, cert ->
                    Spacer(modifier = Modifier.height(6.dp))
                    InfoLine("Signer ${index + 1}", cert.subjectX500Principal.name)
                    verify.signerFingerprints.getOrNull(index)?.let { InfoLine("Certificate SHA-256", it) }
                }
                if (verify.errors.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Errors:", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    verify.errors.take(5).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (verify.warnings.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Warnings:", style = MaterialTheme.typography.bodySmall)
                    verify.warnings.take(5).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        ToolSection("Contents") {
            InfoLine("ZIP entries", data.entryCount.toString())
            InfoLine("DEX files", if (data.dexFiles.isEmpty()) "none" else data.dexFiles.joinToString(", ") { "${it.first} (${formatBytes(it.second)})" })
            InfoLine("Native ABIs", if (data.nativeAbis.isEmpty()) "none (pure Java/Kotlin)" else data.nativeAbis.joinToString(", "))
        }

        ToolSection("Permissions (${data.permissions.size})") {
            if (data.permissions.isEmpty()) {
                Text("No permissions requested.")
            } else {
                data.permissions.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        }

        ToolSection("Components") {
            InfoLine("Activities (${data.activities.size})", data.activities.joinToString("\n").ifEmpty { "—" })
            InfoLine("Services (${data.services.size})", data.services.joinToString("\n").ifEmpty { "—" })
            InfoLine("Receivers (${data.receivers.size})", data.receivers.joinToString("\n").ifEmpty { "—" })
            InfoLine("Providers (${data.providers.size})", data.providers.joinToString("\n").ifEmpty { "—" })
        }

        ToolSection("Actions") {
            Button(
                onClick = {
                    if (!ApkTools.installApk(context, file)) {
                        Toast.makeText(context, "Installer could not be opened", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Install APK") }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    status = "Extracting…"
                    scope.launch(Dispatchers.IO) {
                        try {
                            val dest = ApkTools.extractApk(file)
                            status = "Extracted to ${dest.absolutePath}"
                        } catch (t: Throwable) {
                            status = "Extract failed: ${t.message}"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Extract APK") }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = { onEditManifest(file) }, modifier = Modifier.fillMaxWidth()) { Text("Edit Manifest (APK Editor)") }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = { onViewManifest(file) }, modifier = Modifier.fillMaxWidth()) { Text("View Manifest (AXML)") }
            status?.let {
                Spacer(modifier = Modifier.height(10.dp))
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// AXML viewer
// ---------------------------------------------------------------------------

@Composable
fun AxmlViewerScreen(file: File, onBack: () -> Unit) {
    var text by remember(file.path) { mutableStateOf<String?>(null) }
    var error by remember(file.path) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.path) {
        try {
            text = withContext(Dispatchers.IO) {
                val bytes = if (ApkTools.extensionOf(file) == "apk") {
                    ApkTools.readManifestBytes(file)
                } else {
                    file.readBytes()
                }
                if (AxmlTool.isBinaryXml(bytes)) {
                    AxmlTool.toXml(bytes)
                } else {
                    String(bytes, Charsets.UTF_8)
                }
            }
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
        }
    }

    ToolScreenShell("AXML Viewer", onBack) {
        ToolSection(file.name) {
            when {
                error != null -> Text("Could not decode: $error", color = MaterialTheme.colorScheme.error)
                text == null -> Text("Decompiling binary XML…")
                else -> {
                    val content = text!!
                    Text(
                        "${content.lines().size} lines · ${formatBytes(content.length.toLong())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SelectionContainer {
                        Text(content, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

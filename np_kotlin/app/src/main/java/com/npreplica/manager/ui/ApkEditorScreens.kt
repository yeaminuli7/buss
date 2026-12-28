package com.npreplica.manager.ui

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.npreplica.manager.apktools.ApkCore
import com.npreplica.manager.apktools.ApkTools
import com.npreplica.manager.apktools.AxmlTool
import com.npreplica.manager.apktools.ManifestInfo
import com.npreplica.manager.filemanager.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * Shared keystore inputs (path + password + alias) used by the APK Editor
 * and the Sign APK screens. The alias can be auto-loaded from the keystore.
 */
@Composable
fun KeystoreFields(
    keystorePath: String,
    onKeystorePathChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    alias: String,
    onAliasChange: (String) -> Unit,
    onStatus: (String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var aliases by remember(keystorePath) { mutableStateOf<List<String>>(emptyList()) }

    OutlinedTextField(
        value = keystorePath,
        onValueChange = onKeystorePathChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Keystore file path (.p12 / .jks / .keystore)") },
        singleLine = true
    )
    Spacer(modifier = Modifier.height(8.dp))
    OutlinedTextField(
        value = password,
        onValueChange = onPasswordChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Keystore password") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation()
    )
    Spacer(modifier = Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = alias,
            onValueChange = onAliasChange,
            modifier = Modifier.weight(1f),
            label = { Text("Key alias (blank = first alias)") },
            singleLine = true
        )
        Spacer(Modifier.padding(horizontal = 4.dp))
        OutlinedButton(
            onClick = {
                val ksFile = File(keystorePath.trim())
                if (!ksFile.exists()) {
                    onStatus("Keystore file not found: ${ksFile.absolutePath}")
                    return@OutlinedButton
                }
                onStatus("Reading keystore aliases…")
                scope.launch(Dispatchers.IO) {
                    try {
                        val list = ApkTools.listKeystoreAliases(ksFile, password.toCharArray())
                        aliases = list
                        if (alias.isBlank() && list.isNotEmpty()) onAliasChange(list.first())
                        onStatus(if (list.isEmpty()) "No aliases found in keystore." else "Aliases: ${list.joinToString(", ")}")
                    } catch (t: Throwable) {
                        onStatus("Could not read keystore: ${t.message}")
                    }
                }
            }
        ) { Text("Load aliases") }
    }
    if (aliases.isNotEmpty()) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            aliases.forEach { name ->
                AssistChip(onClick = { onAliasChange(name) }, label = { Text(name) })
            }
        }
    }
    Text(
        "Pick a keystore from the file manager first (long-press → Select), then paste its path here. " +
            "A plain debug keystore works too (e.g. the one bundled in this project for development).",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp)
    )
}

/** Resolves (keystore file, alias, material) or throws a readable error. */
private fun loadSigningMaterial(keystorePath: String, password: String, alias: String): com.npreplica.manager.apktools.SigningMaterial {
    val ksFile = File(keystorePath.trim())
    require(ksFile.exists()) { "Keystore file not found: ${ksFile.absolutePath}" }
    val effectiveAlias = alias.trim().ifBlank {
        ApkTools.listKeystoreAliases(ksFile, password.toCharArray()).firstOrNull()
            ?: throw IllegalArgumentException("Keystore has no aliases")
    }
    return ApkCore.loadKeyStoreEntry(ksFile, password.toCharArray(), effectiveAlias)
}

// ---------------------------------------------------------------------------
// APK Editor (manifest patch + re-sign)
// ---------------------------------------------------------------------------

@Composable
fun ApkEditorScreen(file: File, onBack: () -> Unit, onFinished: (File) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var manifestInfo by remember(file.path) { mutableStateOf<ManifestInfo?>(null) }
    var loadError by remember(file.path) { mutableStateOf<String?>(null) }
    var versionCodeText by remember(file.path) { mutableStateOf("") }
    var versionNameText by remember(file.path) { mutableStateOf("") }
    var keystorePath by remember(file.path) { mutableStateOf("") }
    var keystorePassword by remember(file.path) { mutableStateOf("") }
    var keyAlias by remember(file.path) { mutableStateOf("") }
    var status by remember(file.path) { mutableStateOf<String?>(null) }
    var working by remember(file.path) { mutableStateOf(false) }
    var resultFile by remember(file.path) { mutableStateOf<File?>(null) }

    LaunchedEffect(file.path) {
        try {
            val manifestBytes = ApkTools.readManifestBytes(file)
            val parsed = AxmlTool.readManifestInfo(manifestBytes)
            manifestInfo = parsed
            versionCodeText = parsed.versionCode?.toString().orEmpty()
            versionNameText = parsed.versionName.orEmpty()
        } catch (t: Throwable) {
            loadError = t.message ?: t.toString()
        }
    }

    fun saveAndSign() {
        val vcText = versionCodeText.trim()
        val newCode = if (vcText.isEmpty()) null else vcText.toIntOrNull()
        if (vcText.isNotEmpty() && newCode == null) {
            status = "versionCode must be a plain number."
            return
        }
        val newName = versionNameText.trim().ifEmpty { null }
        working = true
        status = "Patching manifest, rezipping and signing…"
        resultFile = null
        scope.launch(Dispatchers.IO) {
            try {
                val srcBytes = ApkTools.readManifestBytes(file)
                val patched = AxmlTool.patchManifest(srcBytes, newCode, newName)
                val warnings = mutableListOf<String>()
                if (newCode != null && !patched.versionCodeApplied) warnings += "versionCode was NOT changed."
                if (newName != null && !patched.versionNameApplied) warnings += "versionName was NOT changed (see note below)."

                val unsigned = ApkTools.outputBeside(file, "_edited-unsigned", "apk")
                ApkTools.rezipApk(
                    source = file,
                    dest = unsigned,
                    replacements = mapOf("AndroidManifest.xml" to patched.bytes),
                    skipEntry = { name -> ApkTools.isSignatureEntry(name) }
                )

                val signed = ApkTools.outputBeside(file, "_edited", "apk")
                val material = loadSigningMaterial(keystorePath, keystorePassword, keyAlias)
                val minSdk = (manifestInfo?.minSdk ?: 24).coerceAtLeast(21)
                ApkCore.sign(unsigned, signed, material, minSdk = minSdk)
                unsigned.delete()

                val report = ApkCore.verify(signed)
                resultFile = signed
                status = buildString {
                    append("Saved edited APK:\n${signed.absolutePath}\n")
                    append("Signature valid: ${report.verified}\n")
                    append("Patch: ${patched.message}")
                    if (warnings.isNotEmpty()) append("\n").append(warnings.joinToString(" "))
                }
                onFinished(signed)
            } catch (t: Throwable) {
                status = "Failed: ${t.message ?: t.toString()}"
            } finally {
                working = false
            }
        }
    }

    ToolScreenShell("APK Editor", onBack) {
        if (loadError != null) {
            ToolSection("Error") { Text("Could not read manifest: $loadError", color = MaterialTheme.colorScheme.error) }
            return@ToolScreenShell
        }

        ToolSection("Current manifest") {
            val parsed = manifestInfo
            if (parsed == null) {
                Text("Reading AndroidManifest.xml…")
            } else {
                InfoLine("File", file.absolutePath)
                InfoLine("Package", parsed.packageName ?: "—")
                InfoLine("Version code / name", "${parsed.versionCode ?: "—"} / ${parsed.versionName ?: "—"}")
                InfoLine("Min SDK / Target SDK", "${parsed.minSdk ?: "—"} / ${parsed.targetSdk ?: "—"}")
            }
        }

        ToolSection("Edit version") {
            OutlinedTextField(
                value = versionCodeText,
                onValueChange = { versionCodeText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("versionCode (integer)") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = versionNameText,
                onValueChange = { versionNameText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("versionName (text)") },
                singleLine = true
            )
            Text(
                "versionName is patched in-place inside the binary manifest, so the new name must be no longer " +
                    "than the current one (${manifestInfo?.versionName?.length ?: "?"} chars). Shorter or equal length works; longer is rejected with the limit shown.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        ToolSection("Signing keystore (required to save)") {
            KeystoreFields(
                keystorePath = keystorePath,
                onKeystorePathChange = { keystorePath = it },
                password = keystorePassword,
                onPasswordChange = { keystorePassword = it },
                alias = keyAlias,
                onAliasChange = { keyAlias = it },
                onStatus = { status = it }
            )
        }

        ToolSection("Save") {
            Button(onClick = { saveAndSign() }, enabled = !working, modifier = Modifier.fillMaxWidth()) {
                Text(if (working) "Working…" else "Patch, Re-sign & Save")
            }
            resultFile?.let { out -> 
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        if (!ApkTools.installApk(context, out)) {
                            Toast.makeText(context, "Installer could not be opened", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Install edited APK") }
            }
            status?.let {
                Spacer(modifier = Modifier.height(10.dp))
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Sign APK (re-sign an existing APK with a user keystore)
// ---------------------------------------------------------------------------

@Composable
fun SignApkScreen(file: File, onBack: () -> Unit, onFinished: (File) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var keystorePath by remember(file.path) { mutableStateOf("") }
    var keystorePassword by remember(file.path) { mutableStateOf("") }
    var keyAlias by remember(file.path) { mutableStateOf("") }
    var v1Enabled by remember { mutableStateOf(true) }
    var v2Enabled by remember { mutableStateOf(true) }
    var v3Enabled by remember { mutableStateOf(true) }
    var status by remember(file.path) { mutableStateOf<String?>(null) }
    var working by remember(file.path) { mutableStateOf(false) }
    var resultFile by remember(file.path) { mutableStateOf<File?>(null) }

    fun sign() {
        if (!v1Enabled && !v2Enabled && !v3Enabled) {
            status = "Enable at least one signature scheme (V1/V2/V3)."
            return
        }
        working = true
        status = "Signing…"
        resultFile = null
        scope.launch(Dispatchers.IO) {
            try {
                val out = ApkTools.outputBeside(file, "_signed", "apk")
                val material = loadSigningMaterial(keystorePath, keystorePassword, keyAlias)
                ApkCore.sign(
                    inputApk = file,
                    outputApk = out,
                    material = material,
                    v1Enabled = v1Enabled,
                    v2Enabled = v2Enabled,
                    v3Enabled = v3Enabled
                )
                val report = ApkCore.verify(out)
                resultFile = out
                status =
                    "Signed:\n${out.absolutePath}\nSignature valid: ${report.verified}" +
                        (report.signerFingerprints.firstOrNull()?.let { "\nCertificate SHA-256: $it" } ?: "")
                onFinished(out)
            } catch (t: Throwable) {
                status = "Failed: ${t.message ?: t.toString()}"
            } finally {
                working = false
            }
        }
    }

    ToolScreenShell("Sign APK", onBack) {
        ToolSection("Target APK") {
            InfoLine("File", file.absolutePath)
            InfoLine("Size", formatBytes(file.length()))
        }
        ToolSection("Keystore") {
            KeystoreFields(
                keystorePath = keystorePath,
                onKeystorePathChange = { keystorePath = it },
                password = keystorePassword,
                onPasswordChange = { keystorePassword = it },
                alias = keyAlias,
                onAliasChange = { keyAlias = it },
                onStatus = { status = it }
            )
        }
        ToolSection("Signature schemes") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("V1 (JAR)", modifier = Modifier.weight(1f))
                Switch(checked = v1Enabled, onCheckedChange = { v1Enabled = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("V2 (APK Signature v2)", modifier = Modifier.weight(1f))
                Switch(checked = v2Enabled, onCheckedChange = { v2Enabled = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("V3 (APK Signature v3)", modifier = Modifier.weight(1f))
                Switch(checked = v3Enabled, onCheckedChange = { v3Enabled = it })
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(onClick = { sign() }, enabled = !working, modifier = Modifier.fillMaxWidth()) {
                Text(if (working) "Signing…" else "Sign APK")
            }
            status?.let {
                Spacer(modifier = Modifier.height(10.dp))
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

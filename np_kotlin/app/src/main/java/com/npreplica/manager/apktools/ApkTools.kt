package com.npreplica.manager.apktools

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.npreplica.manager.filemanager.ArchiveUtil
import com.npreplica.manager.filemanager.NativeHash
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Everything the APK Info / Editor / Compare screens display about one APK. */
data class ApkInfoData(
    val file: File,
    val fileSizeBytes: Long,
    val fileSha256: String,
    val appLabel: String?,
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val permissions: List<String>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
    val dexFiles: List<Pair<String, Long>>,
    val nativeAbis: List<String>,
    val entryCount: Int,
    val hasNativeCode: Boolean,
    val iconBitmap: Bitmap?,
    val verify: VerifyReport?
)

object ApkTools {

    /**
     * Reads manifest-derived info through PackageManager (the platform parses
     * the binary manifest natively, so no AXML work is needed here), scans the
     * ZIP entries, and verifies the signature with apksig. Blocking — call
     * from Dispatchers.IO.
     */
    fun readApkInfo(context: Context, apk: File): ApkInfoData {
        val pm = context.packageManager
        val archivePath = apk.absolutePath
        val flags = PackageManager.GET_META_DATA or
            PackageManager.GET_PERMISSIONS or
            PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or
            PackageManager.GET_SIGNING_CERTIFICATES
        val pkg: PackageInfo? = try {
            pm.getPackageArchiveInfo(archivePath, flags)
        } catch (t: Throwable) {
            null
        }
        val appInfo: ApplicationInfo? = pkg?.applicationInfo?.apply {
            sourceDir = archivePath
            publicSourceDir = archivePath
        }
        val label = try {
            if (appInfo != null) pm.getApplicationLabel(appInfo).toString() else null
        } catch (t: Throwable) {
            null
        }
        val icon = try {
            if (appInfo != null) drawableToBitmap(pm.getApplicationIcon(appInfo)) else null
        } catch (t: Throwable) {
            null
        }

        val dexFiles = mutableListOf<Pair<String, Long>>()
        val abis = sortedSetOf<String>()
        var entryCount = 0
        ZipFile(apk).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                entryCount++
                val name = entry.name
                if (name.startsWith("classes") && name.endsWith(".dex")) {
                    dexFiles += name to entry.size
                } else if (name.startsWith("lib/")) {
                    name.trimStart('/').split('/').getOrNull(1)?.let { abis += it }
                }
            }
        }

        val verify = try {
            ApkCore.verify(apk)
        } catch (t: Throwable) {
            null
        }

        return ApkInfoData(
            file = apk,
            fileSizeBytes = apk.length(),
            fileSha256 = NativeHash.sha256Hex(apk),
            appLabel = label,
            packageName = pkg?.packageName,
            versionName = pkg?.versionName,
            versionCode = pkg?.let { versionCodeOf(it) },
            minSdk = appInfo?.let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) it.minSdkVersion else null },
            targetSdk = appInfo?.targetSdkVersion,
            permissions = pkg?.requestedPermissions?.toList().orEmpty().sorted(),
            activities = pkg?.activities?.map { it.name }.orEmpty().sorted(),
            services = pkg?.services?.map { it.name }.orEmpty().sorted(),
            receivers = pkg?.receivers?.map { it.name }.orEmpty().sorted(),
            providers = pkg?.providers?.map { it.authority ?: it.name }.orEmpty().sorted(),
            dexFiles = dexFiles.sortedBy { it.first },
            nativeAbis = abis.toList(),
            entryCount = entryCount,
            hasNativeCode = abis.isNotEmpty(),
            iconBitmap = icon,
            verify = verify
        )
    }

    private fun versionCodeOf(pkg: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkg.longVersionCode
        } else {
            @Suppress("DEPRECATION") pkg.versionCode.toLong()
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) return drawable.bitmap
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }

    /** Launches the system installer for [apk]. Returns false if no handler. */
    fun installApk(context: Context, apk: File): Boolean {
        val uri: Uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        } catch (t: Throwable) {
            Uri.fromFile(apk)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Extracts the whole APK (it is a ZIP) next to itself. Returns dest dir. */
    fun extractApk(apk: File): File {
        val parent = apk.parentFile ?: File("/")
        val dest = File(parent, apk.nameWithoutExtension + "_extracted")
        ArchiveUtil.extract(apk, dest)
        return dest
    }

    /**
     * Copies [source] to [dest], replacing entries listed in [replacements]
     * and dropping entries for which [skipEntry] returns true (used to strip
     * the old signature before re-signing).
     */
    fun rezipApk(
        source: File,
        dest: File,
        replacements: Map<String, ByteArray> = emptyMap(),
        skipEntry: (String) -> Boolean = { false }
    ) {
        dest.parentFile?.mkdirs()
        val buffer = ByteArray(64 * 1024)
        ZipFile(source).use { zip ->
            BufferedOutputStream(FileOutputStream(dest)).use { fileOut ->
                ZipOutputStream(fileOut).use { out ->
                    val entries = zip.entries()
                    val written = mutableSetOf<String>()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (written.contains(entry.name)) continue
                        if (skipEntry(entry.name)) continue
                        written += entry.name
                        val replacement = replacements[entry.name]
                        val newEntry = ZipEntry(entry.name)
                        newEntry.time = entry.time
                        out.putNextEntry(newEntry)
                        if (replacement != null) {
                            out.write(replacement)
                        } else {
                            zip.getInputStream(entry).use { input ->
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                }
                            }
                        }
                        out.closeEntry()
                    }
                    // Entries that only exist as replacements (should not happen
                    // for manifest patching, but keep the copy total).
                    for ((name, bytes) in replacements) {
                        if (name !in written && !skipEntry(name)) {
                            out.putNextEntry(ZipEntry(name))
                            out.write(bytes)
                            out.closeEntry()
                        }
                    }
                }
            }
        }
    }

    fun isSignatureEntry(name: String): Boolean {
        val upper = name.uppercase(Locale.ROOT)
        if (!upper.startsWith("META-INF/")) return false
        return upper == "META-INF/MANIFEST.MF" ||
            upper.endsWith(".SF") || upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") || upper.endsWith(".EC")
    }

    /**
     * Converts an APKS / XAPK bundle (a ZIP containing APKs) to a single APK
     * file next to it: extracts `base.apk` when present, otherwise the only
     * `.apk` entry. Returns the produced file.
     */
    fun convertBundle(bundle: File, context: Context?): File {
        val outDir = bundle.parentFile ?: context?.getExternalFilesDir(null) ?: File("/")
        ZipFile(bundle).use { zip ->
            val apkEntries = mutableListOf<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val name = entries.nextElement().name
                if (name.lowercase(Locale.ROOT).endsWith(".apk")) apkEntries += name
            }
            val chosen = apkEntries.firstOrNull { it.substringAfterLast('/') == "base.apk" }
                ?: apkEntries.singleOrNull()
                ?: throw IllegalArgumentException(
                    "No single/base APK in bundle (entries: ${apkEntries.joinToString(", ").ifEmpty { "none" }}). " +
                        "Split bundles need manifest merging, which this build does not do."
                )
            val outName = bundle.nameWithoutExtension.removeSuffix(".apks").removeSuffix(".xapk") + ".apk"
            val dest = File(outDir, outName)
            val entry = zip.getEntry(chosen) ?: throw IllegalArgumentException("Entry vanished: $chosen")
            dest.outputStream().use { out ->
                zip.getInputStream(entry).use { it.copyTo(out) }
            }
            return dest
        }
    }

    fun listBundleEntries(bundle: File): List<String> {
        val names = mutableListOf<String>()
        ZipFile(bundle).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) names += entries.nextElement().name
        }
        return names
    }

    /** Reads the manifest bytes of an APK (entry `AndroidManifest.xml`). */
    fun readManifestBytes(apk: File): ByteArray {
        ZipFile(apk).use { zip ->
            val entry = zip.getEntry("AndroidManifest.xml")
                ?: throw IllegalArgumentException("No AndroidManifest.xml in ${apk.name}")
            return zip.getInputStream(entry).use { it.readBytes() }
        }
    }

    /** Output file next to [source] with [suffix] inserted before the extension. */
    fun outputBeside(source: File, suffix: String, newExtension: String? = null): File {
        val parent = source.parentFile ?: File("/")
        val base = source.name.substringBeforeLast('.', source.name)
        val ext = newExtension ?: source.name.substringAfterLast('.', "apk")
        val candidate = File(parent, "$base$suffix.$ext")
        if (!candidate.exists()) return candidate
        var counter = 1
        while (true) {
            val alt = File(parent, "$base$suffix-$counter.$ext")
            if (!alt.exists()) return alt
            counter++
        }
    }

    /**
     * Lists key aliases of a PKCS12/JKS keystore (tries PKCS12 first, then
     * JKS — the same order [ApkCore.loadKeyStoreEntry] uses).
     */
    fun listKeystoreAliases(keystoreFile: File, password: CharArray): List<String> {
        var lastError: Throwable? = null
        for (type in listOf("PKCS12", "JKS")) {
            try {
                val keyStore = KeyStore.getInstance(type)
                keystoreFile.inputStream().use { input -> keyStore.load(input, password) }
                return keyStore.aliases().toList().sorted()
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException("Could not read ${keystoreFile.name} as PKCS12/JKS (wrong password?)", lastError)
    }

    fun extensionOf(file: File): String = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}

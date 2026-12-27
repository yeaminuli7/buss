package com.npreplica.manager.apktools

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate

data class VerifyReport(
    val verified: Boolean,
    val verifiedUsingV1: Boolean,
    val verifiedUsingV2: Boolean,
    val verifiedUsingV3: Boolean,
    val verifiedUsingV31: Boolean,
    val verifiedUsingV4: Boolean,
    val signerCertificates: List<X509Certificate>,
    val errors: List<String>,
    val warnings: List<String>
) {
    val signerFingerprints: List<String>
        get() = signerCertificates.map { ApkCore.certificateSha256(it) }
}

data class SigningMaterial(
    val privateKey: PrivateKey,
    val certificates: List<X509Certificate>
)

/**
 * APK signing & verification on top of com.android.apksig
 * (published as com.android.tools.build:apksig). Supports V1–V4 schemes.
 */
object ApkCore {

    fun verify(apk: File, minCheckedPlatformVersion: Int = 21): VerifyReport {
        val result = ApkVerifier.Builder(apk)
            .setMinCheckedPlatformVersion(minCheckedPlatformVersion)
            .build()
            .verify()
        return VerifyReport(
            verified = result.isVerified,
            verifiedUsingV1 = result.isVerifiedUsingV1Scheme,
            verifiedUsingV2 = result.isVerifiedUsingV2Scheme,
            verifiedUsingV3 = result.isVerifiedUsingV3Scheme,
            verifiedUsingV31 = result.isVerifiedUsingV31Scheme,
            verifiedUsingV4 = result.isVerifiedUsingV4Scheme,
            signerCertificates = result.signerCertificates,
            errors = result.errors.map { it.toString() },
            warnings = result.warnings.map { it.toString() }
        )
    }

    fun sign(
        inputApk: File,
        outputApk: File,
        material: SigningMaterial,
        signerName: String = "np-replica",
        minSdk: Int = 24,
        v1Enabled: Boolean = true,
        v2Enabled: Boolean = true,
        v3Enabled: Boolean = true,
        v4Enabled: Boolean = false,
        v4OutputFile: File? = null
    ) {
        val signerConfig = ApkSigner.SignerConfig.Builder(signerName, material.privateKey, material.certificates).build()
        val builder = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setMinSdkVersion(minSdk)
            .setV1SigningEnabled(v1Enabled)
            .setV2SigningEnabled(v2Enabled)
            .setV3SigningEnabled(v3Enabled)
            .setV4SigningEnabled(v4Enabled)
            .setCreatedBy("NP Replica (apksig)")
        if (v4Enabled && v4OutputFile != null) {
            builder.setV4SignatureOutputFile(v4OutputFile)
        }
        builder.build().sign()
    }

    /** Loads a private key + certificate chain from a PKCS12 or JKS keystore. */
    fun loadKeyStoreEntry(keyStoreFile: File, password: CharArray, alias: String): SigningMaterial {
        var lastError: Throwable? = null
        for (type in listOf("PKCS12", "JKS")) {
            try {
                val keyStore = KeyStore.getInstance(type)
                FileInputStream(keyStoreFile).use { input ->
                    keyStore.load(input, password)
                }
                val key = keyStore.getKey(alias, password) as? PrivateKey
                    ?: error("Alias '$alias' has no private key in ${keyStoreFile.name}")
                val chain = keyStore.getCertificateChain(alias)?.filterIsInstance<X509Certificate>().orEmpty()
                require(chain.isNotEmpty()) { "Alias '$alias' has no X.509 certificate chain" }
                return SigningMaterial(key, chain)
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException("Could not read keystore ${keyStoreFile.name} as PKCS12 or JKS", lastError)
    }

    fun certificateSha256(certificate: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString("") { "%02x".format(it) }

    fun fileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

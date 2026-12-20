// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.security

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest

/** What an installation package says about itself, read without installing or running it. */
data class ApkReport(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    /** SHA-256 of each signing certificate; empty when the signature could not be read. */
    val signers: List<String>,
    val permissions: List<String>,
)

object ApkInspector {

    /**
     * Parses [file] with the platform's own package parser. Returns null when
     * it is not a parsable APK. Installed apps are deliberately not looked up:
     * that would need the broad QUERY_ALL_PACKAGES permission.
     */
    fun inspect(context: Context, file: File): ApkReport? {
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
        @Suppress("DEPRECATION")
        val info = try {
            context.packageManager.getPackageArchiveInfo(file.path, flags)
        } catch (e: RuntimeException) {
            null
        } ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
        val signers = info.signingInfo?.apkContentsSigners.orEmpty().map { signature ->
            digest.digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
        }
        return ApkReport(
            packageName = info.packageName.orEmpty(),
            versionName = info.versionName.orEmpty(),
            versionCode = info.longVersionCode,
            minSdk = info.applicationInfo?.minSdkVersion ?: 0,
            targetSdk = info.applicationInfo?.targetSdkVersion ?: 0,
            signers = signers,
            permissions = info.requestedPermissions.orEmpty().toList().sorted(),
        )
    }
}

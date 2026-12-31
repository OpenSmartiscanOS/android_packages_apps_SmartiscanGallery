package org.smartiscan.gallery

import android.app.ComponentCaller
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process

private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
private const val OTHER_GRANTS = Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

internal class FileManagerImageAccess private constructor(
    private val context: Context,
    private val caller: ComponentCaller,
    private val callerUid: Int,
) {
    private fun trustedCaller(): Boolean {
        val packages = context.packageManager
        if (caller.getPackage() != FILE_MANAGER || callerUid < 0 || packages.getPackageUid(FILE_MANAGER, 0) != callerUid ||
            packages.checkSignatures(FILE_MANAGER, context.packageName) != PackageManager.SIGNATURE_MATCH) return false
        val provider = packages.resolveContentProvider(FILE_MANAGER_FILES, 0) ?: return false
        return provider.packageName == FILE_MANAGER && provider.applicationInfo.uid == callerUid
    }

    // The caller snapshot establishes provenance. Live checks enforce revocations for both UIDs.
    fun mayRead(uri: Uri): Boolean = accepts(uri) && mediaOrNull {
        context.checkContentUriPermissionFull(uri, -1, callerUid, READ) == PackageManager.PERMISSION_GRANTED &&
            context.checkContentUriPermissionFull(uri, Process.myPid(), Process.myUid(), READ) == PackageManager.PERMISSION_GRANTED &&
            caller.checkContentUriPermission(uri, READ) == PackageManager.PERMISSION_GRANTED
    } == true

    companion object {
        fun accepts(uri: Uri) = uri.scheme == "content" && uri.encodedAuthority == FILE_MANAGER_FILES

        fun from(context: Context, caller: ComponentCaller, request: Intent): FileManagerImageAccess? = mediaOrNull {
            if (request.action != Intent.ACTION_VIEW || request.flags and READ == 0 || request.flags and OTHER_GRANTS != 0 ||
                request.data?.let(::accepts) != true || request.type?.startsWith("image/") != true) return null
            FileManagerImageAccess(context, caller, caller.uid).takeIf { it.trustedCaller() }
        }
    }
}

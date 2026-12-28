package com.maya.ai

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

class MayaUpdateProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? =
        when (uri.lastPathSegment) {
            APK_NAME -> APK_MIME_TYPE
            CAPTURE_NAME -> "image/jpeg"
            else -> null
        }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val file = checkedFile(uri, createCapture = uri.lastPathSegment == CAPTURE_NAME)
        val columns = projection?.toList()?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(columns.map { column ->
                when (column) {
                    OpenableColumns.DISPLAY_NAME -> file.name
                    OpenableColumns.SIZE -> file.length()
                    else -> null
                }
            })
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        return when (uri.lastPathSegment) {
            APK_NAME -> {
                require(mode == "r") { "Update APK is read-only." }
                ParcelFileDescriptor.open(checkedFile(uri), ParcelFileDescriptor.MODE_READ_ONLY)
            }
            CAPTURE_NAME -> {
                require(mode == "w" || mode == "rw") { "Camera capture is write-only." }
                val file = checkedFile(uri, createCapture = true)
                ParcelFileDescriptor.open(
                    file,
                    if (mode == "rw") ParcelFileDescriptor.MODE_READ_WRITE
                    else ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY
                )
            }
            else -> throw IllegalArgumentException("Unknown file.")
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Update APK provider is read-only.")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Update APK provider is read-only.")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("Update APK provider is read-only.")

    private fun checkedFile(uri: Uri, createCapture: Boolean = false): File {
        val appCache = requireNotNull(context).cacheDir.canonicalFile
        val (folderName, fileName) = when (uri.lastPathSegment) {
            APK_NAME -> "updates" to APK_NAME
            CAPTURE_NAME -> "images" to CAPTURE_NAME
            else -> throw IllegalArgumentException("Unknown file.")
        }
        val root = File(appCache, folderName).canonicalFile
        require(root.parentFile == appCache) { "Invalid cache path." }
        if (createCapture) require(root.isDirectory || root.mkdirs()) { "Could not create camera cache." }
        val file = File(root, fileName).canonicalFile
        require(file.parentFile == root) { "Invalid file path." }
        require(file.isFile || createCapture) { "The requested file is no longer available." }
        return file
    }

    companion object {
        const val APK_NAME = "maya-update.apk"
        const val CAPTURE_NAME = "capture.jpg"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}

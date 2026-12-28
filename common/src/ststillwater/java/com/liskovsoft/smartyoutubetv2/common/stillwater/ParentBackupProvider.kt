package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.liskovsoft.sharedutils.mylogger.Log
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets adb copy the parent settings. Other apps can't use it: it's protected with android.permission.DUMP (see the manifest).
 *
 * adb shell "content read --uri content://io.github.y0dev.stillwatertv.parentsettings > /data/local/tmp/stillwater.txt"
 * adb shell "content write --uri content://io.github.y0dev.stillwatertv.parentsettings < /data/local/tmp/stillwater.txt"
 *
 * What's written is only offered to the parent, who needs the PIN to use it.
 */
class ParentBackupProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let { Stillwater.init(it) }
        return true
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context ?: throw FileNotFoundException("No context")

        if (mode == "r") {
            val text = ParentBackup.export() ?: throw FileNotFoundException("There are no parent settings yet")
            val file = File.createTempFile("export", null, context.cacheDir)

            return try {
                file.writeText(text)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } finally {
                file.delete() // stays readable while it's open
            }
        }

        val file = File.createTempFile("import", null, context.cacheDir)
        val flags = ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE

        return ParcelFileDescriptor.open(file, flags, Handler(Looper.getMainLooper())) { error ->
            if (error != null) {
                Log.e(TAG, "The parent settings weren't received: " + error.message)
            } else if (ParentBackup.receive(context, file)) {
                Log.d(TAG, "The parent settings are received")
            }
            file.delete()
        }
    }

    override fun getType(uri: Uri): String = "text/plain"

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

    private companion object {
        const val TAG = "ParentBackupProvider"
    }
}

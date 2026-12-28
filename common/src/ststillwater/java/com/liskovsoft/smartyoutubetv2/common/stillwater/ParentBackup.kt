package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import com.liskovsoft.sharedutils.mylogger.Log
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.storage.PolicyBackup
import io.github.y0dev.socialfirewall.storage.PolicyStorageException
import java.io.File
import java.io.IOException

/**
 * The parent settings inside a backup of the app. A restored copy only waits here: it changes nothing until
 * the parent confirms it with the PIN of this device, see [ParentScreen.offerRestored]. The PIN isn't in the backup.
 */
internal object ParentBackup {
    private const val TAG = "ParentBackup"
    private const val FOLDER = "stillwater"
    private const val NEW_FILE = "parent_settings.txt"
    private const val SEEN_FILE = "parent_settings_seen.txt"
    private const val MAX_SIZE = 4 * 1024 * 1024L

    /** @return null if there is nothing to save */
    fun export(): String? {
        val firewall = Stillwater.firewall

        if (firewall?.isPolicyAvailable() != true) {
            Log.e(TAG, "The policy can't be read, so it isn't in the backup")
            return null
        }

        return firewall.getCurrentPolicy().takeIf { it != SocialFirewallPolicy() }?.let { PolicyBackup.export(it) }
    }

    /** @param filesDir the copy of the files folder in the backup. Comes back to the same place on restore. */
    fun addTo(filesDir: File) {
        val text = export() ?: return

        try {
            File(filesDir, FOLDER).apply { mkdirs() }.resolve(NEW_FILE).writeText(text)
        } catch (e: IOException) {
            Log.e(TAG, "Can't add the parent settings to the backup: " + e.message)
        }
    }

    /** @return whether the file contains parent settings and waits for the parent now */
    fun receive(context: Context, source: File): Boolean = try {
        read(source)
        val folder = folder(context).apply { mkdirs() }
        File(folder, SEEN_FILE).delete()
        source.copyTo(File(folder, NEW_FILE), true)
        true
    } catch (e: PolicyStorageException) {
        Log.e(TAG, "Not a backup of the parent settings: " + e.message)
        false
    } catch (e: IOException) {
        Log.e(TAG, "Can't save the parent settings: " + e.message)
        false
    }

    fun isNew(context: Context): Boolean = File(folder(context), NEW_FILE).exists()

    fun exists(context: Context): Boolean = isNew(context) || File(folder(context), SEEN_FILE).exists()

    /** Don't offer it on every start */
    fun markSeen(context: Context) {
        val file = File(folder(context), NEW_FILE)

        if (file.exists()) {
            file.copyTo(File(folder(context), SEEN_FILE), true)
            file.delete()
        }
    }

    @Throws(PolicyStorageException::class)
    fun load(context: Context): SocialFirewallPolicy =
        read(File(folder(context), if (isNew(context)) NEW_FILE else SEEN_FILE))

    fun clear(context: Context) {
        File(folder(context), NEW_FILE).delete()
        File(folder(context), SEEN_FILE).delete()
    }

    private fun read(file: File): SocialFirewallPolicy {
        if (file.length() > MAX_SIZE) {
            throw PolicyStorageException("The file is too big")
        }

        return try {
            PolicyBackup.import(file.readText())
        } catch (e: IOException) {
            throw PolicyStorageException("Can't read the file", e)
        }
    }

    private fun folder(context: Context) = File(context.filesDir, FOLDER)
}

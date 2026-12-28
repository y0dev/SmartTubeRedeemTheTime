package io.github.y0dev.socialfirewall.storage

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.ProviderException
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * A text file with a seal (HMAC-SHA256) on its first line.
 * A file that was edited, or copied from another device, doesn't match the seal and is rejected.
 *
 * @param purpose part of the seal, so that one file can't be used in place of another
 */
internal class SealedFile(private val file: File, private val key: SecretKey, private val purpose: String) {
    val exists: Boolean get() = file.exists()

    @Throws(PolicyStorageException::class)
    fun read(): String {
        val text = wrapErrors("Can't read") { file.readText() }
        val body = text.substringAfter('\n', "")

        if (!matches(text.substringBefore('\n'), hmac(purpose, body))) {
            throw PolicyStorageException("${file.name} doesn't match its seal")
        }

        return body
    }

    @Throws(PolicyStorageException::class)
    fun write(body: String) {
        val temp = File(file.path + ".tmp")
        val text = hmac(purpose, body) + "\n" + body

        wrapErrors("Can't save") {
            FileOutputStream(temp).use {
                it.write(text.toByteArray())
                it.fd.sync()
            }

            // Replaces the old file in one step on Android. Windows needs it to be deleted first.
            if (!temp.renameTo(file) && !(file.delete() && temp.renameTo(file))) {
                throw IOException("Can't replace ${file.name}")
            }
        }
    }

    @Throws(PolicyStorageException::class)
    fun hmac(purpose: String, text: String): String = wrapErrors("Can't seal") {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        mac.doFinal("$purpose\n$text".toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun matches(first: String, second: String): Boolean = MessageDigest.isEqual(first.toByteArray(), second.toByteArray())

    private inline fun <R> wrapErrors(message: String, action: () -> R): R = try {
        action()
    } catch (e: IOException) {
        throw PolicyStorageException("$message ${file.name}", e)
    } catch (e: GeneralSecurityException) {
        throw PolicyStorageException("$message ${file.name}", e)
    } catch (e: ProviderException) { // the Android Keystore
        throw PolicyStorageException("$message ${file.name}", e)
    }
}

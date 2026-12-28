package com.liskovsoft.smartyoutubetv2.common.stillwater

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.liskovsoft.sharedutils.mylogger.Log
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import io.github.y0dev.socialfirewall.SocialFirewall
import io.github.y0dev.socialfirewall.pin.ParentPin
import io.github.y0dev.socialfirewall.policy.LocalSocialFirewall
import io.github.y0dev.socialfirewall.storage.FilePolicyStore
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Holds the firewall and the PIN of this device. Both are null if they can't be created, which blocks everything.
 */
object Stillwater {
    private const val TAG = "Stillwater"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "stillwater_policy"

    private class Components(val firewall: SocialFirewall, val pin: ParentPin)

    private var components: Components? = null
    private var isFailed = false
    private var appContext: Context? = null

    /** Needed if the app isn't started yet */
    @Synchronized
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    val firewall: SocialFirewall? get() = obtain()?.firewall
    val pin: ParentPin? get() = obtain()?.pin

    /** Lets the next call try again after a failure */
    @Synchronized
    fun retry() {
        isFailed = false
    }

    @Synchronized
    private fun obtain(): Components? {
        if (components == null && !isFailed) {
            // Not a failure yet. The preferences are created at the start of the app.
            val context = appContext ?: GlobalPreferences.context() ?: return null
            components = create(context)
            isFailed = components == null
        }

        return components
    }

    private fun create(context: Context): Components? = try {
        // Not a part of any backup, so that restored settings can't replace the policy
        val folder = context.noBackupFilesDir
        val key = obtainKey()
        val policyStore = FilePolicyStore(File(folder, "stillwater_policy"), key)
        Components(
            LocalSocialFirewall(policyStore) { Log.e(TAG, "Policy error: %s", it) },
            ParentPin(File(folder, "stillwater_pin"), key)
        )
    } catch (e: GeneralSecurityException) {
        logFailure(e)
    } catch (e: IOException) {
        logFailure(e)
    } catch (e: ProviderException) {
        logFailure(e)
    }

    private fun logFailure(error: Exception): Components? {
        Log.e(TAG, "Can't create the firewall. Everything is blocked: %s", error)
        return null
    }

    private fun obtainKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        // Files sealed with a lost key won't match the new one and stay locked
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN).build())
        return generator.generateKey()
    }
}

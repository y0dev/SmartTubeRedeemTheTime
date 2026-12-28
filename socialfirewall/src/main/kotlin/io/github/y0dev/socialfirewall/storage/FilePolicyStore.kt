package io.github.y0dev.socialfirewall.storage

import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import java.io.File
import javax.crypto.SecretKey

/**
 * Keeps the policy in a sealed file
 *
 * @param key should come from the Android Keystore, so that it can't be copied off the device
 */
class FilePolicyStore(file: File, key: SecretKey) : PolicyStore {
    private val file = SealedFile(file, key, "policy")

    @Synchronized
    @Throws(PolicyStorageException::class)
    override fun load(): SocialFirewallPolicy? = if (file.exists) PolicyCodec.decode(file.read()) else null

    @Synchronized
    @Throws(PolicyStorageException::class)
    override fun save(policy: SocialFirewallPolicy) = file.write(PolicyCodec.encode(policy))
}

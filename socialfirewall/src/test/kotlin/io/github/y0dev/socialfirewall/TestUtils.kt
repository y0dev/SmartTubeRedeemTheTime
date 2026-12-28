package io.github.y0dev.socialfirewall

import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.storage.PolicyStorageException
import io.github.y0dev.socialfirewall.storage.PolicyStore
import org.junit.Assert.assertTrue
import javax.crypto.spec.SecretKeySpec

internal fun id(letter: Char) = "UC" + letter.toString().repeat(22)

internal fun key(seed: Int) = SecretKeySpec(ByteArray(32) { seed.toByte() }, "HmacSHA256")

internal fun assertRejected(message: String, action: () -> Unit) {
    val error = runCatching(action).exceptionOrNull()
    assertTrue("$message: $error", error is PolicyStorageException)
}

internal class MemoryStore(private var policy: SocialFirewallPolicy?) : PolicyStore {
    var isBroken = false

    override fun load(): SocialFirewallPolicy? = policy

    override fun save(policy: SocialFirewallPolicy) {
        if (isBroken) {
            throw PolicyStorageException("Disk is full")
        }
        this.policy = policy
    }
}

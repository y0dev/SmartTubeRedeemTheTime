package io.github.y0dev.socialfirewall.storage

import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy

/**
 * The policy as a plain text that can be moved to another device.
 *
 * NOTE: Unlike the saved policy it isn't sealed, so anyone could have edited it. The parent has to confirm it.
 */
object PolicyBackup {
    fun export(policy: SocialFirewallPolicy): String = PolicyCodec.encode(policy)

    @Throws(PolicyStorageException::class)
    fun import(text: String): SocialFirewallPolicy = PolicyCodec.decode(text)
}

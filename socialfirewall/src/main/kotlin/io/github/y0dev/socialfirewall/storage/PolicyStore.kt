package io.github.y0dev.socialfirewall.storage

import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy

interface PolicyStore {
    /**
     * @return null if nothing has been saved yet
     * @throws PolicyStorageException if there is a policy but it can't be trusted or read
     */
    @Throws(PolicyStorageException::class)
    fun load(): SocialFirewallPolicy?

    @Throws(PolicyStorageException::class)
    fun save(policy: SocialFirewallPolicy)
}

class PolicyStorageException @JvmOverloads constructor(message: String, cause: Throwable? = null) : Exception(message, cause)

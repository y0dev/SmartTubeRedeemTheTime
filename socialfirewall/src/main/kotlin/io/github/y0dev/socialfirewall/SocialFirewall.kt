package io.github.y0dev.socialfirewall

import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.PolicyDecision
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.model.Surface
import io.github.y0dev.socialfirewall.storage.PolicyStorageException

/**
 * The only place that decides whether content is permitted
 */
interface SocialFirewall {
    fun evaluateContent(content: ContentMetadata, surface: Surface): PolicyDecision

    /** Whether a channel page can be opened */
    fun evaluateChannel(channelId: String?): PolicyDecision

    /** The default policy (nothing approved) while [isPolicyAvailable] is false */
    fun getCurrentPolicy(): SocialFirewallPolicy

    /** False if the saved policy is damaged or was changed from outside. Everything is blocked until a new one is saved. */
    fun isPolicyAvailable(): Boolean

    /**
     * Saves the policy, then applies it. The caller is responsible for asking for the parent's PIN.
     *
     * @throws PolicyStorageException if it can't be saved. The previous policy stays in force.
     */
    @Throws(PolicyStorageException::class)
    fun updatePolicy(policy: SocialFirewallPolicy)
}

package io.github.y0dev.socialfirewall.policy

import io.github.y0dev.socialfirewall.SocialFirewall
import io.github.y0dev.socialfirewall.evaluator.PolicyEvaluator
import io.github.y0dev.socialfirewall.model.ContentMetadata
import io.github.y0dev.socialfirewall.model.PolicyDecision
import io.github.y0dev.socialfirewall.model.PolicyDecision.Reason
import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.model.Surface
import io.github.y0dev.socialfirewall.storage.PolicyStorageException
import io.github.y0dev.socialfirewall.storage.PolicyStore

/**
 * Keeps the policy on this device. Thread safe.
 *
 * @param onError receives failures, so they can be logged. They always result in blocking.
 */
class LocalSocialFirewall(private val store: PolicyStore, private val onError: ErrorListener) : SocialFirewall {
    fun interface ErrorListener {
        fun onError(error: Exception)
    }

    private class State(val policy: SocialFirewallPolicy, val isAvailable: Boolean) {
        val evaluator = PolicyEvaluator(policy)
    }

    @Volatile
    private var state: State = load()

    override fun evaluateContent(content: ContentMetadata, surface: Surface): PolicyDecision =
        evaluate { it.evaluate(content, surface) }

    override fun evaluateChannel(channelId: String?): PolicyDecision =
        evaluate { it.evaluateChannel(channelId) }

    override fun getCurrentPolicy(): SocialFirewallPolicy = state.policy

    override fun isPolicyAvailable(): Boolean = state.isAvailable

    @Synchronized
    @Throws(PolicyStorageException::class)
    override fun updatePolicy(policy: SocialFirewallPolicy) {
        val newState = State(policy, true)
        store.save(policy)
        state = newState
    }

    private inline fun evaluate(rule: (PolicyEvaluator) -> PolicyDecision): PolicyDecision {
        val current = state

        if (!current.isAvailable) {
            return PolicyDecision.blocked(Reason.POLICY_UNAVAILABLE)
        }

        return try {
            rule(current.evaluator)
        } catch (e: RuntimeException) {
            onError.onError(e)
            PolicyDecision.blocked(Reason.EVALUATION_FAILED)
        }
    }

    private fun load(): State = try {
        State(store.load() ?: SocialFirewallPolicy(), true)
    } catch (e: PolicyStorageException) {
        onError.onError(e)
        State(SocialFirewallPolicy(), false)
    }
}

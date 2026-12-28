package io.github.y0dev.socialfirewall.model

data class PolicyDecision(val verdict: Verdict, val reason: Reason) {
    enum class Verdict {
        ALLOWED,

        /**
         * May be shown, because nothing speaks against it. It isn't approved: the channel id is still unknown,
         * so [Surface.PLAYBACK] has to be evaluated before anything plays.
         */
        UNVERIFIED,
        BLOCKED
    }

    enum class Reason {
        CHANNEL_APPROVED,
        SUBSCRIPTION,
        NEWS_STATION,
        UNLISTED_CHANNEL_ALLOWED,
        CHANNEL_ID_MISSING,
        CHANNEL_BLOCKED,
        CHANNEL_NOT_APPROVED,
        SHORTS_DISABLED,
        LIVE_DISABLED,
        RECOMMENDATIONS_DISABLED,
        SEARCH_DISABLED,
        AUTOPLAY_DISABLED,
        HISTORY_DISABLED,
        MALFORMED_CONTENT,
        POLICY_UNAVAILABLE,
        EVALUATION_FAILED
    }

    /** The only verdict that lets a video play */
    val isAllowed: Boolean get() = verdict == Verdict.ALLOWED

    val isBlocked: Boolean get() = verdict == Verdict.BLOCKED

    companion object {
        /** For callers that have no firewall to ask */
        @JvmField
        val UNAVAILABLE = PolicyDecision(Verdict.BLOCKED, Reason.POLICY_UNAVAILABLE)

        internal fun allowed(reason: Reason) = PolicyDecision(Verdict.ALLOWED, reason)
        internal fun unverified() = PolicyDecision(Verdict.UNVERIFIED, Reason.CHANNEL_ID_MISSING)
        internal fun blocked(reason: Reason) = PolicyDecision(Verdict.BLOCKED, reason)
    }
}

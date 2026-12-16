package com.example.swi.security

enum class AccountabilityAcceptanceState {
    NOT_REVIEWED,
    ACCEPTED_VOLUNTARILY,
    DECLINED
}

data class FairReviewCase(
    val caseId: String,
    val subjectCapabilityId: String,
    val status: String,
    val evidenceSummary: String,
    val noticeIssued: Boolean,
    val appealWindowOpen: Boolean,
    val restrictionScope: String
)

/**
 * Manages voluntary accountability agreement and fair-review safeguards.
 * Declining voluntary accountability acceptance never locks the user out of their device
 * or triggers hidden surveillance.
 */
class AccountabilityManager {
    val agreementText: String =
        "By voluntarily accepting this SWI accountability agreement, you agree not to use SWI " +
            "tools to cause harm, exploit, manipulate, threaten, unlawfully monitor, or violate " +
            "other people's rights. Suspected misuse is never treated as proven misuse without " +
            "evidence-based review, notice where safe, an opportunity to respond, and appeal. " +
            "Declining this agreement never locks your device or prevents uninstalling SWI."

    val fairReviewSafeguards: List<String> = listOf(
        "Suspected misuse != proven misuse (evidence-based review required)",
        "Notice provided where safe with opportunity to respond and appeal",
        "Restrictions are proportionate, time-limited, and capability-specific",
        "Unrelated capabilities are never punished automatically",
        "User retains full control to disable or uninstall SWI at any time"
    )
}

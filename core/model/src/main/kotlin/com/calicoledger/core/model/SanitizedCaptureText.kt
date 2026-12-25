package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message = "SanitizedCaptureText must only be constructed by PiiSanitizer.",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CONSTRUCTOR, AnnotationTarget.FUNCTION)
annotation class SanitizedTextConstructor

@Serializable
enum class RedactionRule {
    CARD_NUMBER,
    ACCOUNT_NUMBER,
    PHONE_NUMBER,
    ID_CARD,
    PERSON_NAME,
    ORDER_SERIAL,
    BALANCE_AMOUNT,
}

@Serializable
data class SanitizedCaptureText @SanitizedTextConstructor constructor(
    val text: String,
    val redactionCount: Int,
    val appliedRules: Set<RedactionRule>,
) {
    init {
        require(redactionCount >= 0) { "redactionCount must be non-negative" }
    }
}

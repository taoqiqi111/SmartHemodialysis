package cn.smarthemodialysis.domain

/**
 * No rule bodies or model output cross this boundary. This build has no approved
 * clinical release, even if an individual rule has passed review.
 */
object ClinicalSafety {
    enum class Review { UNKNOWN, PENDING, REJECTED, APPROVED }
    enum class Block { RULE_NOT_APPROVED, RELEASE_NOT_VALIDATED }

    fun blockReason(review: Review): Block = when (review) {
        Review.UNKNOWN, Review.PENDING, Review.REJECTED -> Block.RULE_NOT_APPROVED
        Review.APPROVED -> Block.RELEASE_NOT_VALIDATED
    }
}

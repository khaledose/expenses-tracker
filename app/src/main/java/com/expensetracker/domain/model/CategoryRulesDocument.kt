package com.expensetracker.domain.model

import kotlinx.serialization.Serializable

/** Text a rule is matched against. */
enum class CategoryRuleScope {
    /** The extracted merchant only. Used for locked templates and card purchases. */
    MERCHANT,

    /** The whole normalized SMS body. Used for wording that identifies the category. */
    BODY,
}

/** How much to trust a rule hit; [LOW] forces the LLM to be consulted. */
enum class CategoryRuleConfidence {
    HIGH,
    LOW,
}

/**
 * One ordered merchant/category rule. Order in the document is priority: the
 * first matching rule wins, so specific rules must precede general ones
 * (for example `noon food` before `noon`).
 *
 * [keywords] are plain text, never regular expressions. Matching is
 * case-insensitive and word-bounded; internal spaces match any whitespace run.
 * [allowArabicPrefixes] lets a keyword match behind the Arabic article and its
 * prepositional forms (ال، بال، كال، وال، لل) because Arabic attaches them to
 * the word rather than separating them with a space.
 */
@Serializable
data class CategoryRuleSpec(
    val id: String,
    val category: String,
    val keywords: List<String>,
    val scope: CategoryRuleScope = CategoryRuleScope.MERCHANT,
    val confidence: CategoryRuleConfidence = CategoryRuleConfidence.HIGH,
    val allowArabicPrefixes: Boolean = true,
)

/** Root of `assets/category_rules.json`. */
@Serializable
data class CategoryRulesDocument(
    val version: Int,
    val rules: List<CategoryRuleSpec>,
)

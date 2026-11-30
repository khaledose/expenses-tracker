package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRuleConfidence
import com.expensetracker.domain.model.CategoryRuleScope
import com.expensetracker.domain.model.CategoryRuleSpec
import com.expensetracker.domain.model.CategoryRulesDocument

/**
 * Ordered, data-driven merchant/category matcher loaded from
 * `assets/category_rules.json`.
 *
 * This replaces the handful of hard-coded merchant branches that used to live in
 * [CategoryResolver]. Rules are evaluated in document order and the first hit
 * wins, so the document is the priority list: specific markets (`noon food`)
 * must be declared before the general term they contain (`noon`).
 *
 * Matching is deliberately not plain `\b`. Java's word boundary is defined over
 * ASCII word characters, so it never fires at the edge of an Arabic word. Every
 * keyword is therefore compiled into:
 *
 * ```
 * (?<![\p{L}\p{N}])(?:ال|بال|كال|وال|لل)?(?:kw|…)(?![\p{L}\p{N}])
 * ```
 *
 * `\p{L}` covers Arabic letters, which is what makes "كارفور" match standalone
 * without matching inside a longer Arabic word. The optional prefix group exists
 * because Arabic attaches the article and its prepositions to the word.
 *
 * Instances are immutable and safe to share; regexes are compiled once in
 * [compile].
 */
class CategoryRules private constructor(private val rules: List<CompiledRule>) {

    /** Categories for a merchant alone; body-scope rules are not consulted. */
    fun matchMerchant(merchant: String?): CategoryDecision? =
        match(merchant.orEmpty(), body = null)

    /**
     * Categories for a full message: body-scope rules first (by document order),
     * then merchant rules against [merchant].
     */
    fun matchTransaction(merchant: String?, body: String): CategoryDecision? =
        match(merchant.orEmpty(), body)

    fun ruleCount(): Int = rules.size

    /** Rule ids in evaluation order; used by tests to lock the priority list. */
    fun ruleIds(): List<String> = rules.map { it.id }

    private fun match(merchant: String, body: String?): CategoryDecision? {
        if (merchant.isBlank() && body.isNullOrBlank()) return null
        rules.forEach { rule ->
            val text = when (rule.scope) {
                CategoryRuleScope.MERCHANT -> merchant
                CategoryRuleScope.BODY -> body.orEmpty()
            }
            if (text.isNotEmpty() && rule.pattern.containsMatchIn(text)) {
                return CategoryDecision(
                    category = rule.category,
                    lowConfidence = rule.lowConfidence,
                )
            }
        }
        return null
    }

    private class CompiledRule(
        val id: String,
        val category: Category,
        val scope: CategoryRuleScope,
        val lowConfidence: Boolean,
        val pattern: Regex,
    )

    companion object {

        private val ARABIC_PREFIXES = listOf("كال", "بال", "وال", "لل", "ال")

        private const val WORD_LEFT = """(?<![\p{L}\p{N}])"""
        private const val WORD_RIGHT = """(?![\p{L}\p{N}])"""

        /**
         * Compiles and validates a document. Throws [IllegalArgumentException]
         * for an unknown category, an empty rule, or a duplicate id so a broken
         * asset fails at load time instead of silently mis-filing transactions.
         */
        fun compile(document: CategoryRulesDocument): CategoryRules {
            require(document.version >= 1) { "Category rules version must be >= 1" }
            require(document.rules.isNotEmpty()) { "Category rules must contain at least one rule" }
            val seen = mutableSetOf<String>()
            val compiled = document.rules.map { spec ->
                require(spec.id.isNotBlank()) { "Category rule id must not be blank" }
                require(seen.add(spec.id)) { "Duplicate category rule id ${spec.id}" }
                require(spec.keywords.isNotEmpty()) { "Category rule ${spec.id} has no keywords" }
                CompiledRule(
                    id = spec.id,
                    category = categoryOf(spec),
                    scope = spec.scope,
                    lowConfidence = spec.confidence == CategoryRuleConfidence.LOW,
                    pattern = pattern(spec),
                )
            }
            return CategoryRules(compiled)
        }

        private fun categoryOf(spec: CategoryRuleSpec): Category =
            Category.entries.firstOrNull { it.name == spec.category }
                ?: throw IllegalArgumentException(
                    "Category rule ${spec.id} has unknown category ${spec.category}",
                )

        private fun pattern(spec: CategoryRuleSpec): Regex {
            val alternatives = spec.keywords.map { keyword ->
                require(keyword.isNotBlank()) { "Category rule ${spec.id} has a blank keyword" }
                keyword.trim()
                    .split(WHITESPACE)
                    .filter { it.isNotEmpty() }
                    .joinToString("""\s+""") { Regex.escape(it) }
            }
            val prefix = if (spec.allowArabicPrefixes) {
                ARABIC_PREFIXES.joinToString("|", prefix = "(?:", postfix = ")?")
            } else {
                ""
            }
            return Regex(
                WORD_LEFT + prefix + "(?:" + alternatives.joinToString("|") + ")" + WORD_RIGHT,
                RegexOption.IGNORE_CASE,
            )
        }

        private fun defaultDocument(): CategoryRulesDocument = CategoryRulesDocument(
            version = 1,
            rules = listOf(
                CategoryRuleSpec(
                    id = "cash-withdrawal",
                    category = Category.CASH_WITHDRAWAL.name,
                    scope = CategoryRuleScope.BODY,
                    keywords = listOf(
                        "atm",
                        "cash withdrawal",
                        "withdrew cash",
                        "سحب نقدي",
                        "ماكينة صراف",
                        "صراف آلي",
                    ),
                ),
                CategoryRuleSpec(
                    id = "transfer",
                    category = Category.TRANSFER.name,
                    scope = CategoryRuleScope.BODY,
                    keywords = listOf(
                        "instapay",
                        "transfer",
                        "transferred",
                        "حوالة",
                        "تحويل لحظي",
                        "تحويل فوري",
                        "انستاباي",
                        "إنستاباي",
                    ),
                ),
                CategoryRuleSpec(
                    id = "income-salary",
                    category = Category.INCOME.name,
                    scope = CategoryRuleScope.BODY,
                    keywords = listOf("salary", "payroll", "pension", "راتب", "معاش", "مرتب", "مكافأة"),
                ),
                CategoryRuleSpec(
                    id = "legacy-apple",
                    category = Category.SUBSCRIPTIONS.name,
                    keywords = listOf("apple.com/bill"),
                ),
                CategoryRuleSpec(
                    id = "legacy-flash",
                    category = Category.SHOPPING.name,
                    confidence = CategoryRuleConfidence.LOW,
                    keywords = listOf("flash"),
                ),
                CategoryRuleSpec(
                    id = "legacy-paypal",
                    category = Category.OTHER.name,
                    confidence = CategoryRuleConfidence.LOW,
                    keywords = listOf("paypal"),
                ),
            ),
        )

        private val WHITESPACE = Regex("""\s+""")

        /**
         * Fallback used when the asset cannot be read or parsed, and as the
         * default for callers that have no loader (unit tests, manual tools).
         * It reproduces the structural and legacy merchant rules so behaviour
         * without the asset matches the pre-rules-table parser.
         *
         * Declared last on purpose: companion properties initialise in source
         * order, and compiling it reads the constants and regexes above.
         */
        val DEFAULT: CategoryRules = compile(defaultDocument())
    }
}

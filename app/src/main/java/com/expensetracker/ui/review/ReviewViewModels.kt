package com.expensetracker.ui.review

import com.expensetracker.data.repository.ReviewDetail

/**
 * Detail state for the message review form. [detail] is the only UI state that
 * carries the raw SMS body and is rendered exclusively by [ReviewDetailContent].
 *
 * The review list and its ViewModels were replaced by Settings → Sync status;
 * this file keeps only the shared, state-driven detail form.
 */
data class ReviewDetailUiState(
    val loading: Boolean = true,
    val detail: ReviewDetail? = null,
    val saving: Boolean = false,
    val missing: Boolean = false,
)

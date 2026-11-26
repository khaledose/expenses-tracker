package com.expensetracker.ui.transactions

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue

/**
 * The small state-based back stack owned by the Transactions surface:
 * feed -> review queue -> review detail. No Navigation Compose; the shell (T07)
 * owns tab selection and this stack unwinds before the shell sees Back.
 */
sealed interface TransactionReviewRoute {
    data object Feed : TransactionReviewRoute

    data object Queue : TransactionReviewRoute

    data class Detail(val reviewItemId: String) : TransactionReviewRoute
}

private val ReviewRouteSaver: Saver<TransactionReviewRoute, String> = Saver(
    save = { route ->
        when (route) {
            TransactionReviewRoute.Feed -> "feed"
            TransactionReviewRoute.Queue -> "queue"
            is TransactionReviewRoute.Detail -> "detail:${route.reviewItemId}"
        }
    },
    restore = { saved ->
        when {
            saved == "queue" -> TransactionReviewRoute.Queue
            saved.startsWith("detail:") ->
                TransactionReviewRoute.Detail(saved.removePrefix("detail:"))

            else -> TransactionReviewRoute.Feed
        }
    },
)

/**
 * Hosts the feed, queue, and detail behind one route. The three content slots
 * keep the production screens out of this file, so Compose tests can drive the
 * stack with tagged fakes and no Hilt ViewModels.
 *
 * [initialReviewItemId] opens the detail directly, which is the notification
 * deep-link path; [onInitialReviewConsumed] lets the caller clear the intent so
 * it is applied only once.
 *
 * [resetSignal] increments when the user re-selects the Transactions tab. A
 * signal already present on first composition (for example after restoring a
 * saved instance) is adopted without resetting, so the stack survives a tab
 * switch or configuration change.
 */
@Composable
internal fun TransactionReviewNavigation(
    initialReviewItemId: String?,
    onInitialReviewConsumed: () -> Unit,
    resetSignal: Int = 0,
    feed: @Composable (openReviewQueue: () -> Unit) -> Unit,
    queue: @Composable (onBack: () -> Unit, onOpenReview: (reviewItemId: String) -> Unit) -> Unit,
    detail: @Composable (
        reviewItemId: String,
        onBack: () -> Unit,
        onFinished: () -> Unit,
    ) -> Unit,
) {
    var route by rememberSaveable(stateSaver = ReviewRouteSaver) {
        mutableStateOf<TransactionReviewRoute>(TransactionReviewRoute.Feed)
    }
    var lastResetSignal by rememberSaveable { mutableIntStateOf(resetSignal) }
    val stateHolder = rememberSaveableStateHolder()

    LaunchedEffect(resetSignal) {
        if (resetSignal != lastResetSignal) {
            lastResetSignal = resetSignal
            route = TransactionReviewRoute.Feed
        }
    }

    LaunchedEffect(initialReviewItemId) {
        if (initialReviewItemId != null) {
            route = TransactionReviewRoute.Detail(initialReviewItemId)
            onInitialReviewConsumed()
        }
    }

    BackHandler(enabled = route != TransactionReviewRoute.Feed) {
        route = when (route) {
            is TransactionReviewRoute.Detail -> TransactionReviewRoute.Queue
            else -> TransactionReviewRoute.Feed
        }
    }

    val stateKey = when (val current = route) {
        TransactionReviewRoute.Feed -> "feed"
        TransactionReviewRoute.Queue -> "queue"
        is TransactionReviewRoute.Detail -> "detail"
    }

    stateHolder.SaveableStateProvider(stateKey) {
        when (val current = route) {
            TransactionReviewRoute.Feed -> feed {
                route = TransactionReviewRoute.Queue
            }

            TransactionReviewRoute.Queue -> queue(
                { route = TransactionReviewRoute.Feed },
                { reviewItemId -> route = TransactionReviewRoute.Detail(reviewItemId) },
            )

            is TransactionReviewRoute.Detail -> detail(
                current.reviewItemId,
                { route = TransactionReviewRoute.Queue },
                // Approve and reject both return to the queue, where the
                // remaining items are; Back then returns to the feed.
                { route = TransactionReviewRoute.Queue },
            )
        }
    }
}

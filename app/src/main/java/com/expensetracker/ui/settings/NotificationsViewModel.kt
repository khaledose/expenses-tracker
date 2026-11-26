package com.expensetracker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.di.IoDispatcher
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.notifications.NotificationPermissionChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State for the Notifications subpage; no secret ever enters it. */
data class NotificationsUiState(
    val settings: ParserSettings = ParserSettings.DEFAULT,
    val permissionGranted: Boolean = false,
    val loading: Boolean = true,
    val notice: UiNotice? = null,
)

/**
 * Notification toggles, the default near-limit threshold, and the
 * POST_NOTIFICATIONS state. Toggles feed the same settings keys the notifier
 * already reads, so a change applies without a restart.
 */
@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val permissionChecker: NotificationPermissionChecker,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val _uiState = MutableStateFlow(NotificationsUiState())
    val uiState: StateFlow<NotificationsUiState> = _uiState.asStateFlow()

    private var noticeSequence: Long = 0L

    init {
        viewModelScope.launch {
            settingsRepository.settings
                .catch {
                    _uiState.update { it.copy(loading = false) }
                }
                .collect { settings ->
                    _uiState.update { it.copy(settings = settings, loading = false) }
                }
        }
        refreshPermission()
    }

    fun refreshPermission() {
        _uiState.update { it.copy(permissionGranted = permissionChecker.isGranted()) }
    }

    fun onPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(permissionGranted = granted) }
        publishNotice(
            if (granted) {
                "Notifications allowed."
            } else {
                "Notifications are off. The app still records everything; nothing is posted."
            },
        )
    }

    fun setBudgetNearLimit(enabled: Boolean) = persist { repo ->
        repo.setBudgetNearLimitEnabled(enabled)
    }

    fun setBudgetExceeded(enabled: Boolean) = persist { repo ->
        repo.setBudgetExceededEnabled(enabled)
    }

    fun setInvoiceDue(enabled: Boolean) = persist { repo ->
        repo.setInvoiceDueEnabled(enabled)
    }

    fun setReviewAdded(enabled: Boolean) = persist { repo ->
        repo.setReviewAddedEnabled(enabled)
    }

    fun setParserFailure(enabled: Boolean) = persist { repo ->
        repo.setParserFailureEnabled(enabled)
    }

    fun setNewCard(enabled: Boolean) = persist { repo ->
        repo.setNewCardEnabled(enabled)
    }

    fun setDailyCheck(enabled: Boolean) = persist { repo ->
        repo.setDailyCheckEnabled(enabled)
    }

    fun setThresholdPercent(value: Int) = persist { repo ->
        repo.setNotificationThresholdPercent(value)
    }

    /** Routes one switch to its settings key. */
    fun setToggle(toggle: NotificationToggle, enabled: Boolean) {
        when (toggle) {
            NotificationToggle.BUDGET_NEAR -> setBudgetNearLimit(enabled)
            NotificationToggle.BUDGET_EXCEEDED -> setBudgetExceeded(enabled)
            NotificationToggle.INVOICE_DUE -> setInvoiceDue(enabled)
            NotificationToggle.REVIEW_ADDED -> setReviewAdded(enabled)
            NotificationToggle.PARSER_FAILURE -> setParserFailure(enabled)
            NotificationToggle.NEW_CARD -> setNewCard(enabled)
            NotificationToggle.DAILY_CHECK -> setDailyCheck(enabled)
        }
    }

    fun dismissNotice(id: Long) {
        _uiState.update { state ->
            if (state.notice?.id == id) state.copy(notice = null) else state
        }
    }

    private fun persist(block: suspend (SettingsRepository) -> Unit) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { block(settingsRepository) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                publishNotice("Could not save the notification setting.")
            }
        }
    }

    private fun publishNotice(message: String) {
        noticeSequence += 1
        _uiState.update {
            it.copy(notice = UiNotice(id = noticeSequence, message = message, isError = false))
        }
    }
}

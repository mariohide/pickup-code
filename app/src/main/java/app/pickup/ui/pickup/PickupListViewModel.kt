package app.pickup.ui.pickup

import android.database.SQLException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pickup.data.DismissibleBanner
import app.pickup.data.MessageScanRepository
import app.pickup.data.ParcelRepository
import app.pickup.data.UserPreferences
import app.pickup.model.Parcel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

/**
 * 首页取件清单（spec pickup_list.md §2–§3）：
 * 仅观察待取包裹并按地点聚合；到站看码与近 30 天已取记录已拆分至独立页面，本页不再维护原位滞留状态。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PickupListViewModel @Inject constructor(
    private val parcelRepository: ParcelRepository,
    private val messageScanRepository: MessageScanRepository,
    private val userPreferences: UserPreferences,
    private val clock: Clock,
) : ViewModel() {

    private val loadRequests = MutableStateFlow(0)
    private val shareMarkFailures = MutableStateFlow<Set<Long>>(emptySet())
    private val refreshState = MutableStateFlow(RefreshState())
    private val shareFeedback = MutableStateFlow(ShareFeedback())

    private val pendingParcels: Flow<LoadResult> = loadRequests.flatMapLatest {
        parcelRepository.observePendingParcels()
            .map<List<Parcel>, LoadResult> { LoadResult.Success(it) }
            .catch { e -> if (e is SQLException) emit(LoadResult.Failed) else throw e }
    }

    val uiState: StateFlow<PickupListUiState> =
        combine(
            pendingParcels,
            shareMarkFailures,
            refreshState,
            shareFeedback,
            userPreferences.dismissedBanners,
        ) { result, markFailures, refresh, feedback, dismissedBanners ->
            when {
                result is LoadResult.Failed -> PickupListUiState.LoadFailed
                result !is LoadResult.Success -> PickupListUiState.Loading
                else -> buildPickupListContent(
                    pendingParcels = result.parcels,
                    shareMarkFailedIds = markFailures,
                    zone = clock.zone,
                    today = LocalDate.now(clock),
                ).copy(
                    isRefreshing = refresh.isRefreshing,
                    scanFailed = refresh.scanFailed,
                    recentShare = feedback.recentShare,
                    undoFailed = feedback.undoFailed,
                    dismissedBanners = dismissedBanners,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PickupListUiState.Loading)

    /** 首页点击「分享」或「分享全部」后，将被分享的包裹记为已取（spec §3） */
    fun markSharedPickedUp(ids: List<Long>) {
        if (ids.isEmpty()) return
        val at = clock.instant()
        viewModelScope.launch {
            val succeeded = mutableListOf<Long>()
            val failed = mutableSetOf<Long>()
            for (id in ids) {
                try {
                    parcelRepository.markPickedUp(id, at)
                    succeeded += id
                } catch (e: SQLException) {
                    failed += id
                }
            }
            shareMarkFailures.update { (it - succeeded.toSet()) + failed }
            if (succeeded.isNotEmpty()) {
                shareFeedback.update { it.copy(recentShare = RecentShareUndo(succeeded)) }
            }
        }
    }

    /** 撤销刚才在首页分享时记为已取的那批包裹 */
    fun undoRecentShare(ids: List<Long>) {
        if (ids.isEmpty()) return
        shareFeedback.update { it.copy(recentShare = null) }
        viewModelScope.launch {
            var anyFailed = false
            for (id in ids) {
                try {
                    parcelRepository.markPending(id)
                } catch (e: SQLException) {
                    anyFailed = true
                }
            }
            if (anyFailed) {
                shareFeedback.update { it.copy(undoFailed = true) }
            }
        }
    }

    fun onRecentShareDismissed() = shareFeedback.update { it.copy(recentShare = null) }

    fun onUndoFailedShown() = shareFeedback.update { it.copy(undoFailed = false) }

    fun retryLoad() = loadRequests.update { it + 1 }

    /**
     * 进入首页、回到前台、刚获得短信权限时静默扫描（spec §7）；失败不提示，下次再扫（spec §8）。
     */
    fun scan() {
        viewModelScope.launch {
            try {
                messageScanRepository.scanSms()
            } catch (e: SecurityException) {
                // 没有权限由横幅提示（spec message_source §5）
            } catch (e: SQLException) {
                // 静默是有意为之
            }
        }
    }

    /**
     * 下拉刷新：扫描短信，刷新态至少保持 [MIN_REFRESH_DURATION]（spec §7）。
     * 扫描失败时底部提示，列表保持不变（spec §8）。
     */
    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.value = RefreshState(isRefreshing = true)
        viewModelScope.launch {
            var scanFailed = false
            try {
                scanFailed = !coroutineScope {
                    launch { delay(MIN_REFRESH_DURATION) }
                    scanForRefresh()
                }
                if (!scanFailed) shareMarkFailures.value = emptySet()
            } finally {
                refreshState.value = RefreshState(scanFailed = scanFailed)
            }
        }
    }

    /** 「扫描短信失败」提示已显示 */
    fun onScanFailedShown() = refreshState.update { it.copy(scanFailed = false) }

    /** 权限横幅点了「不再提示」：记在本机，之后不再出现（spec message_source §5） */
    fun dismissBanner(banner: DismissibleBanner) = userPreferences.dismissBanner(banner)

    /**
     * 每次检查权限后调用：开启着的权限，之前的「不再提示」不再算数，
     * 之后再被关掉是新情况，横幅重新出现（spec message_source §5）
     */
    fun onPermissionsChecked(notificationsGranted: Boolean, notificationAccessGranted: Boolean) {
        if (notificationsGranted) userPreferences.restoreBanner(DismissibleBanner.Notifications)
        if (notificationAccessGranted) userPreferences.restoreBanner(DismissibleBanner.NotificationAccess)
    }

    /** 扫描成功或没有权限时返回 true：没有权限不提示扫描失败，横幅已说明原因（spec message_source §5） */
    private suspend fun scanForRefresh(): Boolean = try {
        messageScanRepository.scanSms()
        true
    } catch (e: SecurityException) {
        true
    } catch (e: SQLException) {
        false
    }

    private data class RefreshState(val isRefreshing: Boolean = false, val scanFailed: Boolean = false)

    private data class ShareFeedback(
        val recentShare: RecentShareUndo? = null,
        val undoFailed: Boolean = false,
    )

    private sealed interface LoadResult {
        data class Success(val parcels: List<Parcel>) : LoadResult
        data object Failed : LoadResult
    }

    private companion object {
        /** 刷新态最短保持时间；扫描更久就按实际时间 */
        val MIN_REFRESH_DURATION = 700.milliseconds
    }
}

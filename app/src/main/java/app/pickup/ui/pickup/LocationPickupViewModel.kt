package app.pickup.ui.pickup

import android.database.SQLException
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pickup.data.ParcelRepository
import app.pickup.model.Parcel
import app.pickup.model.ParcelStatus
import app.pickup.model.PickupMethod
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

sealed interface LocationPickupUiState {
    data object Loading : LocationPickupUiState

    data object LoadFailed : LocationPickupUiState

    data class Content(
        val location: String?,
        val items: List<LocationPickupItem>,
        val shareableGroupParcels: List<ShareableParcel>,
        val canUndoAll: Boolean,
        val undoAllCompleted: Boolean = false,
        val undoAllFailed: Boolean = false,
    ) : LocationPickupUiState
}

data class LocationPickupItem(
    val id: Long,
    val location: String?,
    val phoneTail: String?,
    val arrivedOn: LocalDate,
    val carrier: String?,
    val pickupMethod: PickupMethod,
    val state: PickupItemState,
    val undoFailed: Boolean,
) {
    val canShare: Boolean get() = pickupMethod.canShareCode()

    fun toShareable(): ShareableParcel = ShareableParcel(
        location = location,
        phoneTail = phoneTail,
        pickupMethod = pickupMethod,
    )
}

enum class PickupItemState {
    /** 已揭码并记为已取 */
    Picked,

    /** 本页内手动撤销回待取，码重新遮挡 */
    Pending,

    /** 记为已取失败，取件码照常显示，提示并给重试 */
    MarkFailed,
}

enum class ParcelActionFailure { MarkFailed, UndoFailed }

/**
 * 现场取件页（spec pickup_list.md §4）：
 * 进入时锁定传入的 [parcelIds] 并首次批量记为已取；锁屏、跳淘宝返回或进程重建时不会重复覆盖已有状态。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = LocationPickupViewModel.Factory::class)
class LocationPickupViewModel @AssistedInject constructor(
    @Assisted private val location: String?,
    @Assisted private val parcelIds: List<Long>,
    private val parcelRepository: ParcelRepository,
    private val clock: Clock,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(location: String?, parcelIds: List<Long>): LocationPickupViewModel
    }

    private val idOrder = parcelIds.withIndex().associate { it.value to it.index }
    private val loadRequests = MutableStateFlow(0)
    private val failures = MutableStateFlow<Map<Long, ParcelActionFailure>>(emptyMap())
    private val undoAllState = MutableStateFlow(UndoAllState())

    private val parcels: Flow<LoadResult> = loadRequests.flatMapLatest {
        parcelRepository.observeParcelsByIds(parcelIds)
            .map<List<Parcel>, LoadResult> { list ->
                val sorted = list.sortedBy { idOrder[it.id] ?: Int.MAX_VALUE }
                LoadResult.Success(sorted)
            }
            .catch { e -> if (e is SQLException) emit(LoadResult.Failed) else throw e }
    }

    val uiState: StateFlow<LocationPickupUiState> =
        combine(parcels, failures, undoAllState) { result, failures, undoAll ->
            when (result) {
                LoadResult.Failed -> LocationPickupUiState.LoadFailed
                is LoadResult.Success -> {
                    val items = result.parcels.map { parcel ->
                        val failure = failures[parcel.id]
                        val itemState = when (parcel.status) {
                            is ParcelStatus.PickedUp -> PickupItemState.Picked
                            ParcelStatus.Pending -> if (failure == ParcelActionFailure.MarkFailed) {
                                PickupItemState.MarkFailed
                            } else {
                                PickupItemState.Pending
                            }
                        }
                        LocationPickupItem(
                            id = parcel.id,
                            location = parcel.location,
                            phoneTail = parcel.phoneTail,
                            arrivedOn = parcel.arrivedAt.atZone(clock.zone).toLocalDate(),
                            carrier = parcel.carrier,
                            pickupMethod = parcel.pickupMethod,
                            state = itemState,
                            undoFailed = failure == ParcelActionFailure.UndoFailed && parcel.status is ParcelStatus.PickedUp,
                        )
                    }
                    val shareableGroup = items
                        .filter { it.canShare }
                        .map { it.toShareable() }
                    LocationPickupUiState.Content(
                        location = location,
                        items = items,
                        shareableGroupParcels = shareableGroup,
                        canUndoAll = items.any { it.state == PickupItemState.Picked },
                        undoAllCompleted = undoAll.completed,
                        undoAllFailed = undoAll.failed,
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocationPickupUiState.Loading)

    init {
        if (savedStateHandle.get<Boolean>(KEY_INITIAL_REVEAL_DONE) != true) {
            savedStateHandle[KEY_INITIAL_REVEAL_DONE] = true
            markPickedUp(parcelIds)
        }
    }

    /** 单件标记已取（重试失败项，或把本页撤销的包裹再次查看/标记已取） */
    fun pickUp(id: Long) = markPickedUp(listOf(id))

    /** 单件撤销已取（卡片留在原位，码重新遮住） */
    fun undoPickUp(id: Long) {
        viewModelScope.launch {
            try {
                parcelRepository.markPending(id)
                failures.update { it - id }
            } catch (e: SQLException) {
                failures.update { it + (id to ParcelActionFailure.UndoFailed) }
            }
        }
    }

    /** 顶栏「全部撤销」：把本页已取包裹全部改回待取，全部成功后通知页面返回首页（spec §4） */
    fun undoAll() {
        val pickedIds = (uiState.value as? LocationPickupUiState.Content)
            ?.items
            ?.filter { it.state == PickupItemState.Picked }
            ?.map { it.id }
            .orEmpty()
        if (pickedIds.isEmpty()) return
        viewModelScope.launch {
            var anyFailed = false
            for (id in pickedIds) {
                try {
                    parcelRepository.markPending(id)
                    failures.update { it - id }
                } catch (e: SQLException) {
                    anyFailed = true
                    failures.update { it + (id to ParcelActionFailure.UndoFailed) }
                }
            }
            if (anyFailed) {
                undoAllState.update { it.copy(failed = true) }
            } else {
                undoAllState.update { it.copy(completed = true, failed = false) }
            }
        }
    }

    fun onUndoAllFailedShown() = undoAllState.update { it.copy(failed = false) }

    fun retryLoad() = loadRequests.update { it + 1 }

    private fun markPickedUp(ids: List<Long>) {
        if (ids.isEmpty()) return
        val at = clock.instant()
        viewModelScope.launch {
            for (id in ids) {
                try {
                    parcelRepository.markPickedUp(id, at)
                    failures.update { it - id }
                } catch (e: SQLException) {
                    failures.update { it + (id to ParcelActionFailure.MarkFailed) }
                }
            }
        }
    }

    private data class UndoAllState(
        val completed: Boolean = false,
        val failed: Boolean = false,
    )

    private sealed interface LoadResult {
        data class Success(val parcels: List<Parcel>) : LoadResult
        data object Failed : LoadResult
    }

    private companion object {
        const val KEY_INITIAL_REVEAL_DONE = "initial_reveal_done"
    }
}

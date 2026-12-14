package app.pickup.ui.pickup

import android.database.SQLException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pickup.data.ParcelRepository
import app.pickup.model.Parcel
import app.pickup.model.ParcelStatus
import app.pickup.model.PickupMethod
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

sealed interface PickupHistoryUiState {
    data object Loading : PickupHistoryUiState

    data object LoadFailed : PickupHistoryUiState

    data class Content(
        val items: List<PickupHistoryItem>,
        val today: LocalDate,
    ) : PickupHistoryUiState
}

data class PickupHistoryItem(
    val id: Long,
    val location: String?,
    val phoneTail: String?,
    val carrier: String?,
    val pickupMethod: PickupMethod,
    val pickedAt: Instant,
    val pickedAtLocal: LocalDateTime,
    /** 本页内刚改回待取，留在原位等待反悔撤销（spec pickup_list.md §5） */
    val restoredToPending: Boolean,
    val actionFailed: Boolean,
) {
    val canShare: Boolean get() = pickupMethod.canShareCode()

    fun toShareable(): ShareableParcel = ShareableParcel(
        location = location,
        phoneTail = phoneTail,
        pickupMethod = pickupMethod,
    )
}

/**
 * 取件记录页（spec pickup_list.md §5）：
 * 展示最近 30 天已取包裹，按取件时间倒序。本页内改回待取的包裹留在原位方便立刻撤销，离开本页后自动清理。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PickupHistoryViewModel @Inject constructor(
    private val parcelRepository: ParcelRepository,
    private val clock: Clock,
) : ViewModel() {

    private val pickedSince = clock.instant().minus(PICKED_RETENTION)
    private val loadRequests = MutableStateFlow(0)
    private val restoredInSession = MutableStateFlow<Map<Long, RestoredRecord>>(emptyMap())
    private val actionFailures = MutableStateFlow<Set<Long>>(emptySet())

    private val pickedParcels: Flow<LoadResult> = loadRequests.flatMapLatest {
        parcelRepository.observePickedParcels(pickedSince)
            .map<List<Parcel>, LoadResult> { LoadResult.Success(it) }
            .catch { e -> if (e is SQLException) emit(LoadResult.Failed) else throw e }
    }

    val uiState: StateFlow<PickupHistoryUiState> =
        combine(pickedParcels, restoredInSession, actionFailures) { result, restored, failures ->
            when (result) {
                LoadResult.Failed -> PickupHistoryUiState.LoadFailed
                is LoadResult.Success -> {
                    val activePickedIds = result.parcels.mapTo(mutableSetOf()) { it.id }
                    val pickedItems = result.parcels.mapNotNull { parcel ->
                        val pickedAt = (parcel.status as? ParcelStatus.PickedUp)?.at ?: return@mapNotNull null
                        parcel.toHistoryItem(
                            pickedAt = pickedAt,
                            restoredToPending = false,
                            actionFailed = parcel.id in failures,
                        )
                    }
                    val restoredItems = restored.values
                        .filter { it.parcel.id !in activePickedIds }
                        .map { record ->
                            record.parcel.toHistoryItem(
                                pickedAt = record.originalPickedAt,
                                restoredToPending = true,
                                actionFailed = record.parcel.id in failures,
                            )
                        }
                    val merged = (pickedItems + restoredItems).sortedWith(
                        compareByDescending<PickupHistoryItem> { it.pickedAt }.thenBy { it.id },
                    )
                    PickupHistoryUiState.Content(
                        items = merged,
                        today = LocalDate.now(clock),
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PickupHistoryUiState.Loading)

    /** 改回待取：卡片留在原位，可立即撤销（spec §5） */
    fun restorePending(item: PickupHistoryItem) {
        viewModelScope.launch {
            try {
                val parcel = Parcel(
                    id = item.id,
                    carrier = item.carrier,
                    arrivedAt = item.pickedAt,
                    location = item.location,
                    phoneTail = item.phoneTail,
                    pickupMethod = item.pickupMethod,
                    status = ParcelStatus.Pending,
                )
                restoredInSession.update { it + (item.id to RestoredRecord(parcel, item.pickedAt)) }
                parcelRepository.markPending(item.id)
                actionFailures.update { it - item.id }
            } catch (e: SQLException) {
                restoredInSession.update { it - item.id }
                actionFailures.update { it + item.id }
            }
        }
    }

    /** 撤销刚才的「改回待取」，恢复原取件时间 */
    fun undoRestore(id: Long) {
        val record = restoredInSession.value[id] ?: return
        viewModelScope.launch {
            try {
                parcelRepository.markPickedUp(id, record.originalPickedAt)
                restoredInSession.update { it - id }
                actionFailures.update { it - id }
            } catch (e: SQLException) {
                actionFailures.update { it + id }
            }
        }
    }

    fun retryLoad() = loadRequests.update { it + 1 }

    private fun Parcel.toHistoryItem(
        pickedAt: Instant,
        restoredToPending: Boolean,
        actionFailed: Boolean,
    ): PickupHistoryItem = PickupHistoryItem(
        id = id,
        location = location,
        phoneTail = phoneTail,
        carrier = carrier,
        pickupMethod = pickupMethod,
        pickedAt = pickedAt,
        pickedAtLocal = pickedAt.atZone(clock.zone).toLocalDateTime(),
        restoredToPending = restoredToPending,
        actionFailed = actionFailed,
    )

    private data class RestoredRecord(
        val parcel: Parcel,
        val originalPickedAt: Instant,
    )

    private sealed interface LoadResult {
        data class Success(val parcels: List<Parcel>) : LoadResult
        data object Failed : LoadResult
    }

    private companion object {
        val PICKED_RETENTION: Duration = Duration.ofDays(30)
    }
}

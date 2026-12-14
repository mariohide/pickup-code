package app.pickup.ui.pickup

import app.pickup.data.FakeParcelRepository
import app.pickup.model.Parcel
import app.pickup.model.ParcelStatus
import app.pickup.model.PickupMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class PickupHistoryViewModelTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC)
    private val parcels = FakeParcelRepository()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `仅展示近 30 天已取包裹并按取件时间倒序排列`() = runTest {
        parcels.items.value = listOf(
            picked(1, pickedAt = clock.instant().minus(Duration.ofDays(31))),
            picked(2, pickedAt = clock.instant().minus(Duration.ofHours(5))),
            picked(3, pickedAt = clock.instant().minus(Duration.ofHours(1))),
            pending(4),
        )
        val viewModel = PickupHistoryViewModel(parcels, clock)
        collect(viewModel)

        val content = viewModel.uiState.value as PickupHistoryUiState.Content
        assertEquals(listOf(3L, 2L), content.items.map { it.id })
    }

    @Test
    fun `改回待取后留在原位，点击撤销恢复原取件时间`() = runTest {
        val t1 = clock.instant().minus(Duration.ofHours(2))
        val t2 = clock.instant().minus(Duration.ofHours(1))
        parcels.items.value = listOf(picked(1, t1), picked(2, t2))
        val viewModel = PickupHistoryViewModel(parcels, clock)
        collect(viewModel)

        val item2 = (viewModel.uiState.value as PickupHistoryUiState.Content).items.first()
        viewModel.restorePending(item2)

        val afterRestore = viewModel.uiState.value as PickupHistoryUiState.Content
        assertEquals(listOf(2L, 1L), afterRestore.items.map { it.id })
        assertTrue(afterRestore.items.first().restoredToPending)
        assertEquals(ParcelStatus.Pending, parcels.items.value.single { it.id == 2L }.status)

        viewModel.undoRestore(2L)

        val afterUndo = viewModel.uiState.value as PickupHistoryUiState.Content
        assertFalse(afterUndo.items.first().restoredToPending)
        assertEquals(ParcelStatus.PickedUp(t2), parcels.items.value.single { it.id == 2L }.status)
    }

    @Test
    fun `改回待取失败时保持已取态并标明失败`() = runTest {
        parcels.items.value = listOf(picked(1, clock.instant().minus(Duration.ofHours(1))))
        val viewModel = PickupHistoryViewModel(parcels, clock)
        collect(viewModel)

        parcels.failWrites = true
        val item = (viewModel.uiState.value as PickupHistoryUiState.Content).items.single()
        viewModel.restorePending(item)

        val content = viewModel.uiState.value as PickupHistoryUiState.Content
        assertFalse(content.items.single().restoredToPending)
        assertTrue(content.items.single().actionFailed)
    }

    private fun TestScope.collect(viewModel: PickupHistoryViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    private fun pending(id: Long) = Parcel(
        id = id,
        carrier = "申通快递",
        arrivedAt = clock.instant().minus(Duration.ofDays(2)),
        location = "阳光小区3号楼",
        phoneTail = "1234",
        pickupMethod = PickupMethod.ShelfCode("3-2-$id"),
        status = ParcelStatus.Pending,
    )

    private fun picked(id: Long, pickedAt: Instant) = pending(id).copy(
        status = ParcelStatus.PickedUp(pickedAt),
    )
}

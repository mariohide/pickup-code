package app.pickup.ui.pickup

import androidx.lifecycle.SavedStateHandle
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
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class LocationPickupViewModelTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC)
    private val parcels = FakeParcelRepository()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `进入现场取件页时按传入顺序自动记为已取，不受后续新短信影响`() = runTest {
        parcels.items.value = listOf(pending(1), pending(2))
        val viewModel = viewModel(parcelIds = listOf(2L, 1L))
        collect(viewModel)

        val content = viewModel.uiState.value as LocationPickupUiState.Content
        assertEquals(listOf(2L, 1L), content.items.map { it.id })
        assertTrue(content.items.all { it.state == PickupItemState.Picked })
        assertTrue(content.canUndoAll)

        // 停留期间新到一件同地点包裹，不混入本页且保持待取
        parcels.items.value = parcels.items.value + pending(3)
        val afterNewArrival = viewModel.uiState.value as LocationPickupUiState.Content
        assertEquals(listOf(2L, 1L), afterNewArrival.items.map { it.id })
        assertEquals(ParcelStatus.Pending, parcels.items.value.single { it.id == 3L }.status)
    }

    @Test
    fun `进程重建时不会重复把已撤销的包裹重新标为已取`() = runTest {
        parcels.items.value = listOf(pending(1), pending(2))
        val savedState = SavedStateHandle()
        val first = viewModel(parcelIds = listOf(1L, 2L), savedStateHandle = savedState)
        collect(first)
        first.undoPickUp(1L)

        // 模拟重建：传入保留了 initial_reveal_done 的 SavedStateHandle
        val recreated = viewModel(parcelIds = listOf(1L, 2L), savedStateHandle = savedState)
        collect(recreated)

        val content = recreated.uiState.value as LocationPickupUiState.Content
        assertEquals(PickupItemState.Pending, content.items.single { it.id == 1L }.state)
        assertEquals(PickupItemState.Picked, content.items.single { it.id == 2L }.state)
    }

    @Test
    fun `初始记为已取部分失败时，失败项标为 MarkFailed 并可单件重试`() = runTest {
        parcels.items.value = listOf(pending(1), pending(2))
        parcels.failWriteIds = setOf(2L)
        val viewModel = viewModel(parcelIds = listOf(1L, 2L))
        collect(viewModel)

        val failed = viewModel.uiState.value as LocationPickupUiState.Content
        assertEquals(PickupItemState.Picked, failed.items.single { it.id == 1L }.state)
        assertEquals(PickupItemState.MarkFailed, failed.items.single { it.id == 2L }.state)

        parcels.failWriteIds = emptySet()
        viewModel.pickUp(2L)

        val retried = viewModel.uiState.value as LocationPickupUiState.Content
        assertEquals(PickupItemState.Picked, retried.items.single { it.id == 2L }.state)
    }

    @Test
    fun `全部撤销成功时通知返回首页，部分失败时留在页内并标明失败项`() = runTest {
        parcels.items.value = listOf(pending(1), pending(2))
        val viewModel = viewModel(parcelIds = listOf(1L, 2L))
        collect(viewModel)

        parcels.failWriteIds = setOf(2L)
        viewModel.undoAll()

        val partial = viewModel.uiState.value as LocationPickupUiState.Content
        assertFalse(partial.undoAllCompleted)
        assertTrue(partial.undoAllFailed)
        assertEquals(PickupItemState.Pending, partial.items.single { it.id == 1L }.state)
        assertEquals(PickupItemState.Picked, partial.items.single { it.id == 2L }.state)
        assertTrue(partial.items.single { it.id == 2L }.undoFailed)

        parcels.failWriteIds = emptySet()
        viewModel.undoAll()

        val done = viewModel.uiState.value as LocationPickupUiState.Content
        assertTrue(done.undoAllCompleted)
        assertFalse(done.undoAllFailed)
        assertFalse(done.canUndoAll)
    }

    private fun viewModel(
        location: String? = "阳光小区3号楼",
        parcelIds: List<Long>,
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
    ) = LocationPickupViewModel(location, parcelIds, parcels, clock, savedStateHandle)

    private fun TestScope.collect(viewModel: LocationPickupViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    private fun pending(id: Long) = Parcel(
        id = id,
        carrier = "申通快递",
        arrivedAt = clock.instant().minusSeconds(3600 - id),
        location = "阳光小区3号楼",
        phoneTail = "1234",
        pickupMethod = PickupMethod.ShelfCode("3-2-$id"),
        status = ParcelStatus.Pending,
    )
}

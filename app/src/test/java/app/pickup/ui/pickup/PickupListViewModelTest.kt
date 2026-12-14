package app.pickup.ui.pickup

import app.pickup.data.DismissibleBanner
import app.pickup.data.FakeMessageScanRepository
import app.pickup.data.FakeParcelRepository
import app.pickup.data.FakeUserPreferences
import app.pickup.model.Parcel
import app.pickup.model.ParcelStatus
import app.pickup.model.PickupMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class PickupListViewModelTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC)
    private val parcels = FakeParcelRepository()
    private val scanner = FakeMessageScanRepository(parcels)
    private val preferences = FakeUserPreferences()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `首页仅展示待取包裹并按地点聚合`() = runTest {
        parcels.items.value = listOf(
            pending(1, location = "阳光小区3号楼"),
            pending(2, location = "阳光小区3号楼"),
            picked(3, location = "旧站点"),
        )
        val viewModel = viewModel()
        collect(viewModel)

        val content = viewModel.uiState.value as PickupListUiState.Content
        assertEquals(2, content.pendingCount)
        assertEquals(listOf("阳光小区3号楼"), content.locations.map { it.location })
        assertEquals(listOf(2L, 1L), content.locations.single().parcelIds)
    }

    @Test
    fun `首页分享并记为已取后移出待取并提供撤销，撤销后恢复待取`() = runTest {
        parcels.items.value = listOf(pending(1), pending(2))
        val viewModel = viewModel()
        collect(viewModel)

        viewModel.markSharedPickedUp(listOf(1L, 2L))

        val afterShare = viewModel.uiState.value as PickupListUiState.Content
        assertEquals(0, afterShare.pendingCount)
        assertTrue(afterShare.locations.isEmpty())
        assertEquals(listOf(1L, 2L), afterShare.recentShare?.ids)

        viewModel.undoRecentShare(listOf(1L, 2L))

        val afterUndo = viewModel.uiState.value as PickupListUiState.Content
        assertEquals(2, afterUndo.pendingCount)
        assertNull(afterUndo.recentShare)
    }

    @Test
    fun `首页分享部分标记失败时，失败包裹留在卡片内显式提示并可重试`() = runTest {
        parcels.items.value = listOf(pending(1), pending(2))
        parcels.failWriteIds = setOf(2L)
        val viewModel = viewModel()
        collect(viewModel)

        viewModel.markSharedPickedUp(listOf(1L, 2L))

        val failedState = viewModel.uiState.value as PickupListUiState.Content
        assertEquals(1, failedState.pendingCount)
        assertEquals(listOf(2L), failedState.locations.single().shareMarkFailedIds)
        assertEquals(listOf(1L), failedState.recentShare?.ids)

        parcels.failWriteIds = emptySet()
        viewModel.markSharedPickedUp(listOf(2L))

        val retriedState = viewModel.uiState.value as PickupListUiState.Content
        assertEquals(0, retriedState.pendingCount)
        assertTrue(retriedState.locations.isEmpty())
    }

    @Test
    fun `列表读取失败后可重试`() = runTest {
        parcels.failReads = true
        val viewModel = viewModel()
        collect(viewModel)
        assertEquals(PickupListUiState.LoadFailed, viewModel.uiState.value)

        parcels.failReads = false
        viewModel.retryLoad()
        assertTrue(viewModel.uiState.value is PickupListUiState.Content)
    }

    @Test
    fun `静默扫描到的新包裹直接并入对应地点卡片`() = runTest {
        parcels.items.value = listOf(pending(1))
        val viewModel = viewModel()
        collect(viewModel)

        scanner.nextScan = listOf(pending(2))
        viewModel.scan()

        val content = viewModel.uiState.value as PickupListUiState.Content
        assertEquals(2, content.pendingCount)
        assertEquals(listOf(2L, 1L), content.locations.single().parcelIds)
    }

    @Test
    fun `静默扫描失败不提示`() = runTest {
        parcels.items.value = listOf(pending(1))
        val viewModel = viewModel()
        collect(viewModel)

        scanner.failure = FakeMessageScanRepository.Failure.ReadFailed
        viewModel.scan()

        assertFalse((viewModel.uiState.value as PickupListUiState.Content).scanFailed)
    }

    @Test
    fun `下拉刷新态至少保持 700 毫秒并扫描短信`() = runTest {
        parcels.items.value = listOf(pending(1))
        val viewModel = viewModel()
        collect(viewModel)

        scanner.nextScan = listOf(pending(2))
        viewModel.refresh()
        advanceTimeBy(699)

        assertTrue((viewModel.uiState.value as PickupListUiState.Content).isRefreshing)

        advanceTimeBy(2)

        val after = viewModel.uiState.value as PickupListUiState.Content
        assertFalse(after.isRefreshing)
        assertEquals(1, scanner.scanCount)
        assertEquals(2, after.pendingCount)
    }

    @Test
    fun `下拉刷新扫描失败时提示，无短信权限时不提示失败`() = runTest {
        parcels.items.value = listOf(pending(1))
        val viewModel = viewModel()
        collect(viewModel)

        scanner.failure = FakeMessageScanRepository.Failure.ReadFailed
        viewModel.refresh()
        advanceUntilIdle()
        assertTrue((viewModel.uiState.value as PickupListUiState.Content).scanFailed)

        viewModel.onScanFailedShown()
        assertFalse((viewModel.uiState.value as PickupListUiState.Content).scanFailed)

        scanner.failure = FakeMessageScanRepository.Failure.NoPermission
        viewModel.refresh()
        advanceUntilIdle()
        assertFalse((viewModel.uiState.value as PickupListUiState.Content).scanFailed)
    }

    @Test
    fun `点了不再提示的横幅记下，权限开启过后重新算数`() = runTest {
        val viewModel = viewModel()
        collect(viewModel)

        viewModel.dismissBanner(DismissibleBanner.NotificationAccess)
        viewModel.onPermissionsChecked(notificationsGranted = false, notificationAccessGranted = false)
        assertEquals(setOf(DismissibleBanner.NotificationAccess), (viewModel.uiState.value as PickupListUiState.Content).dismissedBanners)

        viewModel.onPermissionsChecked(notificationsGranted = false, notificationAccessGranted = true)
        assertTrue((viewModel.uiState.value as PickupListUiState.Content).dismissedBanners.isEmpty())
    }

    private fun viewModel() = PickupListViewModel(parcels, scanner, preferences, clock)

    private fun TestScope.collect(viewModel: PickupListViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    private fun pending(id: Long, location: String = "阳光小区3号楼") = Parcel(
        id = id,
        carrier = "申通快递",
        arrivedAt = clock.instant().minusSeconds(3600 - id),
        location = location,
        phoneTail = "1234",
        pickupMethod = PickupMethod.ShelfCode("3-2-$id"),
        status = ParcelStatus.Pending,
    )

    private fun picked(id: Long, location: String) = pending(id, location).copy(
        status = ParcelStatus.PickedUp(clock.instant().minusSeconds(60)),
    )
}

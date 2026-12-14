package app.pickup.ui.pickup

import app.pickup.model.Parcel
import app.pickup.model.ParcelStatus
import app.pickup.model.PickupMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class PickupListBuilderTest {

    private val today = LocalDate.of(2026, 12, 14)

    @Test
    fun `按地点聚合，按组内最近到件时间从新到旧排序，未识别地点排最后`() {
        val content = build(
            parcel(1, location = null, arrivedAt = 10),
            parcel(2, location = "B", arrivedAt = 50),
            parcel(3, location = "A", arrivedAt = 90),
            parcel(4, location = "B", arrivedAt = 30),
        )

        assertEquals(4, content.pendingCount)
        assertEquals(listOf("A", "B", null), content.locations.map { it.location })
        assertEquals(listOf(2L, 4L), content.locations[1].parcelIds)
    }

    @Test
    fun `不同包裹组合对应正确的主操作按钮与方式统计`() {
        val content = build(
            parcel(1, location = "普通单件", arrivedAt = 50, method = PickupMethod.ShelfCode("3-2-1234")),
            parcel(2, location = "亮灯单件", arrivedAt = 40, method = PickupMethod.ShelfCode("5-1-0001", scanToLight = true)),
            parcel(3, location = "身份码单件", arrivedAt = 30, method = PickupMethod.IdentityCode("出示淘宝身份码")),
            parcel(4, location = "无码多件", arrivedAt = 25, method = PickupMethod.IdentityCode("出示淘宝身份码")),
            parcel(5, location = "无码多件", arrivedAt = 20, method = PickupMethod.Other("凭手机尾号取件")),
            parcel(6, location = "混合多件", arrivedAt = 15, method = PickupMethod.LockerCode("80123456", "7", "23")),
            parcel(7, location = "混合多件", arrivedAt = 10, method = PickupMethod.ShelfCode("6-1-0002", scanToLight = true)),
        )

        val byLocation = content.locations.associateBy { it.location }
        assertEquals(LocationPrimaryAction.ViewCode, byLocation.getValue("普通单件").primaryAction)
        assertEquals(LocationPrimaryAction.OpenCainiao, byLocation.getValue("亮灯单件").primaryAction)
        assertEquals(LocationPrimaryAction.MarkPickedUp, byLocation.getValue("身份码单件").primaryAction)
        assertEquals("出示淘宝身份码", byLocation.getValue("身份码单件").singleInstruction)
        assertEquals(LocationPrimaryAction.ViewMethods, byLocation.getValue("无码多件").primaryAction)

        val mixed = byLocation.getValue("混合多件")
        assertEquals(LocationPrimaryAction.ViewAllCodes, mixed.primaryAction)
        assertEquals(1, mixed.codeCount)
        assertEquals(1, mixed.scanToLightCount)
        assertEquals(listOf(6L), mixed.shareableParcelIds)
        assertTrue(mixed.canShare)
        assertFalse(byLocation.getValue("亮灯单件").canShare)
    }

    @Test
    fun `存在至少一件可分享取件码时显示顶栏分享按钮`() {
        val noShareable = build(
            parcel(1, location = "A", arrivedAt = 20, method = PickupMethod.IdentityCode("出示淘宝身份码")),
            parcel(2, location = "B", arrivedAt = 10, method = PickupMethod.ShelfCode("5-1-0001", scanToLight = true)),
        )
        assertFalse(noShareable.canShareAll)

        val oneShareable = build(
            parcel(1, location = "A", arrivedAt = 20, method = PickupMethod.ShelfCode("3-2-1234")),
            parcel(2, location = "B", arrivedAt = 10, method = PickupMethod.ShelfCode("5-1-0001", scanToLight = true)),
        )
        assertTrue(oneShareable.canShareAll)
    }

    @Test
    fun `单件快递柜露出柜号格口，首页分享标记失败落到对应地点卡片`() {
        val content = build(
            parcel(1, location = "丰巢", arrivedAt = 20, method = PickupMethod.LockerCode("80123456", "7", "23")),
            parcel(2, location = "驿站", arrivedAt = 10, method = PickupMethod.ShelfCode("3-2-1234")),
            shareMarkFailedIds = setOf(2L),
        )

        val locker = content.locations.single { it.location == "丰巢" }
        assertEquals("7" to "23", locker.singleLockerPosition)
        assertTrue(locker.shareMarkFailedIds.isEmpty())

        val station = content.locations.single { it.location == "驿站" }
        assertNull(station.singleLockerPosition)
        assertEquals(listOf(2L), station.shareMarkFailedIds)
    }

    private fun build(
        vararg parcels: Parcel,
        shareMarkFailedIds: Set<Long> = emptySet(),
    ) = buildPickupListContent(
        pendingParcels = parcels.toList(),
        shareMarkFailedIds = shareMarkFailedIds,
        zone = ZoneOffset.UTC,
        today = today,
    )

    private fun parcel(
        id: Long,
        location: String?,
        arrivedAt: Long,
        method: PickupMethod = PickupMethod.ShelfCode("3-2-$id"),
    ) = Parcel(
        id = id,
        carrier = "申通快递",
        arrivedAt = Instant.ofEpochSecond(arrivedAt),
        location = location,
        phoneTail = "1234",
        pickupMethod = method,
        status = ParcelStatus.Pending,
    )
}

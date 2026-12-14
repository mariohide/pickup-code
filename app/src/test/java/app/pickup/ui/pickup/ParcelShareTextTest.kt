package app.pickup.ui.pickup

import app.pickup.model.PickupMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelShareTextTest {

    @Test
    fun `普通货架码和快递柜码支持分享，扫码亮灯与无取件码类型不支持`() {
        assertTrue(PickupMethod.ShelfCode("3-2-1234", scanToLight = false).canShareCode())
        assertTrue(PickupMethod.LockerCode("80123456", lockerNumber = "7", compartment = "23").canShareCode())

        assertFalse(PickupMethod.ShelfCode("3-2-1234", scanToLight = true).canShareCode())
        assertFalse(PickupMethod.IdentityCode("出示淘宝身份码").canShareCode())
        assertFalse(PickupMethod.Other("凭手机尾号取件").canShareCode())
    }

    @Test
    fun `普通货架码分享内容包含地点、取件码和手机尾号`() {
        val text = buildPickupShareText(
            location = "阳光小区3号楼",
            phoneTail = "1234",
            pickupMethod = PickupMethod.ShelfCode("3-2-1234"),
        )

        assertEquals(
            """
            取件地点：阳光小区3号楼
            取件码：3-2-1234
            手机尾号：1234
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun `快递柜码分享内容附带柜号和格口`() {
        val text = buildPickupShareText(
            location = "华强北路12号",
            phoneTail = "5678",
            pickupMethod = PickupMethod.LockerCode("80123456", lockerNumber = "7", compartment = "23"),
        )

        assertEquals(
            """
            取件地点：华强北路12号 7号柜 23格口
            取件码：80123456
            手机尾号：5678
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun `快递柜地点为空但有柜号格口时保留地点行`() {
        val text = buildPickupShareText(
            location = null,
            phoneTail = null,
            pickupMethod = PickupMethod.LockerCode("80123456", lockerNumber = "1", compartment = "A16"),
        )

        assertEquals(
            """
            取件地点：1号柜 A16格口
            取件码：80123456
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun `快递柜只有柜号或只有格口时省略缺失项`() {
        val lockerOnly = buildPickupShareText(
            location = "华强北路12号",
            phoneTail = null,
            pickupMethod = PickupMethod.LockerCode("80123456", lockerNumber = "7", compartment = null),
        )
        assertEquals(
            """
            取件地点：华强北路12号 7号柜
            取件码：80123456
            """.trimIndent(),
            lockerOnly,
        )

        val compartmentOnly = buildPickupShareText(
            location = "华强北路12号",
            phoneTail = null,
            pickupMethod = PickupMethod.LockerCode("80123456", lockerNumber = null, compartment = "23"),
        )
        assertEquals(
            """
            取件地点：华强北路12号 23格口
            取件码：80123456
            """.trimIndent(),
            compartmentOnly,
        )
    }

    @Test
    fun `地点与手机尾号为空或空白时省略对应行`() {
        val text = buildPickupShareText(
            location = "  ",
            phoneTail = "",
            pickupMethod = PickupMethod.ShelfCode("3-2-1234"),
        )

        assertEquals("取件码：3-2-1234", text)
    }

    @Test
    fun `不支持分享的类型返回 null`() {
        assertNull(buildPickupShareText("阳光小区5号楼店", "1234", PickupMethod.ShelfCode("76665", scanToLight = true)))
        assertNull(buildPickupShareText("阳光小区3号楼", "1234", PickupMethod.IdentityCode("出示淘宝身份码")))
        assertNull(buildPickupShareText("阳光小区3号楼", "1234", PickupMethod.Other("凭手机尾号取件")))
    }

    @Test
    fun `同地点多件整组分享只写一次地点并过滤不可分享类型`() {
        val text = buildLocationShareText(
            location = "阳光小区3号楼",
            parcels = listOf(
                ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("3-2-1234")),
                ShareableParcel("阳光小区3号楼", "5678", PickupMethod.LockerCode("80123456", "7", "23")),
                ShareableParcel("阳光小区3号楼", null, PickupMethod.ShelfCode("9-9-9999")),
                ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("76665", scanToLight = true)),
                ShareableParcel("阳光小区3号楼", "1234", PickupMethod.IdentityCode("出示淘宝身份码")),
            ),
        )

        assertEquals(
            """
            取件地点：阳光小区3号楼
            1. 取件码：3-2-1234（尾号 1234）
            2. 取件码：80123456（7号柜 23格口，尾号 5678）
            3. 取件码：9-9-9999
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun `同地点仅有 1 件可分享码时沿用单件格式`() {
        val text = buildLocationShareText(
            location = "阳光小区3号楼",
            parcels = listOf(
                ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("3-2-1234")),
                ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("76665", scanToLight = true)),
            ),
        )

        assertEquals(
            """
            取件地点：阳光小区3号楼
            取件码：3-2-1234
            手机尾号：1234
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun `多地点打包分享按地点分段且跳过无可分享码的地点`() {
        val text = buildAllLocationsShareText(
            groups = listOf(
                "阳光小区3号楼" to listOf(
                    ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("3-2-1234")),
                    ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("5-1-0891")),
                ),
                "扫码站点" to listOf(
                    ShareableParcel("扫码站点", "1234", PickupMethod.ShelfCode("76665", scanToLight = true)),
                ),
                "华强北路12号" to listOf(
                    ShareableParcel("华强北路12号", "5678", PickupMethod.LockerCode("80123456", "7", "23")),
                ),
            ),
        )

        assertEquals(
            """
            取件地点：阳光小区3号楼
            1. 取件码：3-2-1234（尾号 1234）
            2. 取件码：5-1-0891（尾号 1234）

            取件地点：华强北路12号 7号柜 23格口
            取件码：80123456
            手机尾号：5678
            """.trimIndent(),
            text,
        )
    }
}

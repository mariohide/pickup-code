package app.pickup.ui.pickup

import app.pickup.data.DismissibleBanner
import java.time.LocalDate
import java.time.LocalDateTime

sealed interface PickupListUiState {
    data object Loading : PickupListUiState

    /** 进入页面时列表读取失败（spec §8） */
    data object LoadFailed : PickupListUiState

    data class Content(
        /** 当前待取包裹总数 */
        val pendingCount: Int,
        /** 待取地点卡片列表，按组内最近到件时间从新到旧，未识别地点排最后（spec §3） */
        val locations: List<LocationCardUiModel>,
        /** 存在至少 1 件可分享取件码时在顶栏显示「分享全部取件码」（spec §2） */
        val canShareAll: Boolean,
        /** 下拉刷新进行中（spec §7） */
        val isRefreshing: Boolean = false,
        /** 下拉刷新扫描短信失败，待显示底部提示，显示后清空（spec §8） */
        val scanFailed: Boolean = false,
        /** 首页分享并记为已取后，提供页底一键撤销入口 */
        val recentShare: RecentShareUndo? = null,
        /** 撤销首页分享标记失败，待显示底部提示，显示后清空 */
        val undoFailed: Boolean = false,
        /** 点过「不再提示」的权限横幅（spec message_source §5） */
        val dismissedBanners: Set<DismissibleBanner> = emptySet(),
    ) : PickupListUiState
}

data class RecentShareUndo(
    val ids: List<Long>,
)

data class LocationCardUiModel(
    /** 为空即「未识别地点」 */
    val location: String?,
    /** 组内待取包裹 ID，按到件时间从新到旧排列，进入现场取件页时冻结范围 */
    val parcelIds: List<Long>,
    val parcelCount: Int,
    val earliestArrivedAt: LocalDateTime,
    val latestArrivedAt: LocalDateTime,
    val today: LocalDate,
    /** 单件快递柜码且识别出柜号或格口时的位置提示（柜号, 格口） */
    val singleLockerPosition: Pair<String?, String?>?,
    /** 单件无取件码时的取件说明 */
    val singleInstruction: String?,
    /** 普通货架码与快递柜码件数 */
    val codeCount: Int,
    /** 扫码亮灯件数 */
    val scanToLightCount: Int,
    /** 无取件码（身份码、其他）件数 */
    val otherCount: Int,
    val primaryAction: LocationPrimaryAction,
    /** 组内可分享取件码的包裹 ID 与分享数据 */
    val shareableParcelIds: List<Long>,
    val shareableParcels: List<ShareableParcel>,
    /** 在首页点分享后未能记为已取的包裹 ID，非空时在卡片内显式提示并支持重试 */
    val shareMarkFailedIds: List<Long>,
) {
    val canShare: Boolean get() = shareableParcelIds.isNotEmpty()
}

enum class LocationPrimaryAction {
    /** 单件普通货架码或快递柜码：查看取件码 */
    ViewCode,

    /** 多件且包含取件码或扫码亮灯：查看全部取件码 */
    ViewAllCodes,

    /** 单件扫码亮灯：打开菜鸟驿站 */
    OpenCainiao,

    /** 单件无取件码（身份码、其他）：标记已取 */
    MarkPickedUp,

    /** 多件且全部无取件码：查看取件方式 */
    ViewMethods,
}

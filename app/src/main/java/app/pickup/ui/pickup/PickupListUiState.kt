package app.pickup.ui.pickup

import app.pickup.data.DismissibleBanner
import app.pickup.model.PickupMethod
import java.time.LocalDate

sealed interface PickupListUiState {
    data object Loading : PickupListUiState

    /** 进入页面时列表读取失败（spec §9） */
    data object LoadFailed : PickupListUiState

    data class Content(
        /** 状态为待取的包裹数，与卡片落在哪个区无关 */
        val pendingCount: Int,
        /** 待取区，按地点分组（spec §3） */
        val groups: List<LocationGroup>,
        /** 已取区，不分组（spec §6） */
        val picked: List<ParcelCard>,
        /** 顶栏是否显示「分享全部取件码」（至少存在 1 件待取可分享取件码，spec §5.1） */
        val canShareAll: Boolean = false,
        /** 刚通过分享记为已取的包裹，供底部提示一键撤销，提示消失后清空（spec §5.1） */
        val recentShare: RecentShare? = null,
        /** 下拉刷新进行中（spec §8） */
        val isRefreshing: Boolean = false,
        /** 下拉刷新扫描短信失败，待显示底部提示，显示后清空（spec §9） */
        val scanFailed: Boolean = false,
        /** 点过「不再提示」的权限横幅（spec message_source §5） */
        val dismissedBanners: Set<DismissibleBanner> = emptySet(),
    ) : PickupListUiState
}

/** 单次分享并记为已取的撤销载荷，[token] 区分连续两次分享同一组包裹 */
data class RecentShare(
    val ids: List<Long>,
    val token: Long,
)

data class LocationGroup(
    /** 为空即「未识别地点」 */
    val location: String?,
    val cards: List<ParcelCard>,
    /** 组内仍是待取状态的包裹，「查看全部取件码」作用于它们 */
    val pendingIds: List<Long>,
    /** 组内待取且可分享取件码的包裹 ID（排除扫码亮灯等外跳方式，spec §5.1） */
    val shareablePendingIds: List<Long> = emptyList(),
    /** 组内待取且可分享的包裹内容，与 [shareablePendingIds] 对应 */
    val shareablePendingParcels: List<ShareableParcel> = emptyList(),
) {
    val canRevealAll: Boolean get() = pendingIds.size >= 2
    val canShare: Boolean get() = shareablePendingIds.isNotEmpty()
}

data class ParcelCard(
    val id: Long,
    /** 已取区不分组，以地点作卡片标题；待取区由组头承担地点 */
    val inPickedArea: Boolean,
    /** 为空即「未识别地点」 */
    val location: String?,
    val phoneTail: String?,
    val arrivedOn: LocalDate,
    val carrier: String?,
    val pickupMethod: PickupMethod,
    val state: CardState,
    /** 撤销已取 / 改回待取失败，卡片保持原状态并提示 */
    val undoFailed: Boolean,
)

enum class CardState {
    /** 待取：取件码遮住 */
    Pending,

    /** 本页内刚记为已取、留在待取区原位：显示取件码与「撤销已取」 */
    Revealed,

    /** 记为已取失败：取件码照常显示，提示并给「重试」 */
    MarkFailed,

    /** 已取区：取件码直接显示，给「改回待取」 */
    Picked,
}

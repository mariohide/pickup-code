package app.pickup.ui.pickup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pickup.R
import app.pickup.model.PickupMethod
import app.pickup.ui.theme.PickupTheme
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 首页的待取地点卡片（spec pickup_list.md §3）：
 * 整卡可点击进入现场取件页；左侧展示地点、时间与必要方式摘要，右侧展示件数（单件扫码亮灯带外跳图标）。
 */
@Composable
fun LocationCardItem(
    card: LocationCardUiModel,
    shape: Shape,
    onOpenLocation: (LocationCardUiModel) -> Unit,
    onRetryShareMark: (List<Long>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val openExternal = card.primaryAction == LocationPrimaryAction.OpenCainiao
    Surface(
        onClick = { onOpenLocation(card) },
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = card.location ?: stringResource(R.string.unknown_location),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                    Text(
                        text = arrivedTimeSummary(card),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    methodSummary(card)?.let { summary ->
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.location_piece_count, card.parcelCount),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant,
                    )
                    if (openExternal) {
                        Icon(
                            Icons.Rounded.ArrowOutward,
                            contentDescription = stringResource(R.string.open_cainiao_station),
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            if (card.shareMarkFailedIds.isNotEmpty()) {
                CardErrorBanner(
                    message = stringResource(R.string.mark_picked_up_failed),
                    onRetry = { onRetryShareMark(card.shareMarkFailedIds) },
                )
            }
        }
    }
}

@Composable
private fun arrivedTimeSummary(card: LocationCardUiModel): String {
    val earliest = card.earliestArrivedAt
    val latest = card.latestArrivedAt
    val today = card.today
    return if (card.parcelCount == 1 || earliest.toLocalDate() == latest.toLocalDate()) {
        if (latest.toLocalDate() == today) {
            stringResource(R.string.arrived_today_at, latest.hour, latest.minute)
        } else {
            stringResource(R.string.arrived_on, latest.monthValue, latest.dayOfMonth)
        }
    } else {
        val earliestText = if (earliest.toLocalDate() == today) {
            stringResource(R.string.arrived_today_short, earliest.hour, earliest.minute)
        } else {
            stringResource(R.string.arrived_date_short, earliest.monthValue, earliest.dayOfMonth)
        }
        val latestText = if (latest.toLocalDate() == today) {
            stringResource(R.string.arrived_today_short, latest.hour, latest.minute)
        } else {
            stringResource(R.string.arrived_date_short, latest.monthValue, latest.dayOfMonth)
        }
        stringResource(R.string.arrived_range, earliestText, latestText)
    }
}

@Composable
private fun methodSummary(card: LocationCardUiModel): String? {
    if (card.parcelCount == 1) {
        card.singleLockerPosition?.let { (locker, compartment) ->
            return formatLockerPosition(locker, compartment)
        }
        if (card.scanToLightCount == 1) {
            // 地点名里已带「扫码亮灯」时不再重复提示
            val hint = stringResource(R.string.scan_to_light_hint)
            return hint.takeUnless { card.location?.contains("扫码亮灯") == true }
        }
        return card.singleInstruction
    }
    // 多件全部为普通取件码时不重复说明；有混合方式或非普通取件码时简要列出构成
    if (card.scanToLightCount == 0 && card.otherCount == 0) return null
    val parts = buildList {
        if (card.codeCount > 0) add(stringResource(R.string.method_summary_codes, card.codeCount))
        if (card.scanToLightCount > 0) add(stringResource(R.string.method_summary_scan_to_light, card.scanToLightCount))
        if (card.otherCount > 0) add(stringResource(R.string.method_summary_other, card.otherCount))
    }
    return parts.joinToString("，")
}

/** 卡片内共用的错误提示条：承载未能标记已取、撤销失败等显式状态（spec §8） */
@Composable
internal fun CardErrorBanner(
    message: String,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.retry))
                }
            }
        }
    }
}

/** 空格分隔的柜号与格口（如「7号柜 23格口」），两者皆空返回 null */
@Composable
internal fun formatLockerPosition(lockerNumber: String?, compartment: String?): String? = listOfNotNull(
    lockerNumber?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.locker_number, it) },
    compartment?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.compartment, it) },
).takeIf { it.isNotEmpty() }?.joinToString(" ")

@Preview(showBackground = true)
@Composable
private fun LocationCardPreview() {
    val today = LocalDate.of(2026, 12, 14)
    PickupTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            LocationCardItem(
                card = LocationCardUiModel(
                    location = "阳光小区3号楼",
                    parcelIds = listOf(1L, 2L, 3L),
                    parcelCount = 3,
                    earliestArrivedAt = LocalDateTime.of(2026, 12, 12, 15, 20),
                    latestArrivedAt = LocalDateTime.of(2026, 12, 14, 9, 40),
                    today = today,
                    singleLockerPosition = null,
                    singleInstruction = null,
                    codeCount = 2,
                    scanToLightCount = 1,
                    otherCount = 0,
                    primaryAction = LocationPrimaryAction.ViewAllCodes,
                    shareableParcelIds = listOf(1L, 2L),
                    shareableParcels = listOf(
                        ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("3-2-1234")),
                        ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("5-1-0891")),
                    ),
                    shareMarkFailedIds = emptyList(),
                ),
                shape = ListItemDefaults.segmentedShapes(0, 2).shape,
                onOpenLocation = {},
                onRetryShareMark = {},
            )
            LocationCardItem(
                card = LocationCardUiModel(
                    location = "阳光小区5号楼店扫码亮灯",
                    parcelIds = listOf(4L),
                    parcelCount = 1,
                    earliestArrivedAt = LocalDateTime.of(2026, 11, 12, 8, 15),
                    latestArrivedAt = LocalDateTime.of(2026, 11, 12, 8, 15),
                    today = today,
                    singleLockerPosition = null,
                    singleInstruction = null,
                    codeCount = 0,
                    scanToLightCount = 1,
                    otherCount = 0,
                    primaryAction = LocationPrimaryAction.OpenCainiao,
                    shareableParcelIds = emptyList(),
                    shareableParcels = emptyList(),
                    shareMarkFailedIds = emptyList(),
                ),
                shape = ListItemDefaults.segmentedShapes(1, 2).shape,
                onOpenLocation = {},
                onRetryShareMark = {},
            )
        }
    }
}

package app.pickup.ui.pickup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pickup.R
import app.pickup.model.PickupMethod
import app.pickup.ui.component.ScrollAwayTopAppBar
import app.pickup.ui.component.rememberScrollAwayTopAppBarState
import app.pickup.ui.component.scrollAwayTopAppBarHeight
import app.pickup.ui.theme.PickupTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun PickupHistoryRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PickupHistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    PickupHistoryScreen(
        uiState = uiState,
        onBack = onBack,
        onRestorePending = viewModel::restorePending,
        onUndoRestore = viewModel::undoRestore,
        onRetryLoad = viewModel::retryLoad,
        modifier = modifier,
    )
}

@Composable
fun PickupHistoryScreen(
    uiState: PickupHistoryUiState,
    onBack: () -> Unit,
    onRestorePending: (PickupHistoryItem) -> Unit,
    onUndoRestore: (Long) -> Unit,
    onRetryLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val topBarState = rememberScrollAwayTopAppBarState(listState)
    val context = LocalContext.current
    var expandedId by remember { mutableStateOf<Long?>(null) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
    ) { padding ->
        val topInset = scrollAwayTopAppBarHeight()
        Box(Modifier.fillMaxSize()) {
            when (uiState) {
                PickupHistoryUiState.Loading -> Spacer(Modifier.fillMaxSize())
                PickupHistoryUiState.LoadFailed -> LoadFailedContent(
                    onRetry = onRetryLoad,
                    modifier = Modifier.fillMaxSize().padding(top = topInset),
                )
                is PickupHistoryUiState.Content -> {
                    if (uiState.items.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = topInset, bottom = padding.calculateBottomPadding()),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.no_pickup_history),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(topBarState.nestedScrollConnection),
                            state = listState,
                            contentPadding = PaddingValues(
                                start = LIST_HORIZONTAL_PADDING,
                                end = LIST_HORIZONTAL_PADDING,
                                top = 8.dp + topInset,
                                bottom = 24.dp + padding.calculateBottomPadding(),
                            ),
                            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                        ) {
                            itemsIndexed(
                                items = uiState.items,
                                key = { _, item -> item.id },
                            ) { index, item ->
                                val expanded = expandedId == item.id || item.restoredToPending || item.actionFailed
                                PickupHistoryCard(
                                    item = item,
                                    today = uiState.today,
                                    expanded = expanded,
                                    shape = ListItemDefaults.segmentedShapes(index, uiState.items.size).shape,
                                    onToggleExpand = {
                                        expandedId = if (expandedId == item.id) null else item.id
                                    },
                                    onShare = { context.sharePickupCode(item.toShareable()) },
                                    onRestorePending = { onRestorePending(item) },
                                    onUndoRestore = { onUndoRestore(item.id) },
                                    modifier = animateListItem(),
                                )
                            }
                        }
                    }
                }
            }

            ScrollAwayTopAppBar(
                title = { Text(stringResource(R.string.pickup_history_title)) },
                state = topBarState,
                contentShown = uiState is PickupHistoryUiState.Content && uiState.items.isNotEmpty(),
                navigationIcon = {
                    IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.navigate_back),
                        )
                    }
                },
            )
        }
    }
}

/**
 * 取件记录卡片（spec pickup_list.md §5）：
 * 默认收起不常驻按钮；点击整张卡片原地展开「分享」与「改回待取」操作行。
 */
@Composable
private fun PickupHistoryCard(
    item: PickupHistoryItem,
    today: LocalDate,
    expanded: Boolean,
    shape: Shape,
    onToggleExpand: () -> Unit,
    onShare: () -> Unit,
    onRestorePending: () -> Unit,
    onUndoRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    Surface(
        onClick = onToggleExpand,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surfaceContainerLow,
    ) {
        // 外层不设 spacedBy，避免 AnimatedVisibility 退出组合树时额外撤掉一段间距导致二次高度变化
        Column(modifier = Modifier.padding(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.location ?: stringResource(R.string.unknown_location),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (item.restoredToPending) {
                            stringResource(R.string.restored_to_pending)
                        } else {
                            pickedTimeLabel(item.pickedAtLocal, today)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (item.restoredToPending) colors.primary else colors.outline,
                    )
                }

                when (val method = item.pickupMethod) {
                    is PickupMethod.ShelfCode -> {
                        Text(
                            text = method.code,
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                            color = colors.onSurface,
                        )
                    }
                    is PickupMethod.LockerCode -> {
                        Text(
                            text = method.code,
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                            color = colors.onSurface,
                        )
                        formatLockerPosition(method.lockerNumber, method.compartment)?.let { position ->
                            Text(
                                text = position,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    is PickupMethod.IdentityCode -> {
                        Text(
                            text = method.instruction,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                        )
                    }
                    is PickupMethod.Other -> {
                        Text(
                            text = method.instruction,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                        )
                    }
                }

                if (!item.phoneTail.isNullOrBlank() || !item.carrier.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item.phoneTail?.takeIf { it.isNotBlank() }?.let { tail ->
                            Text(
                                text = stringResource(R.string.phone_tail, tail),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.outline,
                            )
                        }
                        item.carrier?.takeIf { it.isNotBlank() }?.let { carrier ->
                            Text(
                                text = carrier,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
                exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.fastEffectsSpec()),
            ) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (item.actionFailed) {
                        CardErrorBanner(
                            message = stringResource(R.string.undo_failed),
                            onRetry = null,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.canShare) {
                            TextButton(
                                onClick = onShare,
                                shapes = ButtonDefaults.shapes(),
                                colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
                            ) {
                                Text(stringResource(R.string.share))
                            }
                        }
                        if (item.restoredToPending) {
                            TextButton(onClick = onUndoRestore, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(R.string.undo))
                            }
                        } else {
                            TextButton(onClick = onRestorePending, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(R.string.restore_pending))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun pickedTimeLabel(pickedAt: LocalDateTime, today: LocalDate): String =
    if (pickedAt.toLocalDate() == today) {
        stringResource(R.string.picked_today_at, pickedAt.hour, pickedAt.minute)
    } else {
        stringResource(R.string.picked_on, pickedAt.monthValue, pickedAt.dayOfMonth)
    }

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun PickupHistoryScreenPreview() {
    val today = LocalDate.of(2026, 12, 14)
    PickupTheme {
        PickupHistoryScreen(
            uiState = PickupHistoryUiState.Content(
                items = listOf(
                    PickupHistoryItem(
                        id = 1,
                        location = "阳光小区3号楼",
                        phoneTail = "1234",
                        carrier = "申通快递",
                        pickupMethod = PickupMethod.ShelfCode("3-2-1234"),
                        pickedAt = Instant.parse("2026-12-14T02:00:00Z"),
                        pickedAtLocal = LocalDateTime.of(2026, 12, 14, 10, 0),
                        restoredToPending = false,
                        actionFailed = false,
                    ),
                    PickupHistoryItem(
                        id = 2,
                        location = "华强北路12号丰巢",
                        phoneTail = "5678",
                        carrier = "顺丰速运",
                        pickupMethod = PickupMethod.LockerCode("80123456", "7", "23"),
                        pickedAt = Instant.parse("2026-12-13T08:00:00Z"),
                        pickedAtLocal = LocalDateTime.of(2026, 12, 13, 16, 0),
                        restoredToPending = true,
                        actionFailed = false,
                    ),
                ),
                today = today,
            ),
            onBack = {},
            onRestorePending = {},
            onUndoRestore = {},
            onRetryLoad = {},
        )
    }
}

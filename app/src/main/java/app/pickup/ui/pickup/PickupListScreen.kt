package app.pickup.ui.pickup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pickup.R
import app.pickup.data.DismissibleBanner
import app.pickup.model.PickupMethod
import app.pickup.permission.hasSmsPermission
import app.pickup.ui.component.ScrollAwayTopAppBar
import app.pickup.ui.component.rememberScrollAwayTopAppBarState
import app.pickup.ui.component.scrollAwayTopAppBarHeight
import app.pickup.ui.permission.OpenSettingsLabel
import app.pickup.ui.permission.PermissionActionLabel
import app.pickup.ui.permission.PermissionStatus
import app.pickup.ui.permission.rememberAppPermissions
import app.pickup.ui.theme.PickupTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun PickupListRoute(
    onOpenLocation: (location: String?, parcelIds: List<Long>, openCainiao: Boolean) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PickupListViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissions = rememberAppPermissions()
    val notificationsGranted = permissions.notifications == PermissionStatus.Granted
    LaunchedEffect(notificationsGranted, permissions.notificationAccess) {
        viewModel.onPermissionsChecked(notificationsGranted, permissions.notificationAccess)
    }
    LifecycleStartEffect(viewModel) {
        // 新包裹通知里的包裹清单上都有（spec message_source §6）
        NotificationManagerCompat.from(context).cancelAll()
        if (context.hasSmsPermission()) viewModel.scan()
        onStopOrDispose {}
    }
    PickupListScreen(
        uiState = uiState,
        permissionBanner = permissionBanner(
            smsGranted = permissions.sms == PermissionStatus.Granted,
            notifications = permissions.notifications,
            notificationAccessGranted = permissions.notificationAccess,
            dismissed = (uiState as? PickupListUiState.Content)?.dismissedBanners.orEmpty(),
        ),
        onEnableSmsPermission = permissions::openAppDetailsSettings,
        onEnableNotifications = permissions::enableNotifications,
        onEnableNotificationAccess = permissions::openNotificationAccessSettings,
        onDismissBanner = viewModel::dismissBanner,
        onScanFailedShown = viewModel::onScanFailedShown,
        onOpenLocation = onOpenLocation,
        onMarkSharedPickedUp = viewModel::markSharedPickedUp,
        onUndoRecentShare = viewModel::undoRecentShare,
        onRecentShareDismissed = viewModel::onRecentShareDismissed,
        onUndoFailedShown = viewModel::onUndoFailedShown,
        onRetryLoad = viewModel::retryLoad,
        onRefresh = viewModel::refresh,
        onOpenHistory = onOpenHistory,
        onOpenSettings = onOpenSettings,
        modifier = modifier,
    )
}

/** 清单顶部的权限横幅，同时只显示一条 */
sealed interface PermissionBannerState {
    /** 短信权限：常驻、不能关，error 色系 */
    data object Sms : PermissionBannerState

    /** 发通知：可关；按钮按系统是否还弹窗写「开启」或「去设置」 */
    data class Notifications(val status: PermissionStatus) : PermissionBannerState

    /** 通知使用权：可关，按钮始终「去设置」 */
    data object NotificationAccess : PermissionBannerState
}

/**
 * 按轻重只取一条：短信 > 发通知 > 通知使用权。发通知关着时不显示通知使用权横幅：
 * 本应用不发通知，就谈不上与短信应用重复提醒（spec message_source §5）
 */
private fun permissionBanner(
    smsGranted: Boolean,
    notifications: PermissionStatus,
    notificationAccessGranted: Boolean,
    dismissed: Set<DismissibleBanner>,
): PermissionBannerState? = when {
    !smsGranted -> PermissionBannerState.Sms
    notifications != PermissionStatus.Granted ->
        PermissionBannerState.Notifications(notifications).takeIf { DismissibleBanner.Notifications !in dismissed }
    !notificationAccessGranted ->
        PermissionBannerState.NotificationAccess.takeIf { DismissibleBanner.NotificationAccess !in dismissed }
    else -> null
}

@Composable
fun PickupListScreen(
    uiState: PickupListUiState,
    permissionBanner: PermissionBannerState?,
    onEnableSmsPermission: () -> Unit,
    onEnableNotifications: () -> Unit,
    onEnableNotificationAccess: () -> Unit,
    onDismissBanner: (DismissibleBanner) -> Unit,
    onScanFailedShown: () -> Unit,
    onOpenLocation: (location: String?, parcelIds: List<Long>, openCainiao: Boolean) -> Unit,
    onMarkSharedPickedUp: (List<Long>) -> Unit,
    onUndoRecentShare: (List<Long>) -> Unit,
    onRecentShareDismissed: () -> Unit,
    onUndoFailedShown: () -> Unit,
    onRetryLoad: () -> Unit,
    onRefresh: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val topBarState = rememberScrollAwayTopAppBarState(listState)
    val snackbarHostState = remember { SnackbarHostState() }
    val content = uiState as? PickupListUiState.Content

    val scanFailed = content?.scanFailed == true
    val scanFailedText = stringResource(R.string.scan_sms_failed)
    LaunchedEffect(scanFailed) {
        if (scanFailed) {
            snackbarHostState.showSnackbar(scanFailedText)
            onScanFailedShown()
        }
    }

    val recentShare = content?.recentShare
    val sharedMessage = stringResource(R.string.shared_and_marked_picked)
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(recentShare) {
        if (recentShare != null) {
            val result = snackbarHostState.showSnackbar(
                message = sharedMessage,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                onUndoRecentShare(recentShare.ids)
            } else {
                onRecentShareDismissed()
            }
        }
    }

    val undoFailed = content?.undoFailed == true
    val undoFailedText = stringResource(R.string.undo_failed)
    LaunchedEffect(undoFailed) {
        if (undoFailed) {
            snackbarHostState.showSnackbar(undoFailedText)
            onUndoFailedShown()
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val taobaoMissingText = stringResource(R.string.taobao_not_installed)
    val onOpenCainiaoStation: () -> Unit = {
        if (!context.openTaobaoPickup()) {
            scope.launch { snackbarHostState.showSnackbar(taobaoMissingText) }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val topInset = scrollAwayTopAppBarHeight()
        Box(Modifier.fillMaxSize()) {
            val contentModifier = Modifier
                .fillMaxSize()
                .padding(top = topInset)
            when (uiState) {
                PickupListUiState.Loading -> PickupListSkeleton(contentModifier)
                PickupListUiState.LoadFailed -> LoadFailedContent(onRetryLoad, contentModifier)
                is PickupListUiState.Content -> {
                    val pullState = rememberPullToRefreshState()
                    PullToRefreshBox(
                        isRefreshing = uiState.isRefreshing,
                        onRefresh = onRefresh,
                        modifier = Modifier.fillMaxSize(),
                        state = pullState,
                        indicator = {
                            PullRefreshIndicator(
                                state = pullState,
                                isRefreshing = uiState.isRefreshing,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = topInset),
                            )
                        },
                    ) {
                        PickupList(
                            content = uiState,
                            listState = listState,
                            permissionBanner = permissionBanner,
                            onEnableSmsPermission = onEnableSmsPermission,
                            onEnableNotifications = onEnableNotifications,
                            onEnableNotificationAccess = onEnableNotificationAccess,
                            onDismissBanner = onDismissBanner,
                            topInset = topInset,
                            bottomInset = padding.calculateBottomPadding(),
                            onOpenCainiaoStation = onOpenCainiaoStation,
                            onOpenLocation = { card ->
                                onOpenLocation(
                                    card.location,
                                    card.parcelIds,
                                    card.primaryAction == LocationPrimaryAction.OpenCainiao,
                                )
                            },
                            onRetryShareMark = onMarkSharedPickedUp,
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(topBarState.nestedScrollConnection),
                        )
                    }
                }
            }
            ScrollAwayTopAppBar(
                title = { Text(stringResource(R.string.pickup_list_title)) },
                state = topBarState,
                contentShown = uiState is PickupListUiState.Content,
                actions = {
                    if (content != null && content.canShareAll) {
                        IconButton(
                            onClick = {
                                val groups = content.locations
                                    .filter { it.canShare }
                                    .map { it.location to it.shareableParcels }
                                val ids = content.locations.flatMap { it.shareableParcelIds }
                                context.shareAllLocationCodes(groups)
                                onMarkSharedPickedUp(ids)
                            },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share_all_codes))
                        }
                    }
                    IconButton(onClick = onOpenHistory, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.pickup_history_title))
                    }
                    IconButton(onClick = onOpenSettings, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        }
    }
}

@Composable
private fun PickupList(
    content: PickupListUiState.Content,
    listState: LazyListState,
    permissionBanner: PermissionBannerState?,
    onEnableSmsPermission: () -> Unit,
    onEnableNotifications: () -> Unit,
    onEnableNotificationAccess: () -> Unit,
    onDismissBanner: (DismissibleBanner) -> Unit,
    topInset: Dp,
    bottomInset: Dp,
    onOpenCainiaoStation: () -> Unit,
    onOpenLocation: (LocationCardUiModel) -> Unit,
    onRetryShareMark: (List<Long>) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(
            start = LIST_HORIZONTAL_PADDING,
            end = LIST_HORIZONTAL_PADDING,
            top = 16.dp + topInset,
            bottom = 24.dp + bottomInset,
        ),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        when (permissionBanner) {
            PermissionBannerState.Sms -> item(key = "sms-permission") {
                SmsPermissionBanner(onEnableSmsPermission, animateListItem().padding(bottom = 14.dp))
            }
            is PermissionBannerState.Notifications -> item(key = "notifications") {
                DismissiblePermissionBanner(
                    text = stringResource(R.string.notifications_off),
                    status = permissionBanner.status,
                    onEnable = onEnableNotifications,
                    onDismiss = { onDismissBanner(DismissibleBanner.Notifications) },
                    modifier = animateListItem().padding(bottom = 14.dp),
                )
            }
            PermissionBannerState.NotificationAccess -> item(key = "notification-access") {
                DismissiblePermissionBanner(
                    text = stringResource(R.string.notification_access_off),
                    status = PermissionStatus.SettingsOnly,
                    onEnable = onEnableNotificationAccess,
                    onDismiss = { onDismissBanner(DismissibleBanner.NotificationAccess) },
                    modifier = animateListItem().padding(bottom = 14.dp),
                )
            }
            null -> Unit
        }
        item(key = "summary") {
            PendingSummary(
                pendingCount = content.pendingCount,
                onOpenCainiaoStation = onOpenCainiaoStation,
                modifier = Modifier.padding(bottom = 22.dp),
            )
        }
        itemsIndexed(
            items = content.locations,
            key = { _, card -> card.location ?: UNKNOWN_LOCATION_KEY },
            contentType = { _, _ -> "location-card" },
        ) { index, card ->
            LocationCardItem(
                card = card,
                shape = ListItemDefaults.segmentedShapes(index, content.locations.size).shape,
                onOpenLocation = onOpenLocation,
                onRetryShareMark = onRetryShareMark,
                modifier = animateListItem(),
            )
        }
    }
}

private const val UNKNOWN_LOCATION_KEY = "__unknown_location__"

/**
 * 下拉指示器：全程待在内容区内，不滑进顶栏后面。
 * 随下拉进度淡入、由小放大，并跟手下移一小段；松手后随进度归零原路收回。
 */
@Composable
private fun PullRefreshIndicator(state: PullToRefreshState, isRefreshing: Boolean, modifier: Modifier = Modifier) {
    val indicatorModifier = modifier
        .graphicsLayer {
            val fraction = state.distanceFraction
            translationY = fraction * 16.dp.toPx()
            val shown = fraction.coerceIn(0f, 1f)
            alpha = shown
            scaleX = 0.5f + 0.5f * shown
            scaleY = 0.5f + 0.5f * shown
            transformOrigin = TransformOrigin(0.5f, 0f)
        }
        .shadow(PullToRefreshDefaults.LoadingIndicatorElevation, CircleShape)
    val containerColor = PullToRefreshDefaults.loadingIndicatorContainerColor
    val indicatorColor = PullToRefreshDefaults.loadingIndicatorColor
    if (isRefreshing) {
        ContainedLoadingIndicator(
            modifier = indicatorModifier,
            containerColor = containerColor,
            indicatorColor = indicatorColor,
            containerShape = CircleShape,
        )
    } else {
        ContainedLoadingIndicator(
            progress = { state.distanceFraction.coerceIn(0f, 1f) },
            modifier = indicatorModifier,
            containerColor = containerColor,
            indicatorColor = indicatorColor,
            containerShape = CircleShape,
        )
    }
}

/** 列表左右留白，卡片边缘落在这里 */
internal val LIST_HORIZONTAL_PADDING = 16.dp

/** 列表项的出现、消失、换位都用主题的 Expressive 弹簧 */
@Composable
internal fun LazyItemScope.animateListItem(): Modifier {
    val motion = MaterialTheme.motionScheme
    return Modifier.animateItem(
        fadeInSpec = motion.defaultEffectsSpec(),
        placementSpec = motion.defaultSpatialSpec(),
        fadeOutSpec = motion.fastEffectsSpec(),
    )
}

@Composable
private fun SmsPermissionBanner(onEnable: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.errorContainer,
        contentColor = colors.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.sms_permission_off),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onEnable,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onErrorContainer),
            ) {
                OpenSettingsLabel()
            }
        }
    }
}

@Composable
private fun DismissiblePermissionBanner(
    text: String,
    status: PermissionStatus,
    onEnable: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 8.dp),
            )
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) {
                    Text(stringResource(R.string.dont_show_again))
                }
                TextButton(onClick = onEnable, shapes = ButtonDefaults.shapes()) {
                    PermissionActionLabel(status)
                }
            }
        }
    }
}

@Composable
private fun PendingSummary(
    pendingCount: Int,
    onOpenCainiaoStation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val containerColor = colors.surfaceContainer
    val containerLuminance = containerColor.luminance()
    val outlineLuminance = colors.outline.luminance()
    val outlineContrast = (maxOf(containerLuminance, outlineLuminance) + 0.05f) /
        (minOf(containerLuminance, outlineLuminance) + 0.05f)
    val borderColor = if (outlineContrast >= 3f) colors.outline else colors.onSurfaceVariant
    PickupSummaryCard(containerColor = containerColor, modifier = modifier) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = pendingCount.toString(),
                style = MaterialTheme.typography.displayLargeEmphasized,
                // 显式指定 onSurface，避免部分系统上 surfaceContainer 与 surfaceVariant 同色时继承 onSurfaceVariant
                color = colors.onSurface,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = stringResource(R.string.pending_suffix),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
            )
        }
        OutlinedButton(
            onClick = onOpenCainiaoStation,
            shapes = ButtonDefaults.shapes(),
            border = BorderStroke(1.dp, borderColor),
        ) {
            Text(stringResource(R.string.cainiao_station))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Icon(Icons.Rounded.ArrowOutward, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        }
    }
}

/** 汇总和首次加载骨架使用相同的卡片与内边距。 */
@Composable
internal fun PickupSummaryCard(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
internal fun LoadFailedContent(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.load_failed),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onRetry, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.retry)) }
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun PickupListScreenPreview() {
    val today = LocalDate.of(2026, 12, 14)
    PickupTheme {
        PickupListScreen(
            uiState = PickupListUiState.Content(
                pendingCount = 4,
                locations = listOf(
                    LocationCardUiModel(
                        location = "阳光小区3号楼",
                        parcelIds = listOf(1L, 2L, 3L),
                        parcelCount = 3,
                        earliestArrivedAt = LocalDateTime.of(2026, 12, 12, 11, 20),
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
                    LocationCardUiModel(
                        location = "华强北路12号丰巢",
                        parcelIds = listOf(4L),
                        parcelCount = 1,
                        earliestArrivedAt = LocalDateTime.of(2026, 12, 14, 8, 15),
                        latestArrivedAt = LocalDateTime.of(2026, 12, 14, 8, 15),
                        today = today,
                        singleLockerPosition = "7" to "23",
                        singleInstruction = null,
                        codeCount = 1,
                        scanToLightCount = 0,
                        otherCount = 0,
                        primaryAction = LocationPrimaryAction.ViewCode,
                        shareableParcelIds = listOf(4L),
                        shareableParcels = listOf(
                            ShareableParcel("华强北路12号丰巢", "5678", PickupMethod.LockerCode("80123456", "7", "23")),
                        ),
                        shareMarkFailedIds = emptyList(),
                    ),
                ),
                canShareAll = true,
            ),
            permissionBanner = null,
            onEnableSmsPermission = {},
            onEnableNotifications = {},
            onEnableNotificationAccess = {},
            onDismissBanner = {},
            onScanFailedShown = {},
            onOpenLocation = { _, _, _ -> },
            onMarkSharedPickedUp = {},
            onUndoRecentShare = {},
            onRecentShareDismissed = {},
            onUndoFailedShown = {},
            onRetryLoad = {},
            onRefresh = {},
            onOpenHistory = {},
            onOpenSettings = {},
        )
    }
}

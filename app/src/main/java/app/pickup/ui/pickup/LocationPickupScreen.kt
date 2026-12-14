package app.pickup.ui.pickup

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val MASKED_DOT_COUNT = 6

@Composable
fun LocationPickupRoute(
    location: String?,
    parcelIds: List<Long>,
    openCainiaoOnEnter: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LocationPickupViewModel = hiltViewModel<LocationPickupViewModel, LocationPickupViewModel.Factory> { factory ->
        factory.create(location, parcelIds)
    },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LocationPickupScreen(
        location = location,
        uiState = uiState,
        openCainiaoOnEnter = openCainiaoOnEnter,
        onBack = onBack,
        onPickUp = viewModel::pickUp,
        onUndoPickUp = viewModel::undoPickUp,
        onUndoAll = viewModel::undoAll,
        onUndoAllFailedShown = viewModel::onUndoAllFailedShown,
        onRetryLoad = viewModel::retryLoad,
        modifier = modifier,
    )
}

@Composable
fun LocationPickupScreen(
    location: String?,
    uiState: LocationPickupUiState,
    openCainiaoOnEnter: Boolean,
    onBack: () -> Unit,
    onPickUp: (Long) -> Unit,
    onUndoPickUp: (Long) -> Unit,
    onUndoAll: () -> Unit,
    onUndoAllFailedShown: () -> Unit,
    onRetryLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val topBarState = rememberScrollAwayTopAppBarState(listState)
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val taobaoMissingText = stringResource(R.string.taobao_not_installed)
    val onOpenCainiaoStation: () -> Unit = {
        if (!context.openTaobaoPickup()) {
            scope.launch { snackbarHostState.showSnackbar(taobaoMissingText) }
        }
    }

    // 首页单件扫码亮灯卡片点击进入时，仅在首次进入触发一次跳转淘宝，切回后不重复跳转
    var cainiaoLaunched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openCainiaoOnEnter) {
        if (openCainiaoOnEnter && !cainiaoLaunched) {
            cainiaoLaunched = true
            onOpenCainiaoStation()
        }
    }

    val content = uiState as? LocationPickupUiState.Content
    LaunchedEffect(content?.undoAllCompleted) {
        if (content?.undoAllCompleted == true) {
            onBack()
        }
    }

    val undoFailedText = stringResource(R.string.undo_failed)
    LaunchedEffect(content?.undoAllFailed) {
        if (content?.undoAllFailed == true) {
            snackbarHostState.showSnackbar(undoFailedText)
            onUndoAllFailedShown()
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val topInset = scrollAwayTopAppBarHeight()
        Box(Modifier.fillMaxSize()) {
            when (uiState) {
                LocationPickupUiState.Loading -> Spacer(Modifier.fillMaxSize())
                LocationPickupUiState.LoadFailed -> LoadFailedContent(
                    onRetry = onRetryLoad,
                    modifier = Modifier.fillMaxSize().padding(top = topInset),
                )
                is LocationPickupUiState.Content -> {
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
                            LocationPickupCard(
                                item = item,
                                shape = ListItemDefaults.segmentedShapes(index, uiState.items.size).shape,
                                onPickUp = onPickUp,
                                onOpenCainiaoStation = onOpenCainiaoStation,
                                onShare = {
                                    if (item.state == PickupItemState.Pending) {
                                        onPickUp(item.id)
                                    }
                                    context.sharePickupCode(item.toShareable())
                                },
                                onUndoPickUp = onUndoPickUp,
                                modifier = animateListItem(),
                            )
                        }
                    }
                }
            }

            ScrollAwayTopAppBar(
                title = {
                    Text(
                        text = location ?: stringResource(R.string.unknown_location),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                state = topBarState,
                contentShown = uiState is LocationPickupUiState.Content,
                navigationIcon = {
                    IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.navigate_back),
                        )
                    }
                },
                actions = {
                    if (content != null && content.shareableGroupParcels.size >= 2) {
                        IconButton(
                            onClick = { context.shareLocationCodes(content.location, content.shareableGroupParcels) },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.share_group_codes),
                            )
                        }
                    }
                    if (content?.canUndoAll == true) {
                        TextButton(
                            onClick = onUndoAll,
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                        ) {
                            Text(stringResource(R.string.undo_all))
                        }
                    }
                },
            )
        }
    }
}

/**
 * 现场取件页的单件包裹卡片（spec pickup_list.md §4）：
 * 纵向分层，核心取件码独占整行全宽，绝不与按钮在同一行竞争宽度。
 */
@Composable
private fun LocationPickupCard(
    item: LocationPickupItem,
    shape: Shape,
    onPickUp: (Long) -> Unit,
    onOpenCainiaoStation: () -> Unit,
    onShare: () -> Unit,
    onUndoPickUp: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val scanToLight = (item.pickupMethod as? PickupMethod.ShelfCode)?.scanToLight == true
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FullWidthCredentialSection(item)

            if (scanToLight) {
                FilledTonalButton(
                    onClick = {
                        if (item.state != PickupItemState.Picked) {
                            onPickUp(item.id)
                        }
                        onOpenCainiaoStation()
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ),
                ) {
                    Text(stringResource(R.string.open_cainiao_station))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Icon(Icons.Rounded.ArrowOutward, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                }
            }

            when {
                item.state == PickupItemState.MarkFailed -> CardErrorBanner(
                    message = stringResource(R.string.mark_picked_up_failed),
                    onRetry = { onPickUp(item.id) },
                )
                item.undoFailed -> CardErrorBanner(
                    message = stringResource(R.string.undo_failed),
                    onRetry = null,
                )
            }

            ParcelMetaRow(
                phoneTail = item.phoneTail,
                carrier = item.carrier,
                arrivedOn = item.arrivedOn,
                modifier = Modifier.padding(top = 4.dp),
            )

            LocationPickupActionRow(
                item = item,
                scanToLight = scanToLight,
                onPickUp = onPickUp,
                onShare = onShare,
                onUndoPickUp = onUndoPickUp,
            )
        }
    }
}

/** 第一层：取件码或取件说明独占整行全宽 */
@Composable
private fun FullWidthCredentialSection(item: LocationPickupItem) {
    val colors = MaterialTheme.colorScheme
    when (val method = item.pickupMethod) {
        is PickupMethod.ShelfCode, is PickupMethod.LockerCode -> {
            val masked = item.state == PickupItemState.Pending
            val codeAlpha by animateFloatAsState(
                targetValue = if (masked) 0f else 1f,
                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "code-alpha",
            )
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = codeAlpha }
                        .then(if (masked) Modifier.clearAndSetSemantics {} else Modifier),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = when (method) {
                            is PickupMethod.ShelfCode -> method.code
                            is PickupMethod.LockerCode -> method.code
                        },
                        style = MaterialTheme.typography.headlineMediumEmphasized,
                        color = colors.primary,
                    )
                    if (method is PickupMethod.LockerCode) {
                        formatLockerPosition(method.lockerNumber, method.compartment)?.let { position ->
                            Text(
                                text = position,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                MaskedDots(Modifier.graphicsLayer { alpha = 1f - codeAlpha })
            }
        }
        is PickupMethod.IdentityCode -> {
            Text(
                text = method.instruction,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = colors.onSurface,
            )
        }
        is PickupMethod.Other -> {
            Text(
                text = method.instruction,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = colors.onSurface,
            )
        }
    }
}

@Composable
private fun MaskedDots(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(MASKED_DOT_COUNT) {
            Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
        }
    }
}

@Composable
private fun ParcelMetaRow(
    phoneTail: String?,
    carrier: String?,
    arrivedOn: LocalDate,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.labelMedium
    val color = MaterialTheme.colorScheme.outline
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            phoneTail?.takeIf { it.isNotBlank() }?.let { tail ->
                Text(text = stringResource(R.string.phone_tail, tail), style = style, color = color)
            }
            carrier?.takeIf { it.isNotBlank() }?.let { name ->
                Text(text = name, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            text = stringResource(R.string.arrived_on, arrivedOn.monthValue, arrivedOn.dayOfMonth),
            style = style,
            color = color,
        )
    }
}

@Composable
private fun LocationPickupActionRow(
    item: LocationPickupItem,
    scanToLight: Boolean,
    onPickUp: (Long) -> Unit,
    onShare: () -> Unit,
    onUndoPickUp: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hasActions = when (item.state) {
        PickupItemState.Picked -> true
        PickupItemState.MarkFailed -> item.canShare
        PickupItemState.Pending -> !scanToLight
    }
    if (!hasActions) return

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (item.state) {
            PickupItemState.Picked -> {
                if (item.canShare) {
                    TextButton(
                        onClick = onShare,
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
                    ) {
                        Text(stringResource(R.string.share))
                    }
                }
                TextButton(
                    onClick = { onUndoPickUp(item.id) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.undo_picked_up))
                }
            }
            PickupItemState.MarkFailed -> {
                if (item.canShare) {
                    TextButton(
                        onClick = onShare,
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
                    ) {
                        Text(stringResource(R.string.share))
                    }
                }
            }
            PickupItemState.Pending -> {
                if (item.canShare) {
                    TextButton(
                        onClick = onShare,
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
                    ) {
                        Text(stringResource(R.string.share))
                    }
                }
                val hasCode = item.pickupMethod is PickupMethod.ShelfCode || item.pickupMethod is PickupMethod.LockerCode
                FilledTonalButton(
                    onClick = { onPickUp(item.id) },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ),
                ) {
                    Text(stringResource(if (hasCode) R.string.reveal_code else R.string.mark_picked_up))
                }
            }
        }
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun LocationPickupScreenPreview() {
    PickupTheme {
        LocationPickupScreen(
            location = "阳光小区3号楼",
            uiState = LocationPickupUiState.Content(
                location = "阳光小区3号楼",
                items = listOf(
                    LocationPickupItem(
                        id = 1,
                        location = "阳光小区3号楼",
                        phoneTail = "1234",
                        arrivedOn = LocalDate.of(2026, 12, 14),
                        carrier = "申通快递",
                        pickupMethod = PickupMethod.ShelfCode("3-2-1234"),
                        state = PickupItemState.Picked,
                        undoFailed = false,
                    ),
                    LocationPickupItem(
                        id = 2,
                        location = "阳光小区3号楼",
                        phoneTail = "5678",
                        arrivedOn = LocalDate.of(2026, 12, 13),
                        carrier = "顺丰速运",
                        pickupMethod = PickupMethod.LockerCode("80123456", lockerNumber = "7", compartment = "23"),
                        state = PickupItemState.Picked,
                        undoFailed = false,
                    ),
                    LocationPickupItem(
                        id = 3,
                        location = "阳光小区3号楼",
                        phoneTail = "1234",
                        arrivedOn = LocalDate.of(2026, 12, 14),
                        carrier = "中通快递",
                        pickupMethod = PickupMethod.ShelfCode("5-1-0891", scanToLight = true),
                        state = PickupItemState.Picked,
                        undoFailed = false,
                    ),
                ),
                shareableGroupParcels = listOf(
                    ShareableParcel("阳光小区3号楼", "1234", PickupMethod.ShelfCode("3-2-1234")),
                    ShareableParcel("阳光小区3号楼", "5678", PickupMethod.LockerCode("80123456", "7", "23")),
                ),
                canUndoAll = true,
            ),
            openCainiaoOnEnter = false,
            onBack = {},
            onPickUp = {},
            onUndoPickUp = {},
            onUndoAll = {},
            onUndoAllFailedShown = {},
            onRetryLoad = {},
        )
    }
}

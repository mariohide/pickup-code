package app.pickup.ui.pickup

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pickup.R
import app.pickup.ui.theme.PickupTheme

private const val SKELETON_LOCATION_COUNT = 3

/**
 * 首次读取清单时的骨架屏（spec §2「首次加载」）：按首页真实布局排出汇总卡片与紧凑分段地点卡片，
 * 加载完替换时列表不跳动。占位块缓慢明暗呼吸。
 */
@Composable
fun PickupListSkeleton(modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.loading)
    val alpha by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 1f,
        targetValue = 0.5f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 900), RepeatMode.Reverse),
        label = "skeleton-alpha",
    )
    Column(
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            .graphicsLayer { this.alpha = alpha }
            .clearAndSetSemantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        SummarySkeleton()
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            repeat(SKELETON_LOCATION_COUNT) { index ->
                LocationCardSkeleton(
                    shape = ListItemDefaults.segmentedShapes(index, SKELETON_LOCATION_COUNT).shape,
                )
            }
        }
    }
}

/** 汇总：待取件数与菜鸟驿站入口 */
@Composable
private fun SummarySkeleton() {
    val lineHeight = with(LocalDensity.current) {
        MaterialTheme.typography.displayLargeEmphasized.lineHeight.toDp()
    }
    PickupSummaryCard {
        val boneColor = MaterialTheme.colorScheme.surfaceContainerHighest
        Box(
            modifier = Modifier.weight(1f).heightIn(min = lineHeight),
            contentAlignment = Alignment.CenterStart,
        ) {
            Bone(width = 96.dp, height = 40.dp, color = boneColor)
        }
        Bone(width = 120.dp, height = ButtonDefaults.MinHeight, color = boneColor, pill = true)
    }
}

/** 紧凑地点卡片骨架：左两行信息 + 右侧件数占位 */
@Composable
private fun LocationCardSkeleton(shape: Shape) {
    val boneColor = MaterialTheme.colorScheme.surfaceContainerHighest
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Bone(width = 148.dp, height = 20.dp, color = boneColor)
                Bone(width = 112.dp, height = 14.dp, color = boneColor)
            }
            Bone(width = 36.dp, height = 16.dp, color = boneColor)
        }
    }
}

/** 一块占位；文字占位用小圆角，按钮占位用胶囊形 */
@Composable
private fun Bone(width: Dp, height: Dp, color: Color, pill: Boolean = false) {
    Box(
        Modifier
            .width(width)
            .height(height)
            .background(color, if (pill) CircleShape else RoundedCornerShape(6.dp)),
    )
}

@Preview
@Composable
private fun PickupListSkeletonPreview() {
    PickupTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            PickupListSkeleton()
        }
    }
}

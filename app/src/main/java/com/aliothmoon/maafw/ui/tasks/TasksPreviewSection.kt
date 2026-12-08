package com.aliothmoon.maafw.ui.tasks

// 与 material3.Surface 同名，用别名区分
import android.view.Surface as PlatformSurface
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.aliothmoon.maafw.R
import com.aliothmoon.maafw.i18n.asString
import com.aliothmoon.maafw.privileged.WatchdogState
import com.aliothmoon.maafw.runner.DisplayResolution
import com.aliothmoon.maafw.runner.PreviewTouchMarker
import com.aliothmoon.maafw.session.PreviewTouchAction
import com.aliothmoon.maafw.session.ServiceStatus
import com.aliothmoon.maafw.session.StatusTone
import com.aliothmoon.maafw.theme.MaaDesignTokens
import com.aliothmoon.maafw.theme.MaaTheme
import com.aliothmoon.maafw.ui.components.MaaCardSurface
import com.aliothmoon.maafw.ui.components.MaaPreviewSurface
import com.aliothmoon.maafw.ui.components.MaaPulsingDot
import com.aliothmoon.maafw.ui.components.MaaTouchOverlay
import com.aliothmoon.maafw.ui.components.maaClickable
import com.aliothmoon.maafw.ui.pip.LocalIsInPip
import kotlin.math.roundToInt

/**
 * 预览面做成 movableContent：在内嵌卡片与全屏宿主之间搬家时复用同一份组合状态
 *
 * 「已上报哪个 Surface」的判重状态放在 movableContent **外层**：
 * SurfaceView 搬家时必然走一轮 detach/attach，surfaceDestroyed 与 surfaceCreated 成对触发，
 * 判重状态若放在里面会跟着一起搬，拿不准新旧 Surface 的对应关系
 *
 * 闭包里读到的值必须走 rememberUpdatedState：movableContentOf 只创建一次，直接捕获会永远停在首帧
 */
@Composable
internal fun rememberMovablePreview(
    resolution: DisplayResolution,
    /** 传取值而不是值：一次滑动几十个触点，在 AppRoot 那层读会把整棵树按触摸频率重组 */
    markers: () -> List<PreviewTouchMarker>,
    fps: () -> Float?,
    surfaceEpoch: () -> Int,
    onSurfaceCreated: () -> Unit,
    onSurfaceAvailable: (PlatformSurface) -> Unit,
    onSurfaceDestroyed: () -> Unit,
): @Composable () -> Unit {
    val currentResolution by rememberUpdatedState(resolution)
    val currentMarkers by rememberUpdatedState(markers)
    val currentFps by rememberUpdatedState(fps)
    val currentSurfaceEpoch by rememberUpdatedState(surfaceEpoch)
    val currentCreated by rememberUpdatedState(onSurfaceCreated)
    val currentAvailable by rememberUpdatedState(onSurfaceAvailable)
    val currentDestroyed by rememberUpdatedState(onSurfaceDestroyed)
    var lastSentSurface by remember { mutableStateOf<PlatformSurface?>(null) }
    return remember {
        movableContentOf {
            MaaPreviewSurface(
                resolution = currentResolution,
                surfaceEpoch = currentSurfaceEpoch(),
                onSurfaceCreated = { currentCreated() },
                onSurfaceAvailable = { surface ->
                    // surfaceChanged 会重复触发，同一个 Surface 不重复跨进程上报
                    if (lastSentSurface != surface) {
                        lastSentSurface = surface
                        currentAvailable(surface)
                    }
                },
                onSurfaceDestroyed = {
                    lastSentSurface = null
                    currentDestroyed()
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                // 小窗内不画触摸轨迹：画面已缩到巴掌大，轨迹只会糊住画面（对齐 MaaMeow）
                if (!LocalIsInPip.current) {
                    MaaTouchOverlay(
                        markers = currentMarkers(),
                        resolution = currentResolution,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                currentFps()?.let { value ->
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Text(
                            text = "${value.roundToInt()} FPS",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(6.dp)
                                .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 空闲态紧凑状态胶囊：折叠占屏 30% 的灰色空预览，释放任务列表空间；随时可一键展开预览
 */
@Composable
internal fun IdlePreviewCapsule(
    serviceStatus: ServiceStatus,
    enabledTaskCount: Int,
    totalTaskCount: Int,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaaTheme.palette
    val dotColor = when (serviceStatus.tone) {
        StatusTone.Primary -> palette.success.content
        StatusTone.Warning -> palette.warning.content
        StatusTone.Error -> MaterialTheme.colorScheme.error
        StatusTone.Neutral -> palette.neutral.content
    }
    MaaCardSurface(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaaDesignTokens.Spacing.md, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaaDesignTokens.Spacing.sm),
            ) {
                MaaPulsingDot(
                    color = dotColor,
                    pulse = serviceStatus.tone == StatusTone.Primary,
                    size = 8.dp,
                )
                Text(
                    text = serviceStatus.text.asString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (totalTaskCount > 0) {
                    Text(
                        text = "· $enabledTaskCount/$totalTaskCount",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .maaClickable(onClick = onExpand)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.tasks_preview_expand),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * 虚拟屏实时预览的内嵌宿主；画面本身不进 RunnerState/RunnerEvent（docs/android-ui-contract.md §10）
 * [content] 为 null 表示项目未就绪或画面已搬去全屏，两种情况都显示占位
 */
@Composable
internal fun LivePreview(
    resolution: DisplayResolution?,
    running: Boolean,
    watchdogState: WatchdogState,
    content: (@Composable () -> Unit)?,
    onEnterFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    onCollapse: (() -> Unit)? = null,
    /** 卡片在 window 中的位置，给画中画的进入动画用 */
    onBoundsChanged: ((Rect?) -> Unit)? = null,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val aspect = resolution?.aspectRatio ?: (16f / 9f)
        val cardModifier = Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = true)
        val boundsReporting = Modifier.onGloballyPositioned {
            onBoundsChanged?.invoke(it.boundsInWindow().let { rect ->
                Rect(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
            })
        }
        if (content == null) {
            MaaCardSurface(modifier = cardModifier.then(boundsReporting)) {
                Box(Modifier.fillMaxSize()) {
                    LivePreviewIdleArt(Modifier.align(Alignment.Center))
                    if (onCollapse != null) {
                        CollapsePreviewPill(
                            onClick = onCollapse,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(MaaDesignTokens.Spacing.sm),
                        )
                    }
                }
            }
            return@Box
        }
        MaaCardSurface(
            modifier = cardModifier.then(boundsReporting)
                .maaClickable(shape = MaterialTheme.shapes.medium, onClick = onEnterFullscreen),
        ) {
            Box(Modifier.fillMaxSize()) {
                content()
                if (onCollapse != null) {
                    CollapsePreviewPill(
                        onClick = onCollapse,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(MaaDesignTokens.Spacing.sm),
                    )
                }
                WatchdogStatusBadge(
                    status = resolvePreviewBadgeStatus(watchdogState, running),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(MaaDesignTokens.Spacing.sm),
                )
            }
        }
    }
}

@Composable
private fun CollapsePreviewPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(MaaDesignTokens.CornerRadius.button))
            .background(Color.Black.copy(alpha = 0.52f))
            .maaClickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = stringResource(R.string.tasks_preview_collapse),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
        )
        Icon(
            imageVector = Icons.Outlined.ExpandLess,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(14.dp),
        )
    }
}

internal enum class PreviewBadgeStatus {
    RUNNING,
    APP_STOPPED,
    DISPLAY_DRIFT,
    READY,
    IDLE,
}

// 结合 running 消掉 2s 看门狗轮询滞后：刚开跑不等首拍即显示绿点，刚停下也不残留绿点或旧坏态
internal fun resolvePreviewBadgeStatus(state: WatchdogState, running: Boolean): PreviewBadgeStatus = when {
    !running -> if (state == WatchdogState.READY) PreviewBadgeStatus.READY else PreviewBadgeStatus.IDLE
    state == WatchdogState.APP_DIED -> PreviewBadgeStatus.APP_STOPPED
    state == WatchdogState.DISPLAY_DRIFT -> PreviewBadgeStatus.DISPLAY_DRIFT
    else -> PreviewBadgeStatus.RUNNING
}

@Composable
private fun WatchdogStatusBadge(status: PreviewBadgeStatus, modifier: Modifier = Modifier) {
    val palette = MaaTheme.palette
    val (dotColor, label) = when (status) {
        PreviewBadgeStatus.RUNNING ->
            palette.success.content to stringResource(R.string.virtual_display_task_running)
        PreviewBadgeStatus.APP_STOPPED ->
            MaterialTheme.colorScheme.error to stringResource(R.string.virtual_display_game_stopped)
        PreviewBadgeStatus.DISPLAY_DRIFT ->
            MaterialTheme.colorScheme.error to stringResource(R.string.virtual_display_app_drifted)
        PreviewBadgeStatus.READY ->
            Color(0xFF2196F3) to stringResource(R.string.virtual_display_ready)
        PreviewBadgeStatus.IDLE ->
            palette.neutral.content to stringResource(R.string.virtual_display_idle)
    }
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(MaaDesignTokens.CornerRadius.card))
            .padding(horizontal = MaaDesignTokens.Spacing.sm, vertical = MaaDesignTokens.Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MaaPulsingDot(
            color = dotColor,
            pulse = status == PreviewBadgeStatus.RUNNING,
            size = MaaDesignTokens.IconSize.dotMd,
        )
        Spacer(Modifier.width(MaaDesignTokens.Spacing.xs))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

/**
 * 全屏宿主；与内嵌卡片共用同一份 movableContent
 *
 * 必须挂在 AppRoot 顶层而不是 pager 里，否则盖不住底部 tab 栏
 * 进出时接管系统栏与屏幕方向，退出时一律还原成进来前的值
 */
@Composable
internal fun FullscreenPreview(
    resolution: DisplayResolution,
    onExit: () -> Unit,
    onTouch: (x: Int, y: Int, action: PreviewTouchAction, contact: Int) -> Unit,
    content: @Composable () -> Unit,
) {
    val activity = LocalContext.current.findActivity()

    DisposableEffect(activity) {
        val controller = activity?.window?.let {
            WindowCompat.getInsetsController(it, it.decorView)
        }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // 虚拟屏是横的，竖着看只有中间一条；退出时还原用户原本的方向设置
    DisposableEffect(activity) {
        val original = activity?.requestedOrientation
        if (activity?.resources?.configuration?.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose { if (original != null) activity.requestedOrientation = original }
    }

    BackHandler(onBack = onExit)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .previewTouchInput(resolution, onTouch),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        IconButton(
            onClick = onExit,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(MaaDesignTokens.Spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.tasks_preview_exit_fullscreen),
                tint = Color.White,
                modifier = Modifier.size(MaaDesignTokens.IconSize.md),
            )
        }
    }
}

/**
 * 逐个 pointer 上报，多指同时按下各走各的 contact
 *
 * 不走手势识别器：它们只跟一根手指，且要等 touch slop 才认，这里要的是每次位移原样透出去
 */
private fun Modifier.previewTouchInput(
    resolution: DisplayResolution,
    onTouch: (x: Int, y: Int, action: PreviewTouchAction, contact: Int) -> Unit,
): Modifier = pointerInput(resolution) {
    val slots = PreviewPointerSlots()
    try {
        awaitPointerEventScope {
            while (true) {
                for (change in awaitPointerEvent().changes) {
                    val pointerId = change.id.value
                    val down = change.changedToDownIgnoreConsumed()
                    val up = change.changedToUpIgnoreConsumed()
                    if (!down && !up && !change.positionChangedIgnoreConsumed()) continue

                    val point = viewToVirtualDisplay(change.position, size, resolution)
                    val contact = when {
                        // 黑边上的按下没有对应像素，丢掉；已按下的手指拖出画面仍要跟
                        down -> if (point.inside) slots.acquire(pointerId) else -1
                        up -> slots.release(pointerId)
                        else -> slots.indexOf(pointerId)
                    }
                    if (contact < 0) continue
                    val action = when {
                        down -> PreviewTouchAction.Down
                        up -> PreviewTouchAction.Up
                        else -> PreviewTouchAction.Move
                    }
                    slots.remember(contact, point.offset.x, point.offset.y)
                    onTouch(point.offset.x, point.offset.y, action, contact)
                    change.consume()
                }
            }
        }
    } finally {
        // 退出预览时仍按着的手指逐个抬起，不发整体 CANCEL：远端那张槽位表与 MaaFramework
        // 的注入共用，整体取消会把它正在做的手势一并丢掉
        slots.releaseHeld { contact, x, y -> onTouch(x, y, PreviewTouchAction.Up, contact) }
    }
}

/** [offset] 已钳进虚拟屏范围；[inside] 是钳之前落没落在画面上 */
internal data class DisplayPoint(val offset: IntOffset, val inside: Boolean)

/**
 * 把手指位置换算到虚拟屏坐标
 *
 * 越界钳回边缘而不是丢掉：手指拖出画面后抬起，那条 up 也得送达，否则远端以为它还按着
 */
internal fun viewToVirtualDisplay(
    view: Offset,
    viewSize: IntSize,
    resolution: DisplayResolution,
): DisplayPoint {
    val scale = minOf(
        viewSize.width / resolution.width.toFloat(),
        viewSize.height / resolution.height.toFloat(),
    )
    val offsetX = (viewSize.width - resolution.width * scale) / 2f
    val offsetY = (viewSize.height - resolution.height * scale) / 2f
    val vx = (view.x - offsetX) / scale
    val vy = (view.y - offsetY) / scale
    return DisplayPoint(
        offset = IntOffset(
            vx.toInt().coerceIn(0, resolution.width - 1),
            vy.toInt().coerceIn(0, resolution.height - 1),
        ),
        inside = vx >= 0f && vx < resolution.width && vy >= 0f && vy < resolution.height,
    )
}

/** Compose 的 LocalContext 可能是 ContextWrapper，逐层剥到 Activity */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun LivePreviewIdleArt(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MaaDesignTokens.Spacing.xs),
        ) {
            Icon(
                imageVector = Icons.Outlined.OndemandVideo,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
                    .copy(alpha = MaaDesignTokens.Alpha.disabledContent),
                modifier = Modifier.size(MaaDesignTokens.IconSize.lg),
            )
            Text(
                text = stringResource(R.string.tasks_live_preview),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
                    .copy(alpha = MaaDesignTokens.Alpha.disabledContent),
            )
        }
    }
}

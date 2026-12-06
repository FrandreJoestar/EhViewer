package com.hippo.ehviewer.ui.reader

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.LayoutDirection
import com.hippo.ehviewer.coil.SpeedGifDrawable
import kotlin.math.roundToInt

private val MAIN_HANDLER: Handler by lazy(LazyThreadSafetyMode.NONE) {
    Handler(Looper.getMainLooper())
}

/**
 * 动图模式下 GIF 倍速播放器的异步准备状态，避免解码完成前用底层原生播放器抢跑造成二次重播。
 */
internal sealed interface GifPlaybackPreparation {
    data object NotNeeded : GifPlaybackPreparation
    data object Loading : GifPlaybackPreparation
    data class Ready(val speedGif: SpeedGifDrawable?) : GifPlaybackPreparation
}

/**
 * 阅读器单页动图的播放控制决策。
 */
internal enum class AnimatedPlaybackAction {
    /** 普通阅读模式：恢复默认无限循环（从动图模式切回普通模式时生效）。 */
    RESTORE_DEFAULT_LOOP,

    /** 受控动图模式暂不播放（未落定 / 暂停 / 切后台 / GIF 准备中）：停播并保持首帧静止。 */
    HOLD_STOPPED,

    /** 受控动图模式就绪：从第 1 帧开始播放当前页动图。 */
    START_CONTROLLED,
}

/**
 * 根据播放控制权、页面激活态、运行态与 GIF 准备态决定动图执行动作。
 */
internal fun resolveAnimatedPlaybackAction(
    playbackControlled: Boolean,
    playbackActive: Boolean,
    playbackRunning: Boolean,
    gifPreparation: GifPlaybackPreparation,
): AnimatedPlaybackAction {
    if (!playbackControlled && !playbackActive) {
        return AnimatedPlaybackAction.RESTORE_DEFAULT_LOOP
    }
    if (!playbackActive || !playbackRunning) {
        return AnimatedPlaybackAction.HOLD_STOPPED
    }
    if (gifPreparation is GifPlaybackPreparation.Loading) {
        return AnimatedPlaybackAction.HOLD_STOPPED
    }
    return AnimatedPlaybackAction.START_CONTROLLED
}

/**
 * 供动图模式使用的受控 [Painter]：
 * 与 Accompanist `DrawablePainter` 不同，进入组合树时只绑定回调并保持首帧静止，
 * 绝不擅自调用 `setVisible(true, true)` 或 `Animatable.start()`，
 * 从而消除手动滑动切页期间的“未落定抢跑 + 落定重播”现象。
 */
internal class ControlledDrawablePainter(
    val drawable: Drawable,
) : Painter(), RememberObserver {
    private var drawInvalidateTick by mutableIntStateOf(0)
    private var drawableIntrinsicSize by mutableStateOf(drawable.intrinsicSize)

    private val callback: Drawable.Callback by lazy {
        object : Drawable.Callback {
            override fun invalidateDrawable(d: Drawable) {
                drawInvalidateTick++
                drawableIntrinsicSize = drawable.intrinsicSize
            }

            override fun scheduleDrawable(d: Drawable, what: Runnable, time: Long) {
                MAIN_HANDLER.postAtTime(what, time)
            }

            override fun unscheduleDrawable(d: Drawable, what: Runnable) {
                MAIN_HANDLER.removeCallbacks(what)
            }
        }
    }

    init {
        if (drawable.intrinsicWidth >= 0 && drawable.intrinsicHeight >= 0) {
            drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
        }
    }

    override fun onRemembered() {
        drawable.callback = callback
        // 仅标记可见且不传 restart=true，也不主动 start()，防止非当前页在滑入阶段偷跑。
        drawable.setVisible(true, false)
        (drawable as? Animatable)?.stop()
    }

    override fun onAbandoned() = onForgotten()

    override fun onForgotten() {
        (drawable as? Animatable)?.stop()
        drawable.setVisible(false, false)
        drawable.callback = null
    }

    override fun applyAlpha(alpha: Float): Boolean {
        drawable.alpha = (alpha * 255).roundToInt().coerceIn(0, 255)
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        drawable.colorFilter = colorFilter?.asAndroidColorFilter()
        return true
    }

    override fun applyLayoutDirection(layoutDirection: LayoutDirection): Boolean {
        return drawable.setLayoutDirection(
            when (layoutDirection) {
                LayoutDirection.Ltr -> View.LAYOUT_DIRECTION_LTR
                LayoutDirection.Rtl -> View.LAYOUT_DIRECTION_RTL
            },
        )
    }

    override val intrinsicSize: Size
        get() = drawableIntrinsicSize

    override fun DrawScope.onDraw() {
        drawIntoCanvas { canvas ->
            // 读取 tick 以在 Drawable 触发 invalidateSelf() 时驱动 Compose 重绘当前帧。
            drawInvalidateTick
            drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
            canvas.save()
            try {
                drawable.draw(canvas.nativeCanvas)
            } finally {
                canvas.restore()
            }
        }
    }
}

private val Drawable.intrinsicSize: Size
    get() = when {
        intrinsicWidth >= 0 && intrinsicHeight >= 0 -> Size(
            width = intrinsicWidth.toFloat(),
            height = intrinsicHeight.toFloat(),
        )
        else -> Size.Unspecified
    }

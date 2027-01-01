package com.RobinNotBad.BiliClient.ui.widget

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import com.RobinNotBad.BiliClient.ui.appearance.BackgroundImage
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme

/**
 * 圆屏上下边缘渐隐的统一绘制器（26.12.32）。
 *
 * 旧实现用 `Canvas.saveLayer` + `DST_OUT` 擦除整块滚动内容的透明度，再合成回屏幕：
 * 每帧多一次全屏离屏层分配与合成，在 HUAWEI WATCH 3 这类低端圆表上会把点击/按压反馈拖慢。
 * 这里改成在内容之上覆盖一层「背景色/壁纸采样色」渐变遮罩，零离屏层、零 `saveLayer`。
 *
 * - 纯色主题：取当前主题背景 [ColorScheme.BACKGROUND]；
 * - 背景图：复用 [BackgroundImage.topAverageColor] / [BackgroundImage.bottomAverageColor]
 *   （已叠加用户遮罩后的平均色），不再把壁纸整块透出来，但也没有白雾横带；
 * - 弥散光晕 / 液态玻璃且无背景图：退回主题背景色。
 */
internal object RoundFadeColors {
    /** 背景图可用时优先壁纸平均色，否则主题背景色。只在绘制时调用，内部有缓存。 */
    @JvmStatic
    fun top(): Int {
        if (ColorScheme.hasWindowBackdrop() && BackgroundImage.isEnabled()) {
            BackgroundImage.topAverageColor(ColorMode.isLight())?.let { return it }
        }
        return ColorScheme.BACKGROUND
    }

    @JvmStatic
    fun bottom(): Int {
        if (ColorScheme.hasWindowBackdrop() && BackgroundImage.isEnabled()) {
            BackgroundImage.bottomAverageColor(ColorMode.isLight())?.let { return it }
        }
        return ColorScheme.BACKGROUND
    }
}

/**
 * 负责缓存渐变 Shader 的绘制器。尺寸/渐隐高度/颜色不变时直接复用，不重建 Shader；
 * 颜色解析每 500ms 最多重查一次，避免每帧读写偏好和文件状态。
 */
internal class RoundEdgeScrim {
    private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastWidth = 0
    private var lastHeight = 0
    private var lastTopHeight = 0
    private var lastBottomHeight = 0
    private var lastTopColor = 0
    private var lastBottomColor = 0
    private var topColor = 0
    private var bottomColor = 0
    private var colorsResolved = false
    private var lastColorCheckMs = 0L

    /**
     * 在 [canvas] 上绘制上下渐变遮罩。
     *
     * @param yOffset 画布当前坐标系里内容顶边的位置（滚动容器传入 `scrollY`，独立遮罩 View 传 0）
     */
    fun draw(canvas: Canvas, width: Int, height: Int, yOffset: Float, topHeight: Int, bottomHeight: Int) {
        if (width <= 0 || height <= 0 || (topHeight <= 0 && bottomHeight <= 0)) return
        refreshColorsIfDue()
        if (width != lastWidth || height != lastHeight ||
            topHeight != lastTopHeight || bottomHeight != lastBottomHeight ||
            topColor != lastTopColor || bottomColor != lastBottomColor
        ) {
            rebuildShaders(width, height, topHeight, bottomHeight)
        }
        canvas.save()
        canvas.translate(0f, yOffset)
        if (topHeight > 0) {
            canvas.drawRect(0f, 0f, width.toFloat(), topHeight.toFloat(), topPaint)
        }
        if (bottomHeight > 0) {
            canvas.drawRect(
                0f, (height - bottomHeight).toFloat(),
                width.toFloat(), height.toFloat(), bottomPaint
            )
        }
        canvas.restore()
    }

    private fun refreshColorsIfDue() {
        val now = SystemClock.uptimeMillis()
        if (colorsResolved && now - lastColorCheckMs < COLOR_REFRESH_MS) return
        lastColorCheckMs = now
        colorsResolved = true
        val top = RoundFadeColors.top()
        val bottom = RoundFadeColors.bottom()
        if (top != topColor || bottom != bottomColor) {
            topColor = top
            bottomColor = bottom
        }
    }

    private fun rebuildShaders(width: Int, height: Int, topHeight: Int, bottomHeight: Int) {
        lastWidth = width
        lastHeight = height
        lastTopHeight = topHeight
        lastBottomHeight = bottomHeight
        lastTopColor = topColor
        lastBottomColor = bottomColor
        if (topHeight > 0) {
            topPaint.shader = LinearGradient(
                0f, 0f, 0f, topHeight.toFloat(),
                intArrayOf(
                    withAlpha(topColor, 0xEB),
                    withAlpha(topColor, 0x8F),
                    withAlpha(topColor, 0x00)
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        if (bottomHeight > 0) {
            bottomPaint.shader = LinearGradient(
                0f, (height - bottomHeight).toFloat(), 0f, height.toFloat(),
                intArrayOf(
                    withAlpha(bottomColor, 0x00),
                    withAlpha(bottomColor, 0x5C)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    private companion object {
        const val COLOR_REFRESH_MS = 500L
    }
}

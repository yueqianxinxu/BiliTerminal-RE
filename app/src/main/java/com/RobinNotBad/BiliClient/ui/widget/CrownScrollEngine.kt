package com.RobinNotBad.BiliClient.ui.widget

import android.view.View
import java.lang.ref.WeakReference

/**
 * 表冠滚动的**执行层**：把归一化后的像素量交给 [CrownAccumulator] / [CrownSmoother]，
 * 并按输入形态选择「即时滚动」还是「逐帧平滑」。
 *
 * 为什么从 [RotaryEncoderSupport] 里抽出来：原先三处入口各自 `roundToInt` + `smoothScrollBy`，
 * 小数像素每格被吞、`smoothScrollBy` 又被下一格打断（文档里的「一格一卡」）。抽成共享执行器后：
 * - 连续小数流：亚像素累积 → `scrollBy` 即时滚动，跟手、不重启动画；
 * - 离散整格表圈：首帧先走 50%，剩余按 50% 逐帧追赶，总位移守恒；
 * - 上下文（作用域/目标/方向/灵敏度）任一变化：累积与平滑余量自动清零。
 *
 * 只保留一个活动会话（同一窗口同一时刻只有一个表冠消费者）；生命周期清理统一走 [reset]。
 * 对目标的引用只在活动会话期间保留，并通过 `OnAttachStateChangeListener` 在目标 detach 时
 * 立即清理；排队中的帧用弱引用记录宿主，避免静态单例长期持有已销毁的页面视图。
 */
internal object CrownScrollEngine {

    private val accumulator = CrownAccumulator()
    private val smoother = CrownSmoother()
    private var posted = false
    private var postView: WeakReference<View>? = null
    private var attachedView: WeakReference<View>? = null

    private val detachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}

        override fun onViewDetachedFromWindow(v: View) {
            if (attachedView?.get() === v) reset()
        }
    }

    private val frame = Runnable {
        posted = false
        postView = null
        try {
            val target = smoother.target() as? View
            if (target == null || !target.isAttachedToWindow) {
                reset()
                return@Runnable
            }
            stepSmooth(target)
            if (smoother.hasPending()) scheduleFrame() else stopSmoothing()
        } catch (t: Throwable) {
            reset()
            throw t
        }
    }

    /**
     * 消费一次小数像素量。
     *
     * @param scope 作用域标识（页面根/窗口根），与 target/percent/direction 一起构成归属四元组
     * @param target 实际滚动容器
     * @param percent 当前灵敏度档位（整数百分比）
     * @param deltaPx 未取整的像素量（`-axis × factor × scale × sensitivity`）
     * @param discrete 是否走逐帧平滑（仅真实设备 + ROTARY 源 + 离散整格）
     * @return 本次事件折算出的整数像素；0 表示仍在累积、不该滚动任何东西
     */
    fun scroll(
        scope: Any?,
        target: View,
        percent: Int,
        deltaPx: Float,
        discrete: Boolean
    ): Int {
        if (!target.isAttachedToWindow) {
            reset()
            return 0
        }
        trackTarget(target)
        try {
            val dy = accumulator.take(scope, target, percent, deltaPx)
            if (dy == 0) return 0
            if (discrete) {
                startSmooth(scope, target, percent, dy)
            } else {
                // 新事件不是离散整格：先停掉旧目标的平滑余量，避免与即时滚动叠在一起
                stopSmoothing()
                RotaryEncoderSupport.scrollImmediately(target, dy)
            }
            return dy
        } catch (t: Throwable) {
            reset()
            throw t
        }
    }

    private fun startSmooth(scope: Any?, target: View, percent: Int, dy: Int) {
        // 切换到新目标时，旧目标排队中的帧必须先撤掉；否则旧帧会在新目标首帧前多推进一步
        ensureFrameTarget(target)
        if (!smoother.add(scope, target, percent, dy)) {
            stopSmoothing()
            return
        }
        // 事件当帧立即走一步（零延迟跟手），不要等到下一帧才开始
        stepSmooth(target)
        if (smoother.hasPending()) scheduleFrame() else stopSmoothing()
    }

    private fun stepSmooth(target: View) {
        val direction = smoother.direction()
        if (direction == 0 || !RotaryEncoderSupport.canScrollDirection(target, direction)) {
            stopSmoothing()
            return
        }
        val step = smoother.nextStep()
        if (step == 0) {
            stopSmoothing()
            return
        }
        if (!RotaryEncoderSupport.scrollImmediately(target, step)) {
            // 目标已到边界或不可滚：丢弃余量并撤掉已排队的帧
            stopSmoothing()
            return
        }
        smoother.consume(step)
    }

    private fun scheduleFrame() {
        if (posted) return
        val target = smoother.target() as? View ?: return
        if (!target.isAttachedToWindow) return
        posted = true
        postView = WeakReference(target)
        target.postOnAnimation(frame)
    }

    /** 当前排队的帧如果挂在别的目标上，先摘掉它，避免旧帧提前推进新目标的平滑。 */
    private fun ensureFrameTarget(target: View) {
        val pendingTarget = postView?.get()
        if (posted && pendingTarget === target) return
        if (posted || pendingTarget != null) cancelFrame()
    }

    private fun cancelFrame() {
        postView?.get()?.removeCallbacks(frame)
        postView = null
        posted = false
    }

    private fun trackTarget(target: View) {
        val current = attachedView?.get()
        if (current === target) return
        current?.removeOnAttachStateChangeListener(detachListener)
        target.addOnAttachStateChangeListener(detachListener)
        attachedView = WeakReference(target)
    }

    /** 停止逐帧平滑并丢弃余量；不碰累积器。 */
    fun stopSmoothing() {
        cancelFrame()
        smoother.reset()
    }

    /** 上下文变化/生命周期清理：累积与平滑余量一起丢弃。 */
    fun reset() {
        accumulator.reset()
        stopSmoothing()
        attachedView?.get()?.removeOnAttachStateChangeListener(detachListener)
        attachedView = null
    }
}

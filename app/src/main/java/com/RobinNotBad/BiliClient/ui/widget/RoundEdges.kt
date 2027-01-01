package com.RobinNotBad.BiliClient.ui.widget

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.RoundListEffectMath

/** 圆屏滚动宿主：上下渐隐由 [RoundEdges] 在 `dispatchDraw` 末尾叠加背景色渐变遮罩。 */
internal interface RoundEdgeHost {
    var roundEdges: RoundEdges?
}

open class RoundScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.scrollViewStyle
) : ScrollView(context, attrs, defStyleAttr), RoundEdgeHost {
    override var roundEdges: RoundEdges? = null

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        roundEdges?.drawScrim(this, canvas)
    }
}

open class RoundRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.recyclerview.R.attr.recyclerViewStyle
) : RecyclerView(context, attrs, defStyleAttr), RoundEdgeHost {
    override var roundEdges: RoundEdges? = null

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        roundEdges?.drawScrim(this, canvas)
    }
}

/**
 * 圆屏滚动容器的视口扩展与上下渐隐。
 *
 * 渐隐不再使用 `Canvas.saveLayer` + `DST_OUT`：遮罩直接画在滚动内容之上，颜色取主题背景
 * 或背景图上下采样色（见 [RoundEdgeScrim]），零离屏层开销；滚动容器也不需要覆写 `draw()`
 * 强制把自身背景纳入合成。
 */
class RoundEdges internal constructor(view: View, private val listEffect: Boolean) {
    private val scrim = if (listEffect) RoundEdgeScrim() else null
    private val viewport = RoundChoiceListOverlay.Viewport(view.paddingTop, view.paddingBottom)
    private var fullPage = false
    private var topFade = 0
    private var bottomFade = 0
    private var lockedNoExpand = false
    internal var hasArcScrollbar = false
        private set

    internal fun drawScrim(view: ViewGroup, canvas: Canvas) {
        val scrim = scrim ?: return
        val top: Int
        val bottom: Int
        if (!fullPage) {
            // 固定页签和弹层只在还能滚动的一侧渐隐，首末项仍能完整露出。
            val length = minOf(view.height / 8, (16f * view.resources.displayMetrics.density + .5f).toInt())
            top = if (view.canScrollVertically(-1)) length else 0
            bottom = if (view.canScrollVertically(1)) length else 0
        } else {
            top = topFade
            bottom = bottomFade
        }
        if (top == 0 && bottom == 0) return
        // 滚动容器的 dispatchDraw 画布原点在滚动内容坐标：可见区域顶部在 scrollY。
        scrim.draw(canvas, view.width, view.height, view.scrollY.toFloat(), top, bottom)
    }

    internal fun sync(activity: Activity, view: ViewGroup) {
        var host: View = view
        var swipe: SwipeRefreshLayout? = null
        var offset = 0
        while (true) {
            val parent = host.parent as? ViewGroup ?: return
            if (parent is RelativeLayout) {
                val below = (host.layoutParams as? RelativeLayout.LayoutParams)?.rules?.get(RelativeLayout.BELOW) ?: 0
                if (RoundChoiceListOverlay.isPromoted(host) || below == R.id.top ||
                    (below != 0 && parent.findViewById<View>(R.id.top)?.parent === parent)) break
            }
            if (parent is SwipeRefreshLayout) swipe = parent
            offset += host.top
            host = parent
        }
        val root = host.parent as RelativeLayout
        val top = root.findViewById<View>(R.id.top) ?: return
        if (top.parent !== root || top.height <= 0 || view.height <= 0) return
        // 只扩展整页滚动宿主。固定筛选栏、浮层和混合内容的翻页器不能跟着上移。
        val lp = host.layoutParams as RelativeLayout.LayoutParams
        val pager = host is SafeViewPager && host.roundScrollingPages
        val listColumn = host is LinearLayout && swipe != null
        if (host !== view && host !== swipe && !pager && !listColumn) return
        // 固定页签、相册工具条等仍占用上方空间，只把下端延伸到可用边缘。
        val anchored = lp.rules[RelativeLayout.BELOW] == R.id.top || RoundChoiceListOverlay.isPromoted(host)
        if ((listColumn && offset > 0) || RoundChoiceListOverlay.hasFloatingTopOverlay(view)) lockedNoExpand = true
        // 渐隐关闭或存在顶部筛选条时保留顶栏下方约束，避免滚动文字叠印或自动收放时震荡跳变。
        val expand = RoundListEffectMath.shouldExpandBehindTitle(
            listEffect = listEffect,
            anchored = anchored,
            topMargin = lp.topMargin,
            isPager = pager,
            offset = offset,
            lockedNoExpand = lockedNoExpand
        )
        RoundChoiceListOverlay.promoteToFullBleed(host, expand)
        if (expand) {
            if (root.indexOfChild(top) < root.indexOfChild(host)) top.bringToFront()
            RoundChoiceListOverlay.styleScrollingTopbar(activity, top)
        }
        val spec = viewport.sync(activity, root, top, view, swipe, horizontalInsetRatio = null, behindTitle = expand)
        // API 19 没有 ViewGroup.getClipToPadding，RecyclerView 自带兼容实现。
        val clips = when {
            view is RecyclerView -> view.clipToPadding
            Build.VERSION.SDK_INT >= 21 -> view.clipToPadding
            else -> !fullPage
        }
        if (clips) view.clipToPadding = false
        fullPage = expand
        topFade = spec.topFade
        bottomFade = spec.bottomFade
        RoundChoiceListOverlay.syncRoundEdgeScrollbar(activity, view, root)
        hasArcScrollbar = true
    }
}

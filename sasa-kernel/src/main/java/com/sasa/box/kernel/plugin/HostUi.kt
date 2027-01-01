package com.sasa.box.kernel.plugin

import android.content.Context
import android.view.View
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource

/**
 * 可选的主插件 UI 扩展。
 *
 * 第一层热插拔只要求 HOST 提供 ContentSource，由宿主的通用消费层渲染；
 * 当插件需要自己的界面（登录页、自定义播放器、特殊设置等）时，
 * 实现这个接口返回原生 Android View，宿主会在底部导航追加对应页面。
 *
 * 采用原生 View 而不是 Compose 是因为：
 * - 动态 DEX 插件不需要与宿主的 Compose 编译器/运行时保持 ABI 一致
 * - 插件可以用 framework 控件或 WebView 等原生能力
 * - 宿主通过 AndroidView 嵌入即可，卸载插件时随页面一起销毁
 */
interface HostUiProvider {
    /** 宿主会为每个 screen 追加一个底部导航入口 */
    fun customScreens(): List<HostCustomScreen>
}

/**
 * 可选：HOST 提供整个 Dock 页 UI。
 *
 * 返回非空原生 View 时，宿主用它整页替换默认骨架（发现/搜索/源/设置四 Tab + 底栏），
 * 该 HOST 的底部导航隐藏、子 Tab 状态停用；返回 null 或抛异常时回退宿主默认骨架。
 * 顶栏始终由宿主统一持有（导航一致性、切页手势、导入入口不被插件覆盖）。
 *
 * 手势约定：插件内部若有横向滚动组件（HorizontalScrollView / ViewPager2 / RecyclerView），
 * 需要自行消费横向触摸（或在横向拖拽开始时调用 `requestDisallowInterceptTouchEvent(true)`），
 * 避免与宿主顶层横向翻页手势冲突。
 *
 * 导航与源管理：自定义 Dock 整页接管后不再显示宿主默认四 Tab，插件需自管发现/搜索/设置等导航；
 * 源管理由宿主「插件控制台 → 该 HOST 的源管理入口」兜底，始终可达。
 * 资源释放：若 View 持有 WebView / 播放器等需要主动释放的资源，实现
 * [HostDockViewLifecycle.onRelease]，宿主从组合树移除该页时会回调。
 */
interface HostDockProvider {
    fun createDockView(context: Context, pluginContext: PluginContext): View?
}

/**
 * 可选生命周期契约：宿主在销毁插件提供的自定义 Dock / 自定义页面 View 时调用。
 *
 * 插件应在此释放 WebView、播放器、协程/线程池等资源。实现是可选的，
 * 不实现也不会报错；宿主仅负责调用，不感知插件内部资源类型。
 */
interface HostDockViewLifecycle {
    fun onRelease()
}

/**
 * 可选：主插件自定义内容消费界面（如漫画插件内置的阅读器）。
 *
 * 宿主在打开某个源的内容时，先询问该源所属 HOST 是否提供自定义 View：
 * - 返回非空 View：宿主全屏嵌入该 View，由插件自行处理章节切换、加载、缩放等
 * - 返回 null 或抛异常：宿主回退到通用 [ContentViewer]（图片列表 / 文本 / 播放器 / WebView）
 *
 * 与 [HostUiProvider] 一样只暴露原生 View，不把 Compose 类型写进插件契约。
 */
interface HostContentViewProvider {
    fun createContentView(
        context: Context,
        request: HostContentViewRequest,
        callbacks: HostContentViewCallbacks,
    ): View?
}

data class HostContentViewRequest(
    val source: ContentSource,
    val item: MediaItem,
    val chapters: List<Chapter>,
    val initialIndex: Int,
)

interface HostContentViewCallbacks {
    fun onDismiss()

    /**
     * 可选：阅读器上报章节阅读进度（page 从 0 开始，total 为总页数）。
     * 旧插件不会调用它，保持默认空实现即可；新插件调用后宿主可持久化书架/历史/进度。
     */
    fun onProgress(chapterId: String, page: Int, total: Int) {}
}

/**
 * 一个自定义原生页面。
 *
 * @property id 在所属 HOST 内唯一
 * @property title 底部导航展示名
 * @property createView 由宿主在进入页面时调用；Context 是当前 Activity Context
 */
data class HostCustomScreen(
    val id: String,
    val title: String,
    val createView: (Context, PluginContext) -> View,
)

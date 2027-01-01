package com.sasa.box.kernel.plugin

import android.content.Context
import android.view.View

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

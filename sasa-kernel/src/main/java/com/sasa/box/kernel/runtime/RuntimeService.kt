package com.sasa.box.kernel.runtime

/**
 * 内置运行时服务。
 *
 * 与插件树不同：运行时服务在**编译期**打进宿主 APK，随进程生命周期存在，
 * 不参与插件的安装 / 卸载 / 启停，也不占用插件 id。
 *
 * 典型例子：Chaquopy 提供的 CPython 运行时。
 * 宿主只负责注册和暴露，插件通过 [com.sasa.box.kernel.plugin.PluginContext.runtime]
 * 或构造器注入使用运行时能力；没有该运行时也不影响其他 HOST 插件工作。
 */
interface RuntimeService {
    /** 运行时唯一 id，如 "python" */
    val id: String

    /** 展示名，如 "Python 运行时" */
    val name: String

    /** 运行时版本，如 "Chaquopy 17.1 / CPython 3.11" */
    val version: String

    /** 说明文字，便于控制台展示 */
    val description: String? get() = null

    /** 是否为宿主编译期内置；运行时服务目前一律为 true，字段留给未来可下载运行时 */
    val builtin: Boolean get() = true

    /** 进程结束或宿主释放时调用 */
    fun close() {}
}

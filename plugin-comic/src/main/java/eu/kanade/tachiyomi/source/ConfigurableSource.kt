package eu.kanade.tachiyomi.source

/**
 * Mihon 可配置源标记接口。
 *
 * 真实扩展会 `implements ConfigurableSource`，缺少这个类型会在加载源类时失败。
 * 宿主暂未提供源设置页，因此这里只保留类型供类加载；偏好设置 UI 后续再接入。
 */
interface ConfigurableSource : Source

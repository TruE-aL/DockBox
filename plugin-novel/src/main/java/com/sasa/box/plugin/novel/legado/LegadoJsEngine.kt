package com.sasa.box.plugin.novel.legado

import com.google.gson.JsonParser
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.ConsString
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.NativeJavaClass
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import org.mozilla.javascript.Wrapper
import org.mozilla.javascript.WrapFactory

/**
 * Rhino JS 运行时，对齐 Legado 的脚本能力与基本安全限制。
 * 每个书源一个引擎实例，内部串行执行脚本，避免共享 scope 并发写。
 */
class LegadoJsEngine(private val runtime: LegadoSourceRuntime) {
    private val lock = Any()
    private var topScope: ScriptableObject? = null
    private var baseScope: NativeObject? = null
    private var jsLibLoaded = false

    fun eval(jsStr: String, bindings: Map<String, Any?>): Any? = synchronized(lock) {
        val cx = enterContext()
        val previousDeadline = LegadoJsDeadline.current.get()
        LegadoJsDeadline.current.set(System.nanoTime() + JS_TIMEOUT_NANOS)
        try {
            val top = ensureTopScope(cx)
            val base = ensureBaseScope(cx, top)
            val scope = NativeObject()
            scope.prototype = base
            scope.parentScope = top
            val converted = HashMap<String, Any?>()
            for ((key, value) in bindings) {
                converted[key] = Context.javaToJS(value, top)
            }
            for ((key, value) in converted) {
                ScriptableObject.putProperty(scope, key, value)
                // 书源 jsLib 中定义的函数也需看到 result/src/java 等绑定
                ScriptableObject.putProperty(base, key, value)
            }
            val result = cx.evaluateString(scope, jsStr, "legado", 1, null)
            unwrap(result)
        } catch (e: Throwable) {
            runtime.log("Legado JS 执行失败: ${e.message ?: e.javaClass.simpleName}")
            null
        } finally {
            if (previousDeadline == null) {
                LegadoJsDeadline.current.remove()
            } else {
                LegadoJsDeadline.current.set(previousDeadline)
            }
            Context.exit()
        }
    }

    private fun enterContext(): Context {
        installGlobalFactory()
        val cx = Context.enter()
        runCatching {
            cx.languageVersion = Context.VERSION_ES6
            cx.optimizationLevel = -1
            cx.setInterpretedMode(true)
            cx.maximumInterpreterStackDepth = 1000
            cx.instructionObserverThreshold = 10000
            cx.setClassShutter(LegadoClassShutter)
            cx.wrapFactory = LegadoWrapFactory
        }
        return cx
    }

    private fun ensureTopScope(cx: Context): ScriptableObject {
        topScope?.let { return it }
        val top = cx.initStandardObjects()
        topScope = top
        return top
    }

    private fun ensureBaseScope(cx: Context, top: ScriptableObject): NativeObject {
        baseScope?.let {
            if (!jsLibLoaded) loadJsLib(cx, it, top)
            return it
        }
        val base = NativeObject()
        base.prototype = top
        base.parentScope = top
        baseScope = base
        cx.evaluateString(base, HELPERS_JS, "legado-helpers", 1, null)
        loadJsLib(cx, base, top)
        return base
    }

    private fun loadJsLib(cx: Context, base: NativeObject, top: ScriptableObject) {
        if (jsLibLoaded) return
        jsLibLoaded = true
        val raw = runtime.source.jsLib?.trim().orEmpty()
        if (raw.isEmpty()) return
        runCatching {
            if (raw.startsWith("{") && raw.endsWith("}")) {
                val obj = JsonParser.parseString(raw).asJsonObject
                for ((key, value) in obj.entrySet()) {
                    if (!value.isJsonPrimitive) continue
                    val v = value.asString
                    val code = if (v.trim().startsWith("http://") || v.trim().startsWith("https://")) {
                        runtime.fetchJsLib(v)
                    } else {
                        v
                    }
                    if (code.isNotBlank()) {
                        try {
                            cx.evaluateString(base, code, "jsLib:$key", 1, null)
                        } catch (e: Throwable) {
                            runtime.log("jsLib[$key] 执行失败: ${e.message}")
                        }
                    }
                }
            } else {
                cx.evaluateString(base, raw, "jsLib", 1, null)
            }
        }.onFailure { runtime.log("jsLib 加载失败: ${it.message}") }
    }

    private fun unwrap(value: Any?): Any? {
        var result = value
        if (result is Wrapper) result = result.unwrap()
        if (result is ConsString) result = result.toString()
        if (result is Undefined) result = null
        return result
    }

    companion object {
        /** 单次 JS 求值的最长时间，防止死循环卡住书源线程 */
        private const val JS_TIMEOUT_NANOS = 8_000_000_000L

        private const val HELPERS_JS = """
            function get(key) { return java.get(key); }
            function put(key, value) { return java.put(key, value); }
        """

        @Volatile
        private var factoryInstalled = false

        private fun installGlobalFactory() {
            if (factoryInstalled) return
            synchronized(this) {
                if (factoryInstalled) return
                runCatching { ContextFactory.initGlobal(LegadoContextFactory) }
                factoryInstalled = true
            }
        }
    }
}

/** 书源脚本允许接触的插件内部类；其余 com.sasa.box.* 一律不暴露。 */
private val LEGADO_JS_ALLOWED_INTERNAL_CLASSES = setOf(
    "com.sasa.box.plugin.novel.legado.LegadoJsApi",
    "com.sasa.box.plugin.novel.legado.LegadoJsResponse",
    "com.sasa.box.plugin.novel.legado.LegadoCookieApi",
    "com.sasa.box.plugin.novel.legado.LegadoCacheApi",
    "com.sasa.box.plugin.novel.legado.LegadoInfoMap",
    "com.sasa.box.plugin.novel.legado.LegadoAnalyzeRule",
    "com.sasa.box.plugin.novel.legado.LegadoBookSource",
    "com.sasa.box.plugin.novel.legado.LegadoBook",
    "com.sasa.box.plugin.novel.legado.LegadoChapter",
    "com.sasa.box.plugin.novel.legado.LegadoRuleData",
    "com.sasa.box.plugin.novel.legado.LegadoRuleDataImpl",
    "com.sasa.box.plugin.novel.legado.LegadoJsUrl",
    "com.sasa.box.plugin.novel.legado.LegadoSymmetricCrypto",
    "com.sasa.box.plugin.novel.legado.LegadoAsymmetricCrypto",
    "com.sasa.box.plugin.novel.legado.LegadoSign",
    "com.sasa.box.plugin.novel.legado.LegadoSearchRule",
    "com.sasa.box.plugin.novel.legado.LegadoExploreRule",
    "com.sasa.box.plugin.novel.legado.LegadoBookInfoRule",
    "com.sasa.box.plugin.novel.legado.LegadoTocRule",
    "com.sasa.box.plugin.novel.legado.LegadoContentRule",
    "com.sasa.box.plugin.novel.legado.LegadoExploreKind",
)

private object LegadoClassShutter : ClassShutter {
    private val blockedPrefixes = listOf(
        "java.lang.ClassLoader",
        "java.lang.Runtime",
        "java.lang.Process",
        "java.lang.Thread",
        "java.lang.ThreadGroup",
        "java.lang.reflect",
        "java.lang.invoke",
        "java.io.File",
        "java.io.FileDescriptor",
        "java.io.FileInputStream",
        "java.io.FileOutputStream",
        "java.io.FileReader",
        "java.io.FileWriter",
        "java.io.PrintStream",
        "java.io.RandomAccessFile",
        "java.io.ObjectInputStream",
        "java.io.ObjectOutputStream",
        "java.nio.file",
        "java.security.AccessController",
        "java.net.URLClassLoader",
        "java.util.ServiceLoader",
        "sun.",
        "com.sun.",
        "jdk.internal.",
        "dalvik.",
        "android.",
        "org.mozilla.",
        "okhttp3.",
        "okio.",
        "com.sasa.box.",
    )
    private val blockedExact = setOf("java.lang.Class")

    override fun visibleToScripts(fullClassName: String): Boolean {
        if (fullClassName in LEGADO_JS_ALLOWED_INTERNAL_CLASSES) return true
        if (fullClassName in blockedExact) return false
        if (fullClassName.startsWith("com.sasa.box.")) return false
        return blockedPrefixes.none { fullClassName == it || fullClassName.startsWith(it) }
    }
}

private object LegadoWrapFactory : WrapFactory() {
    private fun visibleObject(obj: Any?): Boolean {
        if (obj == null) return true
        val clazz = obj.javaClass
        if (clazz.isArray) {
            val component = clazz.componentType
            return component == null || LegadoObjectVisibility.visible(component.name)
        }
        return LegadoObjectVisibility.visible(clazz.name)
    }

    override fun wrapAsJavaObject(
        cx: Context?,
        scope: Scriptable?,
        javaObject: Any?,
        staticType: Class<*>?,
    ): Scriptable? {
        if (!visibleObject(javaObject)) {
            throw SecurityException("禁止访问对象: ${javaObject?.javaClass?.name}")
        }
        return super.wrapAsJavaObject(cx, scope, javaObject, staticType)
    }

    override fun wrapJavaClass(cx: Context?, scope: Scriptable?, javaClass: Class<*>?): Scriptable {
        if (javaClass == null) return super.wrapJavaClass(cx, scope, null)
        if (!LegadoObjectVisibility.visible(javaClass.name)) {
            throw SecurityException("禁止访问类: ${javaClass.name}")
        }
        if (javaClass == System::class.java) {
            return ProtectedNativeJavaClass(
                scope!!,
                javaClass,
                setOf(
                    "exit",
                    "load",
                    "loadLibrary",
                    "setSecurityManager",
                    "setProperties",
                    "setIn",
                    "setOut",
                    "setErr",
                ),
            )
        }
        return super.wrapJavaClass(cx, scope, javaClass)
    }
}

private object LegadoObjectVisibility {
    private val blockedPrefixes = listOf(
        "java.lang.ClassLoader",
        "java.lang.Runtime",
        "java.lang.Process",
        "java.lang.Thread",
        "java.lang.ThreadGroup",
        "java.lang.reflect",
        "java.lang.invoke",
        "java.io.File",
        "java.io.FileDescriptor",
        "java.io.FileInputStream",
        "java.io.FileOutputStream",
        "java.io.FileReader",
        "java.io.FileWriter",
        "java.io.PrintStream",
        "java.io.RandomAccessFile",
        "java.io.ObjectInputStream",
        "java.io.ObjectOutputStream",
        "java.nio.file",
        "java.security.AccessController",
        "java.net.URLClassLoader",
        "java.util.ServiceLoader",
        "sun.",
        "com.sun.",
        "jdk.internal.",
        "dalvik.",
        "android.",
        "org.mozilla.",
        "okhttp3.",
        "okio.",
    )

    fun visible(className: String): Boolean {
        if (className in LEGADO_JS_ALLOWED_INTERNAL_CLASSES) return true
        if (className == "java.lang.Class") return false
        if (className.startsWith("com.sasa.box.")) return false
        return blockedPrefixes.none { className == it || className.startsWith(it) }
    }
}

private class ProtectedNativeJavaClass(
    scope: Scriptable,
    javaClass: Class<*>,
    private val protectedName: Set<String> = emptySet(),
) : NativeJavaClass(scope, javaClass) {
    override fun has(name: String?, start: Scriptable?): Boolean {
        if (name != null && protectedName.contains(name)) return false
        return super.has(name, start)
    }

    override fun get(name: String?, start: Scriptable?): Any? {
        if (name != null && protectedName.contains(name)) return NOT_FOUND
        return super.get(name, start)
    }

    override fun put(name: String?, start: Scriptable?, value: Any?) {
        if (name != null && protectedName.contains(name)) return
        super.put(name, start, value)
    }
}

private object LegadoContextFactory : ContextFactory() {
    override fun makeContext(): Context {
        val cx = super.makeContext()
        cx.languageVersion = Context.VERSION_ES6
        cx.optimizationLevel = -1
        cx.setInterpretedMode(true)
        cx.maximumInterpreterStackDepth = 1000
        cx.instructionObserverThreshold = 10000
        cx.setClassShutter(LegadoClassShutter)
        cx.wrapFactory = LegadoWrapFactory
        return cx
    }

    override fun hasFeature(cx: Context?, featureIndex: Int): Boolean {
        return if (featureIndex == Context.FEATURE_ENABLE_JAVA_MAP_ACCESS) {
            true
        } else {
            super.hasFeature(cx, featureIndex)
        }
    }

    override fun observeInstructionCount(cx: Context?, instructionCount: Int) {
        val deadline = LegadoJsDeadline.current.get() ?: return
        if (System.nanoTime() > deadline) {
            throw Error("Legado JS 执行超时")
        }
    }
}

private object LegadoJsDeadline {
    val current = ThreadLocal<Long>()
}

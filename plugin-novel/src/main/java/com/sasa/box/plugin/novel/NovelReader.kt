package com.sasa.box.plugin.novel

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.text.Html
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.plugin.HostContentViewCallbacks
import com.sasa.box.kernel.plugin.HostContentViewRequest
import com.sasa.box.kernel.plugin.PluginContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val KEY_FONT_SIZE = "host.novel.reader_font_sp"
private const val KEY_THEME = "host.novel.reader_theme"

private val SCRIPT_STYLE = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")

private enum class NovelTheme(
    val id: String,
    val label: String,
    val background: Int,
    val foreground: Int,
    val bar: Int,
    val barForeground: Int,
) {
    WHITE("white", "白色", 0xFFFFFFFF.toInt(), 0xFF1A1A1A.toInt(), 0xFFF4F4F4.toInt(), 0xFF333333.toInt()),
    PAPER("paper", "纸张", 0xFFF5EFE0.toInt(), 0xFF2B2A26.toInt(), 0xFFEAE1CE.toInt(), 0xFF4A4438.toInt()),
    GREEN("green", "护眼", 0xFFD7E8D0.toInt(), 0xFF223022.toInt(), 0xFFC5D9BD.toInt(), 0xFF354A35.toInt()),
    DARK("dark", "夜间", 0xFF121212.toInt(), 0xFFCCCCCC.toInt(), 0xFF1E1E1E.toInt(), 0xFFB0B0B0.toInt());

    companion object {
        fun fromId(id: String?): NovelTheme = entries.firstOrNull { it.id == id } ?: PAPER
    }
}

/**
 * 小说插件自带阅读器。
 *
 * 通过 [com.sasa.box.kernel.plugin.HostContentViewProvider] 交给宿主全屏嵌入，
 * 不依赖宿主的通用文本查看器；宿主未发现此插件时仍会回退到通用 TextViewer。
 *
 * 当前能力：章节切换 / 目录跳转 / HTML 正文渲染 / 字号与主题设置 / 滚动进度 /
 * 章节内存缓存与相邻章节预取。设置持久化在插件配置中，卸载插件时一并清理。
 */
internal class NovelReaderView(
    context: Context,
    private val request: HostContentViewRequest,
    private val callbacks: HostContentViewCallbacks,
    private val pluginContext: PluginContext?,
) : FrameLayout(context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cache = object : LinkedHashMap<String, ContentPayload.Text>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ContentPayload.Text>?): Boolean =
            size > 12
    }
    private val positions = HashMap<String, Int>()
    private val prefetching = HashSet<String>()

    private var currentIndex = request.initialIndex.coerceIn(
        0,
        (request.chapters.size - 1).coerceAtLeast(0),
    )
    private var contentReady = false
    private var loadJob: Job? = null
    private var fontSp = (pluginContext?.config(KEY_FONT_SIZE)?.toFloatOrNull() ?: 18f)
        .coerceIn(14f, 30f)
    private var theme = NovelTheme.fromId(pluginContext?.config(KEY_THEME))

    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }
    private val topBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(4), dp(4), dp(4))
    }
    private val bottomBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(2), dp(4), dp(2))
    }
    private val titleView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val subtitleView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val backButton = createBarButton("返回")
    private val tocButton = createBarButton("目录")
    private val prevButton = createBarButton("上一章")
    private val nextButton = createBarButton("下一章")
    private val settingsButton = createBarButton("Aa")
    private val progressView = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val scrollView = ScrollView(context).apply {
        isFillViewport = true
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f,
        )
        setOnScrollChangeListener { _, _, scrollY, _, _ ->
            if (contentReady) currentChapter()?.let { positions[it.id] = scrollY }
            updateProgress()
        }
    }
    private val contentView = TextView(context).apply {
        setPadding(dp(22), dp(20), dp(22), dp(40))
        setLineSpacing(0f, 1.6f)
        linksClickable = true
        movementMethod = LinkMovementMethod.getInstance()
    }

    init {
        setBackgroundColor(theme.background)
        buildLayout()
        backButton.setOnClickListener { callbacks.onDismiss() }
        tocButton.setOnClickListener { showChapterList() }
        prevButton.setOnClickListener { switchChapter(currentIndex - 1) }
        nextButton.setOnClickListener { switchChapter(currentIndex + 1) }
        settingsButton.setOnClickListener { showSettings() }
        applyTheme()
        applyFontSize(persist = false)
        loadChapter()
    }

    @Suppress("DEPRECATION")
    private fun buildLayout() {
        val titles = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        titles.addView(titleView)
        titles.addView(subtitleView)
        topBar.addView(backButton)
        topBar.addView(titles, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        topBar.addView(tocButton)
        root.addView(topBar)

        scrollView.addView(
            contentView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(scrollView)

        bottomBar.addView(prevButton)
        bottomBar.addView(progressView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bottomBar.addView(nextButton)
        bottomBar.addView(settingsButton)
        root.addView(bottomBar)
        addView(root)

        setOnApplyWindowInsetsListener { _, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                top = bars.top
                bottom = bars.bottom
            } else {
                top = insets.systemWindowInsetTop
                bottom = insets.systemWindowInsetBottom
            }
            root.setPadding(0, top, 0, bottom)
            insets
        }
    }

    private fun createBarButton(label: String): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(12), dp(12), dp(12))
        isClickable = true
        isFocusable = true
        val value = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true) &&
            value.resourceId != 0
        ) {
            setBackgroundResource(value.resourceId)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun currentChapter() = request.chapters.getOrNull(currentIndex)

    private fun switchChapter(target: Int) {
        if (target !in request.chapters.indices || target == currentIndex) return
        if (contentReady) currentChapter()?.let { positions[it.id] = scrollView.scrollY }
        contentReady = false
        currentIndex = target
        loadChapter()
    }

    private fun loadChapter(forceReload: Boolean = false) {
        updateHeader()
        val chapter = currentChapter()
        if (chapter == null) {
            showError("没有可阅读的章节", retry = false)
            return
        }
        val cached = cache[chapter.id]
        if (cached != null && !forceReload) {
            render(cached, chapter.id)
            prefetchNeighbors()
            return
        }
        loadJob?.cancel()
        showMessage("正在加载…")
        loadJob = scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    request.source.content(request.item.id, chapter.id)
                }
            }
            if (!isActive) return@launch
            result.fold(
                onSuccess = { payload ->
                    when (payload) {
                        is ContentPayload.Text -> {
                            cache[chapter.id] = payload
                            render(payload, chapter.id)
                            prefetchNeighbors()
                        }
                        ContentPayload.Empty -> showError("本章没有正文，点击重试", retry = true)
                        else -> showError("暂不支持阅读该章节内容", retry = false)
                    }
                },
                onFailure = { error ->
                    val message = error.message ?: error.javaClass.simpleName
                    showError("加载失败：$message\n点击重试", retry = true)
                },
            )
        }
    }

    private fun prefetchNeighbors() {
        val targets = listOf(currentIndex + 1, currentIndex - 1)
            .mapNotNull { request.chapters.getOrNull(it) }
            .filter { !cache.containsKey(it.id) && prefetching.add(it.id) }
        if (targets.isEmpty()) return
        scope.launch {
            try {
                targets.forEach { chapter ->
                    val payload = runCatching {
                        withContext(Dispatchers.IO) {
                            request.source.content(request.item.id, chapter.id)
                        }
                    }.getOrNull()
                    if (payload is ContentPayload.Text) cache[chapter.id] = payload
                }
            } finally {
                targets.forEach { prefetching.remove(it.id) }
            }
        }
    }

    private fun render(payload: ContentPayload.Text, chapterId: String) {
        contentView.setTextIsSelectable(true)
        contentView.isClickable = false
        contentView.isFocusable = false
        contentView.setOnClickListener(null)
        contentView.setTextColor(theme.foreground)
        contentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
        contentView.text = decodeContent(payload)
        contentReady = true
        val saved = positions[chapterId] ?: 0
        scrollView.post {
            scrollView.scrollTo(0, saved)
            updateProgress()
        }
    }

    private fun decodeContent(payload: ContentPayload.Text): CharSequence {
        if (!payload.isHtml) return payload.content
        val cleaned = payload.content.replace(SCRIPT_STYLE, "")
        return runCatching { Html.fromHtml(cleaned, Html.FROM_HTML_MODE_LEGACY) as CharSequence }
            .getOrDefault(cleaned)
    }

    private fun showMessage(text: String) {
        contentReady = false
        contentView.setTextIsSelectable(false)
        contentView.isClickable = false
        contentView.isFocusable = false
        contentView.setOnClickListener(null)
        contentView.setTextColor(theme.foreground)
        contentView.text = text
        scrollView.scrollTo(0, 0)
        updateProgress()
    }

    private fun showError(text: String, retry: Boolean) {
        contentReady = false
        contentView.setTextIsSelectable(false)
        contentView.isClickable = retry
        contentView.isFocusable = retry
        contentView.setTextColor(theme.foreground)
        contentView.text = text
        contentView.setOnClickListener(
            if (retry) View.OnClickListener { loadChapter(forceReload = true) } else null,
        )
        scrollView.scrollTo(0, 0)
        updateProgress()
    }

    private fun updateHeader() {
        titleView.text = request.item.title
        subtitleView.text = currentChapter()?.title.orEmpty()
        val hasPrev = currentIndex > 0
        val hasNext = currentIndex < request.chapters.lastIndex
        prevButton.isEnabled = hasPrev
        prevButton.alpha = if (hasPrev) 1f else 0.35f
        nextButton.isEnabled = hasNext
        nextButton.alpha = if (hasNext) 1f else 0.35f
        updateProgress()
    }

    private fun updateProgress() {
        val total = request.chapters.size
        if (total == 0) {
            progressView.text = ""
            return
        }
        if (currentChapter() == null) return
        val range = (contentView.height - scrollView.height).coerceAtLeast(0)
        val percent = if (!contentReady || range <= 0) {
            if (!contentReady) 0 else 100
        } else {
            (scrollView.scrollY * 100 / range).coerceIn(0, 100)
        }
        progressView.text = "${currentIndex + 1}/$total · $percent%"
    }

    private fun applyTheme() {
        setBackgroundColor(theme.background)
        root.setBackgroundColor(theme.background)
        topBar.setBackgroundColor(theme.bar)
        bottomBar.setBackgroundColor(theme.bar)
        listOf(backButton, tocButton, prevButton, nextButton, settingsButton, progressView)
            .forEach { it.setTextColor(theme.barForeground) }
        listOf(titleView, subtitleView).forEach { it.setTextColor(theme.barForeground) }
        contentView.setBackgroundColor(theme.background)
        contentView.setTextColor(theme.foreground)
    }

    private fun applyFontSize(persist: Boolean) {
        contentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp)
        if (persist) pluginContext?.putConfig(KEY_FONT_SIZE, fontSp.roundToInt().toString())
    }

    private fun showChapterList() {
        val chapters = request.chapters
        if (chapters.isEmpty()) return
        val labels = chapters.mapIndexed { index, chapter ->
            "${index + 1}. ${chapter.title}"
        }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle("目录（${currentIndex + 1}/${chapters.size}）")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                dialog.dismiss()
                switchChapter(which)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showSettings() {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val fontLabel = TextView(context).apply {
            text = "字号：${fontSp.roundToInt()}sp"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        val seek = SeekBar(context).apply {
            max = 16
            progress = (fontSp.roundToInt() - 14).coerceIn(0, 16)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                fontSp = (14 + progress).toFloat()
                fontLabel.text = "字号：${fontSp.roundToInt()}sp"
                applyFontSize(persist = false)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                applyFontSize(persist = true)
            }
        })
        panel.addView(fontLabel)
        panel.addView(seek)

        val themeLabel = TextView(context).apply {
            text = "主题"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(8), 0, dp(4))
        }
        panel.addView(themeLabel)

        val themeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val themeButtons = mutableListOf<Pair<NovelTheme, TextView>>()
        fun refreshThemeSelection() {
            themeButtons.forEach { (item, view) ->
                view.setTypeface(null, if (item == theme) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        NovelTheme.entries.forEach { item ->
            val button = TextView(context).apply {
                text = item.label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(10), 0, dp(10))
                setBackgroundColor(item.background)
                setTextColor(item.foreground)
                isClickable = true
                setOnClickListener {
                    theme = item
                    pluginContext?.putConfig(KEY_THEME, item.id)
                    applyTheme()
                    refreshThemeSelection()
                }
            }
            themeButtons += item to button
            themeRow.addView(
                button,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (item == NovelTheme.entries.last()) 0 else dp(6)
                },
            )
        }
        refreshThemeSelection()
        panel.addView(themeRow)

        AlertDialog.Builder(context)
            .setView(panel)
            .setPositiveButton("完成", null)
            .show()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loadJob?.cancel()
        scope.cancel()
    }
}

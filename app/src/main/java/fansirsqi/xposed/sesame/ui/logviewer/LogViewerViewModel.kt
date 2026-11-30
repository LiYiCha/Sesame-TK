package fansirsqi.xposed.sesame.ui.logviewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fansirsqi.xposed.sesame.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile

/**
 * 日志查看器 ViewModel
 *
 * 功能：
 * - 日志显示和实时更新
 * - 搜索功能（支持正则表达式、大小写敏感）
 * - 筛选功能
 * - 日志级别过滤（ERROR/WARN/INFO/DEBUG）
 * - 虚拟滚动优化
 */
class LogViewerViewModel : ViewModel() {

    companion object {
        private const val TAG = "LogViewerViewModel"
        private const val POLL_INTERVAL = 1000L // 文件轮询间隔（毫秒）
        private const val PREF_FONT_SIZE = "log_viewer_font_size"
        private const val PREF_IS_HTML_MODE = "log_viewer_is_html_mode"
        private const val PREF_AUTO_SCROLL = "log_viewer_auto_scroll"
        private const val DEFAULT_FONT_SIZE = 9 // 默认字体大小改为9sp
        private const val MAX_RENDER_LINES = 150000
    }

    /**
     * 日志级别枚举
     */
    enum class LogLevel(val displayName: String, val pattern: Regex) {
        ERROR("ERROR", Regex("\\b(ERROR|SEVERE|FATAL)\\b", RegexOption.IGNORE_CASE)),
        WARN("WARN", Regex("\\b(WARN|WARNING)\\b", RegexOption.IGNORE_CASE)),
        INFO("INFO", Regex("\\bINFO\\b", RegexOption.IGNORE_CASE)),
        DEBUG("DEBUG", Regex("\\b(DEBUG|TRACE|VERBOSE)\\b", RegexOption.IGNORE_CASE))
    }

    /**
     * UI 状态数据类
     */
    data class UiState(
        val displayedLines: List<String> = emptyList(),
        val displayedLineIndices: List<Int> = emptyList(), // 保存过滤后每一行在原始文本中的索引
        val filterKeyword: String = "",
        val searchKeyword: String = "",
        val searchResults: List<SearchResult> = emptyList(),
        val currentSearchIndex: Int = -1,
        val enabledLogLevels: Set<LogLevel> = LogLevel.entries.toSet(),
        val isRegexSearch: Boolean = false,
        val isCaseSensitive: Boolean = false,
        val autoScroll: Boolean = true,
        val statusMessage: String = "就绪",
        val isLoading: Boolean = false,
        val fontSize: Int = DEFAULT_FONT_SIZE, // 使用默认字体大小
        val showH5: Boolean = true,
        val showBottom: Boolean = true,
        val isCaptureLog: Boolean = false,
        val showLineCopyButton: Boolean = false,
        val isSelectionMode: Boolean = false,
        val selectedIndices: Set<Int> = emptySet(),
        val lastSelectedIndex: Int? = null,
        val showSearchPanel: Boolean = false,
        val isHtmlMode: Boolean = false,
        val rpcActiveLineIndex: Int? = null  // 当前 RPC 导航高亮的行（displayLines 中的索引）
    )

    /**
     * 搜索结果数据类
     */
    data class SearchResult(
        val lineIndex: Int,
        val charIndex: Int,
        val length: Int
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var watchJob: Job? = null
    private var progressiveRenderJob: Job? = null
    private var raf: RandomAccessFile? = null
    private var watchingFile: File? = null

    private val allLines = ArrayList<String>()
    private var endsWithNewline = true

    init {
        // 从持久化存储加载配置
        loadFontSize()
        loadViewMode()
        loadAutoScroll()
    }

    /**
     * 从 DataStore 加载字体大小
     */
    private fun loadFontSize() {
        try {
            val savedSize = fansirsqi.xposed.sesame.util.DataStore.get(
                PREF_FONT_SIZE,
                Int::class.java
            ) ?: DEFAULT_FONT_SIZE
            _uiState.update { it.copy(fontSize = savedSize) }
        } catch (e: Exception) {
            Log.error(TAG, "加载字体大小失败: ${e.message}")
        }
    }

    /**
     * 保存字体大小到 DataStore
     */
    private fun saveFontSize(size: Int) {
        try {
            fansirsqi.xposed.sesame.util.DataStore.put(PREF_FONT_SIZE, size)
        } catch (e: Exception) {
            Log.error(TAG, "保存字体大小失败: ${e.message}")
        }
    }

    /**
     * 从 DataStore 加载自动滚动设置
     */
    private fun loadAutoScroll() {
        try {
            val saved = fansirsqi.xposed.sesame.util.DataStore.get(
                PREF_AUTO_SCROLL,
                Boolean::class.java
            ) ?: true
            _uiState.update { it.copy(autoScroll = saved) }
        } catch (e: Exception) {
            Log.error(TAG, "加载自动滚动设置失败: ${e.message}")
        }
    }

    /**
     * 保存自动滚动设置到 DataStore
     */
    private fun saveAutoScroll(enabled: Boolean) {
        try {
            fansirsqi.xposed.sesame.util.DataStore.put(PREF_AUTO_SCROLL, enabled)
        } catch (e: Exception) {
            Log.error(TAG, "保存自动滚动设置失败: ${e.message}")
        }
    }

    /**
     * 从 DataStore 加载保存的视图模式 (默认 false 为 Compose 视图)
     */
    private fun loadViewMode() {
        try {
            val savedMode = fansirsqi.xposed.sesame.util.DataStore.get(
                PREF_IS_HTML_MODE,
                Boolean::class.java
            ) ?: false
            _uiState.update { it.copy(isHtmlMode = savedMode) }
        } catch (e: Exception) {
            Log.error(TAG, "加载视图模式状态失败: ${e.message}")
        }
    }

    /**
     * 保存视图模式到 DataStore
     */
    private fun saveViewMode(mode: Boolean) {
        try {
            fansirsqi.xposed.sesame.util.DataStore.put(PREF_IS_HTML_MODE, mode)
        } catch (e: Exception) {
            Log.error(TAG, "保存视图模式状态失败: ${e.message}")
        }
    }

    /**
     * 设置完整日志文本
     */
    fun setFullText(text: String) {
        _uiState.update { it.copy(isCaptureLog = false) }
        if (text.isEmpty()) {
            synchronized(allLines) {
                allLines.clear()
                endsWithNewline = true
            }
            applyFilters()
            return
        }
        viewModelScope.launch(Dispatchers.Default) {
            val lines = mutableListOf<String>()
            var hasH5 = false
            var hasBottom = false
            val rawLines = text.split('\n')
            rawLines.forEachIndexed { i, line ->
                if (i == rawLines.size - 1 && line.isEmpty() && text.endsWith("\n")) {
                    return@forEachIndexed
                }
                if (line.contains("[H5] ========================>")) {
                    hasH5 = true
                }
                if (line.contains("[BOTTOM] ========================>")) {
                    hasBottom = true
                }
                lines.add(line)
            }
            synchronized(allLines) {
                allLines.clear()
                allLines.addAll(lines)
                endsWithNewline = text.endsWith("\n")
            }
            _uiState.update { state ->
                state.copy(
                    isCaptureLog = hasH5 || hasBottom,
                    statusMessage = "日志已加载"
                )
            }
            applyFilters()
        }
    }

    /**
     * 从文件加载日志（流式读取，定期检查协程取消状态，防止 Activity 销毁后继续读文件导致内存泄漏）
     */
    fun loadFile(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoading = true, isCaptureLog = false, statusMessage = "加载中...") }
            try {
                val lines = ArrayList<String>()
                var hasH5 = false
                var hasBottom = false

                file.bufferedReader(Charsets.UTF_8).useLines { sequence ->
                    sequence.forEach { line ->
                        // 定期检查协程是否已取消（Activity 销毁时会 cancel viewModelScope）
                        // useLines.forEach 非 suspend，必须手动检查
                        if (!isActive) {
                            throw kotlinx.coroutines.CancellationException("loadFile cancelled")
                        }
                        if (line.contains("[H5] ========================>")) {
                            hasH5 = true
                        }
                        if (line.contains("[BOTTOM] ========================>")) {
                            hasBottom = true
                        }
                        lines.add(line)
                    }
                }

                val endsWithNl = if (file.length() > 0) {
                    try {
                        RandomAccessFile(file, "r").use { raf ->
                            raf.seek(file.length() - 1)
                            raf.read() == '\n'.code
                        }
                    } catch (e: Exception) {
                        true
                    }
                } else {
                    true
                }

                synchronized(allLines) {
                    allLines.clear()
                    allLines.addAll(lines)
                    endsWithNewline = endsWithNl
                }

                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isCaptureLog = hasH5 || hasBottom,
                        statusMessage = "已加载 ${lines.size} 行"
                    )
                }
                applyFilters()
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.runtime(TAG, "loadFile 被取消（Activity 已销毁），停止读取")
            } catch (e: Exception) {
                Log.error(TAG, "加载文件失败: ${e.message}")
                _uiState.update { it.copy(isLoading = false, statusMessage = "加载失败: ${e.message}") }
            }
        }
    }

    fun appendLog(chunk: String) {
        if (chunk.isEmpty()) return
        val rawLines = chunk.split('\n')
        if (rawLines.isEmpty()) return

        synchronized(allLines) {
            var startIdx = 0
            if (!endsWithNewline && allLines.isNotEmpty()) {
                val lastIdx = allLines.size - 1
                allLines[lastIdx] = allLines[lastIdx] + rawLines[0]
                startIdx = 1
            }

            var hasH5 = false
            var hasBottom = false

            for (i in startIdx until rawLines.size) {
                val line = rawLines[i]
                if (i == rawLines.size - 1 && line.isEmpty() && chunk.endsWith("\n")) {
                    break
                }
                if (line.contains("[H5] ========================>")) {
                    hasH5 = true
                }
                if (line.contains("[BOTTOM] ========================>")) {
                    hasBottom = true
                }
                allLines.add(line)
            }

            endsWithNewline = chunk.endsWith("\n")

            // 限制内存
            val maxLines = 150000
            if (allLines.size > maxLines) {
                val toRemove = allLines.size - 100000
                if (toRemove > 0) {
                    allLines.subList(0, toRemove).clear()
                }
            }

            _uiState.update { state ->
                state.copy(
                    isCaptureLog = state.isCaptureLog || hasH5 || hasBottom
                )
            }
        }
        applyFilters()
    }

    /**
     * 清空日志
     */
    fun clearLog() {
        synchronized(allLines) {
            allLines.clear()
            endsWithNewline = true
        }
        _uiState.update {
            it.copy(displayedLines = emptyList(), displayedLineIndices = emptyList(), isCaptureLog = false, statusMessage = "已清空显示")
        }
    }

    /**
     * 设置筛选关键字
     */
    fun setFilterKeyword(keyword: String) {
        _uiState.update { it.copy(filterKeyword = keyword) }
        applyFilters()
    }

    /**
     * 清除筛选
     */
    fun clearFilter() {
        _uiState.update { it.copy(filterKeyword = "") }
        applyFilters()
    }

    /**
     * 设置搜索关键字
     */
    fun setSearchKeyword(keyword: String) {
        _uiState.update { it.copy(searchKeyword = keyword) }
    }

    /**
     * 设置搜索面板可见性
     */
    fun setSearchPanelVisible(visible: Boolean) {
        _uiState.update { it.copy(showSearchPanel = visible) }
    }

    /**
     * 执行搜索
     */
    fun performSearch() {
        val state = _uiState.value
        val keyword = state.searchKeyword.trim()
        if (keyword.isEmpty()) return

        // 确保搜索时面板处于展开状态
        _uiState.update { it.copy(showSearchPanel = true) }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val results = mutableListOf<SearchResult>()
                val lines = _uiState.value.displayedLines

                if (state.isRegexSearch) {
                    // 正则表达式搜索
                    val options = if (state.isCaseSensitive) {
                        emptySet()
                    } else {
                        setOf(RegexOption.IGNORE_CASE)
                    }
                    val regex = try {
                        Regex(keyword, options)
                    } catch (e: Exception) {
                        Log.error(TAG, "正则表达式语法错误: ${e.message}")
                        _uiState.update {
                            it.copy(
                                searchResults = emptyList(),
                                currentSearchIndex = -1,
                                statusMessage = "正则表达式错误: ${e.message}"
                            )
                        }
                        return@launch
                    }

                    lines.forEachIndexed { lineIndex, line ->
                        regex.findAll(line).forEach { match ->
                            results.add(
                                SearchResult(
                                    lineIndex = lineIndex,
                                    charIndex = match.range.first,
                                    length = match.value.length
                                )
                            )
                        }
                    }
                } else {
                    // 普通搜索
                    lines.forEachIndexed { lineIndex, line ->
                        val searchText = if (state.isCaseSensitive) line else line.lowercase()
                        val searchKeyword = if (state.isCaseSensitive) keyword else keyword.lowercase()

                        var index = searchText.indexOf(searchKeyword)
                        while (index != -1) {
                            results.add(
                                SearchResult(
                                    lineIndex = lineIndex,
                                    charIndex = index,
                                    length = keyword.length
                                )
                            )
                            index = searchText.indexOf(searchKeyword, index + 1)
                        }
                    }
                }

                _uiState.update {
                    it.copy(
                        searchResults = results,
                        currentSearchIndex = if (results.isNotEmpty()) 0 else -1,
                        statusMessage = if (results.isNotEmpty()) {
                            "找到 ${results.size} 个结果"
                        } else {
                            "未找到结果"
                        },
                        showSearchPanel = true
                    )
                }
            } catch (e: Exception) {
                Log.error(TAG, "搜索失败: ${e.message}")
            }
        }
    }

    /**
     * 下一个搜索结果
     */
    fun searchNext() {
        _uiState.update { state ->
            if (state.searchResults.isEmpty()) return@update state
            val nextIndex = (state.currentSearchIndex + 1) % state.searchResults.size
            state.copy(
                currentSearchIndex = nextIndex,
                statusMessage = "${nextIndex + 1}/${state.searchResults.size}"
            )
        }
    }

    /**
     * 上一个搜索结果
     */
    fun searchPrev() {
        _uiState.update { state ->
            if (state.searchResults.isEmpty()) return@update state
            val prevIndex = (state.currentSearchIndex - 1 + state.searchResults.size) % state.searchResults.size
            state.copy(
                currentSearchIndex = prevIndex,
                statusMessage = "${prevIndex + 1}/${state.searchResults.size}"
            )
        }
    }

    /**
     * 清除搜索
     */
    fun clearSearch() {
        _uiState.update {
            it.copy(
                searchKeyword = "",
                searchResults = emptyList(),
                currentSearchIndex = -1,
                statusMessage = "就绪"
            )
        }
    }

    /**
     * 切换日志级别过滤
     */
    fun toggleLogLevel(level: LogLevel) {
        _uiState.update { state ->
            val newLevels = if (level in state.enabledLogLevels) {
                state.enabledLogLevels - level
            } else {
                state.enabledLogLevels + level
            }
            state.copy(enabledLogLevels = newLevels)
        }
        applyFilters()
    }

    /**
     * 切换正则表达式搜索
     */
    fun toggleRegexSearch() {
        _uiState.update { it.copy(isRegexSearch = !it.isRegexSearch) }
    }

    /**
     * 切换大小写敏感
     */
    fun toggleCaseSensitive() {
        _uiState.update { it.copy(isCaseSensitive = !it.isCaseSensitive) }
    }

    /**
     * 切换自动滚动
     */
    fun toggleAutoScroll() {
        _uiState.update {
            val newVal = !it.autoScroll
            saveAutoScroll(newVal)
            it.copy(autoScroll = newVal)
        }
    }

    /**
     * 增大字体
     */
    fun increaseFontSize() {
        _uiState.update { state ->
            val newSize = (state.fontSize + 1).coerceAtMost(24)
            saveFontSize(newSize)
            state.copy(fontSize = newSize)
        }
    }

    /**
     * 减小字体
     */
    fun decreaseFontSize() {
        _uiState.update { state ->
            val newSize = (state.fontSize - 1).coerceAtLeast(8)
            saveFontSize(newSize)
            state.copy(fontSize = newSize)
        }
    }

    /**
     * 重置字体大小
     */
    fun resetFontSize() {
        saveFontSize(DEFAULT_FONT_SIZE)
        _uiState.update { it.copy(fontSize = DEFAULT_FONT_SIZE) }
    }

    /**
     * 直接设置字体大小（用于双指缩放）
     */
    fun setFontSize(size: Int) {
        val clamped = size.coerceIn(6, 36)
        saveFontSize(clamped)
        _uiState.update { it.copy(fontSize = clamped) }
    }

    fun toggleShowH5() {
        _uiState.update { it.copy(showH5 = !it.showH5) }
        applyFilters()
    }

    fun toggleShowBottom() {
        _uiState.update { it.copy(showBottom = !it.showBottom) }
        applyFilters()
    }

    fun toggleShowLineCopyButton() {
        _uiState.update { it.copy(showLineCopyButton = !it.showLineCopyButton) }
    }

    private fun applyFilters() {
        progressiveRenderJob?.cancel()
        viewModelScope.launch(Dispatchers.Default) {
            val stateSnapshot = _uiState.value
            val lines = synchronized(allLines) { allLines.toList() }

            val filteredLines = ArrayList<String>(lines.size)
            val filteredIndices = ArrayList<Int>(lines.size)

            var currentBlockType = 0 // 0: none/normal, 1: H5, 2: BOTTOM
            lines.forEachIndexed { index, line ->
                var processedLine = line
                if (line.contains("[H5] ========================>")) {
                    currentBlockType = 1
                } else if (line.contains("[BOTTOM] ========================>")) {
                    currentBlockType = 2
                }

                val skipBlock = (currentBlockType == 1 && !stateSnapshot.showH5) ||
                    (currentBlockType == 2 && !stateSnapshot.showBottom)

                if (processedLine.startsWith("[H5] ")) {
                    processedLine = processedLine.substring(5)
                } else if (processedLine.startsWith("[BOTTOM] ")) {
                    processedLine = processedLine.substring(9)
                }

                if (line.contains("<========================")) {
                    currentBlockType = 0
                }

                if (skipBlock) {
                    return@forEachIndexed
                }

                val matchesFilter = stateSnapshot.filterKeyword.isEmpty() ||
                    processedLine.contains(stateSnapshot.filterKeyword, ignoreCase = true)

                val matchesLevel = if (stateSnapshot.enabledLogLevels.size == LogLevel.entries.size) {
                    true
                } else {
                    stateSnapshot.enabledLogLevels.any { level ->
                        level.pattern.containsMatchIn(processedLine)
                    }
                }

                if (matchesFilter && matchesLevel) {
                    filteredLines.add(processedLine)
                    filteredIndices.add(index)
                }
            }

            val baseMsg = if (stateSnapshot.filterKeyword.isNotEmpty() ||
                stateSnapshot.enabledLogLevels.size < LogLevel.entries.size ||
                !stateSnapshot.showH5 || !stateSnapshot.showBottom
            ) {
                "筛选结果: ${filteredLines.size}/${lines.size} 行"
            } else {
                "共 ${lines.size} 行"
            }

            val renderTotal = filteredLines.size.coerceAtMost(MAX_RENDER_LINES)
            val droppedLines = filteredLines.size - renderTotal
            val startIndex = (filteredLines.size - renderTotal).coerceAtLeast(0)
            val renderSourceLines = filteredLines.subList(startIndex, filteredLines.size)
            val renderSourceIndices = filteredIndices.subList(startIndex, filteredIndices.size)

            withContext(Dispatchers.Main) {
                progressiveRenderJob?.cancel()
                if (renderTotal == 0) {
                    _uiState.update {
                        it.copy(
                            displayedLines = emptyList(),
                            displayedLineIndices = emptyList(),
                            statusMessage = baseMsg
                        )
                    }
                    return@withContext
                }

                val truncateSuffix = if (droppedLines > 0) {
                    " (为保证流畅已隐藏更早 ${droppedLines} 行)"
                } else {
                    ""
                }

                _uiState.update {
                    it.copy(
                        displayedLines = renderSourceLines.toList(),
                        displayedLineIndices = renderSourceIndices.toList(),
                        statusMessage = baseMsg + truncateSuffix
                    )
                }
            }
        }
    }

    /**
     * 开始监听文件变化
     */
    fun startWatchingFile(path: String) {
        stopWatchingFile()

        val file = File(path)
        if (!file.exists()) {
            Log.error(TAG, "文件不存在: $path")
            return
        }

        watchingFile = file

        viewModelScope.launch(Dispatchers.IO) {
            try {
                raf = RandomAccessFile(file, "r").apply {
                    // 从文件末尾开始（只看内容）
                    seek(file.length())
                }

                watchJob = launch {
                    while (isActive) {
                        try {
                            val currentFile = watchingFile ?: break
                            val currentRaf = raf ?: break

                            val newLen = currentFile.length()

                            // 文件被清空或轮转：回到开头
                            if (newLen < currentRaf.filePointer) {
                                currentRaf.seek(0)
                            }

                            if (newLen > currentRaf.filePointer) {
                                val size = (newLen - currentRaf.filePointer).toInt()
                                if (size > 0) {
                                    val chunk = ByteArray(size)
                                    val readBytes = currentRaf.read(chunk)
                                    if (readBytes > 0) {
                                        val text = String(chunk, 0, readBytes, Charsets.UTF_8)
                                        withContext(Dispatchers.Main) {
                                            appendLog(text)
                                        }
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            Log.error(TAG, "文件监听错误: ${e.message}")
                        }

                        delay(POLL_INTERVAL)
                    }
                }
            } catch (e: Exception) {
                Log.error(TAG, "启动文件监听失败: ${e.message}")
            }
        }
    }

    /**
     * 停止监听文件变化
     */
    fun stopWatchingFile() {
        watchJob?.cancel()
        watchJob = null
        progressiveRenderJob?.cancel()
        progressiveRenderJob = null

        try {
            raf?.close()
        } catch (e: Exception) {
            Log.error(TAG, "关闭文件失败: ${e.message}")
        }
        raf = null
        watchingFile = null
    }

    fun toggleHtmlMode() {
        val newMode = !_uiState.value.isHtmlMode
        _uiState.update { it.copy(isHtmlMode = newMode) }
        saveViewMode(newMode)
    }

    fun toggleSelectionMode(enabled: Boolean) {
        _uiState.update { 
            it.copy(
                isSelectionMode = enabled,
                selectedIndices = if (enabled) it.selectedIndices else emptySet(),
                lastSelectedIndex = if (enabled) it.lastSelectedIndex else null
            )
        }
    }

    fun toggleLineSelection(index: Int) {
        _uiState.update { state ->
            val newSelected = if (index in state.selectedIndices) {
                state.selectedIndices - index
            } else {
                state.selectedIndices + index
            }
            state.copy(
                selectedIndices = newSelected,
                lastSelectedIndex = index
            )
        }
    }

    /**
     * 设置指定行的选中状态（拖拽多选用，不做 toggle，避免重复翻转）
     */
    fun setLineSelection(index: Int, selected: Boolean) {
        _uiState.update { state ->
            val newSelected = if (selected) {
                state.selectedIndices + index
            } else {
                state.selectedIndices - index
            }
            state.copy(
                selectedIndices = newSelected,
                lastSelectedIndex = index
            )
        }
    }

    fun selectRange(from: Int, to: Int) {
        _uiState.update { state ->
            val start = minOf(from, to)
            val end = maxOf(from, to)
            val newSelected = mutableSetOf<Int>()
            newSelected.addAll(state.selectedIndices)
            for (i in start..end) {
                newSelected.add(i)
            }
            state.copy(
                selectedIndices = newSelected,
                lastSelectedIndex = to
            )
        }
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(
                isSelectionMode = false,
                selectedIndices = emptySet(),
                lastSelectedIndex = null
            )
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            // selectedIndices 存的是当前展示列表中的位置，不是原始文件行号；
            // 过滤状态下两者不一致，用 displayedLineIndices 会导致选中态对不上。
            state.copy(selectedIndices = state.displayedLines.indices.toSet())
        }
    }

    fun invertSelection() {
        _uiState.update { state ->
            val inverted = mutableSetOf<Int>()
            for (idx in state.displayedLines.indices) {
                if (idx !in state.selectedIndices) {
                    inverted.add(idx)
                }
            }
            state.copy(selectedIndices = inverted)
        }
    }

    fun copySelectedLines(context: android.content.Context) {
        val state = _uiState.value
        val indices = state.selectedIndices.sorted()
        if (indices.isEmpty()) return
        
        val textToCopy = indices.mapNotNull { idx ->
            state.displayedLines.getOrNull(idx)
        }.joinToString("\n")
        
        try {
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("selected_logs", textToCopy))
            fansirsqi.xposed.sesame.util.ToastUtil.showToast(context, "已复制选中的 ${indices.size} 行日志")
        } catch (e: Exception) {
            Log.error(TAG, "复制失败: ${e.message}")
        }
        
        clearSelection()
    }

    fun copyAllLogsToClipboard(context: android.content.Context) {
        val state = _uiState.value
        val textToCopy = if (state.displayedLines.isNotEmpty()) {
            state.displayedLines.joinToString("\n")
        } else synchronized(allLines) {
            allLines.joinToString("\n")
        }
        if (textToCopy.isEmpty()) {
            fansirsqi.xposed.sesame.util.ToastUtil.showToast(context, "日志内容为空")
            return
        }
        try {
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("all_logs", textToCopy))
            fansirsqi.xposed.sesame.util.ToastUtil.showToast(context, "已复制全部日志到剪贴板")
        } catch (e: Exception) {
            Log.error(TAG, "复制全部日志失败: ${e.message}")
        }
    }

    fun findBoundaryIndices(): List<Int> {
        val state = _uiState.value
        val list = mutableListOf<Int>()
        state.displayedLines.forEachIndexed { index, line ->
            if (line.trim().startsWith("Method:") ||
                line.trim().startsWith("method:")) {
                list.add(index)
            }
        }
        return list
    }

    /**
     * 通知当前 RPC 导航到了第几条，用于在日志列表中高亮对应行
     */
    fun updateRpcActiveLine(lineIndex: Int?) {
        _uiState.update { it.copy(rpcActiveLineIndex = lineIndex) }
    }

    // formatLongLines has been removed as chunking is done on the fly

    /**
     * 专属定制的高性能流式读取器：将 List<String> 逐行转为 stream，零中间堆字符串，永不发生 Java 堆溢出
     */
    private class StringListInputStream(private val lines: List<String>) : java.io.InputStream() {
        private var lineIndex = 0
        private var currentLineBytes: ByteArray? = null
        private var byteIndex = 0

        override fun read(): Int {
            while (currentLineBytes == null || byteIndex >= currentLineBytes!!.size) {
                if (lineIndex >= lines.size) return -1
                val line = if (lineIndex == lines.size - 1) lines[lineIndex] else lines[lineIndex] + "\n"
                currentLineBytes = line.toByteArray(Charsets.UTF_8)
                byteIndex = 0
                lineIndex++
            }
            return currentLineBytes!![byteIndex++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || len > b.size - off) throw IndexOutOfBoundsException()
            if (len == 0) return 0

            var totalRead = 0
            while (totalRead < len) {
                while (currentLineBytes == null || byteIndex >= currentLineBytes!!.size) {
                    if (lineIndex >= lines.size) {
                        return if (totalRead > 0) totalRead else -1
                    }
                    val line = if (lineIndex == lines.size - 1) lines[lineIndex] else lines[lineIndex] + "\n"
                    currentLineBytes = line.toByteArray(Charsets.UTF_8)
                    byteIndex = 0
                    lineIndex++
                }
                val availableInLine = currentLineBytes!!.size - byteIndex
                val toCopy = Math.min(len - totalRead, availableInLine)
                System.arraycopy(currentLineBytes!!, byteIndex, b, off + totalRead, toCopy)
                byteIndex += toCopy
                totalRead += toCopy
            }
            return totalRead
        }
    }

    /**
     * 获取用于 WebViewAssetLoader 的日志输入流（线程安全、极致流式、彻底免除 OOM）
     */
    fun getLogInputStream(context: android.content.Context): java.io.InputStream? {
        return try {
            val state = _uiState.value
            // 1. 若没有执行任何关键词过滤且未进行任何日志级别过滤，且物理文件存在，直接返回底层文件流 (极速直读)
            if (state.filterKeyword.isEmpty() && state.enabledLogLevels.size == LogLevel.entries.size && !state.isRegexSearch && watchingFile != null && watchingFile!!.exists()) {
                java.io.FileInputStream(watchingFile!!)
            } else {
                // 2. 若用户进行了过滤或筛选，采用自研流式按行读取器，绝不把数万行拼为一个巨大 String 导致 Java 堆 OOM！
                StringListInputStream(state.displayedLines)
            }
        } catch (e: Exception) {
            Log.error(TAG, "获取日志流失败: ${e.message}")
            null
        }
    }

    /**
     * 在全量日志（allLines）中精准定位当前展示行对应的完整 RPC 请求与响应块，
     * 解决在搜索或级别过滤状态下，边界被隐藏导致"复制全文"残缺或失败的问题。
     */
    fun findRpcBlockForDisplayedLine(displayedIndex: Int): RpcBlock? {
        val displayedList = _uiState.value.displayedLines
        val targetLine = displayedList.getOrNull(displayedIndex) ?: return null

        val fullLines = synchronized(allLines) { allLines.toList() }
        if (fullLines.isEmpty()) return null

        // 定位目标行在全量 fullLines 中的索引
        var globalIndex = -1
        if (displayedList.size == fullLines.size) {
            globalIndex = displayedIndex
        } else {
            // 在过滤状态下，从 displayedIndex 的大致比例位置向前后搜索精确匹配
            val estimatedIndex = ((displayedIndex.toDouble() / displayedList.size.coerceAtLeast(1)) * fullLines.size).toInt().coerceIn(0, fullLines.size - 1)
            var found = false
            val maxRadius = 10000
            for (radius in 0..maxRadius) {
                val up = estimatedIndex - radius
                if (up >= 0 && fullLines[up] == targetLine) {
                    globalIndex = up
                    found = true
                    break
                }
                val down = estimatedIndex + radius
                if (down < fullLines.size && fullLines[down] == targetLine) {
                    globalIndex = down
                    found = true
                    break
                }
            }
            if (!found) {
                globalIndex = fullLines.indexOf(targetLine)
            }
        }

        val searchLines = if (globalIndex >= 0) fullLines else displayedList
        val targetIndex = if (globalIndex >= 0) globalIndex else displayedIndex

        var start = -1
        // 向上扫描最多 2000 行寻找请求起点
        for (i in targetIndex downTo (targetIndex - 2000).coerceAtLeast(0)) {
            if (searchLines[i].contains("========================>")) {
                start = i
                break
            }
            if (i < targetIndex && searchLines[i].contains("<========================")) {
                break
            }
        }
        if (start == -1) return null

        var end = -1
        // 向下扫描最多 2000 行寻找请求终点
        for (i in targetIndex until (targetIndex + 2000).coerceAtMost(searchLines.size)) {
            if (searchLines[i].contains("<========================")) {
                end = i
                break
            }
            if (i > targetIndex && searchLines[i].contains("========================>")) {
                break
            }
        }
        if (end == -1) return null

        val blockLines = searchLines.subList(start, end + 1)
        val rawText = blockLines.joinToString("\n")

        var method: String? = null
        val paramsBuilder = StringBuilder()
        val dataBuilder = StringBuilder()
        var currentSection: String? = null

        blockLines.forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("Method:") -> {
                    currentSection = null
                    method = trimmed.substring("Method:".length).trim()
                }
                trimmed.startsWith("Params:") -> {
                    currentSection = "PARAMS"
                    paramsBuilder.append(trimmed.substring("Params:".length).trim())
                }
                trimmed.startsWith("Data:") -> {
                    currentSection = "DATA"
                    dataBuilder.append(trimmed.substring("Data:".length).trim())
                }
                trimmed.startsWith("<========================") || trimmed.startsWith("========================>") -> {
                    currentSection = null
                }
                else -> {
                    if (currentSection == "PARAMS") {
                        if (paramsBuilder.isNotEmpty()) paramsBuilder.append("\n")
                        paramsBuilder.append(line)
                    } else if (currentSection == "DATA") {
                        if (dataBuilder.isNotEmpty()) dataBuilder.append("\n")
                        dataBuilder.append(line)
                    }
                }
            }
        }

        val params = if (paramsBuilder.isNotEmpty()) paramsBuilder.toString() else null
        val data = if (dataBuilder.isNotEmpty()) dataBuilder.toString() else null

        return RpcBlock(method, params, data, rawText)
    }

    override fun onCleared() {
        super.onCleared()
        stopWatchingFile()
    }
}


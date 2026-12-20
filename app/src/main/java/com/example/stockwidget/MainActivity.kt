package com.example.stockwidget

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors
import java.util.concurrent.Future

private const val MAX_SELECTED = 3

private data class SelectedStock(
    val symbol: String,
    val name: String,
    val price: String? = null,
    val change: String? = null,
    val trend: QuoteTrend? = null
)

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { StockPreferences(this) }
    private val selected = mutableListOf<SelectedStock>()
    private val results = mutableListOf<SearchResult>()
    private val selectedAdapter = SelectedStockAdapter(selected, ::bindSelected)
    private val resultsAdapter = SearchResultAdapter(results, ::bindResult)
    private val executor = Executors.newFixedThreadPool(2)
    private val handler = Handler(Looper.getMainLooper())
    private var searchTask: Future<*>? = null
    private var searchFailed = false
    private lateinit var drag: ItemTouchHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        applyThemeMode(prefs.darkMode)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.isNavigationBarContrastEnforced = false
        setContentView(R.layout.activity_main)
        setupSystemBars()
        setupThemeSwitch()
        val symbols = prefs.symbols
        val cache = prefs.cache()
        selected.addAll(symbols.map { symbol ->
            val item = cache[symbol]
            SelectedStock(
                symbol = symbol,
                name = item?.name?.takeIf { it.isNotBlank() } ?: symbol,
                price = item?.price,
                change = item?.change,
                trend = item?.trend
            )
        })
        setupList(R.id.rv_selected, selectedAdapter)
        setupList(R.id.rv_results, resultsAdapter)
        setupDrag()
        setupSearch()
        updateSelectedSummary()
        fetchSelectedQuotes(symbols)
        MyWidget.refresh(this)
        // 即使用户此前强行停止过 App，重新打开后也恢复小组件的周期刷新。
        MyWidget.ensureScheduled(this)
    }

    private fun applyThemeMode(mode: Boolean?) {
        val nightMode = when (mode) {
            true -> AppCompatDelegate.MODE_NIGHT_YES
            false -> AppCompatDelegate.MODE_NIGHT_NO
            null -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }

    private fun setupSystemBars() {
        val root = findViewById<View>(R.id.root)
        val appBar = findViewById<View>(R.id.app_bar)
        val initialAppBarHeight = appBar.layoutParams.height
        val initialLeft = appBar.paddingLeft
        val initialRight = appBar.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottom = maxOf(bars.bottom, ime.bottom)
            val params = appBar.layoutParams
            params.height = initialAppBarHeight + bars.top
            appBar.layoutParams = params
            appBar.setPadding(initialLeft, bars.top, initialRight, 0)
            root.setPadding(bars.left, 0, bars.right, bottom)
            insets
        }

        val dark = prefs.effectiveDarkMode(this)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        ViewCompat.requestApplyInsets(root)
    }

    private fun setupThemeSwitch() {
        findViewById<SwitchCompat>(R.id.switch_dark_mode).apply {
            // 仅响应真实点击，不响应主题重建时的视图状态恢复或程序化赋值。
            isChecked = prefs.effectiveDarkMode(this@MainActivity)
            setOnClickListener {
                val checked = isChecked
                // 用户手动操作后，以这份显式选择为准；未操作时保持跟随系统。
                prefs.darkMode = checked
                MyWidget.refresh(this@MainActivity)
                applyThemeMode(checked)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 跟随系统模式时，确保界面与当前生效模式一致。
        findViewById<SwitchCompat>(R.id.switch_dark_mode).isChecked =
            prefs.effectiveDarkMode(this)
    }

    private fun setupList(id: Int, rows: RecyclerView.Adapter<*>) {
        findViewById<RecyclerView>(id).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = rows
            addItemDecoration(
                DividerItemDecoration(context, DividerItemDecoration.VERTICAL).apply {
                    ContextCompat.getDrawable(context, R.drawable.divider)?.let(::setDrawable)
                }
            )
        }
    }

    private fun setupDrag() {
        drag = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                rv: RecyclerView,
                source: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = source.adapterPosition
                val to = target.adapterPosition
                if (from !in selected.indices || to !in selected.indices) return false
                selected.add(to, selected.removeAt(from))
                selectedAdapter.notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(rv: RecyclerView, holder: RecyclerView.ViewHolder) {
                super.clearView(rv, holder)
                saveSelection()
            }
        })
        drag.attachToRecyclerView(findViewById(R.id.rv_selected))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindSelected(holder: SelectedStockHolder, item: SelectedStock) {
        val displayName = StockFormatting.normalizeName(item.name, item.symbol)
        holder.name.text = displayName
        holder.symbol.text = if (item.symbol.contains('/') &&
            displayName.equals(item.symbol, ignoreCase = true)
        ) {
            getString(R.string.exchange_label)
        } else {
            item.symbol
        }
        holder.price.text = item.price ?: "--"
        holder.change.text = item.change ?: "--"
        val trendColor = when (item.trend) {
            QuoteTrend.UP -> R.color.stock_up
            QuoteTrend.DOWN -> R.color.stock_down
            QuoteTrend.FLAT, null -> R.color.stock_flat
        }
        holder.change.setTextColor(ContextCompat.getColor(this, trendColor))
        holder.drag.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) drag.startDrag(holder)
            false
        }
        holder.remove.setOnClickListener {
            val index = selected.indexOfFirst { it.symbol == item.symbol }
            if (index >= 0) {
                selected.removeAt(index)
                selectedAdapter.notifyItemRemoved(index)
                saveSelection()
            }
        }
    }

    private fun isSelected(item: SearchResult): Boolean {
        val code = SinaFinanceApi.toSinaCode(item.symbol)
        return selected.any { SinaFinanceApi.toSinaCode(it.symbol) == code }
    }

    private fun bindResult(holder: SearchResultHolder, item: SearchResult) {
        holder.name.text = item.name
        holder.symbol.text = item.symbol
        holder.exchange.text = item.exchange
        val added = isSelected(item)
        val available = !added && selected.size < MAX_SELECTED
        holder.add.apply {
            text = when {
                added -> context.getString(R.string.added)
                selected.size >= MAX_SELECTED -> context.getString(R.string.list_full)
                else -> context.getString(R.string.add)
            }
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (available) R.color.color_accent else R.color.color_text_hint
                )
            )
            isEnabled = available
            setOnClickListener {
                if (selected.size < MAX_SELECTED && !isSelected(item)) addSelected(item)
            }
        }
    }

    private fun addSelected(item: SearchResult) {
        val cached = prefs.cache()[item.symbol]
        selected.add(
            SelectedStock(
                symbol = item.symbol,
                name = item.name,
                price = cached?.price,
                change = cached?.change,
                trend = cached?.trend
            )
        )
        selectedAdapter.notifyItemInserted(selected.lastIndex)
        saveSelection()
        fetchSelectedQuotes(selected.map { it.symbol })
    }

    private fun saveSelection() {
        prefs.symbols = selected.map { it.symbol }
        resultsAdapter.notifyItemRangeChanged(0, results.size)
        updateSelectedSummary()
        MyWidget.refresh(this)
    }

    private fun updateSelectedSummary() {
        findViewById<TextView>(R.id.tv_selected_count).text =
            getString(R.string.selected_count, selected.size, MAX_SELECTED)
        findViewById<View>(R.id.tv_selected_hint).isVisible = selected.isNotEmpty()
        findViewById<View>(R.id.tv_empty_selected).isVisible = selected.isEmpty()
        findViewById<View>(R.id.rv_selected).isVisible = selected.isNotEmpty()
    }

    private fun fetchSelectedQuotes(symbols: List<String>) {
        if (symbols.isEmpty()) return
        executor.execute {
            val quotes = SinaFinanceApi.fetchStocks(symbols)
            runOnUiThread {
                if (isDestroyed || quotes.isEmpty()) return@runOnUiThread
                for (i in selected.indices) {
                    val current = selected[i]
                    val quote = quotes[current.symbol] ?: continue
                    selected[i] = current.copy(
                        name = quote.name,
                        price = quote.price,
                        change = quote.change,
                        trend = quote.trend
                    )
                    selectedAdapter.notifyItemChanged(i)
                }
            }
        }
    }

    private fun setupSearch() {
        val input = findViewById<EditText>(R.id.et_search)
        val clear = findViewById<View>(R.id.btn_clear)
        val statusContainer = findViewById<View>(R.id.search_status_container)
        val progress = findViewById<View>(R.id.pb_search)
        val status = findViewById<TextView>(R.id.tv_search_status)
        val resultsHeader = findViewById<View>(R.id.results_header)
        val resultsCard = findViewById<View>(R.id.results_card)
        val resultsCount = findViewById<TextView>(R.id.tv_results_count)

        val search = object : Runnable {
            override fun run() {
                val query = input.text.toString().trim()
                if (query.isEmpty()) return
                searchTask?.cancel(true)
                searchTask = executor.submit {
                    val outcome = SinaFinanceApi.searchStocks(query)
                    runOnUiThread {
                        if (!isDestroyed && input.text.toString().trim() == query) {
                            showOutcome(outcome, statusContainer, progress, status, resultsHeader, resultsCard, resultsCount)
                        }
                    }
                }
            }
        }

        fun showStatus(message: String, loading: Boolean, retryable: Boolean) {
            searchFailed = retryable
            statusContainer.isVisible = true
            progress.isVisible = loading
            status.text = message
            status.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (retryable) R.color.color_accent else R.color.color_text_secondary
                )
            )
            status.isClickable = retryable
            status.isFocusable = retryable
            reveal(statusContainer)
        }

        fun showLoading() {
            searchFailed = false
            results.clear()
            resultsAdapter.notifyDataSetChanged()
            resultsHeader.isVisible = false
            resultsCard.isVisible = false
            showStatus(getString(R.string.searching), loading = true, retryable = false)
        }

        fun showIdle() {
            searchFailed = false
            results.clear()
            resultsAdapter.notifyDataSetChanged()
            statusContainer.isVisible = false
            progress.isVisible = false
            resultsHeader.isVisible = false
            resultsCard.isVisible = false
        }

        fun schedule(delay: Long) {
            handler.removeCallbacks(search)
            searchTask?.cancel(true)
            val query = input.text.toString().trim()
            if (query.isEmpty()) {
                showIdle()
                return
            }
            showLoading()
            handler.postDelayed(search, delay)
        }

        input.doAfterTextChanged { text ->
            clear.isVisible = !text.isNullOrEmpty()
            schedule(500)
        }
        clear.setOnClickListener {
            input.text.clear()
            input.requestFocus()
        }
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                schedule(0)
                true
            } else {
                false
            }
        }
        status.setOnClickListener {
            if (searchFailed) schedule(0)
        }
    }

    private fun reveal(target: View) {
        val scroll = findViewById<NestedScrollView>(R.id.scroll_container)
        val gap = (12 * resources.displayMetrics.density).toInt()
        target.doOnLayout {
            scroll.smoothScrollTo(0, maxOf(0, target.top - gap))
        }
    }

    private fun showOutcome(
        outcome: SearchOutcome,
        statusContainer: View,
        progress: View,
        status: TextView,
        resultsHeader: View,
        resultsCard: View,
        resultsCount: TextView
    ) {
        results.clear()
        when (outcome) {
            is SearchOutcome.NetworkError -> {
                searchFailed = true
                resultsAdapter.notifyDataSetChanged()
                resultsHeader.isVisible = false
                resultsCard.isVisible = false
                statusContainer.isVisible = true
                progress.isVisible = false
                status.text = getString(R.string.search_failed_retry)
                status.setTextColor(ContextCompat.getColor(this, R.color.color_accent))
                status.isClickable = true
                status.isFocusable = true
                reveal(statusContainer)
            }

            is SearchOutcome.Success -> {
                results.addAll(outcome.results)
                resultsAdapter.notifyDataSetChanged()
                if (results.isEmpty()) {
                    searchFailed = false
                    resultsHeader.isVisible = false
                    resultsCard.isVisible = false
                    statusContainer.isVisible = true
                    progress.isVisible = false
                    status.text = getString(R.string.no_search_results)
                    status.setTextColor(ContextCompat.getColor(this, R.color.color_text_secondary))
                    status.isClickable = false
                    status.isFocusable = false
                    reveal(statusContainer)
                } else {
                    searchFailed = false
                    statusContainer.isVisible = false
                    progress.isVisible = false
                    resultsHeader.isVisible = true
                    resultsCard.isVisible = true
                    resultsCount.text = getString(R.string.search_results_count, results.size)
                    reveal(resultsHeader)
                }
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        searchTask?.cancel(true)
        executor.shutdownNow()
        super.onDestroy()
    }
}

private class SelectedStockHolder(view: View) : RecyclerView.ViewHolder(view) {
    val drag: ImageButton = view.findViewById(R.id.iv_drag_handle)
    val remove: ImageButton = view.findViewById(R.id.btn_remove)
    val name: TextView = view.findViewById(R.id.tv_name)
    val symbol: TextView = view.findViewById(R.id.tv_symbol)
    val price: TextView = view.findViewById(R.id.tv_price)
    val change: TextView = view.findViewById(R.id.tv_change)
}

private class SelectedStockAdapter(
    private val items: List<SelectedStock>,
    private val bindActions: (SelectedStockHolder, SelectedStock) -> Unit
) : RecyclerView.Adapter<SelectedStockHolder>() {
    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        SelectedStockHolder(
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_selected_stock, parent, false)
        )

    override fun onBindViewHolder(holder: SelectedStockHolder, position: Int) {
        bindActions(holder, items[position])
    }
}

private class SearchResultHolder(view: View) : RecyclerView.ViewHolder(view) {
    val name: TextView = view.findViewById(R.id.tv_name)
    val symbol: TextView = view.findViewById(R.id.tv_symbol)
    val exchange: TextView = view.findViewById(R.id.tv_exchange)
    val add: TextView = view.findViewById(R.id.btn_add)
}

private class SearchResultAdapter(
    private val items: List<SearchResult>,
    private val bindActions: (SearchResultHolder, SearchResult) -> Unit
) : RecyclerView.Adapter<SearchResultHolder>() {
    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        SearchResultHolder(
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_search_result, parent, false)
        )

    override fun onBindViewHolder(holder: SearchResultHolder, position: Int) {
        bindActions(holder, items[position])
    }
}

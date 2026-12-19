package com.joy.linkbox

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter

class MainActivity : Activity() {

    private val REQ_EXPORT_JSON = 1001
    private val REQ_IMPORT_JSON = 1002

    private lateinit var mainContainer: LinearLayout
    private lateinit var lockOverlay: LinearLayout
    private lateinit var etPinInput: EditText
    private lateinit var btnUseFingerprint: Button

    private lateinit var clipBanner: LinearLayout
    private lateinit var tvClipUrl: TextView
    private var pendingClipUrl = ""

    private lateinit var multiBar: LinearLayout
    private lateinit var tvMultiCount: TextView

    private lateinit var undoBar: LinearLayout
    private lateinit var tvUndoMsg: TextView
    private val undoHandler = Handler(Looper.getMainLooper())
    private var undoRunnable: Runnable? = null
    private var lastDeletedItems: List<LinkItem> = emptyList()

    private lateinit var etSearch: EditText
    private lateinit var filterRow: LinearLayout
    private lateinit var listContainer: LinearLayout
    private lateinit var tvCount: TextView
    private lateinit var btnSort: Button

    private var isLightTheme = false
    private fun cPage() = if (isLightTheme) "#F8FAFC" else "#0B1320"
    private fun cCard() = if (isLightTheme) "#FFFFFF" else "#131E30"
    private fun cCardSelected() = if (isLightTheme) "#E0F2FE" else "#16324F"
    private fun cDeep() = if (isLightTheme) "#E2E8F0" else "#0F172A"
    private fun cStroke() = if (isLightTheme) "#CBD5E1" else "#24324A"
    private fun cText() = if (isLightTheme) "#0F172A" else "#F8FAFC"
    private fun cSubText() = if (isLightTheme) "#475569" else "#94A3B8"
    private fun cBtnBg() = if (isLightTheme) "#E2E8F0" else "#1E293B"
    private fun cBtnTxt() = if (isLightTheme) "#1E293B" else "#E2E8F0"
    private fun cAccent() = if (isLightTheme) "#0284C7" else "#38BDF8"

    private fun toggleTheme() {
        getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).edit().putBoolean("is_light", !isLightTheme).apply()
        recreate()
    }

    private var activeFilter = "সব"
    private var searchQuery = ""
    private var isUnlocked = false
    private var isVaultUnlocked = false

    private var multiSelectMode = false
    private val selectedIds = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        isLightTheme = getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).getBoolean("is_light", false)
        setTheme(
            if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar
            else android.R.style.Theme_DeviceDefault_NoActionBar
        )
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(cPage()))
        }

        mainContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        buildMainUi()
        root.addView(mainContainer, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        // Floating Undo Bar at bottom
        undoBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(if (isLightTheme) "#0F172A" else "#1E293B", 12, "#38BDF8")
            setPadding(dp(14), dp(10), dp(10), dp(10))
            visibility = View.GONE
        }
        tvUndoMsg = makeText("ডিলিট হয়েছে", 13f, "#F8FAFC").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnUndo = Button(this).apply {
            text = "আনডু"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.parseColor("#38BDF8"))
            background = null
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { performUndo() }
        }
        undoBar.addView(tvUndoMsg)
        undoBar.addView(btnUndo)
        root.addView(undoBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ).apply {
            setMargins(dp(14), 0, dp(14), dp(14))
        })

        lockOverlay = buildLockOverlay()
        root.addView(lockOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        setContentView(root)
        checkLockState()
    }

    override fun onResume() {
        super.onResume()
        if (LinkStore.isLockEnabled(this) && LinkStore.hasPin(this) && !isUnlocked) {
            showLockOverlay()
        } else {
            refreshFilters()
            refreshList()
            checkClipboardForUrl()
        }
    }

    override fun onPause() {
        super.onPause()
        if (LinkStore.isLockEnabled(this) && LinkStore.hasPin(this)) {
            isUnlocked = false
        }
        isVaultUnlocked = false
    }

    private fun buildMainUi() {
        // Header row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(makeText("🔗 LinkBox", 20f, cText(), bold = true))
        tvCount = makeText("0টি লিংক", 11.5f, cSubText())
        titleCol.addView(tvCount)
        header.addView(titleCol)

        header.addView(makeHeaderIconBtn(if (isLightTheme) "🌙" else "☀", cBtnBg(), cText()) { toggleTheme() })
        header.addView(makeHeaderIconBtn("💾", cBtnBg(), cText()) { showBackupMenu() })
        btnSort = makeHeaderIconBtn("⇅", cBtnBg(), cText()) { showSortMenu() }
        header.addView(btnSort)
        header.addView(makeHeaderIconBtn("🔒", cBtnBg(), cText()) { showLockMenu() })
        header.addView(makeHeaderIconBtn("＋", cAccent(), if (isLightTheme) "#FFFFFF" else "#0B1320") {
            showAddEditDialog(null)
        })
        mainContainer.addView(header, lpBottom(8))

        // Clipboard detection banner
        clipBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(if (isLightTheme) "#E0F2FE" else "#0F2A42", 12, cAccent())
            setPadding(dp(10), dp(8), dp(8), dp(8))
            visibility = View.GONE
        }
        val clipCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        clipCol.addView(makeText("📋 কপি করা লিংকটি সেভ করবেন?", 11.5f, cAccent(), bold = true))
        tvClipUrl = makeText("", 11f, cText()).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        clipCol.addView(tvClipUrl)
        clipBanner.addView(clipCol)
        clipBanner.addView(makeSmallBtn("সেভ", cAccent(), if (isLightTheme) "#FFFFFF" else "#0B1320") {
            val u = pendingClipUrl
            clipBanner.visibility = View.GONE
            LinkStore.setDismissedClip(this, u)
            if (u.isNotEmpty()) showAddEditDialog(null, prefillUrl = u)
        }.apply { setMarginsEnd(4) })
        clipBanner.addView(makeSmallBtn("✕", cBtnBg(), cSubText()) {
            LinkStore.setDismissedClip(this, pendingClipUrl)
            clipBanner.visibility = View.GONE
        })
        mainContainer.addView(clipBanner, lpBottom(8))

        // Multi-select action bar
        multiBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(if (isLightTheme) "#DBEAFE" else "#172554", 12, "#3B82F6")
            setPadding(dp(10), dp(7), dp(8), dp(7))
            visibility = View.GONE
        }
        tvMultiCount = makeText("0 সিলেক্টেড", 12f, cText(), bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        multiBar.addView(tvMultiCount)
        multiBar.addView(makeSmallBtn("সব", cBtnBg(), cBtnTxt()) { toggleSelectAllVisible() })
        multiBar.addView(makeSmallBtn("মুভ", cBtnBg(), cBtnTxt()) { showBulkMoveDialog() })
        multiBar.addView(makeSmallBtn("ভল্ট", "#78350F", "#FDE68A") { bulkToggleVault() })
        multiBar.addView(makeSmallBtn("আর্কাইভ", cBtnBg(), cBtnTxt()) { bulkArchive() })
        multiBar.addView(makeSmallBtn("ডিলিট", "#7F1D1D", "#FECACA") { bulkDelete() })
        multiBar.addView(makeSmallBtn("✕", cBtnBg(), cSubText()) { exitMultiSelect() })
        mainContainer.addView(multiBar, lpBottom(8))

        // Search input
        etSearch = EditText(this).apply {
            hint = "সার্চ করুন (টাইটেল, URL, সোর্স, নোট)..."
            textSize = 13.5f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor(cSubText()))
            background = roundBg(cCard(), 12, cStroke())
            setPadding(dp(14), dp(9), dp(14), dp(9))
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    searchQuery = s?.toString()?.trim()?.lowercase() ?: ""
                    refreshList()
                }
            })
        }
        mainContainer.addView(etSearch, lpBottom(8))

        // Category filter row
        val filterScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filterScroll.addView(filterRow)
        mainContainer.addView(filterScroll, lpBottom(8))

        // List container
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(64))
        }
        scroll.addView(listContainer)
        mainContainer.addView(scroll)
    }

    private fun checkClipboardForUrl() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            val raw = clip.getItemAt(0)?.coerceToText(this)?.toString() ?: return
            if (!raw.contains("http://", true) && !raw.contains("https://", true)) return
            val cleaned = LinkStore.cleanUrl(raw)
            if (cleaned.isEmpty()) return
            if (cleaned == LinkStore.getDismissedClip(this)) {
                clipBanner.visibility = View.GONE
                return
            }
            if (LinkStore.findDuplicate(this, cleaned) != null) {
                clipBanner.visibility = View.GONE
                return
            }
            pendingClipUrl = cleaned
            tvClipUrl.text = cleaned
            clipBanner.visibility = View.VISIBLE
        } catch (_: Exception) {
            clipBanner.visibility = View.GONE
        }
    }

    private fun refreshFilters() {
        filterRow.removeAllViews()
        val folders = LinkStore.getFolders(this)
        val items = ArrayList<String>()
        items.add("সব")
        items.addAll(folders)
        items.add("আর্কাইভ")
        items.add("ভল্ট")

        for (f in items) {
            val active = activeFilter == f
            val color = if (f == "সব" || f == "আর্কাইভ") cAccent() else LinkStore.tagColor(f)
            val label = when (f) {
                "সব", "আর্কাইভ" -> f
                "ভল্ট" -> "🔒 ভল্ট"
                else -> "● $f"
            }
            val btn = Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = if (active) roundBg(color, 14, color) else roundBg(cCard(), 14, cStroke())
                setTextColor(Color.parseColor(if (active) "#FFFFFF" else cBtnTxt()))
                setOnClickListener {
                    if (f == "ভল্ট" && !isVaultUnlocked) {
                        requestVaultAccess()
                    } else {
                        activeFilter = f
                        exitMultiSelect()
                        refreshFilters()
                        refreshList()
                    }
                }
            }
            filterRow.addView(btn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) })
        }

        val addFolderBtn = Button(this).apply {
            text = "+ নতুন"
            textSize = 12f
            isAllCaps = false
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = roundBg(cDeep(), 14, cAccent())
            setTextColor(Color.parseColor(cAccent()))
            setOnClickListener { showAddFolderDialog() }
        }
        filterRow.addView(addFolderBtn)
    }

    private fun getFilteredSortedItems(): List<LinkItem> {
        val all = LinkStore.getAll(this)
        val filtered = all.filter { item ->
            val matchFilter = when (activeFilter) {
                "ভল্ট" -> item.vault
                "আর্কাইভ" -> !item.vault && item.archived
                "সব" -> !item.vault && !item.archived
                else -> !item.vault && !item.archived && item.tag == activeFilter
            }
            val source = LinkStore.sourceBadge(item.url).lowercase()
            val matchSearch = searchQuery.isEmpty() ||
                item.title.lowercase().contains(searchQuery) ||
                item.url.lowercase().contains(searchQuery) ||
                item.note.lowercase().contains(searchQuery) ||
                item.tag.lowercase().contains(searchQuery) ||
                source.contains(searchQuery)
            matchFilter && matchSearch
        }

        val sortMode = LinkStore.getSortMode(this)
        val comparator = when (sortMode) {
            LinkStore.SORT_OLDEST -> compareByDescending<LinkItem> { it.pinned }.thenBy { it.createdMs }
            LinkStore.SORT_ALPHA -> compareByDescending<LinkItem> { it.pinned }.thenBy { it.title.lowercase() }
            else -> compareByDescending<LinkItem> { it.pinned }.thenByDescending { it.createdMs }
        }
        return filtered.sortedWith(comparator)
    }

    private fun refreshList() {
        listContainer.removeAllViews()
        val sorted = getFilteredSortedItems()
        val sortLabel = when (LinkStore.getSortMode(this)) {
            LinkStore.SORT_OLDEST -> "পুরনো আগে"
            LinkStore.SORT_ALPHA -> "A–Z"
            else -> "নতুন আগে"
        }
        val filterName = if (activeFilter == "ভল্ট") "🔒 ভল্ট" else activeFilter
        tvCount.text = "${sorted.size}টি লিংক • $filterName • $sortLabel"

        if (sorted.isEmpty()) {
            listContainer.addView(makeText(
                when (activeFilter) {
                    "ভল্ট" -> "ভল্ট খালি আছে। কোনো লিংক লুকাতে '⋯ → ভল্টে লুকান' ব্যবহার করুন।"
                    "আর্কাইভ" -> "আর্কাইভে কোনো লিংক নেই।"
                    else -> "এখানে এখনো কোনো লিংক নেই।\nউপরের ＋ বাটনে চাপুন বা অন্য অ্যাপ থেকে শেয়ার করুন।"
                },
                13.5f, cSubText()
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(40), dp(20), dp(20))
            })
            return
        }

        for (item in sorted) {
            listContainer.addView(buildLinkCard(item), lpBottom(8))
        }
    }

    private fun buildLinkCard(item: LinkItem): LinearLayout {
        val tagHex = LinkStore.tagColor(item.tag)
        val isSelected = multiSelectMode && selectedIds.contains(item.id)
        val (isRisky, riskMsg) = LinkStore.isRiskyOrShortUrl(item.url)
        val source = LinkStore.sourceBadge(item.url)
        val ytTime = LinkStore.extractYouTubeTimestamp(item.url)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(
                if (isSelected) cCardSelected() else cCard(),
                14,
                if (isSelected) "#3B82F6" else cStroke()
            )
            setOnClickListener {
                if (multiSelectMode) {
                    toggleSelection(item.id)
                } else {
                    openUrlWithSafetyCheck(item)
                }
            }
            setOnLongClickListener {
                if (!multiSelectMode) {
                    multiSelectMode = true
                    selectedIds.clear()
                    selectedIds.add(item.id)
                    updateMultiBar()
                    refreshList()
                }
                true
            }
        }

        // Left folder color accent stripe
        val stripe = View(this).apply {
            setBackgroundColor(Color.parseColor(tagHex))
        }
        outer.addView(stripe, LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        // Top meta row: source badge + tag pill + pin + yt timestamp + risky warning
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        if (multiSelectMode) {
            val check = makeText(if (isSelected) "☑ " else "☐ ", 14f, if (isSelected) cAccent() else cSubText(), bold = true)
            topRow.addView(check)
        }

        val sourceBadgeView = makeText(source, 10.5f, if (isLightTheme) "#0F172A" else "#E2E8F0", bold = true).apply {
            background = roundBg(cDeep(), 8, cStroke())
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }
        topRow.addView(sourceBadgeView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })

        val tagPill = makeText("● ${item.tag}", 10.5f, "#FFFFFF", bold = true).apply {
            background = roundBg(tagHex, 8, tagHex)
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }
        topRow.addView(tagPill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })

        if (ytTime.isNotEmpty()) {
            topRow.addView(makeText("⏱ $ytTime", 10.5f, "#F43F5E", bold = true).apply {
                setPadding(0, 0, dp(5), 0)
            })
        }
        if (isRisky) {
            topRow.addView(makeText("⚠", 12f, "#F59E0B").apply {
                setPadding(0, 0, dp(5), 0)
            })
        }
        if (item.pinned) {
            topRow.addView(makeText("📌", 12f, "#F59E0B"))
        }

        topRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        if (item.createdAt.isNotEmpty()) {
            topRow.addView(makeText(item.createdAt, 10f, cSubText()))
        }
        card.addView(topRow, lpBottom(5))

        // Title
        card.addView(makeText(item.title, 14.5f, cText(), bold = true))

        // Clean URL snippet
        card.addView(makeText(item.url, 11.5f, cAccent()).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })

        // Risky note snippet if applicable
        if (isRisky) {
            card.addView(makeText(riskMsg, 10.5f, "#F59E0B").apply {
                setPadding(0, dp(2), 0, 0)
            })
        }

        // Optional user note
        if (item.note.isNotEmpty()) {
            card.addView(makeText("📝 ${item.note}", 12f, cSubText()).apply {
                setPadding(0, dp(3), 0, 0)
            })
        }

        // Quick action buttons
        if (!multiSelectMode) {
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
            }
            actions.addView(makeSmallBtn("ওপেন", cAccent(), if (isLightTheme) "#FFFFFF" else "#0B1320") {
                openUrlWithSafetyCheck(item)
            })
            actions.addView(makeSmallBtn("কপি", cBtnBg(), cBtnTxt()) { copyText(item.url) })
            actions.addView(makeSmallBtn("প্রিভিউ", cBtnBg(), cBtnTxt()) { showCleanPreviewDialog(item) })
            actions.addView(makeSmallBtn("শেয়ার", cBtnBg(), cBtnTxt()) { shareUrl(item) })
            actions.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            actions.addView(makeSmallBtn("⋯", cBtnBg(), cText()) { showItemMenu(item) })
            card.addView(actions)
        }

        outer.addView(card)
        return outer
    }

    // ---------- Multi-select helpers ----------
    private fun toggleSelection(id: String) {
        if (selectedIds.contains(id)) selectedIds.remove(id) else selectedIds.add(id)
        if (selectedIds.isEmpty()) {
            exitMultiSelect()
        } else {
            updateMultiBar()
            refreshList()
        }
    }

    private fun updateMultiBar() {
        multiBar.visibility = if (multiSelectMode) View.VISIBLE else View.GONE
        tvMultiCount.text = "${selectedIds.size}টি সিলেক্টেড"
    }

    private fun exitMultiSelect() {
        multiSelectMode = false
        selectedIds.clear()
        multiBar.visibility = View.GONE
        refreshList()
    }

    private fun toggleSelectAllVisible() {
        val visible = getFilteredSortedItems().map { it.id }
        if (selectedIds.size == visible.size && visible.isNotEmpty()) {
            selectedIds.clear()
            exitMultiSelect()
        } else {
            selectedIds.clear()
            selectedIds.addAll(visible)
            updateMultiBar()
            refreshList()
        }
    }

    private fun showBulkMoveDialog() {
        val folders = LinkStore.getFolders(this).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("${selectedIds.size}টি লিংক কোন ক্যাটাগরিতে সরাবেন?")
            .setItems(folders) { _, which ->
                LinkStore.moveMany(this, selectedIds.toSet(), folders[which])
                Toast.makeText(this, "${folders[which]}-এ সরানো হয়েছে", Toast.LENGTH_SHORT).show()
                exitMultiSelect()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun bulkToggleVault() {
        val moveToVault = activeFilter != "ভল্ট"
        LinkStore.setVaultMany(this, selectedIds.toSet(), moveToVault)
        Toast.makeText(
            this,
            if (moveToVault) "ভল্টে লুকানো হয়েছে" else "ভল্ট থেকে বের করা হয়েছে",
            Toast.LENGTH_SHORT
        ).show()
        exitMultiSelect()
    }

    private fun bulkArchive() {
        val toArchive = activeFilter != "আর্কাইভ"
        LinkStore.setArchivedMany(this, selectedIds.toSet(), toArchive)
        Toast.makeText(
            this,
            if (toArchive) "আর্কাইভ হয়েছে" else "আর্কাইভ থেকে ফেরানো হয়েছে",
            Toast.LENGTH_SHORT
        ).show()
        exitMultiSelect()
    }

    private fun bulkDelete() {
        val removed = LinkStore.deleteMany(this, selectedIds.toSet())
        exitMultiSelect()
        if (removed.isNotEmpty()) showUndoBar(removed)
    }

    // ---------- Undo delete ----------
    private fun showUndoBar(removed: List<LinkItem>) {
        lastDeletedItems = removed
        tvUndoMsg.text = "${removed.size}টি লিংক ডিলিট হয়েছে"
        undoBar.visibility = View.VISIBLE
        undoRunnable?.let { undoHandler.removeCallbacks(it) }
        val r = Runnable {
            undoBar.visibility = View.GONE
            lastDeletedItems = emptyList()
        }
        undoRunnable = r
        undoHandler.postDelayed(r, 5500L)
    }

    private fun performUndo() {
        if (lastDeletedItems.isNotEmpty()) {
            LinkStore.restoreMany(this, lastDeletedItems)
            lastDeletedItems = emptyList()
            undoRunnable?.let { undoHandler.removeCallbacks(it) }
            undoBar.visibility = View.GONE
            refreshList()
            Toast.makeText(this, "ফিরিয়ে আনা হয়েছে", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Sort menu ----------
    private fun showSortMenu() {
        val current = LinkStore.getSortMode(this)
        val labels = arrayOf("নতুন → পুরনো", "পুরনো → নতুন", "নাম অনুযায়ী (A–Z)")
        AlertDialog.Builder(this)
            .setTitle("সাজানোর ক্রম (Sort)")
            .setSingleChoiceItems(labels, current) { d, which ->
                LinkStore.setSortMode(this, which)
                refreshList()
                d.dismiss()
            }
            .setNegativeButton("বন্ধ", null)
            .show()
    }

    // ---------- Clean preview & safety warning ----------
    private fun showCleanPreviewDialog(item: LinkItem) {
        val host = LinkStore.extractHost(item.url)
        val source = LinkStore.sourceBadge(item.url)
        val (isRisky, riskMsg) = LinkStore.isRiskyOrShortUrl(item.url)
        val msg = StringBuilder()
            .append("সোর্স: ").append(source).append("\n")
            .append("ডোমেইন: ").append(host.ifEmpty { "অজানা" }).append("\n")
            .append("ক্যাটাগরি: ").append(item.tag).append("\n\n")
            .append("সম্পূর্ণ ক্লিন URL:\n").append(item.url)
        if (isRisky) {
            msg.append("\n\n⚠ সতর্কতা:\n").append(riskMsg)
        }
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setMessage(msg.toString())
            .setPositiveButton("ওপেন করুন") { _, _ -> launchBrowser(item.url) }
            .setNeutralButton("কপি") { _, _ -> copyText(item.url) }
            .setNegativeButton("বন্ধ", null)
            .show()
    }

    private fun openUrlWithSafetyCheck(item: LinkItem) {
        val (isRisky, riskMsg) = LinkStore.isRiskyOrShortUrl(item.url)
        if (isRisky) {
            AlertDialog.Builder(this)
                .setTitle("⚠ লিংক সতর্কতা")
                .setMessage("$riskMsg\n\nপুরো লিংক:\n${item.url}")
                .setPositiveButton("তবুও ওপেন করুন") { _, _ -> launchBrowser(item.url) }
                .setNeutralButton("কপি") { _, _ -> copyText(item.url) }
                .setNegativeButton("বাতিল", null)
                .show()
        } else {
            launchBrowser(item.url)
        }
    }

    private fun launchBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "লিংকটি খোলা যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Item overflow menu ----------
    private fun showItemMenu(item: LinkItem) {
        val options = arrayOf(
            if (item.pinned) "আনপিন করুন" else "পিন করে উপরে রাখুন",
            "এডিট করুন",
            if (item.vault) "ভল্ট থেকে বের করুন" else "🔒 ভল্টে লুকান",
            if (item.archived) "আর্কাইভ থেকে ফেরান" else "আর্কাইভ করুন",
            "ডিলিট করুন"
        )
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> { LinkStore.update(this, item.copy(pinned = !item.pinned)); refreshList() }
                    1 -> showAddEditDialog(item)
                    2 -> {
                        LinkStore.update(this, item.copy(vault = !item.vault, archived = false))
                        refreshList()
                        Toast.makeText(
                            this,
                            if (!item.vault) "ভল্টে লুকানো হয়েছে" else "ভল্ট থেকে বের করা হয়েছে",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    3 -> { LinkStore.update(this, item.copy(archived = !item.archived)); refreshList() }
                    4 -> {
                        val removed = LinkStore.delete(this, item.id)
                        refreshList()
                        if (removed != null) showUndoBar(listOf(removed))
                    }
                }
            }
            .show()
    }

    // ---------- Add / Edit link dialog ----------
    private fun showAddEditDialog(existing: LinkItem?, prefillUrl: String = "") {
        var selectedTag = existing?.tag ?: if (activeFilter != "সব" && activeFilter != "আর্কাইভ" && activeFilter != "ভল্ট") activeFilter else LinkStore.DEFAULT_TAGS[0]

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(6))
        }
        val etUrl = makeInput("URL (যেমন https://...)", existing?.url ?: prefillUrl)
        val etYtTime = makeInput("YouTube টাইমস্ট্যাম্প (যেমন 2:30 বা 90)", LinkStore.extractYouTubeTimestamp(existing?.url ?: prefillUrl))
        val etTitle = makeInput("টাইটেল (খালি থাকলে অটো নেবে)", existing?.title ?: "")
        val etNote = makeInput("ছোট নোট (ঐচ্ছিক)", existing?.note ?: "")

        wrap.addView(etUrl, lpBottom(8))
        etYtTime.visibility = if (LinkStore.isYouTubeUrl(existing?.url ?: prefillUrl)) View.VISIBLE else View.GONE
        wrap.addView(etYtTime, lpBottom(8))
        wrap.addView(etTitle, lpBottom(8))
        wrap.addView(etNote, lpBottom(8))

        etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val u = LinkStore.cleanUrl(s?.toString() ?: "")
                etYtTime.visibility = if (LinkStore.isYouTubeUrl(u)) View.VISIBLE else View.GONE
            }
        })

        wrap.addView(makeText("ক্যাটাগরি:", 12f, cSubText()))
        val tagScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val tagRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(8))
        }
        tagScroll.addView(tagRow)
        wrap.addView(tagScroll)

        val chipButtons = ArrayList<Pair<String, Button>>()
        fun styleChips() {
            for ((tag, btn) in chipButtons) {
                val on = tag == selectedTag
                val col = LinkStore.tagColor(tag)
                btn.background = if (on) roundBg(col, 14, col) else roundBg(cBtnBg(), 14, cStroke())
                btn.setTextColor(Color.parseColor(if (on) "#FFFFFF" else cBtnTxt()))
            }
        }
        fun rebuildChips() {
            tagRow.removeAllViews()
            chipButtons.clear()
            for (tag in LinkStore.getFolders(this)) {
                val b = Button(this).apply {
                    text = "● $tag"
                    textSize = 11.5f
                    isAllCaps = false
                    minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                    setPadding(dp(11), dp(5), dp(11), dp(5))
                    setOnClickListener { selectedTag = tag; styleChips() }
                }
                chipButtons.add(Pair(tag, b))
                tagRow.addView(b, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) })
            }
            val addCat = Button(this).apply {
                text = "+ নতুন"
                textSize = 11.5f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(11), dp(5), dp(11), dp(5))
                background = roundBg(cDeep(), 14, cAccent())
                setTextColor(Color.parseColor(cAccent()))
                setOnClickListener {
                    showAddFolderDialog { newName ->
                        selectedTag = newName
                        rebuildChips()
                    }
                }
            }
            tagRow.addView(addCat)
            styleChips()
        }
        rebuildChips()

        val cbVault = CheckBox(this).apply {
            text = "🔒 ভল্টে লুকিয়ে রাখুন"
            textSize = 12.5f
            isChecked = existing?.vault ?: (activeFilter == "ভল্ট")
            setTextColor(Color.parseColor(cText()))
        }
        wrap.addView(cbVault)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "নতুন লিংক যোগ করুন" else "লিংক এডিট করুন")
            .setView(wrap)
            .setPositiveButton("সেভ") { _, _ ->
                var cleaned = LinkStore.cleanUrl(etUrl.text.toString())
                if (cleaned.isEmpty()) {
                    Toast.makeText(this, "সঠিক URL দিন", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val tsInput = etYtTime.text.toString().trim()
                if (LinkStore.isYouTubeUrl(cleaned) && tsInput.isNotEmpty()) {
                    cleaned = LinkStore.applyYouTubeTimestamp(cleaned, tsInput)
                }

                val commitSave = {
                    if (existing == null) {
                        LinkStore.add(this, etTitle.text.toString(), cleaned, selectedTag, etNote.text.toString(), cbVault.isChecked)
                        Toast.makeText(this, "সেভ হয়েছে", Toast.LENGTH_SHORT).show()
                    } else {
                        LinkStore.update(this, existing.copy(
                            title = etTitle.text.toString().trim().ifEmpty { LinkStore.guessTitle(cleaned) },
                            url = cleaned,
                            tag = selectedTag,
                            note = etNote.text.toString().trim(),
                            vault = cbVault.isChecked
                        ))
                        Toast.makeText(this, "আপডেট হয়েছে", Toast.LENGTH_SHORT).show()
                    }
                    refreshFilters()
                    refreshList()
                }

                val dup = LinkStore.findDuplicate(this, cleaned, excludeId = existing?.id)
                if (dup != null) {
                    AlertDialog.Builder(this)
                        .setTitle("⚠ ডুপ্লিকেট লিংক")
                        .setMessage("এই লিংকটি আগে থেকেই \"${dup.title}\" (${dup.tag}) নামে সেভ করা আছে। তবুও আবার সেভ করবেন?")
                        .setPositiveButton("আবার সেভ") { _, _ -> commitSave() }
                        .setNegativeButton("বাতিল", null)
                        .show()
                } else {
                    commitSave()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showAddFolderDialog(onAdded: ((String) -> Unit)? = null) {
        val et = makeInput("নতুন ক্যাটাগরির নাম", "")
        val box = LinearLayout(this).apply {
            setPadding(dp(18), dp(12), dp(18), dp(6))
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("নতুন কাস্টম ক্যাটাগরি")
            .setView(box)
            .setPositiveButton("যোগ করুন") { _, _ ->
                val name = et.text.toString().trim()
                if (LinkStore.addFolder(this, name)) {
                    refreshFilters()
                    onAdded?.invoke(name)
                    Toast.makeText(this, "\"$name\" যোগ হয়েছে", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "নামটি খালি বা আগে থেকেই আছে", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    // ---------- Backup Export / Import ----------
    private fun showBackupMenu() {
        val items = arrayOf(
            "📤 JSON ফাইল হিসেবে ব্যাকআপ (Export)",
            "📥 JSON ফাইল থেকে রিস্টোর (Import)",
            "📋 ব্যাকআপ JSON কপি করুন",
            "📝 JSON পেস্ট করে রিস্টোর করুন"
        )
        AlertDialog.Builder(this)
            .setTitle("ব্যাকআপ ও রিস্টোর")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/json"
                            putExtra(Intent.EXTRA_TITLE, "LinkBox_backup.json")
                        }
                        try {
                            startActivityForResult(intent, REQ_EXPORT_JSON)
                        } catch (_: Exception) {
                            Toast.makeText(this, "ফাইল সেভার খোলা যায়নি, কপি অপশন ব্যবহার করুন", Toast.LENGTH_SHORT).show()
                        }
                    }
                    1 -> {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }
                        try {
                            startActivityForResult(intent, REQ_IMPORT_JSON)
                        } catch (_: Exception) {
                            Toast.makeText(this, "ফাইল পিকার খোলা যায়নি", Toast.LENGTH_SHORT).show()
                        }
                    }
                    2 -> {
                        copyText(LinkStore.exportBackupJson(this))
                        Toast.makeText(this, "সব লিংকের ব্যাকআপ JSON কপি হয়েছে", Toast.LENGTH_SHORT).show()
                    }
                    3 -> showPasteImportDialog()
                }
            }
            .show()
    }

    private fun showPasteImportDialog() {
        val et = EditText(this).apply {
            hint = "ব্যাকআপ JSON এখানে পেস্ট করুন..."
            textSize = 12.5f
            minLines = 5
            maxLines = 9
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor(cSubText()))
            background = roundBg(cDeep(), 10, cStroke())
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val box = LinearLayout(this).apply {
            setPadding(dp(16), dp(10), dp(16), dp(6))
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("JSON পেস্ট করে রিস্টোর")
            .setView(box)
            .setPositiveButton("ইমপোর্ট") { _, _ ->
                handleImportJson(et.text.toString())
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data ?: return
        if (requestCode == REQ_EXPORT_JSON) {
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                        writer.write(LinkStore.exportBackupJson(this))
                    }
                }
                Toast.makeText(this, "ব্যাকআপ ফাইল সেভ হয়েছে", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "ব্যাকআপ সেভ করতে সমস্যা হয়েছে", Toast.LENGTH_SHORT).show()
            }
        } else if (requestCode == REQ_IMPORT_JSON) {
            try {
                val sb = StringBuilder()
                contentResolver.openInputStream(uri)?.use { ins ->
                    BufferedReader(InputStreamReader(ins, Charsets.UTF_8)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            sb.append(line).append('\n')
                        }
                    }
                }
                handleImportJson(sb.toString())
            } catch (_: Exception) {
                Toast.makeText(this, "ফাইলটি পড়া যায়নি", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleImportJson(raw: String) {
        try {
            val (added, skipped) = LinkStore.importBackupJson(this, raw)
            refreshFilters()
            refreshList()
            Toast.makeText(this, "$added টি লিংক যোগ হয়েছে ($skipped টি ডুপ্লিকেট বাদ)", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, "সঠিক LinkBox JSON ফরম্যাট নয়", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Vault & App Lock ----------
    private fun requestVaultAccess() {
        if (!LinkStore.hasPin(this)) {
            showSetPinDialog(afterSet = {
                isVaultUnlocked = true
                activeFilter = "ভল্ট"
                refreshFilters()
                refreshList()
            }, enableWholeApp = false)
            return
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val et = EditText(this).apply {
            hint = "পিন দিন"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor(cSubText()))
            background = roundBg(cDeep(), 10, cStroke())
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        box.addView(et)
        val dialog = AlertDialog.Builder(this)
            .setTitle("🔒 ভল্ট আনলক করুন")
            .setView(box)
            .setPositiveButton("খুলুন") { _, _ ->
                if (LinkStore.verifyPin(this, et.text.toString())) {
                    isVaultUnlocked = true
                    activeFilter = "ভল্ট"
                    refreshFilters()
                    refreshList()
                } else {
                    Toast.makeText(this, "ভুল পিন", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .create()

        if (LinkStore.isBioEnabled(this) && canUseBiometric()) {
            dialog.setButton(AlertDialog.BUTTON_NEUTRAL, "ফিঙ্গারপ্রিন্ট") { _, _ ->
                triggerBiometricPrompt {
                    isVaultUnlocked = true
                    activeFilter = "ভল্ট"
                    refreshFilters()
                    refreshList()
                }
            }
        }
        dialog.show()
    }

    private fun buildLockOverlay(): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor(cPage()))
            setPadding(dp(28), dp(28), dp(28), dp(28))
            visibility = View.GONE
        }
        wrap.addView(makeText("🔒", 40f, cAccent()).apply { gravity = Gravity.CENTER })
        wrap.addView(makeText("LinkBox লক করা আছে", 19f, cText(), bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(16))
        })

        etPinInput = EditText(this).apply {
            hint = "পিন দিন"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor(cSubText()))
            background = roundBg(cCard(), 12, cStroke())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        wrap.addView(etPinInput, LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        val btnUnlock = Button(this).apply {
            text = "আনলক করুন"
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.parseColor(if (isLightTheme) "#FFFFFF" else "#0B1320"))
            background = roundBg(cAccent(), 12, cAccent())
            setPadding(dp(22), dp(10), dp(22), dp(10))
            setOnClickListener {
                if (LinkStore.verifyPin(this@MainActivity, etPinInput.text.toString())) {
                    etPinInput.setText("")
                    unlockApp()
                } else {
                    Toast.makeText(this@MainActivity, "ভুল পিন", Toast.LENGTH_SHORT).show()
                }
            }
        }
        wrap.addView(btnUnlock, LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        btnUseFingerprint = Button(this).apply {
            text = "ফিঙ্গারপ্রিন্ট দিয়ে খুলুন"
            isAllCaps = false
            textSize = 13.5f
            setTextColor(Color.parseColor(cBtnTxt()))
            background = roundBg(cBtnBg(), 12, cStroke())
            setPadding(dp(20), dp(10), dp(20), dp(10))
            setOnClickListener { triggerBiometricPrompt { unlockApp() } }
        }
        wrap.addView(btnUseFingerprint, LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT))
        return wrap
    }

    private fun checkLockState() {
        if (LinkStore.isLockEnabled(this) && LinkStore.hasPin(this) && !isUnlocked) {
            showLockOverlay()
        } else {
            lockOverlay.visibility = View.GONE
            refreshFilters()
            refreshList()
        }
    }

    private fun showLockOverlay() {
        lockOverlay.visibility = View.VISIBLE
        btnUseFingerprint.visibility = if (LinkStore.isBioEnabled(this) && canUseBiometric()) View.VISIBLE else View.GONE
        if (LinkStore.isBioEnabled(this) && canUseBiometric()) {
            triggerBiometricPrompt { unlockApp() }
        }
    }

    private fun unlockApp() {
        isUnlocked = true
        lockOverlay.visibility = View.GONE
        refreshFilters()
        refreshList()
        checkClipboardForUrl()
    }

    private fun canUseBiometric(): Boolean {
        return try {
            val bm = getSystemService(BiometricManager::class.java)
            bm?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    private fun triggerBiometricPrompt(onSuccess: () -> Unit) {
        try {
            val prompt = BiometricPrompt.Builder(this)
                .setTitle("LinkBox আনলক")
                .setSubtitle("আপনার ফিঙ্গারপ্রিন্ট দিন")
                .setNegativeButton("পিন ব্যবহার করব", mainExecutor) { _, _ -> }
                .build()
            prompt.authenticate(
                CancellationSignal(),
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        runOnUiThread { onSuccess() }
                    }
                }
            )
        } catch (_: Exception) {
        }
    }

    private fun showLockMenu() {
        val lockOn = LinkStore.isLockEnabled(this)
        val hasPin = LinkStore.hasPin(this)
        val bioOn = LinkStore.isBioEnabled(this)
        val items = ArrayList<String>()
        items.add(if (hasPin) "পিন পরিবর্তন করুন" else "ভল্ট/অ্যাপের জন্য পিন সেট করুন")
        items.add(if (lockOn) "সম্পূর্ণ অ্যাপ লক বন্ধ করুন" else "সম্পূর্ণ অ্যাপ লক চালু করুন")
        if (canUseBiometric()) {
            items.add(if (bioOn) "ফিঙ্গারপ্রিন্ট বন্ধ করুন" else "ফিঙ্গারপ্রিন্ট চালু করুন")
        }
        AlertDialog.Builder(this)
            .setTitle("লক ও ভল্ট সেটিংস")
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> showSetPinDialog(afterSet = null, enableWholeApp = false)
                    1 -> {
                        if (!lockOn && !LinkStore.hasPin(this)) {
                            showSetPinDialog(afterSet = null, enableWholeApp = true)
                        } else {
                            LinkStore.setLockEnabled(this, !lockOn)
                            Toast.makeText(
                                this,
                                if (!lockOn) "অ্যাপ লক চালু হয়েছে" else "অ্যাপ লক বন্ধ হয়েছে",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    2 -> {
                        LinkStore.setBioEnabled(this, !bioOn)
                        Toast.makeText(
                            this,
                            if (!bioOn) "ফিঙ্গারপ্রিন্ট চালু হয়েছে" else "ফিঙ্গারপ্রিন্ট বন্ধ হয়েছে",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            .show()
    }

    private fun showSetPinDialog(afterSet: (() -> Unit)?, enableWholeApp: Boolean) {
        val et = EditText(this).apply {
            hint = "নতুন ৪+ সংখ্যার পিন দিন"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 16f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor(cSubText()))
            background = roundBg(cDeep(), 10, cStroke())
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val box = LinearLayout(this).apply {
            setPadding(dp(18), dp(12), dp(18), dp(6))
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("পিন সেট করুন")
            .setView(box)
            .setPositiveButton("সেভ") { _, _ ->
                val pin = et.text.toString().trim()
                if (pin.length < 4) {
                    Toast.makeText(this, "কমপক্ষে ৪ সংখ্যার পিন দিন", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                LinkStore.setPin(this, pin)
                if (enableWholeApp) LinkStore.setLockEnabled(this, true)
                Toast.makeText(this, "পিন সেভ হয়েছে", Toast.LENGTH_SHORT).show()
                afterSet?.invoke()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    // ---------- Shared utility helpers ----------
    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("linkbox", text))
        Toast.makeText(this, "কপি হয়েছে", Toast.LENGTH_SHORT).show()
    }

    private fun shareUrl(item: LinkItem) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, "${item.title}\n${item.url}")
        }
        startActivity(Intent.createChooser(send, "লিংক শেয়ার করুন"))
    }

    private fun makeHeaderIconBtn(label: String, bg: String, fg: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.parseColor(fg))
            background = roundBg(bg, 10, if (bg == cBtnBg()) cStroke() else bg)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(5) }
            setOnClickListener { onClick() }
        }
    }

    private fun makeSmallBtn(label: String, bg: String, fg: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor(fg))
            background = roundBg(bg, 8, bg)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(9), dp(4), dp(9), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(5) }
            setOnClickListener { onClick() }
        }
    }

    private fun Button.setMarginsEnd(endDp: Int) {
        (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(endDp)
    }

    private fun makeText(text: String, size: Float, color: String, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(null, Typeface.BOLD)
        }
    }

    private fun makeInput(hintText: String, value: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(value)
            textSize = 13.5f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor(cSubText()))
            background = roundBg(cDeep(), 10, cStroke())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
        }
    }

    private fun roundBg(fill: String, radiusDp: Int, stroke: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(stroke))
        }
    }

    private fun lpBottom(bottomDp: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(bottomDp) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}

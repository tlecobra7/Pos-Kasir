package com.possystem.main

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PosMainActivity : AppCompatActivity() {

    private companion object {
        const val WORKER_BASE_URL = "https://pos-api.abdul-muhamad96.workers.dev"
        const val PREFS_NAME = "pos_session_prefs"
    }

    private enum class KasirMode {
        INPUT,          // Panel kanan = Pembayaran (terkunci/monitoring), input barang & tombol bawah aktif
        SUBMENU,        // Panel kanan = Virtual / Lain-lain, tombol pemicu berubah jadi "Cancel ..."
        PAYMENT_LOCK    // Turn-based lock: panel pembayaran aktif, input barang & tombol bawah terkunci
    }

    private data class MenuEntry(val id: String, val title: String, val adminOnly: Boolean = false)
    private data class BottomBtnConfig(
        val id: String,
        val label: String,
        val cancelLabel: String?,
        val action: String,
        val targetPanel: String? = null
    )
    private data class CartItem(
        val plu: String,
        val barcode: String,
        val name: String,
        val price: Long,
        var qty: Int
    )

    // Locale aman (tanpa constructor Locale(String, String) yang deprecated/error)
    private val idLocale: Locale = Locale.forLanguageTag("id-ID")
    private val clockFormatter = SimpleDateFormat("HH:mm:ss", idLocale)
    private val rupiahFormat = NumberFormat.getCurrencyInstance(idLocale).apply {
        maximumFractionDigits = 0
    }

    // Session & Role
    private var authToken = ""
    private var tenantId = "toko_01"
    private var storeName = "Kopi Klan (Demo)"
    private var username = "kasir"
    private var role = "user"
    private val isAdmin: Boolean get() = role.equals("admin", ignoreCase = true)

    // Main UI
    private lateinit var tvStoreName: TextView
    private lateinit var tvRoleBadge: TextView
    private lateinit var tvCashierInfo: TextView
    private lateinit var tvClock: TextView
    private lateinit var rvSidebarMenu: RecyclerView
    private lateinit var rvWorkspaceTabs: RecyclerView
    private lateinit var btnBackMenu: MaterialButton
    private lateinit var btnGearMenu: MaterialButton
    private lateinit var workspaceContainer: FrameLayout
    private lateinit var layoutTaskbarItems: LinearLayout

    // Fullscreen Kasir & Mini-Player
    private lateinit var overlayPosKasirFull: FrameLayout
    private lateinit var cardMiniPlayer: MaterialCardView
    private lateinit var tvMiniTitle: TextView
    private lateinit var tvMiniTotal: TextView
    private lateinit var btnMiniExpand: ImageButton
    private lateinit var btnMiniClose: ImageButton

    // Kasir State
    private var kasirView: View? = null
    private var kasirMode = KasirMode.INPUT
    private var activeRightPanelKey: String? = null
    private var isKasirOpen = false
    private var isKasirMinimized = false
    private var currentSubMenuId: String? = null

    private var bottomButtonsConfig = defaultBottomButtons()
    private val rightPanelItems = mapOf(
        "virtual" to listOf("Cash In", "Cash Out", "PLN", "BPJS", "Pulsa", "Voucher"),
        "misc" to listOf("Reset EDC", "Cek Saldo")
    )
    private val catalog = mutableListOf<CartItem>()
    private val cart = mutableListOf<CartItem>()
    private var pendingDraftItem: CartItem? = null

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            tvClock.text = clockFormatter.format(Date())
            clockHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pos_main)

        loadSession()
        seedDummyCatalog()
        bindMainViews()
        setupSidebarMenu()
        setupWorkspaceTabs()
        setupMiniPlayerDrag()
        fetchRemoteConfigAndProducts()

        clockHandler.post(clockRunnable)
    }

    override fun onDestroy() {
        clockHandler.removeCallbacks(clockRunnable)
        super.onDestroy()
    }

    private fun loadSession() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        authToken = prefs.getString("auth_token", "").orEmpty()
        tenantId = prefs.getString("tenant_id", "toko_01").orEmpty()
        storeName = prefs.getString("store_name", getString(R.string.pos_default_store)).orEmpty()
        username = prefs.getString("username", "kasir").orEmpty()
        role = prefs.getString("role", "user").orEmpty()
    }

    private fun seedDummyCatalog() {
        if (catalog.isNotEmpty()) return
        catalog.addAll(
            listOf(
                CartItem("10001", "8991001", "Kopi Susu Gula Aren", 18000, 1),
                CartItem("10002", "8991002", "Americano Ice", 15000, 1),
                CartItem("10003", "8991003", "Croissant Butter", 22000, 1),
                CartItem("20136196", "8992013", "Produk Demo 201", 33500, 1)
            )
        )
    }

    private fun bindMainViews() {
        tvStoreName = findViewById(R.id.tvStoreName)
        tvRoleBadge = findViewById(R.id.tvRoleBadge)
        tvCashierInfo = findViewById(R.id.tvCashierInfo)
        tvClock = findViewById(R.id.tvClock)
        rvSidebarMenu = findViewById(R.id.rvSidebarMenu)
        rvWorkspaceTabs = findViewById(R.id.rvWorkspaceTabs)
        btnBackMenu = findViewById(R.id.btnBackMenu)
        btnGearMenu = findViewById(R.id.btnGearMenu)
        workspaceContainer = findViewById(R.id.workspaceContainer)
        layoutTaskbarItems = findViewById(R.id.layoutTaskbarItems)

        overlayPosKasirFull = findViewById(R.id.overlayPosKasirFull)
        cardMiniPlayer = findViewById(R.id.cardMiniPlayer)
        tvMiniTitle = findViewById(R.id.tvMiniTitle)
        tvMiniTotal = findViewById(R.id.tvMiniTotal)
        btnMiniExpand = findViewById(R.id.btnMiniExpand)
        btnMiniClose = findViewById(R.id.btnMiniClose)

        tvStoreName.text = storeName
        tvRoleBadge.text = role.uppercase(Locale.ROOT)
        tvCashierInfo.text = getString(R.string.cashier_label_format, username)

        btnBackMenu.setOnClickListener {
            currentSubMenuId = null
            btnBackMenu.visibility = View.GONE
            renderSidebarList(rootMenus())
        }

        btnGearMenu.setOnClickListener {
            if (!isAdmin) {
                Toast.makeText(this, "Pengaturan sistem/tombol hanya untuk mode Admin.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            showPlaceholderWorkspace(
                "Pengaturan Admin",
                "Editor tombol panel bawah/kanan, tema POS, & master barang (role: ADMIN)."
            )
        }

        btnMiniExpand.setOnClickListener { restoreKasirFromMiniPlayer() }
        btnMiniClose.setOnClickListener { closeKasirCompletely() }
    }

    private fun setupWorkspaceTabs() {
        rvWorkspaceTabs.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        val tabs = listOf("Dashboard", "POS Kasir")
        rvWorkspaceTabs.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val btn = MaterialButton(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = 8 }
                }
                return object : RecyclerView.ViewHolder(btn) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val title = tabs[position]
                val btn = holder.itemView as MaterialButton
                btn.text = title
                btn.setOnClickListener {
                    if (title == "POS Kasir") {
                        openKasirFullscreen()
                    } else {
                        showPlaceholderWorkspace("Dashboard", "Toko: $storeName ($tenantId) • Role: ${role.uppercase(Locale.ROOT)}")
                    }
                }
            }

            override fun getItemCount(): Int = tabs.size
        }
    }

    private fun rootMenus() = listOf(
        MenuEntry("operasional", "Operasional & Kasir"),
        MenuEntry("inventori", "Inventori & Produk"),
        MenuEntry("laporan", "Laporan & Analitik"),
        MenuEntry("sistem", "Sistem & Konfigurasi", adminOnly = true)
    )

    private fun subMenus(parentId: String) = when (parentId) {
        "operasional" -> listOf(
            MenuEntry("pos_kasir", "POS Kasir (Fullscreen)"),
            MenuEntry("initial_shift", "Initial Shift / Buka Kasir"),
            MenuEntry("tutup_shift", "Tutup Shift")
        )
        "inventori" -> listOf(
            MenuEntry("data_barang", "Data Barang (PLU/Barcode)", adminOnly = true),
            MenuEntry("cek_stok", "Cek Stok Real-Time")
        )
        "laporan" -> listOf(
            MenuEntry("riwayat_trx", "Riwayat Transaksi"),
            MenuEntry("laporan_harian", "Laporan Penjualan Harian")
        )
        "sistem" -> listOf(
            MenuEntry("edit_tombol", "Atur Tombol Panel Kasir", adminOnly = true),
            MenuEntry("logout", "Keluar / Ganti Akun")
        )
        else -> emptyList()
    }

    private fun setupSidebarMenu() {
        rvSidebarMenu.layoutManager = LinearLayoutManager(this)
        renderSidebarList(rootMenus())
    }

    private fun renderSidebarList(items: List<MenuEntry>) {
        val visibleItems = items.filter { !it.adminOnly || isAdmin }
        rvSidebarMenu.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val btn = MaterialButton(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 12 }
                    textAlignment = View.TEXT_ALIGNMENT_TEXT_START
                }
                return object : RecyclerView.ViewHolder(btn) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val entry = visibleItems[position]
                val btn = holder.itemView as MaterialButton
                btn.text = entry.title
                btn.setOnClickListener { onSidebarItemClicked(entry) }
            }

            override fun getItemCount(): Int = visibleItems.size
        }
    }

    private fun onSidebarItemClicked(entry: MenuEntry) {
        if (entry.adminOnly && !isAdmin) {
            Toast.makeText(this, "Akses ditolak: khusus Admin.", Toast.LENGTH_SHORT).show()
            return
        }

        if (currentSubMenuId == null && subMenus(entry.id).isNotEmpty()) {
            currentSubMenuId = entry.id
            btnBackMenu.visibility = View.VISIBLE
            renderSidebarList(subMenus(entry.id))
            return
        }

        when (entry.id) {
            "pos_kasir" -> openKasirFullscreen()
            "logout" -> logoutSession()
            else -> showPlaceholderWorkspace(entry.title, "Modul ${entry.title} siap dihubungkan ke endpoint D1.")
        }
    }

    private fun showPlaceholderWorkspace(title: String, desc: String) {
        workspaceContainer.removeAllViews()
        val tv = TextView(this).apply {
            text = getString(R.string.workspace_placeholder_format, title, desc)
            textSize = 15f
        }
        workspaceContainer.addView(tv)
    }

    // =========================================================================
    // POS KASIR FULLSCREEN + MINI-PLAYER + TURN-BASED LOCK STATE
    // =========================================================================

    private fun openKasirFullscreen() {
        if (kasirView == null) {
            val inflated = LayoutInflater.from(this)
                .inflate(R.layout.view_pos_kasir_fullscreen, overlayPosKasirFull, false)
            overlayPosKasirFull.addView(inflated)
            kasirView = inflated
            bindKasirViews(inflated)
        }

        isKasirOpen = true
        isKasirMinimized = false
        cardMiniPlayer.visibility = View.GONE
        overlayPosKasirFull.visibility = View.VISIBLE
        applyKasirMode(KasirMode.INPUT, null)
        refreshTotals()
    }

    private fun minimizeKasirToMiniPlayer() {
        if (!isKasirOpen) return
        isKasirMinimized = true
        overlayPosKasirFull.visibility = View.GONE
        cardMiniPlayer.visibility = View.VISIBLE
        refreshTotals()
    }

    private fun restoreKasirFromMiniPlayer() {
        if (!isKasirOpen) return
        isKasirMinimized = false
        cardMiniPlayer.visibility = View.GONE
        overlayPosKasirFull.visibility = View.VISIBLE
        refreshTotals()
    }

    private fun closeKasirCompletely() {
        isKasirOpen = false
        isKasirMinimized = false
        overlayPosKasirFull.visibility = View.GONE
        overlayPosKasirFull.removeAllViews()
        kasirView = null
        cardMiniPlayer.visibility = View.GONE
        kasirMode = KasirMode.INPUT
        activeRightPanelKey = null
        pendingDraftItem = null
        layoutTaskbarItems.removeAllViews()
    }

    private fun bindKasirViews(root: View) {
        val tvMeta = root.findViewById<TextView>(R.id.tvKasirStoreMeta)
        tvMeta.text = getString(R.string.kasir_meta_format, tenantId.uppercase(Locale.ROOT), username)

        val etBarang = root.findViewById<TextInputEditText>(R.id.etInputBarang)
        val etQty = root.findViewById<TextInputEditText>(R.id.etInputQty)
        val btnScan = root.findViewById<ImageButton>(R.id.btnScanCamera)
        val btnMin = root.findViewById<MaterialButton>(R.id.btnMinimizeKasir)
        val btnClose = root.findViewById<MaterialButton>(R.id.btnCloseKasir)
        val btnConfirmPay = root.findViewById<MaterialButton>(R.id.btnConfirmPayment)

        val rvPromo = root.findViewById<RecyclerView>(R.id.rvPromoList)
        rvPromo.layoutManager = LinearLayoutManager(this)

        val rvCart = root.findViewById<RecyclerView>(R.id.rvCartItems)
        rvCart.layoutManager = LinearLayoutManager(this)
        rvCart.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val tv = TextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 8 }
                    setPadding(12, 10, 12, 10)
                }
                return object : RecyclerView.ViewHolder(tv) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val item = cart[position]
                (holder.itemView as TextView).text = getString(
                    R.string.cart_row_format,
                    item.plu,
                    item.name,
                    item.qty,
                    rupiahFormat.format(item.price * item.qty)
                )
            }

            override fun getItemCount(): Int = cart.size
        }

        etBarang.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_NEXT) {
                val query = etBarang.text?.toString()?.trim().orEmpty()
                val found = catalog.firstOrNull {
                    it.plu.equals(query, true) || it.barcode.equals(query, true) || it.name.contains(query, true)
                }
                if (found != null) {
                    pendingDraftItem = found.copy()
                    etQty.requestFocus()
                    etQty.selectAll()
                    Toast.makeText(this, "Pilih Qty lalu Enter: ${found.name}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Barang tidak ditemukan.", Toast.LENGTH_SHORT).show()
                }
                true
            } else {
                false
            }
        }

        etQty.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_SEND) {
                commitDraftToCart(etBarang, etQty, rvCart)
                true
            } else {
                false
            }
        }

        btnScan.setOnClickListener {
            Toast.makeText(this, "Scan kamera siap dihubungkan ke ML Kit / ZXing.", Toast.LENGTH_SHORT).show()
        }

        btnMin.setOnClickListener { minimizeKasirToMiniPlayer() }
        btnClose.setOnClickListener { closeKasirCompletely() }

        btnConfirmPay.setOnClickListener {
            val etPaid = root.findViewById<TextInputEditText>(R.id.etPaidAmount)
            val paid = etPaid.text?.toString()?.toLongOrNull() ?: 0L
            val total = cartTotal()
            if (cart.isEmpty()) {
                Toast.makeText(this, "Keranjang masih kosong.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (paid < total) {
                Toast.makeText(this, "Nominal bayar kurang dari total.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val change = paid - total
            root.findViewById<TextView>(R.id.tvChangeAmount).text =
                getString(R.string.change_format, rupiahFormat.format(change))
            submitTransactionToWorker(paid, change)
            cart.clear()
            pendingDraftItem = null
            etPaid.text?.clear()
            rvCart.adapter?.notifyDataSetChanged()
            applyKasirMode(KasirMode.INPUT, null)
            refreshTotals()
        }

        renderDynamicBottomButtons(root)
    }

    private fun commitDraftToCart(
        etBarang: TextInputEditText,
        etQty: TextInputEditText,
        rvCart: RecyclerView
    ) {
        val draft = pendingDraftItem ?: return
        val qty = (etQty.text?.toString()?.toIntOrNull() ?: 1).coerceAtLeast(1)
        val existing = cart.firstOrNull { it.plu == draft.plu }
        if (existing != null) {
            existing.qty += qty
        } else {
            cart.add(draft.copy(qty = qty))
        }
        pendingDraftItem = null
        etBarang.text?.clear()
        etQty.setText(getString(R.string.default_qty))
        etBarang.requestFocus()
        rvCart.adapter?.notifyDataSetChanged()
        refreshTotals()
    }

    private fun renderDynamicBottomButtons(root: View) {
        val container = root.findViewById<LinearLayout>(R.id.layoutDynamicBottomButtons)
        container.removeAllViews()

        bottomButtonsConfig.forEach { cfg ->
            val btn = MaterialButton(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 8 }
                val isActiveToggle =
                    (cfg.action == "panel_right" && kasirMode == KasirMode.SUBMENU && activeRightPanelKey == cfg.targetPanel) ||
                        (cfg.action == "payment_mode" && kasirMode == KasirMode.PAYMENT_LOCK)
                text = if (isActiveToggle && !cfg.cancelLabel.isNullOrBlank()) cfg.cancelLabel else cfg.label
                tag = cfg.action
                setOnClickListener { handleBottomButtonAction(cfg) }
            }
            container.addView(btn)
        }
    }

    private fun handleBottomButtonAction(cfg: BottomBtnConfig) {
        when (cfg.action) {
            "panel_right" -> {
                val target = cfg.targetPanel ?: return
                if (kasirMode == KasirMode.SUBMENU && activeRightPanelKey == target) {
                    applyKasirMode(KasirMode.INPUT, null)
                } else {
                    applyKasirMode(KasirMode.SUBMENU, target)
                }
            }
            "payment_mode" -> {
                if (kasirMode == KasirMode.PAYMENT_LOCK) {
                    applyKasirMode(KasirMode.INPUT, null)
                } else {
                    applyKasirMode(KasirMode.PAYMENT_LOCK, "payment")
                }
            }
            "cancel_sales" -> {
                cart.clear()
                pendingDraftItem = null
                kasirView?.findViewById<RecyclerView>(R.id.rvCartItems)?.adapter?.notifyDataSetChanged()
                applyKasirMode(KasirMode.INPUT, null)
                refreshTotals()
                Toast.makeText(this, "Transaksi dibatalkan.", Toast.LENGTH_SHORT).show()
            }
            "pending_sales" -> {
                Toast.makeText(this, "Pending sales siap dihubungkan ke /api/transactions.", Toast.LENGTH_SHORT).show()
            }
            "search_item" -> {
                kasirView?.findViewById<TextInputEditText>(R.id.etInputBarang)?.requestFocus()
            }
        }
    }

    private fun applyKasirMode(mode: KasirMode, panelKey: String?) {
        val root = kasirView ?: return
        kasirMode = mode
        activeRightPanelKey = panelKey

        val tvState = root.findViewById<TextView>(R.id.tvKasirLockState)
        val panelPayment = root.findViewById<LinearLayout>(R.id.panelPaymentMode)
        val panelSub = root.findViewById<LinearLayout>(R.id.panelSubMenuMode)
        val tvSubTitle = root.findViewById<TextView>(R.id.tvSubMenuTitle)
        val rvSub = root.findViewById<RecyclerView>(R.id.rvRightSubMenu)

        val etBarang = root.findViewById<TextInputEditText>(R.id.etInputBarang)
        val etQty = root.findViewById<TextInputEditText>(R.id.etInputQty)
        val btnScan = root.findViewById<ImageButton>(R.id.btnScanCamera)
        val etPaid = root.findViewById<TextInputEditText>(R.id.etPaidAmount)
        val btnConfirm = root.findViewById<MaterialButton>(R.id.btnConfirmPayment)
        val btnMin = root.findViewById<MaterialButton>(R.id.btnMinimizeKasir)
        val btnClose = root.findViewById<MaterialButton>(R.id.btnCloseKasir)

        when (mode) {
            KasirMode.INPUT -> {
                tvState.text = getString(R.string.kasir_mode_input)
                panelPayment.visibility = View.VISIBLE
                panelSub.visibility = View.GONE
                etPaid.isEnabled = false
                btnConfirm.isEnabled = false

                etBarang.isEnabled = true
                etQty.isEnabled = true
                btnScan.isEnabled = true
                btnMin.isEnabled = true
                btnClose.isEnabled = true
                setDynamicButtonsEnabled(root, allowOnlyAction = null)
            }
            KasirMode.SUBMENU -> {
                val key = panelKey ?: "virtual"
                tvState.text = getString(R.string.kasir_mode_format, key.uppercase(Locale.ROOT))
                panelPayment.visibility = View.GONE
                panelSub.visibility = View.VISIBLE
                tvSubTitle.text = key.uppercase(Locale.ROOT)

                val items = rightPanelItems[key].orEmpty()
                rvSub.layoutManager = GridLayoutManager(this, 2)
                rvSub.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                        val btn = Button(parent.context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        }
                        return object : RecyclerView.ViewHolder(btn) {}
                    }

                    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                        val label = items[position]
                        val btn = holder.itemView as Button
                        btn.text = label
                        btn.setOnClickListener {
                            Toast.makeText(this@PosMainActivity, "Sub-menu dipilih: $label", Toast.LENGTH_SHORT).show()
                        }
                    }

                    override fun getItemCount(): Int = items.size
                }

                etBarang.isEnabled = true
                etQty.isEnabled = true
                btnScan.isEnabled = true
                btnMin.isEnabled = true
                btnClose.isEnabled = true
                setDynamicButtonsEnabled(root, allowOnlyAction = null)
            }
            KasirMode.PAYMENT_LOCK -> {
                tvState.text = getString(R.string.kasir_mode_pay_lock)
                panelPayment.visibility = View.VISIBLE
                panelSub.visibility = View.GONE
                etPaid.isEnabled = true
                btnConfirm.isEnabled = true
                etPaid.requestFocus()

                etBarang.isEnabled = false
                etQty.isEnabled = false
                btnScan.isEnabled = false
                btnMin.isEnabled = false
                btnClose.isEnabled = false
                setDynamicButtonsEnabled(root, allowOnlyAction = "payment_mode")
            }
        }

        renderDynamicBottomButtons(root)
    }

    private fun setDynamicButtonsEnabled(root: View, allowOnlyAction: String?) {
        val container = root.findViewById<LinearLayout>(R.id.layoutDynamicBottomButtons)
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            child.isEnabled = allowOnlyAction == null || child.tag == allowOnlyAction
        }
    }

    private fun cartTotal(): Long = cart.sumOf { it.price * it.qty }

    private fun refreshTotals() {
        val formatted = rupiahFormat.format(cartTotal())
        tvMiniTotal.text = getString(R.string.mini_total_format, formatted)
        kasirView?.findViewById<TextView>(R.id.tvGrandTotal)?.text = formatted
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupMiniPlayerDrag() {
        var dX = 0f
        var dY = 0f
        cardMiniPlayer.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dX = view.x - event.rawX
                    dY = view.y - event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    view.animate()
                        .x(event.rawX + dX)
                        .y(event.rawY + dY)
                        .setDuration(0)
                        .start()
                    true
                }
                else -> false
            }
        }
    }

    private fun fetchRemoteConfigAndProducts() {
        if (authToken.isBlank()) return
        lifecycleScope.launch {
            val cfgResult = getAuthorizedJson("$WORKER_BASE_URL/api/pos/config")
            cfgResult.onSuccess { json ->
                val buttonsArr = json.optJSONObject("data")?.optJSONObject("config")
                    ?.optJSONObject("bottomBar")?.optJSONArray("buttons")
                if (buttonsArr != null && buttonsArr.length() > 0) {
                    bottomButtonsConfig = parseButtonsArray(buttonsArr)
                }
            }
        }
    }

    private fun parseButtonsArray(arr: JSONArray): List<BottomBtnConfig> {
        val list = mutableListOf<BottomBtnConfig>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (!obj.optBoolean("enabled", true)) continue
            list.add(
                BottomBtnConfig(
                    id = obj.optString("id", "btn_$i"),
                    label = obj.optString("label", "Tombol"),
                    cancelLabel = obj.optString("cancelLabel", "").ifBlank { null },
                    action = obj.optString("action", "search_item"),
                    targetPanel = obj.optString("targetPanel", "").ifBlank { null }
                )
            )
        }
        return list.ifEmpty { defaultBottomButtons() }
    }

    private fun submitTransactionToWorker(paid: Long, change: Long) {
        if (authToken.isBlank()) {
            Toast.makeText(this, "Transaksi selesai (lokal). Kembali: ${rupiahFormat.format(change)}", Toast.LENGTH_SHORT).show()
            return
        }
        val itemsArr = JSONArray().apply {
            cart.forEach { item ->
                put(
                    JSONObject().apply {
                        put("plu", item.plu)
                        put("barcode", item.barcode)
                        put("product_name", item.name)
                        put("qty", item.qty)
                        put("price", item.price)
                    }
                )
            }
        }
        val payload = JSONObject().apply {
            put("status", "completed")
            put("payment_method", "tunai")
            put("paid_amount", paid)
            put("items", itemsArr)
        }
        lifecycleScope.launch {
            postAuthorizedJson("$WORKER_BASE_URL/api/transactions", payload)
            Toast.makeText(this@PosMainActivity, "Transaksi tersimpan. Kembali: ${rupiahFormat.format(change)}", Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun getAuthorizedJson(urlStr: String): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $authToken")
                setRequestProperty("Accept", "application/json")
            }
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            conn.disconnect()
            JSONObject(text)
        }
    }

    private suspend fun postAuthorizedJson(urlStr: String, body: JSONObject): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Authorization", "Bearer $authToken")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            conn.disconnect()
            JSONObject(text)
        }
    }

    private fun logoutSession() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit { clear() }
        startActivity(Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    private fun defaultBottomButtons() = listOf(
        BottomBtnConfig("cari_barang", "Cari Barang", null, "search_item"),
        BottomBtnConfig("cancel_sales", "Cancel Sales", null, "cancel_sales"),
        BottomBtnConfig("pending_sales", "Pending Sales", null, "pending_sales"),
        BottomBtnConfig("virtual", "Virtual", "Cancel Virtual", "panel_right", "virtual"),
        BottomBtnConfig("lain_lain", "Lain-lain", "Cancel Lain-lain", "panel_right", "misc"),
        BottomBtnConfig("payment", "Tunai / Non-Tunai", "Batal Bayar", "payment_mode")
    )
}

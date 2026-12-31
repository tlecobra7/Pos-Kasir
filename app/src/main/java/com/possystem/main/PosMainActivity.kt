package com.possystem.main

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.possystem.R
import com.possystem.main.modules.EmployeeManagementFragment
import com.possystem.main.modules.SettingsFragment
import com.possystem.ui.FloatingKeyboardHelper
import com.possystem.ui.ImmersiveHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PosMainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS_NAME = "pos_session_prefs"
    }

    private data class MenuEntry(val id: String, val title: String, val isCategory: Boolean)
    private data class TabItem(val id: String, val title: String, val isMinimized: Boolean = false)

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("HH:mm:ss", Locale("id", "ID"))

    private lateinit var tvStoreName: TextView
    private lateinit var tvCashierInfo: TextView
    private lateinit var tvClock: TextView
    private lateinit var rvSidebarMenu: RecyclerView
    private lateinit var btnBackMenu: MaterialButton
    private lateinit var btnGearMenu: MaterialButton
    private lateinit var gearExpandedPanel: LinearLayout
    private lateinit var btnOpenSettings: MaterialButton
    private lateinit var btnOpenAdminStore: MaterialButton
    private lateinit var btnLogoutInline: MaterialButton
    private lateinit var btnCollapseGear: MaterialButton
    private lateinit var tabStripContainer: LinearLayout
    private lateinit var workspaceContainer: FrameLayout
    private lateinit var minimizedBarScroll: HorizontalScrollView
    private lateinit var minimizedBarContainer: LinearLayout
    private lateinit var keyboardHelper: FloatingKeyboardHelper

    private var userRole: String = "user"
    private var currentCategory: String? = null
    private val openTabs = linkedMapOf<String, TabItem>()
    private val tabFragments = mutableMapOf<String, Fragment>()
    private var welcomeFragment: WelcomeFragment? = null
    private var activeTabId: String? = null
    private var backPressedTime = 0L

    private val clockRunnable = object : Runnable {
        override fun run() {
            tvClock.text = clockFormat.format(Date())
            clockHandler.postDelayed(this, 1000L)
        }
    }

    private fun isSuperAdmin(): Boolean = userRole == "super_admin" || userRole == "admin"
    private fun isStoreAdmin(): Boolean = userRole == "store_admin"
    private fun canManageEmployees(): Boolean = isSuperAdmin() || isStoreAdmin()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pos_main)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        userRole = (prefs.getString("role", "user") ?: "user").lowercase(Locale.ROOT)
        val storeName = prefs.getString("store_name", "Toko Utama") ?: "Toko Utama"
        val username = prefs.getString("username", "-") ?: "-"

        tvStoreName = findViewById(R.id.tvStoreName)
        tvCashierInfo = findViewById(R.id.tvCashierInfo)
        tvClock = findViewById(R.id.tvClock)
        rvSidebarMenu = findViewById(R.id.rvSidebarMenu)
        btnBackMenu = findViewById(R.id.btnBackMenu)
        btnGearMenu = findViewById(R.id.btnGearMenu)
        gearExpandedPanel = findViewById(R.id.gearExpandedPanel)
        btnOpenSettings = findViewById(R.id.btnOpenSettings)
        btnOpenAdminStore = findViewById(R.id.btnOpenAdminStore)
        btnLogoutInline = findViewById(R.id.btnLogoutInline)
        btnCollapseGear = findViewById(R.id.btnCollapseGear)
        tabStripContainer = findViewById(R.id.tabStripContainer)
        workspaceContainer = findViewById(R.id.workspaceContainer)
        minimizedBarScroll = findViewById(R.id.minimizedBarScroll)
        minimizedBarContainer = findViewById(R.id.minimizedBarContainer)

        val rootContainer = findViewById<View>(android.R.id.content) as FrameLayout
        keyboardHelper = FloatingKeyboardHelper(
            hostContainer = rootContainer,
            prefsName = PREFS_NAME,
            onEnterAction = { keyboardHelper.hide() }
        )

        setupBackToExit()
        ImmersiveHelper.enableImmersive(this)

        tvStoreName.text = storeName
        val roleLabel = when {
            isSuperAdmin() -> "SuperAdmin"
            isStoreAdmin() -> "Admin Toko"
            else -> "User"
        }
        tvCashierInfo.text = "Kasir: $username ($roleLabel)"

        rvSidebarMenu.layoutManager = LinearLayoutManager(this)
        renderRootMenu()
        setupBottomActions()

        renderTabsAndTaskbar()
        renderActiveFragment()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun createWindowControlBackground(pressedColor: Int): RippleDrawable {
        val radius = dp(6).toFloat()
        val pressedShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(pressedColor)
        }
        val normalShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressedShape)
            addState(intArrayOf(), normalShape)
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#55FFFFFF")), states, mask)
    }

    private fun setupBottomActions() {
        btnBackMenu.setOnClickListener {
            keyboardHelper.hide()
            currentCategory = null
            renderRootMenu()
        }

        btnGearMenu.setOnClickListener {
            keyboardHelper.hide()
            val willOpen = gearExpandedPanel.visibility != View.VISIBLE
            gearExpandedPanel.visibility = if (willOpen) View.VISIBLE else View.GONE
            btnOpenAdminStore.visibility = if (willOpen && isSuperAdmin()) View.VISIBLE else View.GONE
            btnGearMenu.visibility = if (willOpen) View.GONE else View.VISIBLE
        }

        btnCollapseGear.setOnClickListener { collapseGearPanel() }

        btnOpenSettings.setOnClickListener {
            collapseGearPanel()
            openTab("setting", "Pengaturan Sistem")
        }

        btnOpenAdminStore.setOnClickListener {
            collapseGearPanel()
            if (isSuperAdmin()) openTab("admin_store", "Admin: Kelola Toko")
        }

        btnLogoutInline.setOnClickListener {
            collapseGearPanel()
            logout()
        }
    }

    private fun collapseGearPanel() {
        gearExpandedPanel.visibility = View.GONE
        btnGearMenu.visibility = View.VISIBLE
    }

    private fun setupBackToExit() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (keyboardHelper.isShowing()) {
                    keyboardHelper.hide()
                    return
                }
                if (gearExpandedPanel.visibility == View.VISIBLE) {
                    collapseGearPanel()
                    return
                }
                val now = System.currentTimeMillis()
                if (now - backPressedTime < 2000L) {
                    finishAffinity()
                } else {
                    backPressedTime = now
                    Toast.makeText(this@PosMainActivity, "Tekan Back sekali lagi untuk keluar", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) ImmersiveHelper.enableImmersive(this)
    }

    override fun onResume() {
        super.onResume()
        clockHandler.post(clockRunnable)
    }

    override fun onPause() {
        super.onPause()
        clockHandler.removeCallbacks(clockRunnable)
        keyboardHelper.hide()
    }

    fun getKeyboardHelper(): FloatingKeyboardHelper = keyboardHelper

    fun updateStoreHeader(newName: String) {
        tvStoreName.text = newName.ifBlank { "Toko Utama" }
    }

    private fun renderRootMenu() {
        btnBackMenu.visibility = View.GONE
        val items = mutableListOf(
            MenuEntry("operasional", "Operasional & Kasir", true),
            MenuEntry("inventori", "Inventori & Produk", true),
            MenuEntry("laporan", "Laporan & Analitik", true),
            MenuEntry("sistem", "Sistem & Database", true)
        )
        if (isSuperAdmin()) {
            items.add(MenuEntry("admin_mode", "Mode SuperAdmin (Toko)", true))
        }
        rvSidebarMenu.adapter = SidebarMenuAdapter(items) { entry ->
            currentCategory = entry.id
            renderSubMenu(entry.id)
        }
    }

    private fun renderSubMenu(categoryId: String) {
        btnBackMenu.visibility = View.VISIBLE
        val subs = when (categoryId) {
            "operasional" -> listOf(
                MenuEntry("initial", "Initial Shift / Buka Kasir", false),
                MenuEntry("pos_kasir", "POS Kasir (Transaksi Utama)", false),
                MenuEntry("tutup_shift", "Tutup Shift / Tutup Buku", false)
            )
            "inventori" -> listOf(
                MenuEntry("cek_stok", "Cek Stok Real-Time", false),
                MenuEntry("data_barang", "Data Barang (Master Item)", false),
                MenuEntry("cetak_barcode", "Cetak Barcode & Label", false)
            )
            "laporan" -> listOf(
                MenuEntry("riwayat_transaksi", "Riwayat Transaksi", false),
                MenuEntry("laporan_penjualan", "Laporan Penjualan Harian", false)
            )
            "sistem" -> buildList {
                add(MenuEntry("setting", "Pengaturan Sistem", false))
                if (canManageEmployees()) add(MenuEntry("karyawan", "Manajemen Karyawan", false))
            }
            "admin_mode" -> if (isSuperAdmin()) {
                listOf(MenuEntry("admin_store", "Daftar & Tambah Toko", false))
            } else {
                emptyList()
            }
            else -> emptyList()
        }
        rvSidebarMenu.adapter = SidebarMenuAdapter(subs) { entry ->
            if (entry.id == "admin_store" && !isSuperAdmin()) {
                Toast.makeText(this, "Akses khusus SuperAdmin.", Toast.LENGTH_SHORT).show()
                return@SidebarMenuAdapter
            }
            if (entry.id == "karyawan" && !canManageEmployees()) {
                Toast.makeText(this, "Akses khusus Admin Toko.", Toast.LENGTH_SHORT).show()
                return@SidebarMenuAdapter
            }
            openTab(entry.id, entry.title)
        }
    }

    fun openTab(id: String, title: String) {
        if (id == "admin_store" && !isSuperAdmin()) return
        if (id == "karyawan" && !canManageEmployees()) return
        keyboardHelper.hide()
        openTabs[id] = TabItem(id, title, isMinimized = false)
        if (!tabFragments.containsKey(id)) {
            tabFragments[id] = createFragmentForTab(id)
        }
        activeTabId = id
        renderTabsAndTaskbar()
        renderActiveFragment()
    }

    private fun minimizeTab(id: String) {
        val item = openTabs[id] ?: return
        keyboardHelper.hide()
        openTabs[id] = item.copy(isMinimized = true)
        activeTabId = openTabs.entries.firstOrNull { !it.value.isMinimized }?.key
        renderTabsAndTaskbar()
        renderActiveFragment()
    }

    fun closeTab(id: String) {
        keyboardHelper.hide()
        openTabs.remove(id)
        tabFragments.remove(id)?.let { old ->
            supportFragmentManager.beginTransaction().remove(old).commitAllowingStateLoss()
        }
        if (activeTabId == id) {
            activeTabId = openTabs.entries.lastOrNull { !it.value.isMinimized }?.key
        }
        renderTabsAndTaskbar()
        renderActiveFragment()
    }

    private fun renderTabsAndTaskbar() {
        tabStripContainer.removeAllViews()
        val visibleTabs = openTabs.values.filter { !it.isMinimized }
        val count = visibleTabs.size

        visibleTabs.forEachIndexed { idx, tab ->
            val isActive = tab.id == activeTabId
            val tabBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(if (isActive) getColor(R.color.pos_btn_color) else Color.parseColor("#33000000"))
            }

            val tabBox = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(4), if (isActive) dp(6) else dp(14), dp(4))
                background = tabBg
                layoutParams = when (count) {
                    1 -> LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    2 -> LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.5f).apply {
                        if (idx == 0) marginEnd = dp(6)
                    }
                    else -> LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (idx < count - 1) marginEnd = dp(6)
                    }
                }
                setOnClickListener {
                    activeTabId = tab.id
                    renderTabsAndTaskbar()
                    renderActiveFragment()
                }
            }

            val tvTitle = TextView(this).apply {
                text = tab.title
                setTextColor(getColor(R.color.pos_white))
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val btnMin = ImageButton(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(34)).apply { marginStart = dp(4) }
                setImageResource(R.drawable.ic_win_minimize)
                background = createWindowControlBackground(Color.parseColor("#44FFFFFF"))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = "Minimize"
                visibility = if (isActive) View.VISIBLE else View.GONE
                setOnClickListener { minimizeTab(tab.id) }
            }

            val btnClose = ImageButton(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(34)).apply { marginStart = dp(2) }
                setImageResource(R.drawable.ic_win_close)
                background = createWindowControlBackground(Color.parseColor("#E81123"))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = "Tutup Tab"
                visibility = if (isActive) View.VISIBLE else View.GONE
                setOnClickListener { closeTab(tab.id) }
            }

            tabBox.addView(tvTitle)
            tabBox.addView(btnMin)
            tabBox.addView(btnClose)
            tabStripContainer.addView(tabBox)
        }

        minimizedBarContainer.removeAllViews()
        val minimizedTabs = openTabs.values.filter { it.isMinimized }
        minimizedBarScroll.visibility = if (minimizedTabs.isEmpty()) View.GONE else View.VISIBLE
        minimizedTabs.forEach { tab ->
            val btn = MaterialButton(this).apply {
                text = "Restore: ${tab.title}"
                setOnClickListener { openTab(tab.id, tab.title) }
            }
            minimizedBarContainer.addView(btn)
        }
    }

    private fun renderActiveFragment() {
        val tx = supportFragmentManager.beginTransaction()
        val targetId = activeTabId

        if (targetId == null) {
            tabFragments.values.forEach { if (it.isAdded) tx.hide(it) }
            val welcome = welcomeFragment ?: WelcomeFragment().also { welcomeFragment = it }
            if (!welcome.isAdded) tx.add(R.id.workspaceContainer, welcome, "welcome")
            tx.show(welcome)
            tx.commitAllowingStateLoss()
            return
        }

        welcomeFragment?.let { if (it.isAdded) tx.hide(it) }
        val targetFragment = tabFragments[targetId] ?: createFragmentForTab(targetId).also { tabFragments[targetId] = it }

        tabFragments.forEach { (id, frag) ->
            if (id != targetId && frag.isAdded) tx.hide(frag)
        }
        if (!targetFragment.isAdded) tx.add(R.id.workspaceContainer, targetFragment, targetId)
        tx.show(targetFragment)
        tx.commitAllowingStateLoss()
    }

    private fun createFragmentForTab(id: String): Fragment = when (id) {
        "setting" -> SettingsFragment.newInstance(initialAdminTab = false)
        "admin_store" -> SettingsFragment.newInstance(initialAdminTab = true)
        "karyawan" -> EmployeeManagementFragment.newInstance()
        else -> ModulePlaceholderFragment.newInstance(id)
    }

    private fun logout() {
        keyboardHelper.hide()
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().clear().apply()
        startActivity(Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }

    private class SidebarMenuAdapter(
        private val items: List<MenuEntry>,
        private val onClick: (MenuEntry) -> Unit
    ) : RecyclerView.Adapter<SidebarMenuAdapter.VH>() {

        class VH(val button: MaterialButton) : RecyclerView.ViewHolder(button)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val btn = MaterialButton(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 8 }
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setBackgroundColor(parent.context.getColor(R.color.pos_btn_color))
                setTextColor(parent.context.getColor(R.color.pos_white))
            }
            return VH(btn)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.button.text = if (item.isCategory) "> ${item.title}" else "  - ${item.title}"
            holder.button.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }

    class WelcomeFragment : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
            TextView(requireContext()).apply {
                text = "Selamat Datang di Sistem Backoffice\nPilih menu operasional atau inventori dari panel kiri."
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(28, 28, 28, 28)
            }
    }

    class ModulePlaceholderFragment : Fragment() {
        companion object {
            private const val ARG_MODULE_ID = "module_id"
            fun newInstance(moduleId: String): ModulePlaceholderFragment = ModulePlaceholderFragment().apply {
                arguments = Bundle().apply { putString(ARG_MODULE_ID, moduleId) }
            }
        }

        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
            TextView(requireContext()).apply {
                val id = arguments?.getString(ARG_MODULE_ID).orEmpty()
                text = "Modul $id siap dihubungkan ke endpoint D1."
                textSize = 16f
                setPadding(24, 24, 24, 24)
            }
    }
}

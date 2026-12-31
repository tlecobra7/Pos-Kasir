package com.possystem.main

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.possystem.R
import com.possystem.ui.FloatingKeyboardHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.activity.OnBackPressedCallback
import android.widget.Toast
import com.possystem.ui.ImmersiveHelper

class PosMainActivity : AppCompatActivity() {

    private companion object {
        const val WORKER_BASE_URL = "https://pos-api.abdul-muhamad96.workers.dev"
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
    private lateinit var tabStripContainer: LinearLayout
    private lateinit var workspaceContainer: FrameLayout
    private lateinit var minimizedBarScroll: HorizontalScrollView
    private lateinit var minimizedBarContainer: LinearLayout
    private lateinit var keyboardHelper: FloatingKeyboardHelper

    private var userRole: String = "user"
    private var currentCategory: String? = null
    private val openTabs = linkedMapOf<String, TabItem>()
    private var activeTabId: String? = null

    private val clockRunnable = object : Runnable {
        override fun run() {
            tvClock.text = clockFormat.format(Date())
            clockHandler.postDelayed(this, 1000L)
        }
    }

    private var backPressedTime = 0L

    private fun setupBackToExit() {
      onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
          override fun handleOnBackPressed() {
              if (keyboardHelper.isShowing()) {
                  keyboardHelper.hide()
                  return
              }
              val now = System.currentTimeMillis()
              if (now - backPressedTime < 2000L) {
                  finishAffinity()
              } else {
                  backPressedTime = now
                  Toast.makeText(
                      this@PosMainActivity,
                      "Tekan Back sekali lagi untuk keluar",
                      Toast.LENGTH_SHORT
                  ).show()
              }
          }
      })
    }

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
        tvCashierInfo.text = "Kasir: $username (${if (userRole == "admin") "Admin" else "User"})"

        rvSidebarMenu.layoutManager = LinearLayoutManager(this)
        renderRootMenu()

        btnBackMenu.setOnClickListener {
            keyboardHelper.hide()
            currentCategory = null
            renderRootMenu()
        }

        btnGearMenu.setOnClickListener { view ->
            keyboardHelper.hide()
            val popup = PopupMenu(this, view)
            popup.menu.add(0, 1, 0, "Pengaturan Sistem")
            if (userRole == "admin") {
                popup.menu.add(0, 2, 1, "Admin: Tambah Toko & User")
            }
            popup.menu.add(0, 3, 2, "Keluar (Logout)")
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> openTab("setting", "Pengaturan Sistem")
                    2 -> if (userRole == "admin") openTab("admin_store", "Admin: Tambah Toko")
                    3 -> logout()
                }
                true
            }
            popup.show()
        }

        showWelcomeWorkspace()
        renderTabsAndTaskbar()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
      super.onWindowFocusChanged(hasFocus)
      if (hasFocus) {
          ImmersiveHelper.enableImmersive(this)
      }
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

    private fun renderRootMenu() {
        btnBackMenu.visibility = View.GONE
        val items = mutableListOf(
            MenuEntry("operasional", "Operasional & Kasir", true),
            MenuEntry("inventori", "Inventori & Produk", true),
            MenuEntry("laporan", "Laporan & Analitik", true),
            MenuEntry("sistem", "Sistem & Database", true)
        )
        if (userRole == "admin") {
            items.add(MenuEntry("admin_mode", "Mode Admin (Kelola Toko)", true))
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
            "sistem" -> listOf(
                MenuEntry("setting", "Pengaturan Sistem", false)
            )
            "admin_mode" -> if (userRole == "admin") {
                listOf(MenuEntry("admin_store", "Tambah Toko & Akun User", false))
            } else {
                emptyList()
            }
            else -> emptyList()
        }

        rvSidebarMenu.adapter = SidebarMenuAdapter(subs) { entry ->
            if (entry.id == "admin_store" && userRole != "admin") {
                Toast.makeText(this, "Akses khusus Admin.", Toast.LENGTH_SHORT).show()
                return@SidebarMenuAdapter
            }
            openTab(entry.id, entry.title)
        }
    }

    private fun openTab(id: String, title: String) {
        if (id == "admin_store" && userRole != "admin") return
        keyboardHelper.hide()
        openTabs[id] = TabItem(id, title, isMinimized = false)
        activeTabId = id
        renderTabsAndTaskbar()
        renderActiveTabContent()
    }

    private fun minimizeTab(id: String) {
        val item = openTabs[id] ?: return
        keyboardHelper.hide()
        openTabs[id] = item.copy(isMinimized = true)
        activeTabId = openTabs.entries.firstOrNull { !it.value.isMinimized }?.key
        renderTabsAndTaskbar()
        renderActiveTabContent()
    }

    private fun closeTab(id: String) {
        keyboardHelper.hide()
        openTabs.remove(id)
        if (activeTabId == id) {
            activeTabId = openTabs.entries.lastOrNull { !it.value.isMinimized }?.key
        }
        renderTabsAndTaskbar()
        renderActiveTabContent()
    }

    private fun renderTabsAndTaskbar() {
        tabStripContainer.removeAllViews()
        val visibleTabs = openTabs.values.filter { !it.isMinimized }
        visibleTabs.forEach { tab ->
            val chip = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = if (tab.id == activeTabId) "${tab.title}  [x]" else tab.title
                setTextColor(getColor(R.color.pos_white))
                setOnClickListener {
                    activeTabId = tab.id
                    renderTabsAndTaskbar()
                    renderActiveTabContent()
                }
                setOnLongClickListener {
                    minimizeTab(tab.id)
                    true
                }
            }
            tabStripContainer.addView(chip)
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

    private fun renderActiveTabContent() {
        val id = activeTabId
        if (id == null) {
            showWelcomeWorkspace()
            return
        }
        when (id) {
            "setting" -> bindSettingsWorkspace(initialAdminTab = false)
            "admin_store" -> {
                if (userRole == "admin") {
                    bindSettingsWorkspace(initialAdminTab = true)
                } else {
                    showWelcomeWorkspace()
                }
            }
            else -> {
                workspaceContainer.removeAllViews()
                val tv = TextView(this).apply {
                    text = "Modul $id siap dihubungkan ke endpoint D1."
                    textSize = 16f
                    setPadding(24, 24, 24, 24)
                }
                workspaceContainer.addView(tv)
            }
        }
    }

    private fun showWelcomeWorkspace() {
        workspaceContainer.removeAllViews()
        val tv = TextView(this).apply {
            text = "Selamat Datang di Sistem Backoffice\nPilih menu operasional atau inventori dari panel kiri."
            textSize = 16f
            setPadding(28, 28, 28, 28)
        }
        workspaceContainer.addView(tv)
    }

    private fun bindSettingsWorkspace(initialAdminTab: Boolean) {
        val view = LayoutInflater.from(this).inflate(R.layout.view_settings_workspace, workspaceContainer, false)
        workspaceContainer.removeAllViews()
        workspaceContainer.addView(view)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val tabGeneral = view.findViewById<MaterialButton>(R.id.tabGeneral)
        val tabTheme = view.findViewById<MaterialButton>(R.id.tabTheme)
        val tabAccount = view.findViewById<MaterialButton>(R.id.tabAccount)
        val tabPrinter = view.findViewById<MaterialButton>(R.id.tabPrinter)
        val tabDatabase = view.findViewById<MaterialButton>(R.id.tabDatabase)
        val tabAdminStore = view.findViewById<MaterialButton>(R.id.tabAdminStore)

        val panelGeneral = view.findViewById<View>(R.id.panelGeneral)
        val panelTheme = view.findViewById<View>(R.id.panelTheme)
        val panelAccount = view.findViewById<View>(R.id.panelAccount)
        val panelPrinter = view.findViewById<View>(R.id.panelPrinter)
        val panelDatabase = view.findViewById<View>(R.id.panelDatabase)
        val panelAdminStore = view.findViewById<View>(R.id.panelAdminStore)

        tabAdminStore.visibility = if (userRole == "admin") View.VISIBLE else View.GONE

        fun showPanel(target: View) {
            keyboardHelper.hide()
            listOf(panelGeneral, panelTheme, panelAccount, panelPrinter, panelDatabase, panelAdminStore)
                .forEach { it.visibility = if (it == target) View.VISIBLE else View.GONE }
        }

        tabGeneral.setOnClickListener { showPanel(panelGeneral) }
        tabTheme.setOnClickListener { showPanel(panelTheme) }
        tabAccount.setOnClickListener { showPanel(panelAccount) }
        tabPrinter.setOnClickListener { showPanel(panelPrinter) }
        tabDatabase.setOnClickListener { showPanel(panelDatabase) }
        tabAdminStore.setOnClickListener {
            if (userRole == "admin") showPanel(panelAdminStore)
        }

        val etStoreName = view.findViewById<TextInputEditText>(R.id.etSettingStoreName)
        val etStoreAddress = view.findViewById<TextInputEditText>(R.id.etSettingStoreAddress)
        val tvAccountRoleInfo = view.findViewById<TextView>(R.id.tvAccountRoleInfo)
        val rbThemeDark = view.findViewById<RadioButton>(R.id.rbThemeDark)

        val etNewTenantId = view.findViewById<TextInputEditText>(R.id.etNewTenantId)
        val etNewStoreName = view.findViewById<TextInputEditText>(R.id.etNewStoreName)
        val etNewBusinessType = view.findViewById<TextInputEditText>(R.id.etNewBusinessType)
        val etNewStoreAddress = view.findViewById<TextInputEditText>(R.id.etNewStoreAddress)
        val etNewUsername = view.findViewById<TextInputEditText>(R.id.etNewUsername)
        val etNewFullName = view.findViewById<TextInputEditText>(R.id.etNewFullName)
        val etNewUserPin = view.findViewById<TextInputEditText>(R.id.etNewUserPin)

        listOf(
            etStoreName,
            etStoreAddress,
            etNewTenantId,
            etNewStoreName,
            etNewBusinessType,
            etNewStoreAddress,
            etNewUsername,
            etNewFullName,
            etNewUserPin
        ).forEach { keyboardHelper.attachTo(it, autoShowOnFocus = true) }

        etStoreName.setText(prefs.getString("store_name", ""))
        etStoreAddress.setText(prefs.getString("store_address", ""))
        tvAccountRoleInfo.text = "Kasir Aktif: ${prefs.getString("username", "-")} | Mode: $userRole"
        rbThemeDark.isChecked = prefs.getString("theme_mode", "light") == "dark"

        val btnCreateTenantUser = view.findViewById<MaterialButton>(R.id.btnCreateTenantUser)
        val tvAdminStoreStatus = view.findViewById<TextView>(R.id.tvAdminStoreStatus)
        btnCreateTenantUser.setOnClickListener {
            if (userRole != "admin") return@setOnClickListener
            keyboardHelper.hide()
            val tenantId = etNewTenantId.text?.toString()?.trim().orEmpty()
            val newStoreName = etNewStoreName.text?.toString()?.trim().orEmpty()
            val businessType = etNewBusinessType.text?.toString()?.trim().orEmpty()
            val address = etNewStoreAddress.text?.toString()?.trim().orEmpty()
            val newUser = etNewUsername.text?.toString()?.trim().orEmpty()
            val fullName = etNewFullName.text?.toString()?.trim().orEmpty()
            val pin = etNewUserPin.text?.toString().orEmpty()

            if (tenantId.isEmpty() || newStoreName.isEmpty() || newUser.isEmpty() || pin.length < 4) {
                tvAdminStoreStatus.text = "Lengkapi ID Toko, Nama Toko, Username, dan PIN (min. 4 karakter)."
                return@setOnClickListener
            }

            val payload = JSONObject().apply {
                put("tenant_id", tenantId)
                put("store_name", newStoreName)
                put("business_type", if (businessType.isEmpty()) "general" else businessType)
                put("address", address)
                put("username", newUser)
                put("full_name", if (fullName.isEmpty()) newUser else fullName)
                put("pin", pin)
                put("role", "user")
            }

            lifecycleScope.launch {
                val res = postRegisterTenant(payload, prefs.getString("auth_token", "") ?: "")
                res.onSuccess { json ->
                    val ok = json.optBoolean("success", false)
                    tvAdminStoreStatus.text = if (ok) {
                        "Toko '$tenantId' & user '$newUser' berhasil dibuat."
                    } else {
                        json.optString("message", "Gagal membuat toko.")
                    }
                }.onFailure { err ->
                    tvAdminStoreStatus.text = "Error: ${err.localizedMessage ?: "koneksi gagal"}"
                }
            }
        }

        view.findViewById<MaterialButton>(R.id.btnSaveSettings).setOnClickListener {
            val mode = if (rbThemeDark.isChecked) "dark" else "light"
            prefs.edit()
                .putString("store_name", etStoreName.text?.toString()?.trim().orEmpty())
                .putString("store_address", etStoreAddress.text?.toString()?.trim().orEmpty())
                .putString("theme_mode", mode)
                .apply()
            tvStoreName.text = prefs.getString("store_name", "Toko Utama")
            Toast.makeText(this, "Pengaturan tersimpan.", Toast.LENGTH_SHORT).show()
            closeTab(activeTabId ?: "setting")
        }

        view.findViewById<MaterialButton>(R.id.btnCancelSettings).setOnClickListener {
            closeTab(activeTabId ?: "setting")
        }

        showPanel(if (initialAdminTab && userRole == "admin") panelAdminStore else panelGeneral)
    }

    private suspend fun postRegisterTenant(body: JSONObject, token: String): Result<JSONObject> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL("$WORKER_BASE_URL/api/register").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                conn.disconnect()
                JSONObject(text)
            }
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
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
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
}

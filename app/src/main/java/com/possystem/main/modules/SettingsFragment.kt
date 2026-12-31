package com.possystem.main.modules

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.possystem.R
import com.possystem.main.PosMainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Locale

class SettingsFragment : Fragment() {

    companion object {
        private const val ARG_INITIAL_ADMIN_TAB = "initial_admin_tab"
        private const val WORKER_BASE_URL = "https://pos-api.abdul-muhamad96.workers.dev"
        private const val PREFS_NAME = "pos_session_prefs"

        fun newInstance(initialAdminTab: Boolean): SettingsFragment = SettingsFragment().apply {
            arguments = Bundle().apply {
                putBoolean(ARG_INITIAL_ADMIN_TAB, initialAdminTab)
            }
        }
    }

    private data class TenantRow(
        val id: String,
        val storeName: String,
        val address: String,
        val adminUsername: String,
        val isActive: Boolean
    )

    private var userRole: String = "user"
    private var isSubmitting = false
    private val tenants = mutableListOf<TenantRow>()
    private var tenantAdapter: TenantAdapter? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_settings_workspace, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val hostActivity = activity as? PosMainActivity
        val keyboardHelper = hostActivity?.getKeyboardHelper()
        val prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        userRole = (prefs.getString("role", "user") ?: "user").lowercase(Locale.ROOT)
        val initialAdminTab = arguments?.getBoolean(ARG_INITIAL_ADMIN_TAB, false) == true

        val layoutSuperAdmin = view.findViewById<View>(R.id.layoutSuperAdminMode)
        val layoutTenant = view.findViewById<View>(R.id.layoutTenantSettingsMode)

        val isSuperAdmin = userRole == "super_admin" || userRole == "admin"
        if (isSuperAdmin) {
            layoutSuperAdmin.visibility = View.VISIBLE
            layoutTenant.visibility = View.GONE
            setupSuperAdminMode(view, prefs, keyboardHelper?.let { helper ->
                { et -> helper.attachTo(et, autoShowOnFocus = true) }
            }, { keyboardHelper?.hide() }, initialAdminTab)
        } else {
            layoutSuperAdmin.visibility = View.GONE
            layoutTenant.visibility = View.VISIBLE
            setupTenantSettingsMode(view, prefs, hostActivity, keyboardHelper?.let { helper ->
                { et -> helper.attachTo(et, autoShowOnFocus = true) }
            }, { keyboardHelper?.hide() })
        }
    }

    private fun setupSuperAdminMode(
        view: View,
        prefs: android.content.SharedPreferences,
        attachKeyboard: ((TextInputEditText) -> Unit)?,
        hideKeyboard: (() -> Unit)?,
        initialAdminTab: Boolean
    ) {
        val btnTabNew = view.findViewById<MaterialButton>(R.id.btnSaTabNewStore)
        val btnTabList = view.findViewById<MaterialButton>(R.id.btnSaTabListStore)
        val panelNew = view.findViewById<View>(R.id.panelSaNewStore)
        val panelList = view.findViewById<View>(R.id.panelSaListStore)

        fun switchSaTab(showList: Boolean) {
            hideKeyboard?.invoke()
            panelNew.visibility = if (showList) View.GONE else View.VISIBLE
            panelList.visibility = if (showList) View.VISIBLE else View.GONE
            btnTabNew.alpha = if (showList) 0.65f else 1f
            btnTabList.alpha = if (showList) 1f else 0.65f
            if (showList) loadTenants(view, prefs)
        }

        btnTabNew.setOnClickListener { switchSaTab(false) }
        btnTabList.setOnClickListener { switchSaTab(true) }

        val etTenantId = view.findViewById<TextInputEditText>(R.id.etSaTenantId)
        val etStoreName = view.findViewById<TextInputEditText>(R.id.etSaStoreName)
        val etAddress = view.findViewById<TextInputEditText>(R.id.etSaStoreAddress)
        val etPassword = view.findViewById<TextInputEditText>(R.id.etSaPassword)
        val btnRefreshId = view.findViewById<MaterialButton>(R.id.btnRefreshTenantId)
        val btnCreateStore = view.findViewById<MaterialButton>(R.id.btnCreateStore)
        val tvStatus = view.findViewById<TextView>(R.id.tvSaStatus)

        listOf(etTenantId, etStoreName, etAddress, etPassword).forEach { et ->
            attachKeyboard?.invoke(et)
        }

        if (etTenantId.text.isNullOrBlank()) {
            etTenantId.setText(generateRandomTenantId())
        }

        btnRefreshId.setOnClickListener {
            etTenantId.setText(generateRandomTenantId())
        }

        btnCreateStore.setOnClickListener {
            if (isSubmitting) return@setOnClickListener
            hideKeyboard?.invoke()

            val tenantId = etTenantId.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                .ifEmpty { generateRandomTenantId() }
            val storeName = etStoreName.text?.toString()?.trim().orEmpty()
            val address = etAddress.text?.toString()?.trim().orEmpty()
            val password = etPassword.text?.toString().orEmpty()

            if (storeName.isEmpty() || password.length < 4) {
                tvStatus.text = "Nama toko dan password/PIN (min. 4 karakter) wajib diisi."
                return@setOnClickListener
            }

            val payload = JSONObject().apply {
                put("tenant_id", tenantId)
                put("store_name", storeName)
                put("business_type", "general")
                put("address", address)
                put("role", "store_admin")
                put("pin", password)
            }

            isSubmitting = true
            btnCreateStore.isEnabled = false
            tvStatus.text = "Mendaftarkan toko..."

            val token = prefs.getString("auth_token", "") ?: ""
            viewLifecycleOwner.lifecycleScope.launch {
                val res = requestJson("POST", "$WORKER_BASE_URL/api/register", payload, token)
                if (!isAdded) return@launch
                isSubmitting = false
                btnCreateStore.isEnabled = true

                res.onSuccess { json ->
                    if (json.optBoolean("success", false)) {
                        tvStatus.text = "Toko '$tenantId' berhasil dibuat. Berikan ID ini untuk login Admin Toko."
                        etStoreName.text?.clear()
                        etAddress.text?.clear()
                        etPassword.text?.clear()
                        etTenantId.setText(generateRandomTenantId())
                    } else {
                        tvStatus.text = json.optString("message", "Gagal mendaftarkan toko.")
                    }
                }.onFailure { err ->
                    tvStatus.text = "Error: ${err.localizedMessage ?: "koneksi gagal"}"
                }
            }
        }

        val rvTenants = view.findViewById<RecyclerView>(R.id.rvTenants)
        rvTenants.layoutManager = LinearLayoutManager(requireContext())
        tenantAdapter = TenantAdapter(
            items = tenants,
            onEdit = { row -> showEditTenantDialog(view, prefs, row) },
            onDelete = { row -> confirmDeleteTenant(view, prefs, row) }
        )
        rvTenants.adapter = tenantAdapter

        view.findViewById<MaterialButton>(R.id.btnReloadTenants).setOnClickListener {
            loadTenants(view, prefs)
        }

        switchSaTab(initialAdminTab)
    }

    private fun loadTenants(view: View, prefs: android.content.SharedPreferences) {
        val tvInfo = view.findViewById<TextView>(R.id.tvSaListInfo)
        val token = prefs.getString("auth_token", "") ?: ""
        tvInfo.text = "Memuat daftar toko..."

        viewLifecycleOwner.lifecycleScope.launch {
            val res = requestJson("GET", "$WORKER_BASE_URL/api/admin/tenants", null, token)
            if (!isAdded) return@launch

            res.onSuccess { json ->
                if (!json.optBoolean("success", false)) {
                    tvInfo.text = json.optString("message", "Gagal memuat daftar toko.")
                    return@onSuccess
                }
                val arr: JSONArray = json.optJSONArray("data") ?: JSONArray()
                tenants.clear()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    tenants.add(
                        TenantRow(
                            id = obj.optString("id"),
                            storeName = obj.optString("store_name"),
                            address = obj.optString("address"),
                            adminUsername = obj.optString("admin_username", "-"),
                            isActive = obj.optInt("is_active", 1) == 1
                        )
                    )
                }
                tenantAdapter?.notifyDataSetChanged()
                tvInfo.text = "Total toko: ${tenants.size}"
            }.onFailure { err ->
                tvInfo.text = "Error: ${err.localizedMessage ?: "koneksi gagal"}"
            }
        }
    }

    private fun showEditTenantDialog(
        rootView: View,
        prefs: android.content.SharedPreferences,
        row: TenantRow
    ) {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etName = TextInputEditText(requireContext()).apply {
            hint = "Nama Toko"
            setText(row.storeName)
        }
        val etAddr = TextInputEditText(requireContext()).apply {
            hint = "Alamat"
            setText(row.address)
        }
        val etResetPin = TextInputEditText(requireContext()).apply {
            hint = "Reset Password/PIN Admin Toko (opsional)"
        }
        val cbActive = CheckBox(requireContext()).apply {
            text = "Toko Aktif"
            isChecked = row.isActive
        }
        container.addView(etName)
        container.addView(etAddr)
        container.addView(etResetPin)
        container.addView(cbActive)

        AlertDialog.Builder(requireContext())
            .setTitle("Edit Toko (${row.id})")
            .setView(container)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                val payload = JSONObject().apply {
                    put("store_name", etName.text?.toString()?.trim().orEmpty())
                    put("address", etAddr.text?.toString()?.trim().orEmpty())
                    put("is_active", cbActive.isChecked)
                    val newPin = etResetPin.text?.toString()?.trim().orEmpty()
                    if (newPin.isNotEmpty()) put("reset_pin", newPin)
                }
                val token = prefs.getString("auth_token", "") ?: ""
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = requestJson("PATCH", "$WORKER_BASE_URL/api/admin/tenants/${row.id}", payload, token)
                    if (!isAdded) return@launch
                    res.onSuccess { json ->
                        Toast.makeText(
                            requireContext(),
                            json.optString("message", "Diperbarui."),
                            Toast.LENGTH_SHORT
                        ).show()
                        loadTenants(rootView, prefs)
                    }.onFailure { err ->
                        Toast.makeText(requireContext(), "Gagal: ${err.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun confirmDeleteTenant(
        rootView: View,
        prefs: android.content.SharedPreferences,
        row: TenantRow
    ) {
        AlertDialog.Builder(requireContext())
            .setTitle("Nonaktifkan Toko")
            .setMessage("Nonaktifkan toko '${row.storeName}' (${row.id})? Data transaksi tetap aman.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Nonaktifkan") { _, _ ->
                val token = prefs.getString("auth_token", "") ?: ""
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = requestJson("DELETE", "$WORKER_BASE_URL/api/admin/tenants/${row.id}", null, token)
                    if (!isAdded) return@launch
                    res.onSuccess { json ->
                        Toast.makeText(
                            requireContext(),
                            json.optString("message", "Toko dinonaktifkan."),
                            Toast.LENGTH_SHORT
                        ).show()
                        loadTenants(rootView, prefs)
                    }.onFailure { err ->
                        Toast.makeText(requireContext(), "Gagal: ${err.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun setupTenantSettingsMode(
        view: View,
        prefs: android.content.SharedPreferences,
        hostActivity: PosMainActivity?,
        attachKeyboard: ((TextInputEditText) -> Unit)?,
        hideKeyboard: (() -> Unit)?
    ) {
        val tabGeneral = view.findViewById<MaterialButton>(R.id.tabGeneral)
        val tabTheme = view.findViewById<MaterialButton>(R.id.tabTheme)
        val tabAccount = view.findViewById<MaterialButton>(R.id.tabAccount)
        val tabPrinter = view.findViewById<MaterialButton>(R.id.tabPrinter)
        val tabDatabase = view.findViewById<MaterialButton>(R.id.tabDatabase)

        val panelGeneral = view.findViewById<View>(R.id.panelGeneral)
        val panelTheme = view.findViewById<View>(R.id.panelTheme)
        val panelAccount = view.findViewById<View>(R.id.panelAccount)
        val panelPrinter = view.findViewById<View>(R.id.panelPrinter)
        val panelDatabase = view.findViewById<View>(R.id.panelDatabase)

        val isStoreAdmin = userRole == "store_admin"

        fun showPanel(target: View) {
            hideKeyboard?.invoke()
            listOf(panelGeneral, panelTheme, panelAccount, panelPrinter, panelDatabase)
                .forEach { it.visibility = if (it == target) View.VISIBLE else View.GONE }
        }

        tabGeneral.setOnClickListener { showPanel(panelGeneral) }
        tabTheme.setOnClickListener { showPanel(panelTheme) }
        tabAccount.setOnClickListener { showPanel(panelAccount) }
        tabPrinter.setOnClickListener { showPanel(panelPrinter) }
        tabDatabase.setOnClickListener { showPanel(panelDatabase) }

        val etStoreName = view.findViewById<TextInputEditText>(R.id.etSettingStoreName)
        val etStoreAddress = view.findViewById<TextInputEditText>(R.id.etSettingStoreAddress)
        val tvAccountRoleInfo = view.findViewById<TextView>(R.id.tvAccountRoleInfo)
        val rbThemeLight = view.findViewById<RadioButton>(R.id.rbThemeLight)
        val rbThemeDark = view.findViewById<RadioButton>(R.id.rbThemeDark)

        listOf(etStoreName, etStoreAddress).forEach { attachKeyboard?.invoke(it) }

        etStoreName.setText(prefs.getString("store_name", ""))
        etStoreAddress.setText(prefs.getString("store_address", ""))
        etStoreName.isEnabled = isStoreAdmin
        etStoreAddress.isEnabled = isStoreAdmin

        tvAccountRoleInfo.text = "Kasir Aktif: ${prefs.getString("username", "-")} | Mode: $userRole"
        val savedTheme = prefs.getString("theme_mode", "light")
        rbThemeDark.isChecked = savedTheme == "dark"
        rbThemeLight.isChecked = savedTheme != "dark"

        view.findViewById<MaterialButton>(R.id.btnSaveSettings).setOnClickListener {
            hideKeyboard?.invoke()
            val mode = if (rbThemeDark.isChecked) "dark" else "light"
            val editor = prefs.edit().putString("theme_mode", mode)
            val updatedName = etStoreName.text?.toString()?.trim().orEmpty()
            if (isStoreAdmin) {
                editor.putString("store_name", updatedName)
                editor.putString("store_address", etStoreAddress.text?.toString()?.trim().orEmpty())
                hostActivity?.updateStoreHeader(updatedName)
            }
            editor.apply()
            Toast.makeText(requireContext(), "Pengaturan tersimpan.", Toast.LENGTH_SHORT).show()
            hostActivity?.closeTab(tag as? String ?: "setting")
        }

        view.findViewById<MaterialButton>(R.id.btnCancelSettings).setOnClickListener {
            hideKeyboard?.invoke()
            hostActivity?.closeTab(tag as? String ?: "setting")
        }

        showPanel(if (isStoreAdmin) panelGeneral else panelTheme)
    }

    private fun generateRandomTenantId(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        val rng = SecureRandom()
        val sb = StringBuilder("tk_")
        repeat(6) { sb.append(alphabet[rng.nextInt(alphabet.length)]) }
        return sb.toString()
    }

    private suspend fun requestJson(
        method: String,
        urlStr: String,
        body: JSONObject?,
        token: String
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                }
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            conn.disconnect()
            JSONObject(text)
        }
    }

    private class TenantAdapter(
        private val items: List<TenantRow>,
        private val onEdit: (TenantRow) -> Unit,
        private val onDelete: (TenantRow) -> Unit
    ) : RecyclerView.Adapter<TenantAdapter.VH>() {

        class VH(val root: LinearLayout) : RecyclerView.ViewHolder(root) {
            val tvTitle = TextView(root.context).apply {
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val tvMeta = TextView(root.context).apply { textSize = 12sp }
            val btnEdit = MaterialButton(root.context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Edit"
            }
            val btnDelete = MaterialButton(root.context).apply {
                text = "Nonaktifkan"
                setBackgroundColor(android.graphics.Color.parseColor("#DC2626"))
                setTextColor(android.graphics.Color.WHITE)
            }

            init {
                root.orientation = LinearLayout.VERTICAL
                root.setPadding(20, 16, 20, 16)
                root.setBackgroundColor(android.graphics.Color.parseColor("#F8FAFC"))
                root.addView(tvTitle)
                root.addView(tvMeta)
                val actions = LinearLayout(root.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding(0, 10, 0, 0)
                }
                btnEdit.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 12 }
                actions.addView(btnEdit)
                actions.addView(btnDelete)
                root.addView(actions)
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val root = LinearLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 12 }
            }
            return VH(root)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = items[position]
            val status = if (row.isActive) "AKTIF" else "NONAKTIF"
            holder.tvTitle.text = "${row.storeName} (${row.id}) • $status"
            holder.tvMeta.text = "Admin: ${row.adminUsername} | Alamat: ${row.address.ifBlank { "-" }}"
            holder.btnEdit.setOnClickListener { onEdit(row) }
            holder.btnDelete.setOnClickListener { onDelete(row) }
        }

        override fun getItemCount(): Int = items.size
    }
}

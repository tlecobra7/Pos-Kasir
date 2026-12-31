package com.possystem.main.modules

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.possystem.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import com.possystem.main.PosMainActivity

class SettingsFragment : Fragment() {

    companion object {
        const val ARG_INITIAL_ADMIN_TAB = "initial_admin_tab"
        const val WORKER_BASE_URL = "https://pos-api.abdul-muhamad96.workers.dev"
        const val PREFS_NAME = "pos_session_prefs"

        fun newInstance(initialAdminTab: Boolean): SettingsFragment = SettingsFragment().apply {
            arguments = Bundle().apply {
                putBoolean(ARG_INITIAL_ADMIN_TAB, initialAdminTab)
            }
        }
    }

    private var userRole: String = "user"
    private var isSubmittingAdmin = false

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

        val isAdmin = userRole == "admin"
        tabAdminStore.visibility = if (isAdmin) View.VISIBLE else View.GONE

        fun showPanel(target: View) {
            keyboardHelper?.hide()
            listOf(panelGeneral, panelTheme, panelAccount, panelPrinter, panelDatabase, panelAdminStore)
                .forEach { it.visibility = if (it == target) View.VISIBLE else View.GONE }
        }

        tabGeneral.setOnClickListener { showPanel(panelGeneral) }
        tabTheme.setOnClickListener { showPanel(panelTheme) }
        tabAccount.setOnClickListener { showPanel(panelAccount) }
        tabPrinter.setOnClickListener { showPanel(panelPrinter) }
        tabDatabase.setOnClickListener { showPanel(panelDatabase) }
        tabAdminStore.setOnClickListener {
            if (isAdmin) showPanel(panelAdminStore)
        }

        val etStoreName = view.findViewById<TextInputEditText>(R.id.etSettingStoreName)
        val etStoreAddress = view.findViewById<TextInputEditText>(R.id.etSettingStoreAddress)
        val tvAccountRoleInfo = view.findViewById<TextView>(R.id.tvAccountRoleInfo)
        val rbThemeLight = view.findViewById<RadioButton>(R.id.rbThemeLight)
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
        ).forEach { keyboardHelper?.attachTo(it, autoShowOnFocus = true) }

        etStoreName.setText(prefs.getString("store_name", ""))
        etStoreAddress.setText(prefs.getString("store_address", ""))
        tvAccountRoleInfo.text = "Kasir Aktif: ${prefs.getString("username", "-")} | Mode: $userRole"

        val savedTheme = prefs.getString("theme_mode", "light")
        rbThemeDark.isChecked = savedTheme == "dark"
        rbThemeLight.isChecked = savedTheme != "dark"

        val btnCreateTenantUser = view.findViewById<MaterialButton>(R.id.btnCreateTenantUser)
        val tvAdminStoreStatus = view.findViewById<TextView>(R.id.tvAdminStoreStatus)

        btnCreateTenantUser.setOnClickListener {
            if (!isAdmin || isSubmittingAdmin) return@setOnClickListener
            keyboardHelper?.hide()

            val tenantId = etNewTenantId.text?.toString()?.trim().orEmpty().lowercase(Locale.ROOT)
            val newStoreName = etNewStoreName.text?.toString()?.trim().orEmpty()
            val businessType = etNewBusinessType.text?.toString()?.trim().orEmpty()
            val address = etNewStoreAddress.text?.toString()?.trim().orEmpty()
            val newUser = etNewUsername.text?.toString()?.trim().orEmpty().lowercase(Locale.ROOT)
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

            isSubmittingAdmin = true
            btnCreateTenantUser.isEnabled = false
            tvAdminStoreStatus.text = "Menyimpan toko & akun user..."

            val token = prefs.getString("auth_token", "") ?: ""
            viewLifecycleOwner.lifecycleScope.launch {
                val res = postRegisterTenant(payload, token)
                if (!isAdded) return@launch

                isSubmittingAdmin = false
                btnCreateTenantUser.isEnabled = true

                res.onSuccess { json ->
                    val ok = json.optBoolean("success", false)
                    if (ok) {
                        tvAdminStoreStatus.text = "Toko '$tenantId' & user '$newUser' berhasil dibuat."
                        etNewTenantId.text?.clear()
                        etNewStoreName.text?.clear()
                        etNewBusinessType.text?.clear()
                        etNewStoreAddress.text?.clear()
                        etNewUsername.text?.clear()
                        etNewFullName.text?.clear()
                        etNewUserPin.text?.clear()
                    } else {
                        tvAdminStoreStatus.text = json.optString("message", "Gagal membuat toko.")
                    }
                }.onFailure { err ->
                    tvAdminStoreStatus.text = "Error: ${err.localizedMessage ?: "koneksi gagal"}"
                }
            }
        }

        view.findViewById<MaterialButton>(R.id.btnSaveSettings).setOnClickListener {
            keyboardHelper?.hide()
            val mode = if (rbThemeDark.isChecked) "dark" else "light"
            val updatedName = etStoreName.text?.toString()?.trim().orEmpty()
            prefs.edit()
                .putString("store_name", updatedName)
                .putString("store_address", etStoreAddress.text?.toString()?.trim().orEmpty())
                .putString("theme_mode", mode)
                .apply()

            hostActivity?.updateStoreHeader(updatedName)
            Toast.makeText(requireContext(), "Pengaturan tersimpan.", Toast.LENGTH_SHORT).show()
            val tabId = tag as? String ?: "setting"
            hostActivity?.closeTab(tabId)
        }

        view.findViewById<MaterialButton>(R.id.btnCancelSettings).setOnClickListener {
            keyboardHelper?.hide()
            val tabId = tag as? String ?: "setting"
            hostActivity?.closeTab(tabId)
        }

        showPanel(if (initialAdminTab && isAdmin) panelAdminStore else panelGeneral)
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
}

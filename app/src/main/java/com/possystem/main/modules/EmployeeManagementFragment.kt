package com.possystem.main.modules

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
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
import java.util.Locale

class EmployeeManagementFragment : Fragment() {

    companion object {
        private const val WORKER_BASE_URL = "https://pos-api.abdul-muhamad96.workers.dev"
        private const val PREFS_NAME = "pos_session_prefs"

        fun newInstance(): EmployeeManagementFragment = EmployeeManagementFragment()
    }

    private data class EmployeeRow(
        val id: Int,
        val username: String,
        val fullName: String,
        val role: String,
        val isActive: Boolean,
        val permGeneral: Boolean,
        val permTheme: Boolean,
        val permPrinter: Boolean,
        val permProducts: Boolean
    )

    private val employees = mutableListOf<EmployeeRow>()
    private var adapter: EmployeeAdapter? = null
    private var isSubmitting = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_employee_management, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val hostActivity = activity as? PosMainActivity
        val keyboardHelper = hostActivity?.getKeyboardHelper()
        val prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val btnTabList = view.findViewById<MaterialButton>(R.id.btnEmpTabList)
        val btnTabAdd = view.findViewById<MaterialButton>(R.id.btnEmpTabAdd)
        val panelList = view.findViewById<View>(R.id.panelEmpList)
        val panelAdd = view.findViewById<View>(R.id.panelEmpAdd)

        fun switchTab(showAdd: Boolean) {
            keyboardHelper?.hide()
            panelList.visibility = if (showAdd) View.GONE else View.VISIBLE
            panelAdd.visibility = if (showAdd) View.VISIBLE else View.GONE
            btnTabList.alpha = if (showAdd) 0.65f else 1f
            btnTabAdd.alpha = if (showAdd) 1f else 0.65f
            if (!showAdd) loadEmployees(view, prefs)
        }

        btnTabList.setOnClickListener { switchTab(false) }
        btnTabAdd.setOnClickListener { switchTab(true) }

        val rvEmployees = view.findViewById<RecyclerView>(R.id.rvEmployees)
        rvEmployees.layoutManager = LinearLayoutManager(requireContext())
        adapter = EmployeeAdapter(
            items = employees,
            onEdit = { row -> showEditDialog(view, prefs, row) },
            onDelete = { row -> confirmDeactivate(view, prefs, row) }
        )
        rvEmployees.adapter = adapter

        view.findViewById<MaterialButton>(R.id.btnReloadEmployees).setOnClickListener {
            loadEmployees(view, prefs)
        }

        val etUsername = view.findViewById<TextInputEditText>(R.id.etEmpUsername)
        val etFullName = view.findViewById<TextInputEditText>(R.id.etEmpFullName)
        val etPin = view.findViewById<TextInputEditText>(R.id.etEmpPin)
        val cbGeneral = view.findViewById<CheckBox>(R.id.cbPermGeneral)
        val cbTheme = view.findViewById<CheckBox>(R.id.cbPermTheme)
        val cbPrinter = view.findViewById<CheckBox>(R.id.cbPermPrinter)
        val cbProducts = view.findViewById<CheckBox>(R.id.cbPermProducts)
        val btnCreate = view.findViewById<MaterialButton>(R.id.btnCreateEmployee)
        val tvStatus = view.findViewById<TextView>(R.id.tvEmpStatus)

        listOf(etUsername, etFullName, etPin).forEach {
            keyboardHelper?.attachTo(it, autoShowOnFocus = true)
        }

        btnCreate.setOnClickListener {
            if (isSubmitting) return@setOnClickListener
            keyboardHelper?.hide()

            val username = etUsername.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val fullName = etFullName.text?.toString()?.trim().orEmpty().ifEmpty { username }
            val pin = etPin.text?.toString().orEmpty()

            if (username.isEmpty() || username.contains(" ") || pin.length < 4) {
                tvStatus.text = "Isi username (tanpa spasi) dan PIN minimal 4 karakter."
                return@setOnClickListener
            }

            val permissions = JSONObject().apply {
                put("settings_general", cbGeneral.isChecked)
                put("settings_theme", cbTheme.isChecked)
                put("settings_printer", cbPrinter.isChecked)
                put("manage_products", cbProducts.isChecked)
            }
            val payload = JSONObject().apply {
                put("username", username)
                put("full_name", fullName)
                put("pin", pin)
                put("permissions", permissions)
            }

            isSubmitting = true
            btnCreate.isEnabled = false
            tvStatus.text = "Menyimpan karyawan..."

            val token = prefs.getString("auth_token", "") ?: ""
            viewLifecycleOwner.lifecycleScope.launch {
                val res = requestJson("POST", "$WORKER_BASE_URL/api/store/users", payload, token)
                if (!isAdded) return@launch
                isSubmitting = false
                btnCreate.isEnabled = true

                res.onSuccess { json ->
                    if (json.optBoolean("success", false)) {
                        tvStatus.text = "Karyawan '$username' berhasil ditambahkan."
                        etUsername.text?.clear()
                        etFullName.text?.clear()
                        etPin.text?.clear()
                    } else {
                        tvStatus.text = json.optString("message", "Gagal menyimpan karyawan.")
                    }
                }.onFailure { err ->
                    tvStatus.text = "Error: ${err.localizedMessage ?: "koneksi gagal"}"
                }
            }
        }

        switchTab(false)
    }

    private fun loadEmployees(view: View, prefs: android.content.SharedPreferences) {
        val tvInfo = view.findViewById<TextView>(R.id.tvEmpListInfo)
        val token = prefs.getString("auth_token", "") ?: ""
        tvInfo.text = "Memuat daftar karyawan..."

        viewLifecycleOwner.lifecycleScope.launch {
            val res = requestJson("GET", "$WORKER_BASE_URL/api/store/users", null, token)
            if (!isAdded) return@launch

            res.onSuccess { json ->
                if (!json.optBoolean("success", false)) {
                    tvInfo.text = json.optString("message", "Gagal memuat data.")
                    return@onSuccess
                }
                val arr: JSONArray = json.optJSONArray("data") ?: JSONArray()
                employees.clear()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val perm = obj.optJSONObject("permissions") ?: JSONObject()
                    employees.add(
                        EmployeeRow(
                            id = obj.optInt("id"),
                            username = obj.optString("username"),
                            fullName = obj.optString("full_name"),
                            role = obj.optString("role", "user"),
                            isActive = obj.optBoolean("is_active", true),
                            permGeneral = perm.optBoolean("settings_general", false),
                            permTheme = perm.optBoolean("settings_theme", true),
                            permPrinter = perm.optBoolean("settings_printer", true),
                            permProducts = perm.optBoolean("manage_products", false)
                        )
                    )
                }
                adapter?.notifyDataSetChanged()
                tvInfo.text = "Total akun: ${employees.size}"
            }.onFailure { err ->
                tvInfo.text = "Error: ${err.localizedMessage ?: "koneksi gagal"}"
            }
        }
    }

    private fun showEditDialog(
        rootView: View,
        prefs: android.content.SharedPreferences,
        row: EmployeeRow
    ) {
        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etFullName = TextInputEditText(requireContext()).apply {
            hint = "Nama Lengkap"
            setText(row.fullName)
        }
        val etResetPin = TextInputEditText(requireContext()).apply {
            hint = "Reset PIN/Password (opsional)"
        }
        val cbActive = CheckBox(requireContext()).apply {
            text = "Akun Aktif"
            isChecked = row.isActive
        }
        val cbGeneral = CheckBox(requireContext()).apply {
            text = "Pengaturan Umum Toko"
            isChecked = row.permGeneral
        }
        val cbTheme = CheckBox(requireContext()).apply {
            text = "Ubah Tema"
            isChecked = row.permTheme
        }
        val cbPrinter = CheckBox(requireContext()).apply {
            text = "Pengaturan Printer"
            isChecked = row.permPrinter
        }
        val cbProducts = CheckBox(requireContext()).apply {
            text = "Kelola Data Barang & Harga"
            isChecked = row.permProducts
        }

        listOf(etFullName, etResetPin, cbActive, cbGeneral, cbTheme, cbPrinter, cbProducts)
            .forEach { container.addView(it) }

        AlertDialog.Builder(requireContext())
            .setTitle("Edit Karyawan (${row.username})")
            .setView(container)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                val payload = JSONObject().apply {
                    put("full_name", etFullName.text?.toString()?.trim().orEmpty())
                    put("is_active", cbActive.isChecked)
                    val newPin = etResetPin.text?.toString()?.trim().orEmpty()
                    if (newPin.isNotEmpty()) put("reset_pin", newPin)
                    put(
                        "permissions",
                        JSONObject().apply {
                            put("settings_general", cbGeneral.isChecked)
                            put("settings_theme", cbTheme.isChecked)
                            put("settings_printer", cbPrinter.isChecked)
                            put("manage_products", cbProducts.isChecked)
                        }
                    )
                }
                val token = prefs.getString("auth_token", "") ?: ""
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = requestJson("PATCH", "$WORKER_BASE_URL/api/store/users/${row.id}", payload, token)
                    if (!isAdded) return@launch
                    res.onSuccess { json ->
                        Toast.makeText(
                            requireContext(),
                            json.optString("message", "Diperbarui."),
                            Toast.LENGTH_SHORT
                        ).show()
                        loadEmployees(rootView, prefs)
                    }.onFailure { err ->
                        Toast.makeText(requireContext(), "Gagal: ${err.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun confirmDeactivate(
        rootView: View,
        prefs: android.content.SharedPreferences,
        row: EmployeeRow
    ) {
        AlertDialog.Builder(requireContext())
            .setTitle("Nonaktifkan Karyawan")
            .setMessage("Nonaktifkan akun '${row.fullName}' (${row.username})?")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Nonaktifkan") { _, _ ->
                val token = prefs.getString("auth_token", "") ?: ""
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = requestJson("DELETE", "$WORKER_BASE_URL/api/store/users/${row.id}", null, token)
                    if (!isAdded) return@launch
                    res.onSuccess { json ->
                        Toast.makeText(
                            requireContext(),
                            json.optString("message", "Karyawan dinonaktifkan."),
                            Toast.LENGTH_SHORT
                        ).show()
                        loadEmployees(rootView, prefs)
                    }.onFailure { err ->
                        Toast.makeText(requireContext(), "Gagal: ${err.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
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
                if (body != null) doOutput = true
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

    private class EmployeeAdapter(
        private val items: List<EmployeeRow>,
        private val onEdit: (EmployeeRow) -> Unit,
        private val onDelete: (EmployeeRow) -> Unit
    ) : RecyclerView.Adapter<EmployeeAdapter.VH>() {

        class VH(val root: LinearLayout) : RecyclerView.ViewHolder(root) {
            val tvTitle = TextView(root.context).apply {
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
            }
            val tvMeta = TextView(root.context).apply { textSize = 12f }
            val btnEdit = MaterialButton(
                root.context,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply { text = "Edit / Izin" }
            val btnDelete = MaterialButton(root.context).apply {
                text = "Nonaktifkan"
                setBackgroundColor(Color.parseColor("#DC2626"))
                setTextColor(Color.WHITE)
            }

            init {
                root.orientation = LinearLayout.VERTICAL
                root.setPadding(20, 16, 20, 16)
                root.setBackgroundColor(Color.parseColor("#F8FAFC"))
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
            holder.tvTitle.text = "${row.fullName} (@${row.username}) • $status"
            holder.tvMeta.text = "Role: ${row.role} | Izin: " + buildList {
                if (row.permGeneral) add("Umum")
                if (row.permTheme) add("Tema")
                if (row.permPrinter) add("Printer")
                if (row.permProducts) add("Barang")
            }.ifEmpty { listOf("Minimal") }.joinToString(", ")

            holder.btnEdit.setOnClickListener { onEdit(row) }
            holder.btnDelete.setOnClickListener { onDelete(row) }
            holder.btnDelete.visibility = if (row.role == "store_admin") View.GONE else View.VISIBLE
        }

        override fun getItemCount(): Int = items.size
    }
}

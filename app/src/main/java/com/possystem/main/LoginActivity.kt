package com.possystem.main

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.button.MaterialButton
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import com.possystem.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class LoginActivity : AppCompatActivity() {

    private companion object {
        // Ganti dengan URL Worker Anda yang sudah di-deploy (tanpa trailing slash)
        const val WORKER_BASE_URL = "https://pos-api.abdul-muhamad96.workers.dev"
        const val PREFS_NAME = "pos_session_prefs"
    }

    private lateinit var toggleAuthMode: MaterialButtonToggleGroup
    private lateinit var tilStoreName: TextInputLayout
    private lateinit var etTenantId: TextInputEditText
    private lateinit var etStoreName: TextInputEditText
    private lateinit var etUsername: TextInputEditText
    private lateinit var etPin: TextInputEditText
    private lateinit var layoutRoleRegister: View
    private lateinit var rgRole: RadioGroup
    private lateinit var rbRoleUser: RadioButton
    private lateinit var rbRoleAdmin: RadioButton
    private lateinit var tilAdminCode: TextInputLayout
    private lateinit var etAdminCode: TextInputEditText
    private lateinit var tvAuthError: TextView
    private lateinit var btnSubmitAuth: MaterialButton
    private lateinit var progressAuth: ProgressBar

    private var isRegisterMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        bindViews()
        setupListeners()
        updateModeUi(isRegister = false)
    }

    private fun bindViews() {
        toggleAuthMode = findViewById(R.id.toggleAuthMode)
        tilStoreName = findViewById(R.id.tilStoreName)
        etTenantId = findViewById(R.id.etTenantId)
        etStoreName = findViewById(R.id.etStoreName)
        etUsername = findViewById(R.id.etUsername)
        etPin = findViewById(R.id.etPin)
        layoutRoleRegister = findViewById(R.id.layoutRoleRegister)
        rgRole = findViewById(R.id.rgRole)
        rbRoleUser = findViewById(R.id.rbRoleUser)
        rbRoleAdmin = findViewById(R.id.rbRoleAdmin)
        tilAdminCode = findViewById(R.id.tilAdminCode)
        etAdminCode = findViewById(R.id.etAdminCode)
        tvAuthError = findViewById(R.id.tvAuthError)
        btnSubmitAuth = findViewById(R.id.btnSubmitAuth)
        progressAuth = findViewById(R.id.progressAuth)
    }

    private fun setupListeners() {
        toggleAuthMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            isRegisterMode = (checkedId == R.id.btnModeRegister)
            updateModeUi(isRegisterMode)
        }

        rgRole.setOnCheckedChangeListener { _, checkedId ->
            tilAdminCode.visibility = if (checkedId == R.id.rbRoleAdmin) View.VISIBLE else View.GONE
        }

        btnSubmitAuth.setOnClickListener {
            submitAuth()
        }
    }

    private fun updateModeUi(isRegister: Boolean) {
        hideError()
        tilStoreName.visibility = if (isRegister) View.VISIBLE else View.GONE
        layoutRoleRegister.visibility = if (isRegister) View.VISIBLE else View.GONE
        tilAdminCode.visibility = if (isRegister && rbRoleAdmin.isChecked) View.VISIBLE else View.GONE
        btnSubmitAuth.text = if (isRegister) "Daftar & Masuk" else "Masuk ke POS Main"
    }

    private fun submitAuth() {
        val tenantId = etTenantId.text?.toString()?.trim()?.lowercase().orEmpty()
        val storeName = etStoreName.text?.toString()?.trim().orEmpty()
        val username = etUsername.text?.toString()?.trim()?.lowercase().orEmpty()
        val pin = etPin.text?.toString()?.trim().orEmpty()
        val role = if (rbRoleAdmin.isChecked) "admin" else "user"
        val adminCode = etAdminCode.text?.toString()?.trim().orEmpty()

        if (tenantId.isEmpty() || username.isEmpty() || pin.length < 4) {
            showError("ID Toko, Username, dan PIN (min. 4 karakter) wajib diisi.")
            return
        }
        if (isRegisterMode && storeName.isEmpty()) {
            showError("Nama Toko wajib diisi saat mendaftar ID Toko baru.")
            return
        }
        if (isRegisterMode && role == "admin" && adminCode.isEmpty()) {
            showError("Kode Admin wajib diisi untuk mendaftar mode Admin.")
            return
        }

        setLoading(true)
        hideError()

        val endpoint = if (isRegisterMode) "/api/register" else "/api/login"
        val pinSha256 = sha256Hex("$tenantId:$username:$pin")

        val payload = JSONObject().apply {
            put("tenant_id", tenantId)
            put("username", username)
            put("pin", pin)
            put("pin_sha256", pinSha256)
            if (isRegisterMode) {
                put("store_name", storeName)
                put("full_name", username)
                put("role", role)
                if (role == "admin") {
                    put("admin_code", adminCode)
                }
            }
        }

        lifecycleScope.launch {
            val result = postJson("$WORKER_BASE_URL$endpoint", payload)
            setLoading(false)

            result.onSuccess { resJson ->
                val success = resJson.optBoolean("success", false)
                if (!success) {
                    showError(resJson.optString("message", "Autentikasi gagal."))
                    return@onSuccess
                }

                val token = resJson.optString("token", "")
                val userObj = resJson.optJSONObject("user") ?: JSONObject()

                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().apply {
                    putString("auth_token", token)
                    putString("tenant_id", userObj.optString("store_id", tenantId))
                    putString("store_name", userObj.optString("store_name", storeName.ifEmpty { tenantId }))
                    putString("business_type", userObj.optString("business_type", "general"))
                    putString("username", userObj.optString("username", username))
                    putString("full_name", userObj.optString("full_name", username))
                    putString("role", userObj.optString("role", "user"))
                    apply()
                }

                startActivity(Intent(this@LoginActivity, PosMainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
                finish()
            }.onFailure { err ->
                showError("Koneksi gagal: ${err.localizedMessage ?: "cek jaringan/Worker"}")
            }
        }
    }

    private suspend fun postJson(urlStr: String, body: JSONObject): Result<JSONObject> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val rawText = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                conn.disconnect()

                JSONObject(rawText)
            }
        }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun setLoading(loading: Boolean) {
        progressAuth.visibility = if (loading) View.VISIBLE else View.GONE
        btnSubmitAuth.isEnabled = !loading
        toggleAuthMode.isEnabled = !loading
    }

    private fun showError(message: String) {
        tvAuthError.text = message
        tvAuthError.visibility = View.VISIBLE
    }

    private fun hideError() {
        tvAuthError.text = ""
        tvAuthError.visibility = View.GONE
    }
}

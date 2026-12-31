package com.possystem.main

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.possystem.R
import com.possystem.ui.FloatingKeyboardHelper
import com.possystem.update.InAppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import androidx.activity.OnBackPressedCallback
import android.widget.Toast
import com.possystem.ui.ImmersiveHelper


class LoginActivity : AppCompatActivity() {

    private companion object {
        const val WORKER_BASE_URL = "https://pos-api.abdul-muhamad96.workers.dev"
        const val PREFS_NAME = "pos_session_prefs"
    }

    private lateinit var etStoreId: TextInputEditText
    private lateinit var etPassword: TextInputEditText
    private lateinit var btnMasukPos: MaterialButton
    private lateinit var tvAuthError: TextView
    private lateinit var progressAuth: ProgressBar
    private lateinit var keyboardHelper: FloatingKeyboardHelper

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
                      this@LoginActivity,
                      "Tekan Back sekali lagi untuk keluar",
                      Toast.LENGTH_SHORT
                  ).show()
              }
          }
      })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        etStoreId = findViewById(R.id.etStoreId)
        etPassword = findViewById(R.id.etPassword)
        btnMasukPos = findViewById(R.id.btnMasukPos)
        tvAuthError = findViewById(R.id.tvAuthError)
        progressAuth = findViewById(R.id.progressAuth)

        // Gunakan root FrameLayout dari activity_login (fallback ke android.R.id.content jika bukan FrameLayout)
        val rootContainer = (findViewById<View>(android.R.id.content) as? FrameLayout)
            ?: error("Root container bukan FrameLayout")

        keyboardHelper = FloatingKeyboardHelper(
            hostContainer = rootContainer,
            prefsName = PREFS_NAME,
            onEnterAction = { active ->
                keyboardHelper.hide()
                if (active == etPassword) {
                    attemptLogin()
                } else {
                    etPassword.requestFocus()
                    keyboardHelper.show(etPassword)
                }
            }
        ).apply {
            attachTo(etStoreId, autoShowOnFocus = true)
            attachTo(etPassword, autoShowOnFocus = true)
        }

        setupBackToExit()
        ImmersiveHelper.enableImmersive(this)


        etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                keyboardHelper.hide()
                attemptLogin()
                true
            } else {
                false
            }
        }

        btnMasukPos.setOnClickListener {
            keyboardHelper.hide()
            attemptLogin()
        }

        lifecycleScope.launch {
            InAppUpdater.checkForUpdate(this@LoginActivity)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
      super.onWindowFocusChanged(hasFocus)
      if (hasFocus) {
          ImmersiveHelper.enableImmersive(this)
      }
    }

    override fun onPause() {
        super.onPause()
        keyboardHelper.hide()
    }

    private fun attemptLogin() {
        val rawInput = etStoreId.text?.toString()?.trim().orEmpty()
        val password = etPassword.text?.toString().orEmpty()

        if (rawInput.isEmpty() || password.isEmpty()) {
            showError("Isi Store ID / ID Toko dan PIN / Password terlebih dahulu.")
            return
        }

        val isAdminInput = rawInput.equals("admin", ignoreCase = true)
        val payload = JSONObject().apply {
            if (isAdminInput) {
                put("login_type", "admin")
                put("username", "Admin")
                put("role", "admin")
                put("tenant_id", "toko_01")
            } else {
                put("login_type", "tenant")
                put("tenant_id", rawInput)
            }
            put("password", password)
            put("pin", password)
        }

        setLoading(true)
        hideError()

        lifecycleScope.launch {
            val result = postLogin(payload)
            setLoading(false)

            result.onSuccess { json ->
                val ok = json.optBoolean("ok", json.optBoolean("success", false))
                if (!ok) {
                    showError(json.optString("error", json.optString("message", "Login gagal.")))
                    return@onSuccess
                }

                val data = json.optJSONObject("data") ?: json
                val token = data.optString("token", data.optString("session_token", ""))
                val resolvedRole = data.optString("role", if (isAdminInput) "admin" else "user")
                val resolvedTenant = data.optString("tenant_id", if (isAdminInput) "toko_01" else rawInput)
                val resolvedUser = data.optString("username", if (isAdminInput) "Admin" else rawInput)
                val resolvedStore = data.optString(
                    "store_name",
                    if (resolvedRole.equals("admin", true)) "Admin Panel" else resolvedTenant
                )

                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                    .putString("auth_token", token)
                    .putString("tenant_id", resolvedTenant)
                    .putString("store_name", resolvedStore)
                    .putString("username", resolvedUser)
                    .putString("role", resolvedRole.lowercase(Locale.ROOT))
                    .apply()

                startActivity(Intent(this@LoginActivity, PosMainActivity::class.java))
                finish()
            }.onFailure { err ->
                showError("Koneksi gagal: ${err.localizedMessage ?: "cek Worker"}")
            }
        }
    }

    private suspend fun postLogin(body: JSONObject): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("$WORKER_BASE_URL/api/auth/login").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            conn.disconnect()
            JSONObject(text)
        }
    }

    private fun setLoading(loading: Boolean) {
        btnMasukPos.isEnabled = !loading
        etStoreId.isEnabled = !loading
        etPassword.isEnabled = !loading
        progressAuth.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun showError(msg: String) {
        tvAuthError.text = msg
        tvAuthError.visibility = View.VISIBLE
    }

    private fun hideError() {
        tvAuthError.text = ""
        tvAuthError.visibility = View.GONE
    }
}

package com.possystem.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import com.possystem.R
import java.util.Locale

class FloatingKeyboardHelper(
    private val hostContainer: FrameLayout,
    private val prefsName: String = "pos_session_prefs",
    private val onEnterAction: ((EditText) -> Unit)? = null
) {

    enum class SizePreset(
        val key: String,
        val badge: String,
        val heightDp: Int,
        val textSp: Float,
        val keyWidthDp: Int
    ) {
        SMALL("small", "S", 38, 12f, 36),
        MEDIUM("medium", "M", 46, 14f, 44),
        LARGE("large", "L", 56, 16f, 54);

        companion object {
            fun fromKey(value: String?): SizePreset =
                entries.firstOrNull { it.key.equals(value, ignoreCase = true) } ?: MEDIUM
        }
    }

    private val context: Context = hostContainer.context
    private val cardView: MaterialCardView
    private val headerView: LinearLayout
    private val tvSizeBadge: TextView
    private val btnClose: ImageButton
    private val qwertyContainer: LinearLayout
    private val numpadContainer: LinearLayout

    private var activeInput: EditText? = null
    private var capsLockEnabled: Boolean = false
    private var currentPreset: SizePreset = loadSavedPreset()

    private val keyButtons = mutableListOf<Pair<Button, String>>()

    init {
        val inflated = LayoutInflater.from(context)
            .inflate(R.layout.view_floating_keyboard, hostContainer, false) as MaterialCardView
        cardView = inflated
        headerView = cardView.findViewById(R.id.kbDragHeader)
        tvSizeBadge = cardView.findViewById(R.id.tvKbSizeBadge)
        btnClose = cardView.findViewById(R.id.btnKbClose)
        qwertyContainer = cardView.findViewById(R.id.kbQwertyContainer)
        numpadContainer = cardView.findViewById(R.id.kbNumpadContainer)

        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = dp(12)
        }
        cardView.layoutParams = params
        cardView.visibility = View.GONE
        hostContainer.addView(cardView)

        buildKeys()
        setupDragListener()
        btnClose.setOnClickListener { hide() }
        applySizePreset(currentPreset)
    }

    fun attachTo(editText: EditText, autoShowOnFocus: Boolean = true) {
        editText.showSoftInputOnFocus = false
        editText.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) {
                hideSystemKeyboard(v)
                activeInput = editText
                if (autoShowOnFocus) show()
            }
        }
        editText.setOnClickListener { v ->
            hideSystemKeyboard(v)
            activeInput = editText
            if (autoShowOnFocus) show()
        }
    }

    fun setActiveInput(editText: EditText?) {
        activeInput = editText
    }

    fun show(target: EditText? = null) {
        if (target != null) {
            activeInput = target
            hideSystemKeyboard(target)
        }
        refreshPresetFromPrefs()
        cardView.visibility = View.VISIBLE
        cardView.bringToFront()
    }

    fun hide() {
        cardView.visibility = View.GONE
    }

    fun isShowing(): Boolean = cardView.visibility == View.VISIBLE

    fun saveAndApplyPreset(preset: SizePreset) {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString("kb_size_preset", preset.key)
            .apply()
        applySizePreset(preset)
    }

    fun refreshPresetFromPrefs() {
        val saved = loadSavedPreset()
        if (saved != currentPreset) {
            applySizePreset(saved)
        }
    }

    private fun loadSavedPreset(): SizePreset {
        val raw = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .getString("kb_size_preset", SizePreset.MEDIUM.key)
        return SizePreset.fromKey(raw)
    }

        private fun applySizePreset(preset: SizePreset) {
        currentPreset = preset
        tvSizeBadge.text = preset.badge

        val hPx = dp(preset.heightDp)
        val wPx = dp(preset.keyWidthDp)
        val marginPx = dp(3)

        keyButtons.forEach { (btn, code) ->
            val lp = (btn.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(wPx, hPx)
            lp.height = hPx
            lp.setMargins(marginPx, marginPx, marginPx, marginPx)
            when (code) {
                "SPACE" -> {
                    lp.width = 0
                    lp.weight = 1f
                }
                "ZERO_WIDE" -> {
                    lp.width = (wPx * 2) + (marginPx * 2)
                    lp.weight = 0f
                }
                "00" -> {
                    lp.width = wPx
                    lp.weight = 0f
                }
                "CAPS", "CLR", "DEL", "ENTER" -> {
                    lp.width = (wPx * 1.45f).toInt()
                    lp.weight = 0f
                }
                else -> {
                    lp.width = wPx
                    lp.weight = 0f
                }
            }
            btn.layoutParams = lp
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, preset.textSp)
        }
        cardView.requestLayout()
    }

    private fun buildKeys() {
        qwertyContainer.removeAllViews()
        numpadContainer.removeAllViews()
        keyButtons.clear()

        val qwertyRows = listOf(
            listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"),
            listOf("A", "S", "D", "F", "G", "H", "J", "K", "L"),
            listOf("Z", "X", "C", "V", "B", "N", "M", ".", "_", "-")
        )

        qwertyRows.forEach { row ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            row.forEach { code ->
                val btn = createKeyButton(code)
                keyButtons.add(btn to code)
                rowLayout.addView(btn)
            }
            qwertyContainer.addView(rowLayout)
        }

        // Baris bawah QWERTY: SPACE full selebar area QWERTY
        val spaceRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val spaceBtn = createKeyButton("SPACE")
        keyButtons.add(spaceBtn to "SPACE")
        spaceRow.addView(spaceBtn)
        qwertyContainer.addView(spaceRow)

        // Area kanan: [Grid Angka 3x4] + [Kolom Aksi CAPS, CLR, DEL, ENTER]
        numpadContainer.orientation = LinearLayout.HORIZONTAL
        numpadContainer.gravity = Gravity.CENTER_VERTICAL

        val digitsColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }

        val numpadRows = listOf(
            listOf("7", "8", "9"),
            listOf("4", "5", "6"),
            listOf("1", "2", "3")
        )
        numpadRows.forEach { row ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            row.forEach { code ->
                val btn = createKeyButton(code)
                keyButtons.add(btn to code)
                rowLayout.addView(btn)
            }
            digitsColumn.addView(rowLayout)
        }

        // Baris 4 numpad: 0 (di bawah 1 & 2) + 00 (di bawah 3)
        val zeroRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val zeroBtn = createKeyButton("0").apply {
            setOnClickListener { handleKeyPress("0", this) }
        }
        val doubleZeroBtn = createKeyButton("00").apply {
            setOnClickListener { handleKeyPress("00", this) }
        }
        keyButtons.add(zeroBtn to "ZERO_WIDE")
        keyButtons.add(doubleZeroBtn to "00")
        zeroRow.addView(zeroBtn)
        zeroRow.addView(doubleZeroBtn)
        digitsColumn.addView(zeroRow)

        // Kolom kanan numpad: CAPS, CLR, DEL, ENTER
        val actionsColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        listOf("CAPS", "CLR", "DEL", "ENTER").forEach { code ->
            val btn = createKeyButton(code)
            keyButtons.add(btn to code)
            actionsColumn.addView(btn)
        }

        numpadContainer.addView(digitsColumn)
        numpadContainer.addView(actionsColumn)

        updateLetterLabels()
    }

    private fun createKeyButton(code: String): Button {
        return Button(context).apply {
            text = when (code) {
                "SPACE" -> "SPACE"
                "DEL" -> "DEL"
                "CAPS" -> "CAPS"
                "ENTER" -> "ENTER"
                else -> code
            }
            setBackgroundResource(R.drawable.bg_kb_key)
            setTextColor(
                when (code) {
                    "ENTER" -> Color.parseColor("#38BDF8")
                    "DEL", "CLR" -> Color.parseColor("#FCA5A5")
                    else -> Color.parseColor("#F8FAFC")
                }
            )
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setPadding(0, 0, 0, 0)
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setOnClickListener { handleKeyPress(code, this) }
        }
    }

    private fun handleKeyPress(code: String, button: Button) {
        when (code) {
            "CAPS" -> {
                capsLockEnabled = !capsLockEnabled
                button.setTextColor(
                    if (capsLockEnabled) Color.parseColor("#22C55E") else Color.parseColor("#F8FAFC")
                )
                updateLetterLabels()
                return
            }
            "ENTER" -> {
                val target = activeInput ?: return
                if (onEnterAction != null) {
                    onEnterAction.invoke(target)
                } else {
                    hide()
                }
                return
            }
        }

        val target = activeInput ?: return
        val editable = target.editableText ?: return
        val start = target.selectionStart.coerceAtLeast(0)
        val end = target.selectionEnd.coerceAtLeast(start)

        when (code) {
            "DEL" -> {
                if (start != end) editable.delete(start, end)
                else if (start > 0) editable.delete(start - 1, start)
            }
            "CLR" -> editable.clear()
            "SPACE" -> editable.replace(start, end, " ")
            else -> {
                val isLetter = code.length == 1 && code[0].isLetter()
                val textToInsert = if (isLetter) {
                    if (capsLockEnabled) code.uppercase(Locale.ROOT) else code.lowercase(Locale.ROOT)
                } else {
                    code
                }
                editable.replace(start, end, textToInsert)
            }
        }

        if (target.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD == InputType.TYPE_TEXT_VARIATION_PASSWORD) {
            target.setSelection(target.text?.length ?: 0)
        }
    }

    private fun updateLetterLabels() {
        keyButtons.forEach { (btn, code) ->
            if (code.length == 1 && code[0].isLetter()) {
                btn.text = if (capsLockEnabled) code.uppercase(Locale.ROOT) else code.lowercase(Locale.ROOT)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDragListener() {
        var lastRawX = 0f
        var lastRawY = 0f
        var dragging = false

        headerView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener false
                    val dx = event.rawX - lastRawX
                    val dy = event.rawY - lastRawY
                    lastRawX = event.rawX
                    lastRawY = event.rawY

                    val nextX = cardView.translationX + dx
                    val nextY = cardView.translationY + dy

                    val maxX = ((hostContainer.width - cardView.width) / 2f).coerceAtLeast(0f)
                    val maxY = (hostContainer.height - cardView.height).coerceAtLeast(0).toFloat()

                    cardView.translationX = nextX.coerceAtLeast(-maxX).coerceAtMost(maxX)
                    cardView.translationY = nextY.coerceAtLeast(-maxY).coerceAtMost(0f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    private fun hideSystemKeyboard(view: View) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}

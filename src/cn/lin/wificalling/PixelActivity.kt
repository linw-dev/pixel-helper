package cn.lin.wificalling

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.WindowManager
import android.widget.*
import kotlin.math.roundToInt

/** Shared native controls. The same palette is used by the platform dialogs and the pages. */
abstract class PixelActivity : Activity() {
    internal abstract val busy: Boolean
    internal val INK by lazy { getColor(R.color.ink) }
    internal val MUTED by lazy { getColor(R.color.muted) }
    internal val GREEN by lazy { getColor(R.color.accent) }
    internal val ON_GREEN by lazy { getColor(R.color.on_accent) }
    internal val BG by lazy { getColor(R.color.background) }
    internal val SURFACE by lazy { getColor(R.color.surface) }
    internal val SOFT by lazy { getColor(R.color.soft) }
    internal val BORDER by lazy { getColor(R.color.border) }
    internal val TINT by lazy { getColor(R.color.highlight) }
    internal val WARN by lazy { getColor(R.color.warning) }
    internal val WARN_TINT by lazy { getColor(R.color.warning_soft) }
    internal val SCRIM by lazy { getColor(R.color.scrim) }
    internal val SKY by lazy { getColor(R.color.sky) }
    internal val SKY_TINT by lazy { getColor(R.color.sky_soft) }
    internal val IRIS by lazy { getColor(R.color.iris) }
    internal val IRIS_TINT by lazy { getColor(R.color.iris_soft) }
    internal val DANGER by lazy { getColor(R.color.danger) }
    internal var detailPanel: Dialog? = null
        private set

    internal val stackLabels: Boolean
        get() = resources.configuration.let { it.fontScale >= 1.4f || it.screenWidthDp < 355 }

    private val density by lazy { resources.displayMetrics.density }
    internal fun dp(value: Int) = (value * density).roundToInt()

    internal fun pad(view: View, left: Int, top: Int, right: Int, bottom: Int) {
        view.setPaddingRelative(dp(left), dp(top), dp(right), dp(bottom))
    }

    internal fun fill(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(-1, -2).also {
        it.topMargin = dp(top)
        it.bottomMargin = dp(bottom)
    }

    internal fun flex(weight: Float = 1f, start: Int = 0) = LinearLayout.LayoutParams(0, -2, weight).also {
        it.marginStart = dp(start)
    }

    internal fun square(size: Int) = LinearLayout.LayoutParams(dp(size), dp(size))

    internal fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    internal fun card(top: Int = 12, inset: Int = 16) = column().apply {
        background = surface(SURFACE, false, 22)
        layoutParams = fill(top)
        pad(this, inset, 12, inset, 14)
    }

    internal fun text(value: String, sp: Int, color: Int) = TextView(this).apply {
        text = value
        textSize = sp.toFloat()
        setTextColor(color)
        includeFontPadding = false
        fontFeatureSettings = "tnum"
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    internal fun bold(value: String, sp: Int = 16, color: Int = INK) = text(value, sp, color).apply {
        typeface = Typeface.DEFAULT_BOLD
    }

    internal fun mono(value: String, sp: Int, color: Int) = text(value, sp, color).apply {
        typeface = Typeface.MONOSPACE
    }

    internal fun badge(value: String, color: Int = GREEN, fillColor: Int = TINT) = bold(value, 12, color).apply {
        gravity = Gravity.CENTER
        background = surface(fillColor, false, 24)
        pad(this, 10, 5, 10, 5)
    }

    internal fun heading(parent: LinearLayout, value: String) {
        val label = bold(value)
        label.isAccessibilityHeading = true
        pad(label, 0, 4, 0, 8)
        parent.addView(label)
    }

    internal fun paragraph(parent: LinearLayout, value: String, color: Int = MUTED): TextView {
        val label = text(value, 14, color)
        label.setLineSpacing(dp(4).toFloat(), 1f)
        pad(label, 0, 3, 0, 6)
        parent.addView(label)
        return label
    }

    internal fun value(parent: LinearLayout, key: String, value: String, color: Int = INK): TextView {
        val row = row()
        pad(row, 0, 8, 0, 8)
        row.addView(text(key, 14, MUTED), flex())
        val detail = text(value, 14, color)
        detail.gravity = Gravity.END
        row.addView(detail, flex(1.4f, 10))
        parent.addView(row)
        return detail
    }

    internal fun icon(resource: Int, color: Int) = ImageView(this).apply {
        setImageResource(resource)
        imageTintList = ColorStateList.valueOf(color)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    internal fun symbol(resource: Int, color: Int = GREEN, fillColor: Int = TINT, size: Int = 40) =
        icon(resource, color).apply {
            layoutParams = square(size)
            background = surface(fillColor, false, 14)
            val inset = ((size - 22) / 2).coerceAtLeast(0)
            pad(this, inset, inset, inset, inset)
        }

    internal fun iconButton(resource: Int, description: String, action: Runnable) = ImageButton(this).apply {
        setImageResource(resource)
        imageTintList = ColorStateList.valueOf(INK)
        background = ripple(Color.TRANSPARENT, false, 28)
        contentDescription = description
        layoutParams = square(48)
        isEnabled = !busy
        setOnClickListener { action.run() }
    }

    internal fun toggle(parent: LinearLayout, title: String, checked: Boolean): Switch {
        val control = Switch(this).apply {
            text = title
            textSize = 15f
            setTextColor(INK)
            isChecked = checked
            isEnabled = !busy
            switchPadding = dp(12)
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(MUTED, GREEN, MUTED))
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(TINT, BORDER))
            minimumHeight = dp(52)
            pad(this, 0, 8, 0, 8)
        }
        parent.addView(control, fill())
        return control
    }

    internal fun button(title: String, primary: Boolean, action: Runnable) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 14f
        minimumHeight = dp(48)
        minHeight = dp(48)
        minWidth = 0
        minimumWidth = 0
        gravity = Gravity.CENTER
        pad(this, 12, 8, 12, 8)
        val disabled = intArrayOf(-android.R.attr.state_enabled)
        setTextColor(ColorStateList(arrayOf(disabled, intArrayOf()), intArrayOf(MUTED, if (primary) ON_GREEN else GREEN)))
        typeface = Typeface.DEFAULT_BOLD
        background = StateListDrawable().apply {
            addState(disabled, surface(SOFT, false, 26))
            addState(intArrayOf(), ripple(if (primary) GREEN else TINT, false, 26))
        }
        stateListAnimator = null
        isEnabled = !busy
        setOnClickListener { action.run() }
    }

    internal fun addButton(parent: LinearLayout, title: String, primary: Boolean, action: Runnable) {
        addFull(parent, button(title, primary, action))
    }

    internal fun addFull(parent: LinearLayout, child: View) {
        child.minimumHeight = dp(48)
        parent.addView(child, fill(top = 9))
    }

    internal fun surface(color: Int, border: Boolean, radius: Int = 14) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (border) setStroke(dp(1), BORDER)
    }

    internal fun ripple(color: Int, border: Boolean, radius: Int = 14) =
        RippleDrawable(ColorStateList.valueOf(SCRIM), surface(color, border, radius), surface(Color.WHITE, false, radius))

    internal fun separator(parent: LinearLayout) {
        val rule = View(this)
        rule.setBackgroundColor(BORDER)
        parent.addView(rule, fill(top = 6, bottom = 6).apply { height = 1 })
    }

    internal fun inputStyle(input: EditText) = with(input) {
        imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        setTextColor(INK)
        setHintTextColor(MUTED)
        textSize = 15f
        typeface = Typeface.MONOSPACE
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), surface(SURFACE, false).apply { setStroke(dp(2), GREEN) })
            addState(intArrayOf(), surface(BG, true))
        }
        minimumHeight = dp(50)
        pad(this, 14, 10, 14, 10)
    }

    internal fun clickableRow(parent: LinearLayout, title: String, detail: String, action: Runnable) =
        listRow(parent, 0, title, detail, action)

    internal fun listRow(parent: LinearLayout, glyph: Int, title: String, detail: String, action: Runnable): LinearLayout {
        val row = row().apply {
            minimumHeight = dp(if (glyph == 0) 52 else 60)
            pad(this, 0, 7, 0, 7)
            background = ripple(Color.TRANSPARENT, false)
            isEnabled = !busy
            isFocusable = true
            setOnClickListener { action.run() }
        }
        if (glyph != 0) row.addView(symbol(glyph, GREEN, TINT, 36))
        val start = if (glyph == 0) 0 else 12
        if (stackLabels && detail.isNotEmpty()) {
            val labels = column()
            labels.addView(text(title, 15, INK))
            labels.addView(text(detail, 13, MUTED), fill(top = 4))
            row.addView(labels, flex(start = start))
        } else {
            row.addView(text(title, 15, INK), flex(start = start))
            if (detail.isNotEmpty()) {
                val detailView = text(detail, 13, MUTED).apply {
                    maxWidth = dp(128)
                    gravity = Gravity.END
                    pad(this, 6, 0, 0, 0)
                }
                row.addView(detailView)
            }
        }
        row.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18).apply { marginStart = dp(5) })
        parent.addView(row)
        return row
    }

    internal fun toolSectionHeader(parent: LinearLayout, title: String, action: String, callback: Runnable) {
        val header = row()
        header.addView(bold(title).apply { isAccessibilityHeading = true }, flex())
        header.addView(toolAction(action, callback))
        parent.addView(header)
    }

    internal fun toolAction(label: String, action: Runnable) = bold(label, 14, GREEN).apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        minimumWidth = dp(48)
        background = ripple(Color.TRANSPARENT, false, 24)
        isFocusable = true
        pad(this, 8, 4, 8, 4)
        isEnabled = !busy
        setOnClickListener { action.run() }
    }

    internal fun segments(labels: List<String>, selected: Int, choose: (Int) -> Unit): LinearLayout {
        val container = row().apply {
            background = surface(SOFT, false, 18)
            pad(this, 4, 4, 4, 4)
        }
        labels.forEachIndexed { index, label ->
            val active = selected == index
            val item = bold(label, 14, if (active) GREEN else MUTED).apply {
                isSelected = active
                isFocusable = true
                isEnabled = !busy
                gravity = Gravity.CENTER
                minimumHeight = dp(46)
                background = ripple(if (active) SURFACE else Color.TRANSPARENT, false)
                pad(this, 4, 6, 4, 6)
                setOnClickListener { if (!active) choose(index) }
            }
            container.addView(item, flex())
        }
        return container
    }

    internal fun spinnerAdapter(values: List<String>, alignRight: Boolean) =
        object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, values) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(INK)
                    textSize = 14f
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = (if (alignRight) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
                    pad(this, 8, 8, 4, 8)
                }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(INK)
                    textSize = 15f
                    setBackgroundColor(SURFACE)
                    minimumHeight = dp(48)
                    pad(this, 14, 10, 14, 10)
                }
        }

    internal fun showHelp(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("关闭", null).show()
    }

    internal fun showPanel(title: String, content: LinearLayout, onClosed: (() -> Unit)? = null) {
        detailPanel?.dismiss()
        val dialog = Dialog(this, R.style.AppDialogTheme)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val header = row()
        pad(header, 22, 10, 8, 0)
        header.addView(bold(title, 19).apply { isAccessibilityHeading = true }, flex())
        header.addView(iconButton(R.drawable.ic_close, getString(R.string.watch_close, title)) { dialog.dismiss() })
        val body = ScrollView(this).apply {
            pad(this, 22, 4, 22, 20)
            clipToPadding = false
            scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY
            addView(content)
        }
        val sheet = column().apply {
            background = surface(SURFACE, false, 26)
            clipToOutline = true
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(header)
            addView(body)
        }
        // Floating wrap-content windows can stay underneath the IME on Android 16.
        // Give the host a stable frame and keep the scrollable sheet above the keyboard.
        val host = FrameLayout(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnClickListener { dialog.cancel() }
            setOnApplyWindowInsetsListener { view, insets ->
                val ime = insets.getInsets(WindowInsets.Type.ime())
                val gap = dp(12)
                view.setPadding(gap, gap, gap, gap + ime.bottom)
                insets
            }
            addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        dialog.setContentView(host)
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        detailPanel = dialog
        dialog.setOnDismissListener {
            if (detailPanel == dialog) detailPanel = null
            onClosed?.invoke()
        }
        dialog.show()
        dialog.window?.setLayout(minOf(windowManager.currentWindowMetrics.bounds.width(), dp(640)), -1)
    }
}

internal fun EditText.onTextChanged(update: (String) -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(text: Editable) = update(text.toString())
        override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
    })
}

internal fun TextView.setIfChanged(value: String) {
    if (text != value) text = value
}

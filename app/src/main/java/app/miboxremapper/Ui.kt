package app.miboxremapper

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Blocos visuais da identidade (design/Especificacao): cores via res/values/colors.xml. */
object Ui {

    enum class BtnStyle { PRIMARY, SECONDARY }
    enum class ChipKind { TV, DEFAULT, LEARNED }

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun color(c: Context, id: Int): Int = c.getColor(id)

    private fun medium() = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private fun bold() = Typeface.create("sans-serif", Typeface.BOLD)
    private fun regular() = Typeface.create("sans-serif", Typeface.NORMAL)

    enum class Weight { REGULAR, MEDIUM, BOLD }

    fun text(
        c: Context, s: String, sp: Float, colorRes: Int = R.color.text_primary,
        weight: Weight = Weight.REGULAR, letterSpacing: Float = 0f, lineHeightDp: Int? = null
    ) = TextView(c).apply {
        text = s
        textSize = sp
        if (lineHeightDp != null) lineHeight = dp(c, lineHeightDp)
        setTextColor(color(c, colorRes))
        typeface = when (weight) { Weight.REGULAR -> regular(); Weight.MEDIUM -> medium(); Weight.BOLD -> bold() }
        this.letterSpacing = letterSpacing
        includeFontPadding = false
    }

    /** Foco: escala em 120 ms e leve elevação de Z (para ficar acima dos vizinhos). Sem sombras. */
    fun focusScale(v: View, scale: Float) {
        v.clipToOutline = false
        v.outlineProvider = null
        v.setOnFocusChangeListener { view, has ->
            view.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f).setDuration(120).start()
            view.translationZ = if (has) 8f else 0f
        }
    }

    fun button(
        c: Context, label: String, style: BtnStyle = BtnStyle.SECONDARY,
        heightDp: Int = 40, textSp: Float = 16f, padHDp: Int = 20, bold: Boolean = false,
        icon: Int? = null, onClick: () -> Unit
    ): Button = Button(c).apply {
        text = label
        isAllCaps = false
        textSize = textSp
        typeface = if (bold) bold() else medium()
        includeFontPadding = false
        gravity = Gravity.CENTER
        minHeight = 0; minimumHeight = 0
        minWidth = dp(c, 88); minimumWidth = dp(c, 88)
        setPadding(dp(c, padHDp), 0, dp(c, padHDp), 0)
        stateListAnimator = null
        elevation = 0f
        restyle(this, style)
        if (icon != null) {
            setCompoundDrawablesWithIntrinsicBounds(icon, 0, 0, 0)
            compoundDrawablePadding = dp(c, 8)
        }
        isFocusable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, heightDp))
        focusScale(this, 1.05f)
    }

    /** Aplica fundo e cor de texto do estilo (normal/focado/desabilitado vêm dos selectors). */
    fun restyle(b: Button, style: BtnStyle) {
        val c = b.context
        b.setBackgroundResource(if (style == BtnStyle.PRIMARY) R.drawable.btn_primary else R.drawable.btn_secondary)
        val on = if (style == BtnStyle.PRIMARY) R.color.on_accent else R.color.text_primary
        b.setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(color(c, R.color.text_disabled), color(c, on))
        ))
    }

    /** Desabilitado = fora da ordem de foco (spec: focusable=false). */
    fun setEnabledFocusable(b: View, enabled: Boolean) {
        b.isEnabled = enabled
        b.isFocusable = enabled
    }

    fun chip(c: Context, label: String, kind: ChipKind): TextView = text(
        c, label, 13f,
        when (kind) { ChipKind.TV -> R.color.ok; ChipKind.DEFAULT -> R.color.text_secondary; ChipKind.LEARNED -> R.color.accent },
        Weight.BOLD, 0.06f
    ).apply {
        gravity = Gravity.CENTER
        setBackgroundResource(when (kind) { ChipKind.TV -> R.drawable.chip_tv; ChipKind.DEFAULT -> R.drawable.chip_default; ChipKind.LEARNED -> R.drawable.chip_learned })
        setPadding(dp(c, 12), 0, dp(c, 12), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 28))
    }

    /** Banner do app (96x54dp, raio 8dp). Sem banner: ícone centralizado; sem nada: inicial do nome. */
    fun thumb(c: Context, drawable: Drawable?, isBanner: Boolean, initial: String): View {
        val box = FrameLayout(c).apply {
            setBackgroundResource(R.drawable.thumb_bg)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(c, 8).toFloat())
                }
            }
            layoutParams = LinearLayout.LayoutParams(dp(c, 96), dp(c, 54))
        }
        if (drawable != null) {
            box.addView(ImageView(c).apply {
                setImageDrawable(drawable)
                scaleType = if (isBanner) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                if (!isBanner) setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6))
            }, FrameLayout.LayoutParams(-1, -1))
        } else {
            box.addView(text(c, initial.take(1).uppercase(), 27f, R.color.text_secondary, Weight.BOLD).apply {
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
        }
        return box
    }

    fun footer(c: Context): TextView {
        val version = try { c.packageManager.getPackageInfo(c.packageName, 0).versionName } catch (_: Exception) { "" }
        return text(c, "${c.getString(R.string.app_name)} v$version © 2026 Daniel Poiares", 13f, R.color.text_secondary).apply {
            gravity = Gravity.CENTER
        }
    }

    /** Diálogo do design: 520dp, raio 20dp, scrim 62%, botões à direita. Foco inicial em `focusFirst` ou em Cancelar. */
    fun dialog(
        activity: Activity, title: String, message: String?, body: View? = null,
        positive: String, onPositive: () -> Unit, negative: String = "Cancelar",
        focusBody: Boolean = false
    ): Dialog {
        val d = Dialog(activity)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setDimAmount(0.62f)

        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dialog_bg)
            setPadding(dp(activity, 24), dp(activity, 24), dp(activity, 24), dp(activity, 24))
        }
        col.addView(text(activity, title, 24f, R.color.text_primary, Weight.BOLD))
        if (message != null) {
            col.addView(text(activity, message, 18f, R.color.text_secondary).apply {
                setLineSpacing(0f, 1.2f)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(activity, 12) })
        }
        if (body != null) col.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(activity, 16) })

        val cancel = button(activity, negative, BtnStyle.SECONDARY) { d.dismiss() }
        val ok = button(activity, positive, BtnStyle.PRIMARY) { d.dismiss(); onPositive() }
        val row = LinearLayout(activity).apply { gravity = Gravity.END; setPadding(0, dp(activity, 24), 0, 0) }
        row.addView(cancel, LinearLayout.LayoutParams(-2, dp(activity, 40)).apply { rightMargin = dp(activity, 12) })
        row.addView(ok)
        col.addView(row)

        d.setContentView(col, ViewGroup.LayoutParams(dp(activity, 520), ViewGroup.LayoutParams.WRAP_CONTENT))
        d.window?.setLayout(dp(activity, 520), ViewGroup.LayoutParams.WRAP_CONTENT)
        d.show()
        (if (focusBody) body else cancel)?.requestFocus()
        return d
    }

    fun input(c: Context, initial: String): EditText = EditText(c).apply {
        setText(initial)
        inputType = InputType.TYPE_CLASS_TEXT
        setSingleLine()
        textSize = 18f
        setTextColor(color(c, R.color.text_primary))
        setBackgroundResource(R.drawable.input_bg)
        setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        setSelection(text.length)
    }
}

package app.miboxremapper

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.miboxremapper.Ui.BtnStyle
import app.miboxremapper.Ui.ChipKind
import app.miboxremapper.Ui.Weight

class MainActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var scroll: ScrollView
    private lateinit var statusIcon: ImageView
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var toggle: Button
    private lateinit var addButton: Button
    private lateinit var cardsBox: LinearLayout
    private var renderedIds: List<String> = emptyList()
    private val rows = HashMap<String, Row>()
    private val cards = HashMap<String, View>()

    private class Row(
        val title: TextView, val thumbHolder: FrameLayout, val name: TextView, val pkg: TextView,
        val restore: Button, val chipHolder: FrameLayout, val code: TextView
    ) {
        /** Assinatura do que está desenhado: chips e banners só são refeitos quando ela muda. */
        var sig = ""
    }

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        buildUi()
        if (Prefs.enabled(this)) RemapService.start(this)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        ui.postDelayed(tick, 1000)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        super.onPause()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun noClip(v: ViewGroup) { v.clipChildren = false; v.clipToPadding = false }

    private fun buildUi() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(28), dp(48), dp(24))
            noClip(this)
        }

        content.addView(Ui.text(this, "Remapeamento de botões", 32f, R.color.text_primary, Weight.BOLD))

        // Status: ícone + texto (forma e texto mudam, não só a cor)
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusIcon = ImageView(this)
        statusRow.addView(statusIcon, LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(8) })
        statusText = Ui.text(this, "", 18f, R.color.text_secondary, Weight.MEDIUM)
        statusRow.addView(statusText)
        content.addView(statusRow, LinearLayout.LayoutParams(-1, dp(24)).apply { topMargin = dp(4) })

        // Botão grande de alternar (h 56dp, largura total)
        toggle = Ui.button(this, "", BtnStyle.PRIMARY, heightDp = 56, textSp = 20f, padHDp = 24, bold = true) { toggleEnabled() }
        val toggleWrap = FrameLayout(this).apply { setPadding(dp(4), dp(4), dp(4), dp(4)); noClip(this) }
        toggleWrap.addView(toggle, FrameLayout.LayoutParams(-1, dp(56)))
        content.addView(toggleWrap, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        cardsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            noClip(this)
        }
        content.addView(cardsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        addButton = Ui.button(this, "Adicionar botão", BtnStyle.SECONDARY, icon = R.drawable.ic_add) { addNewButton() }
        val addWrap = FrameLayout(this).apply { setPadding(dp(4), dp(4), dp(4), dp(4)); noClip(this) }
        addWrap.addView(addButton, FrameLayout.LayoutParams(-2, dp(40)))
        content.addView(addWrap)

        // Orientação sobre permissões
        content.addView(Ui.text(
            this,
            "Primeira vez: a TV mostra “Permitir depuração USB?”. Marque “Sempre permitir” e confirme " +
                "(requer Depuração USB ativa nas Opções do desenvolvedor).\n" +
                "O firmware abre o app original por um instante; o Remapper o fecha e abre o seu em seguida.",
            14f, R.color.text_secondary
        ).apply { setLineSpacing(0f, 1.25f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        logText = Ui.text(this, "", 11f, R.color.text_disabled).apply { typeface = android.graphics.Typeface.MONOSPACE }
        content.addView(logText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        content.addView(Ui.footer(this), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        scroll = ScrollView(this).apply {
            isFillViewport = true
            noClip(this)
            addView(content)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Ui.color(this@MainActivity, R.color.surface_bg))
            noClip(this)
            addView(scroll)
        })

        // Cartão que contém o foco ganha fundo e borda de destaque (state_activated).
        scroll.viewTreeObserver.addOnGlobalFocusChangeListener { _, focus ->
            for ((_, card) in cards) card.isActivated = focus != null && isInside(focus, card)
        }
        toggle.requestFocus()
    }

    private fun isInside(v: View, ancestor: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p === ancestor) return true
            p = p.parent as? View
        }
        return false
    }

    private fun addNewButton() {
        val all = Buttons.all(this)
        if (all.size >= Defaults.MAX_BUTTONS) {
            Ui.dialog(this, "Limite de botões", "Você pode ter até ${Defaults.MAX_BUTTONS} botões.", positive = "OK", onPositive = {}, negative = "Fechar")
            return
        }
        val id = "b" + System.currentTimeMillis()
        Buttons.add(this, ButtonConfig(id, Defaults.NEW_BUTTON_NAME, false, "", "", "", null))
        startActivity(Intent(this, LearnActivity::class.java).putExtra("button", id).putExtra("new", true))
    }

    private fun rebuildCards(list: List<ButtonConfig>) {
        cardsBox.removeAllViews()
        rows.clear()
        cards.clear()
        for (b in list) cardsBox.addView(buildCard(b), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        renderedIds = list.map { it.id }
    }

    private fun buildCard(b: ButtonConfig): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            noClip(this)
        }

        // Linha 1 (h 54dp): banner, textos, chip + código
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val thumbHolder = FrameLayout(this)
        top.addView(thumbHolder, LinearLayout.LayoutParams(dp(96), dp(54)).apply { rightMargin = dp(16) })

        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // Alturas de linha da especificação (16 + 22 + 16 = 54dp, igual ao banner).
        val title = Ui.text(this, "", 14f, R.color.accent, Weight.BOLD, 0.12f, lineHeightDp = 16)
        val name = Ui.text(this, "", 20f, R.color.text_primary, Weight.MEDIUM, lineHeightDp = 22)
        val pkg = Ui.text(this, "", 14f, R.color.text_secondary, lineHeightDp = 16)
        info.addView(title); info.addView(name); info.addView(pkg)
        top.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        val chipHolder = FrameLayout(this)
        val code = Ui.text(this, "", 14f, R.color.text_secondary)
        right.addView(chipHolder)
        right.addView(code, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        top.addView(right)
        card.addView(top, LinearLayout.LayoutParams(-1, dp(54)))

        // Linha 2 (h 40dp): ações
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            noClip(this)
        }
        fun add(btn: Button, last: Boolean = false) {
            actions.addView(btn, LinearLayout.LayoutParams(-2, dp(40)).apply { if (!last) rightMargin = dp(12) })
        }
        add(Ui.button(this, "Escolher app") {
            startActivity(Intent(this, PickerActivity::class.java).putExtra("button", b.id))
        })
        val restore = Ui.button(this, "Restaurar original") {
            Buttons.update(this, b.id) { it.copy(target = null) }
            refresh()
        }
        add(restore)
        add(Ui.button(this, "Aprender tecla") {
            startActivity(Intent(this, LearnActivity::class.java).putExtra("button", b.id))
        }, last = b.builtin)
        // Botões criados pelo usuário podem ser renomeados e removidos.
        if (!b.builtin) {
            add(Ui.button(this, "Renomear") { renameDialog(b.id) })
            add(Ui.button(this, "Remover") { removeDialog(b.id) }, last = true)
        }
        card.addView(actions, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(12) })

        rows[b.id] = Row(title, thumbHolder, name, pkg, restore, chipHolder, code)
        cards[b.id] = card
        return card
    }

    private fun renameDialog(id: String) {
        val current = Buttons.get(this, id) ?: return
        val input = Ui.input(this, current.name)
        Ui.dialog(this, "Nome do botão", null, body = input, positive = "Salvar", focusBody = true, onPositive = {
            val n = input.text.toString().trim()
            if (n.isNotEmpty()) Buttons.update(this, id) { it.copy(name = n.take(24)) }
            refresh()
        })
    }

    private fun removeDialog(id: String) {
        val b = Buttons.get(this, id) ?: return
        Ui.dialog(this, "Remover botão", "Remover o botão “${b.name}”? Ele volta ao comportamento de fábrica.", positive = "Remover", onPositive = {
            Buttons.remove(this, id)
            refresh()
            toggle.requestFocus()
        })
    }

    private fun toggleEnabled() {
        val now = !Prefs.enabled(this)
        Prefs.setEnabled(this, now)
        if (now) RemapService.start(this) else RemapService.stop(this)
        RemapState.status = if (now) Status.CONNECTING else Status.DISABLED
        refresh()
    }

    private fun refresh() {
        val enabled = Prefs.enabled(this)
        val st = RemapState.status

        // Status (ícone com forma própria + texto semântico)
        when {
            !enabled || st == Status.DISABLED -> setStatus(null, "Desativado", R.color.text_secondary)
            st == Status.ACTIVE -> setStatus(R.drawable.ic_status_ok, "Ativo", R.color.ok)
            st == Status.CONNECTING -> setStatus(R.drawable.ic_status_connecting, "Conectando ao serviço…", R.color.warn)
            st == Status.ERROR -> setStatus(R.drawable.ic_status_error, "Erro: serviço indisponível", R.color.error)
            else -> setStatus(null, st.text, R.color.text_secondary)
        }

        // Botão grande: ATIVADO = primário; DESATIVADO/erro = secundário; conectando = primário desabilitado
        val connecting = enabled && st == Status.CONNECTING
        toggle.text = when {
            connecting -> "Remapeamento: conectando…"
            enabled -> "Remapeamento: ATIVADO"
            else -> "Remapeamento: DESATIVADO"
        }
        Ui.restyle(toggle, if (enabled && st == Status.ACTIVE || connecting) BtnStyle.PRIMARY else BtnStyle.SECONDARY)
        Ui.setEnabledFocusable(toggle, !connecting)

        val list = Buttons.all(this)
        if (list.map { it.id } != renderedIds) rebuildCards(list)
        val canAdd = list.size < Defaults.MAX_BUTTONS
        Ui.setEnabledFocusable(addButton, canAdd)

        for (b in list) {
            val row = rows[b.id] ?: continue
            row.title.text = b.name.uppercase()

            val isDefault = b.builtin && b.code == Defaults.BUILTINS.first { it.id == b.id }.code && b.device.isEmpty()
            val pkg = b.target ?: b.originalPkg.ifEmpty { null }
            val sig = "${b.learned}|$isDefault|${b.code}|$pkg"
            if (row.sig != sig) {
                row.sig = sig
                // Chip da tecla + código
                row.chipHolder.removeAllViews()
                row.chipHolder.addView(
                    when {
                        !b.learned -> Ui.chip(this, "sem tecla", ChipKind.DEFAULT)
                        isDefault -> Ui.chip(this, "padrão", ChipKind.DEFAULT)
                        else -> Ui.chip(this, "aprendida", ChipKind.LEARNED)
                    }
                )
                row.code.text = if (b.learned) "código ${b.code}" else "defina a tecla"

                // App atual: o escolhido ou o de fábrica
                if (pkg == null) {
                    row.name.text = "Sem app de fábrica"
                    row.pkg.text = ""
                } else {
                    row.name.text = labelOf(pkg)
                    row.pkg.text = pkg
                }
                val (art, isBanner) = artOf(pkg)
                row.thumbHolder.removeAllViews()
                row.thumbHolder.addView(Ui.thumb(this, art, isBanner, row.name.text.toString()), FrameLayout.LayoutParams(-1, -1))
            }

            Ui.setEnabledFocusable(row.restore, b.target != null)
        }
        logText.text = RemapState.recent().joinToString("\n")
    }

    private fun setStatus(icon: Int?, text: String, colorRes: Int) {
        if (icon == null) statusIcon.visibility = View.GONE else {
            statusIcon.visibility = View.VISIBLE
            statusIcon.setImageResource(icon)
        }
        statusText.text = text
        statusText.setTextColor(Ui.color(this, colorRes))
    }

    private fun labelOf(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        "$pkg (não instalado)"
    }

    /** Banner do app se existir; senão o ícone; senão null (mostra a inicial). */
    private fun artOf(pkg: String?): Pair<Drawable?, Boolean> {
        if (pkg == null) return null to false
        return try {
            val banner = packageManager.getApplicationBanner(pkg)
            if (banner != null) banner to true else packageManager.getApplicationIcon(pkg) to false
        } catch (_: Exception) {
            null to false
        }
    }
}

package app.miboxremapper

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.miboxremapper.Ui.BtnStyle
import app.miboxremapper.Ui.Weight

/**
 * Aprende o código da tecla de um botão: o motor grava a próxima tecla pressionada
 * (exceto navegação) como o código do botão e descobre qual app o firmware abre por padrão.
 * Serve para controles diferentes do MM0098 e para botões extras (Disney+, Globoplay…).
 */
class LearnActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var buttonId: String
    private var isNew = false

    private lateinit var waitLabel: TextView
    private lateinit var countdown: TextView
    private lateinit var bar: ProgressBar
    private lateinit var waitGroup: LinearLayout
    private lateinit var msgBox: LinearLayout
    private lateinit var msgIcon: ImageView
    private lateinit var msgText: TextView

    private var startedAt = 0L
    private var finished = false
    private var clashMsg: String? = null
    private var clashUntil = 0L

    private val tick = object : Runnable {
        override fun run() {
            update()
            if (!finished) ui.postDelayed(this, 250)
        }
    }

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun cfg() = Buttons.get(this, buttonId)

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        buttonId = intent.getStringExtra("button") ?: run { finish(); return }
        isNew = intent.getBooleanExtra("new", false)
        val b = cfg() ?: run { finish(); return }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.panel_bg)
            setPadding(dp(40), dp(40), dp(40), dp(40))
            clipChildren = false
            clipToPadding = false
        }
        panel.addView(Ui.text(this, if (isNew) "Adicionar botão" else "Aprender tecla", 32f, R.color.text_primary, Weight.BOLD))

        // Instrução com o nome do botão em destaque
        val instruction = SpannableStringBuilder().apply {
            if (isNew) {
                append("Pressione no controle o botão que você quer remapear. O app de fábrica dele (se houver) abre por um instante: é assim que o Remapper o identifica.")
            } else {
                append("Pressione no controle o botão que deve abrir o app de ")
                val start = length
                append(b.name.uppercase())
                setSpan(ForegroundColorSpan(Ui.color(this@LearnActivity, R.color.accent)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(".")
            }
        }
        panel.addView(Ui.text(this, "", 18f, R.color.text_secondary).apply {
            text = instruction
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.25f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })

        // Área de estado: aguardando (contagem + barra) ou mensagem (sucesso/erro)
        val stateArea = FrameLayout(this)
        waitGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        waitLabel = Ui.text(this, "Aguardando o botão…", 20f, R.color.text_secondary).apply { gravity = Gravity.CENTER }
        countdown = Ui.text(this, "", 56f, R.color.accent, Weight.BOLD).apply {
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
        }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressDrawable = getDrawable(R.drawable.progress_bar)
            isIndeterminate = false
        }
        waitGroup.addView(waitLabel)
        waitGroup.addView(countdown, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
        waitGroup.addView(bar, LinearLayout.LayoutParams(dp(360), dp(6)).apply { topMargin = dp(12) })
        stateArea.addView(waitGroup, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))

        msgBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(56)
            setPadding(dp(24), dp(12), dp(24), dp(12))
            visibility = View.GONE
        }
        msgIcon = ImageView(this)
        msgText = Ui.text(this, "", 20f, R.color.ok, Weight.MEDIUM).apply { gravity = Gravity.CENTER_VERTICAL }
        msgBox.addView(msgIcon, LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(16) })
        msgBox.addView(msgText, LinearLayout.LayoutParams(0, -2, 1f))
        stateArea.addView(msgBox, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        panel.addView(stateArea, LinearLayout.LayoutParams(-1, dp(112)).apply { topMargin = dp(24) })

        // Ações
        val cancel = Ui.button(this, "Cancelar", BtnStyle.SECONDARY, heightDp = 48, textSp = 18f, padHDp = 28) {
            endLearning(); discardIfNew(); finish()
        }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            clipChildren = false
            clipToPadding = false
        }
        row.addView(cancel, LinearLayout.LayoutParams(-2, dp(48)).apply { rightMargin = dp(16) })
        // Só os botões embutidos têm tecla padrão.
        if (b.builtin) {
            row.addView(Ui.button(this, "Usar tecla padrão", BtnStyle.SECONDARY, heightDp = 48, textSp = 18f, padHDp = 28) {
                endLearning()
                val d = Defaults.BUILTINS.first { it.id == buttonId }
                Buttons.update(this, buttonId) { it.copy(code = d.code, device = "") }
                finish()
            }, LinearLayout.LayoutParams(-2, dp(48)))
        }
        panel.addView(row, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24) })

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Ui.color(this@LearnActivity, R.color.surface_bg))
            clipChildren = false
            addView(panel, FrameLayout.LayoutParams(dp(560), -2, Gravity.CENTER))
        })
        cancel.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        startedAt = System.currentTimeMillis()
        if (RemapState.status.ok) {
            RemapState.learnResult = null
            RemapState.learnStart = startedAt
            RemapState.learnFor = buttonId
        }
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        endLearning()
        super.onPause()
    }

    override fun onDestroy() {
        discardIfNew()
        super.onDestroy()
    }

    private fun endLearning() {
        if (RemapState.learnFor == buttonId) RemapState.learnFor = null
    }

    /** Botão novo sem tecla aprendida (cancelado ou expirado) não deve ficar na lista. */
    private fun discardIfNew() {
        if (isNew && cfg()?.learned == false) Buttons.remove(this, buttonId)
    }

    private fun showMessage(ok: Boolean, message: String) {
        waitGroup.visibility = View.GONE
        msgBox.visibility = View.VISIBLE
        msgBox.setBackgroundResource(if (ok) R.drawable.msg_ok_bg else R.drawable.msg_error_bg)
        msgIcon.setImageResource(if (ok) R.drawable.ic_status_ok else R.drawable.ic_status_error)
        msgText.setTextColor(Ui.color(this, if (ok) R.color.ok else R.color.error))
        msgText.text = message
    }

    private fun showWaiting() {
        msgBox.visibility = View.GONE
        waitGroup.visibility = View.VISIBLE
    }

    private fun update() {
        val now = System.currentTimeMillis()
        val result = RemapState.learnResult
        val elapsedMs = now - startedAt

        // Prefixo "!" = tecla recusada (já em uso): mostra o aviso um instante e continua aguardando.
        if (result != null && result.startsWith("!")) {
            clashMsg = result.drop(1)
            clashUntil = now + 2500
            RemapState.learnResult = null
        }

        when {
            result != null && !result.startsWith("!") -> {
                finished = true
                showMessage(true, "Tecla aprendida: código ${cfg()?.code ?: ""}")
                ui.postDelayed({ RemapState.learnResult = null; finish() }, 2200)
            }
            clashMsg != null && now < clashUntil -> showMessage(false, clashMsg!!)
            !RemapState.status.ok -> {
                showWaiting()
                waitLabel.text = "O remapeamento precisa estar ativo e conectado (${RemapState.status.text})."
                countdown.visibility = View.GONE
                bar.visibility = View.GONE
            }
            elapsedMs >= TIMEOUT_S * 1000L -> {
                finished = true
                endLearning()
                showMessage(false, "Tempo esgotado. Nenhum botão foi detectado.")
            }
            else -> {
                showWaiting()
                waitLabel.text = "Aguardando o botão…"
                countdown.visibility = View.VISIBLE
                bar.visibility = View.VISIBLE
                val remainingMs = TIMEOUT_S * 1000L - elapsedMs
                countdown.text = "${(remainingMs + 999) / 1000}s"
                bar.progress = (remainingMs * 1000 / (TIMEOUT_S * 1000L)).toInt()
            }
        }
    }

    companion object {
        private const val TIMEOUT_S = 30
    }
}

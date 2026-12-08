package app.miboxremapper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Um botão físico remapeável do controle.
 *
 * @param code Código da tecla: MSC_SCAN em hex (ou nome KEY_xxx se o dispositivo não envia scancode).
 *             Vazio = ainda não aprendido (o botão não é reconhecido).
 * @param device Nome do dispositivo de entrada onde a tecla foi aprendida ("" = qualquer um).
 * @param originalPkg App que o firmware abre ao apertar o botão (será encerrado após abrir o escolhido).
 *                    Vazio = o botão não abre nada por padrão.
 * @param target App escolhido pelo usuário, ou null = comportamento original do firmware.
 */
data class ButtonConfig(
    val id: String,
    val name: String,
    val builtin: Boolean,
    val code: String,
    val device: String,
    val originalPkg: String,
    val target: String?
) {
    val learned get() = code.isNotEmpty()
}

object Defaults {
    /**
     * Netflix e Prime: scancodes medidos com `getevent` no controle MINIMEN MM0098 ("Xiaomi RC").
     * O firmware os transforma em keycode 1001 e 191 e os consome no PhoneWindowManager.
     */
    val BUILTINS = listOf(
        ButtonConfig("netflix", "Netflix", true, "000c01b8", "", "com.netflix.ninja", null),
        ButtonConfig("prime", "Prime Video", true, "000c006c", "", "com.amazon.amazonvideo.livingroom", null)
    )

    const val NEW_BUTTON_NAME = "Novo botão"
    const val MAX_BUTTONS = 8
}

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("remap", Context.MODE_PRIVATE)

    fun enabled(c: Context) = sp(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("enabled", v).apply()
}

/** Lista de botões persistida em JSON, com cache em memória (lida a cada tecla pelo motor). */
object Buttons {
    private const val KEY = "buttons_v2"
    @Volatile private var cache: List<ButtonConfig>? = null

    private fun sp(c: Context) = c.getSharedPreferences("remap", Context.MODE_PRIVATE)

    @Synchronized fun all(c: Context): List<ButtonConfig> {
        cache?.let { return it }
        val list = read(c)
        cache = list
        return list
    }

    fun get(c: Context, id: String): ButtonConfig? = all(c).firstOrNull { it.id == id }

    @Synchronized fun update(c: Context, id: String, f: (ButtonConfig) -> ButtonConfig) {
        write(c, all(c).map { if (it.id == id) f(it) else it })
    }

    @Synchronized fun add(c: Context, b: ButtonConfig) = write(c, all(c) + b)

    @Synchronized fun remove(c: Context, id: String) = write(c, all(c).filter { it.id != id || it.builtin })

    @Synchronized private fun write(c: Context, list: List<ButtonConfig>) {
        val arr = JSONArray()
        for (b in list) {
            arr.put(JSONObject().apply {
                put("id", b.id); put("name", b.name); put("builtin", b.builtin)
                put("code", b.code); put("device", b.device)
                put("original", b.originalPkg)
                if (b.target != null) put("target", b.target)
            })
        }
        sp(c).edit().putString(KEY, arr.toString()).apply()
        cache = list
    }

    private fun read(c: Context): List<ButtonConfig> {
        val json = sp(c).getString(KEY, null)
        if (json == null) return migrate(c)
        val arr = JSONArray(json)
        val list = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ButtonConfig(
                id = o.getString("id"), name = o.getString("name"), builtin = o.optBoolean("builtin"),
                code = o.optString("code"), device = o.optString("device"),
                originalPkg = o.optString("original"),
                target = if (o.has("target")) o.getString("target") else null
            )
        }
        // Garante que os botões embutidos existam (ex.: versões futuras que adicionem novos).
        val missing = Defaults.BUILTINS.filter { d -> list.none { it.id == d.id } }
        return if (missing.isEmpty()) list else missing + list
    }

    /** Versão 0.2.0 guardava target_/code_/dev_ por botão (NETFLIX/PRIME). Preserva as escolhas. */
    private fun migrate(c: Context): List<ButtonConfig> {
        val p = sp(c)
        val list = Defaults.BUILTINS.map { d ->
            val old = d.id.uppercase()
            d.copy(
                target = p.getString("target_$old", null),
                code = p.getString("code_$old", null) ?: d.code,
                device = p.getString("dev_$old", "") ?: ""
            )
        }
        write(c, list)
        return list
    }
}

enum class Status(val text: String, val ok: Boolean) {
    STOPPED("Parado", false),
    CONNECTING("Conectando ao ADB local… aceite a autorização na tela se aparecer", false),
    ACTIVE("Ativo: ouvindo os botões", true),
    DISABLED("Desativado", false),
    ERROR("Erro", false)
}

/** Estado compartilhado entre o serviço (escreve) e as telas (leem). */
object RemapState {
    @Volatile var status: Status = Status.STOPPED
    @Volatile var detail: String = ""

    // Modo "aprender tecla": a tela define learnFor (id do botão); o motor grava a próxima tecla e limpa.
    @Volatile var learnFor: String? = null
    @Volatile var learnStart: Long = 0
    @Volatile var learnResult: String? = null

    private val events = ArrayDeque<String>()

    @Synchronized fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        events.addLast("$t  $msg")
        while (events.size > 6) events.removeFirst()
    }

    @Synchronized fun recent(): List<String> = events.toList()
}

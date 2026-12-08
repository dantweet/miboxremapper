package app.miboxremapper

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Conecta ao adbd local como usuário `shell` (que pode ler /dev/input e usar `am`),
 * escuta TODOS os dispositivos de entrada e, ao reconhecer a tecla configurada para
 * Netflix/Prime, abre o app escolhido e encerra o app original que o firmware já abriu.
 *
 * Por que assim: o firmware consome essas teclas em interceptKeyBeforeQueueing,
 * antes de qualquer app ou AccessibilityService, então a tecla não pode ser bloqueada.
 */
class RemapEngine(private val ctx: Context) {

    @Volatile private var running = true
    private val worker = Executors.newSingleThreadExecutor()
    private var dadb: Dadb? = null
    private val lastFire = HashMap<String, Long>()

    fun stop() {
        running = false
        try { dadb?.close() } catch (_: Exception) {}
        worker.shutdownNow()
    }

    fun runLoop() {
        var backoff = 2000L
        while (running) {
            try {
                RemapState.status = Status.CONNECTING
                connectAndListen()
                backoff = 2000L
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                if (!running) return
                RemapState.status = Status.ERROR
                RemapState.detail = e.message ?: e.javaClass.simpleName
                RemapState.log("Falha: ${RemapState.detail}")
                try { dadb?.close() } catch (_: Exception) {}
                dadb = null
                Thread.sleep(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }

    private fun keyPair(): AdbKeyPair {
        val priv = File(ctx.filesDir, "adbkey")
        val pub = File(ctx.filesDir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    private fun connectAndListen() {
        val d = Dadb.create("127.0.0.1", 5555, keyPair())
        dadb = d
        // Primeiro comando: força a autenticação (a TV mostra o diálogo na primeira vez).
        val who = d.shell("id -un").output.trim()
        RemapState.log("ADB conectado como $who")

        while (running) {
            listen(d)
            if (running) {
                RemapState.log("Entrada mudou; reiniciando a escuta")
                Thread.sleep(500)
            }
        }
    }

    /** Mapa /dev/input/eventN -> nome do dispositivo (ex.: "Xiaomi RC"). */
    private fun readNames(d: Dadb): Map<String, String> {
        val names = HashMap<String, String>()
        var cur: String? = null
        for (raw in d.shell("getevent -i").allOutput.lines()) {
            val line = raw.trim()
            if (line.startsWith("add device")) cur = line.substringAfterLast(' ')
            else if (line.startsWith("name:") && cur != null) names[cur] = line.substringAfter('"').substringBeforeLast('"')
        }
        return names
    }

    /**
     * Usa o serviço "shell:" (com pty) para o getevent sair linha a linha; em pipe simples ele só
     * descarrega a saída ao terminar. Sem caminho, o getevent lê todos os dispositivos e prefixa
     * cada linha com "/dev/input/eventN:". Um vigia reinicia a escuta se os nós de entrada mudarem
     * (o controle por Bluetooth recria o nó ao reconectar).
     */
    private fun listen(d: Dadb) {
        var names = readNames(d)
        val snapshot = d.shell("ls /dev/input").allOutput
        RemapState.status = Status.ACTIVE
        RemapState.detail = names.values.joinToString(", ")
        RemapState.log("Ouvindo ${names.size} dispositivos de entrada")

        val stream = d.open("shell:getevent -l")
        val changed = AtomicBoolean(false)
        val watchdog = Executors.newSingleThreadScheduledExecutor()
        watchdog.scheduleWithFixedDelay({
            try {
                if (d.shell("ls /dev/input").allOutput != snapshot) {
                    changed.set(true)
                    stream.close()
                }
            } catch (_: Exception) {}
        }, 5, 5, TimeUnit.SECONDS)

        val scanByPath = HashMap<String, String>()
        try {
            val src = stream.source
            while (running) {
                val line = src.readUtf8Line() ?: return
                // Formato: "/dev/input/event2: EV_KEY       KEY_VIDEO            DOWN"
                val t = line.trim().split(Regex("\\s+"))
                if (t.size < 4 || !t[0].endsWith(":")) continue
                val path = t[0].dropLast(1)
                when (t[1]) {
                    "EV_MSC" -> if (t[2] == "MSC_SCAN") scanByPath[path] = t[3].lowercase()
                    "EV_KEY" -> {
                        val scan = scanByPath.remove(path)
                        if (t[3] == "DOWN") {
                            if (!names.containsKey(path)) names = readNames(d)
                            onKey(d, names[path] ?: "", scan, t[2])
                        }
                    }
                }
            }
        } catch (e: IOException) {
            if (!changed.get() && running) throw e
        } finally {
            watchdog.shutdownNow()
            try { stream.close() } catch (_: Exception) {}
        }
    }

    private val ignoredForLearning = setOf(
        "KEY_UP", "KEY_DOWN", "KEY_LEFT", "KEY_RIGHT", "KEY_ENTER", "KEY_KPENTER", "KEY_SELECT", "KEY_OK",
        "KEY_BACK", "KEY_HOME", "KEY_HOMEPAGE", "KEY_ESC", "KEY_MENU", "KEY_POWER",
        "KEY_VOLUMEUP", "KEY_VOLUMEDOWN", "KEY_MUTE"
    )

    private fun matches(b: ButtonConfig, device: String, scan: String?, key: String): Boolean {
        if (!b.learned) return false
        val codeMatches = scan == b.code || key.equals(b.code, ignoreCase = true)
        return codeMatches && (b.device.isEmpty() || b.device == device)
    }

    private fun onKey(d: Dadb, device: String, scan: String?, key: String) {
        val learnId = RemapState.learnFor
        if (learnId != null) {
            // Ignora o clique que abriu a tela e as teclas de navegação.
            if (System.currentTimeMillis() - RemapState.learnStart < 600) return
            if (key in ignoredForLearning) return
            val code = scan ?: key
            val all = Buttons.all(ctx)
            val clash = all.firstOrNull { it.id != learnId && matches(it, device, scan, key) }
            if (clash != null) {
                RemapState.learnResult = "!Essa tecla já pertence ao botão \"${clash.name}\". Aperte outra."
                return
            }
            Buttons.update(ctx, learnId) { it.copy(code = code.lowercase(), device = device) }
            RemapState.learnResult = "Tecla aprendida: $code ($key" + (if (device.isNotEmpty()) " · $device" else "") + ")"
            RemapState.learnFor = null
            RemapState.log("Aprendeu ${Buttons.get(ctx, learnId)?.name}: $code em ${device.ifEmpty { "?" }}")
            worker.execute { discoverOriginal(d, learnId) }
            return
        }
        for (b in Buttons.all(ctx)) {
            if (matches(b, device, scan, key)) {
                onButton(b)
                return
            }
        }
    }

    /**
     * Logo depois de aprender uma tecla, descobre qual app o firmware abriu: o primeiro app
     * em primeiro plano que não seja o Remapper. Esse é o "app original" a ser encerrado depois.
     * Se nada abrir em ~4 s, o botão não tem ação de fábrica e o remapeamento funciona sem o force-stop.
     */
    private fun discoverOriginal(d: Dadb, id: String) {
        try {
            for (i in 1..8) {
                Thread.sleep(500)
                val top = d.shell("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity'").output
                val pkg = Regex("u0 ([A-Za-z0-9._]+)/").find(top)?.groupValues?.get(1) ?: continue
                if (pkg == ctx.packageName) continue
                val pm = ctx.packageManager
                val label = try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
                Buttons.update(ctx, id) {
                    it.copy(originalPkg = pkg, name = if (it.name == Defaults.NEW_BUTTON_NAME) label else it.name)
                }
                RemapState.log("App original de fábrica: $pkg")
                d.shell("am force-stop $pkg")
                // Traz o Remapper de volta para mostrar o resultado.
                d.shell("am start -n ${ctx.packageName}/.MainActivity")
                return
            }
            RemapState.log("O botão não abriu nenhum app de fábrica")
        } catch (e: Exception) {
            RemapState.log("Descoberta do app original falhou: ${e.message}")
        }
    }

    private fun onButton(b: ButtonConfig) {
        RemapState.log("Botão ${b.name}")
        if (!Prefs.enabled(ctx)) return
        val target = b.target ?: return
        if (!target.matches(Regex("[A-Za-z0-9._]+"))) return
        if (target == b.originalPkg) return

        val now = System.currentTimeMillis()
        if (now - (lastFire[b.id] ?: 0L) < 1500) return
        lastFire[b.id] = now

        worker.execute { redirect(b, target) }
    }

    private fun launchComponent(pkg: String): String? {
        val pm = ctx.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        return intent?.component?.flattenToShortString()
    }

    private fun redirect(b: ButtonConfig, target: String) {
        val d = dadb ?: return
        val comp = launchComponent(target)
        if (comp == null) {
            RemapState.log("${b.name}: $target não está instalado")
            return
        }
        val orig = b.originalPkg
        try {
            // Abre primeiro e limpa depois, para a tela não ficar no app original.
            d.shell("am start -a android.intent.action.MAIN -n $comp")
            if (orig.isEmpty()) {
                RemapState.log("${b.name} → $target")
                return
            }
            d.shell("am force-stop $orig")
            RemapState.log("${b.name} → $target")
            // O firmware às vezes chega atrasado: confere e reabre o nosso app.
            for (wait in longArrayOf(900, 1200, 1500)) {
                Thread.sleep(wait)
                val top = d.shell("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity'").output
                if (top.contains(" $orig/")) {
                    RemapState.log("$orig voltou; reabrindo $target")
                    d.shell("am force-stop $orig")
                    d.shell("am start -a android.intent.action.MAIN -n $comp")
                }
            }
        } catch (e: Exception) {
            RemapState.log("Erro ao abrir $target: ${e.message}")
        }
    }
}

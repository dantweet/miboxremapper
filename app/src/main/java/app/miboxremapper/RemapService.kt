package app.miboxremapper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/** Serviço em primeiro plano: mantém o motor rodando sem o app aberto. */
class RemapService : Service() {

    private var engine: RemapEngine? = null
    private var thread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (!Prefs.enabled(this)) {
            RemapState.status = Status.DISABLED
            stopSelf()
            return START_NOT_STICKY
        }
        if (thread?.isAlive != true) {
            val e = RemapEngine(applicationContext)
            engine = e
            thread = Thread({ e.runLoop() }, "remap-engine").also { it.start() }
        }
        return START_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("remap", "Remapeamento", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, "remap")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Mi Box Remapper")
            .setContentText("Remapeamento dos botões ativo")
            .build()
        startForeground(1, n)
    }

    override fun onDestroy() {
        engine?.stop()
        engine = null
        if (!Prefs.enabled(this)) RemapState.status = Status.DISABLED else RemapState.status = Status.STOPPED
        super.onDestroy()
    }

    companion object {
        fun start(c: Context) {
            c.startForegroundService(Intent(c, RemapService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, RemapService::class.java))
        }
    }
}

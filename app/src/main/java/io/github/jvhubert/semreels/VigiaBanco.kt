package io.github.jvhubert.semreels

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Só existe enquanto o Sem Reels está desligado por causa do banco. Olha uma vez por segundo qual app
 * está na frente e religa quando o banco fecha ([Saida]). O Android exige uma notificação para isso.
 */
class VigiaBanco : Service() {
    private val mao = Handler(Looper.getMainLooper())
    private val passo = Runnable { olhar() }
    private var saida = novaSaida()
    private var lidoAte = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val tipo = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, 1, notificacao(), tipo)
        } catch (_: RuntimeException) {
            // Sem poder vigiar, é melhor religar já do que deixar o bloqueio esquecido.
            encerrar()
            return START_NOT_STICKY
        }
        if (intent?.action == RELIGAR) {
            encerrar()
            return START_NOT_STICKY
        }
        atual = this
        saida = novaSaida()
        lidoAte = System.currentTimeMillis() - 10_000
        mao.removeCallbacks(passo)
        mao.postDelayed(passo, 1000)
        return START_STICKY
    }

    fun olhar() {
        mao.removeCallbacks(passo)
        // Religado à mão pelo botão do painel ou pela Acessibilidade: não há mais o que vigiar.
        if (Servico.ligado(this)) Config.marcarDesligadoPeloBanco(this, false)
        if (!Config.desligadoPeloBanco(this) || !Banco.temAcessoAoUso(this)) {
            encerrar()
            return
        }
        lerEventos()
        if (saida.horaDeReligar(SystemClock.elapsedRealtime())) encerrar() else mao.postDelayed(passo, 1000)
    }

    private fun lerEventos() {
        val agora = System.currentTimeMillis()
        // Relê 3 s, porque o Android pode anotar um evento com um pouco de atraso.
        val eventos = getSystemService(UsageStatsManager::class.java).queryEvents(lidoAte - 3000, agora) ?: return
        lidoAte = agora
        val e = UsageEvents.Event()
        while (eventos.hasNextEvent()) {
            eventos.getNextEvent(e)
            // 1 e 2: tela entrou na frente e saiu da frente (os nomes mudaram no Android 10, os números não).
            when (e.eventType) {
                1 -> saida.entrou(e.packageName, e.className)
                2 -> saida.saiu(e.packageName, e.className)
            }
        }
    }

    private fun encerrar() {
        mao.removeCallbacks(passo)
        Banco.religar(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        mao.removeCallbacks(passo)
        if (atual === this) atual = null
        super.onDestroy()
    }

    private fun novaSaida() = Saida(Banco.PACOTE, Detetive.INSTAGRAM, ESPERA_MS)

    private fun notificacao() = NotificationCompat.Builder(this, CANAL).apply {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Desligado para o banco", NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        setSmallIcon(R.drawable.ic_atalho)
        setContentTitle("Sem Reels desligado para o Nubank")
        setContentText("Volta sozinho quando você sair do banco.")
        setOngoing(true)
        setSilent(true)
        addAction(
            0,
            "Religar agora",
            PendingIntent.getService(
                this@VigiaBanco, 0, intent(this@VigiaBanco).setAction(RELIGAR), PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }.build()

    companion object {
        private const val CANAL = "banco"
        private const val RELIGAR = "religar"
        private const val ESPERA_MS = 30_000L

        @Volatile
        var atual: VigiaBanco? = null
            private set

        fun intent(ctx: Context) = Intent(ctx, VigiaBanco::class.java)
    }
}

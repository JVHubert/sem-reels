package io.github.jvhubert.semreels

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Rede de segurança da [VigiaBanco]: se o Android fechar o app, reiniciar o celular ou atualizar o app
 * com o Sem Reels desligado pelo banco, é aqui que ele volta.
 */
class Retorno : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!Config.desligadoPeloBanco(ctx)) return
        val vigia = VigiaBanco.atual
        if (vigia != null) vigia.olhar() else Banco.religar(ctx)
        if (Config.desligadoPeloBanco(ctx)) agendar(ctx)
    }

    companion object {
        private const val INTERVALO_MS = 10 * 60 * 1000L

        fun agendar(ctx: Context) {
            ctx.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + INTERVALO_MS,
                PendingIntent.getBroadcast(ctx, 0, Intent(ctx, Retorno::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
        }
    }
}

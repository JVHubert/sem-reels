package io.github.jvhubert.semreels

import android.app.AppOpsManager
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat

/**
 * Desliga o Sem Reels enquanto o Nubank está aberto e religa depois. O Nubank recusa abrir com um
 * serviço de Acessibilidade de fora da Play Store ligado. Do Nubank, o app só sabe que ele abriu ou
 * fechou: nada do que aparece na tela dele é lido.
 */
object Banco {
    const val PACOTE = "com.nu.production"

    /** O "Acesso ao uso", que diz qual app está na frente. Sem ele não há como saber que o banco fechou. */
    fun temAcessoAoUso(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val modo = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return modo == AppOpsManager.MODE_ALLOWED
    }

    /** Tem tudo de que precisa para desligar e, principalmente, para religar depois. */
    fun pronto(ctx: Context) = Servico.podeMudarSozinho(ctx) && temAcessoAoUso(ctx)

    /**
     * Desliga o serviço e deixa a [VigiaBanco] cuidando de religar. A vigia começa antes: se o Android
     * não deixar, nada é desligado, para o bloqueio nunca ficar esquecido.
     */
    fun desligar(ctx: Context): Boolean {
        if (!pronto(ctx)) return false
        // Já estava desligado pelo JV: continua assim depois do banco. Pela vigia: ela segue cuidando.
        if (!Servico.ligado(ctx)) return true
        Config.marcarDesligadoPeloBanco(ctx, true)
        try {
            ContextCompat.startForegroundService(ctx, VigiaBanco.intent(ctx))
        } catch (_: RuntimeException) {
            Config.marcarDesligadoPeloBanco(ctx, false)
            return false
        }
        if (!Servico.mudar(ctx, false)) {
            Config.marcarDesligadoPeloBanco(ctx, false)
            return false
        }
        Retorno.agendar(ctx)
        Atalho.atualizar(ctx)
        return true
    }

    /** Religa, se foi o banco que desligou. */
    fun religar(ctx: Context) {
        if (!Config.desligadoPeloBanco(ctx)) return
        if (Servico.mudar(ctx, true)) Config.marcarDesligadoPeloBanco(ctx, false)
        Atalho.atualizar(ctx)
    }
}

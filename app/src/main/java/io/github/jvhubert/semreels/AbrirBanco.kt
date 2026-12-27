package io.github.jvhubert.semreels

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap

/**
 * O que o ícone "Nubank" criado pelo Sem Reels abre: primeiro desliga o serviço, espera ele sair de
 * verdade e só então abre o banco. Tela transparente, some em menos de um segundo.
 */
class AbrirBanco : Activity() {
    private val mao = Handler(Looper.getMainLooper())
    private var limite = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Banco.desligar(this)) {
            // Falta alguma permissão: desliga do jeito que der, e religar fica com o JV.
            if (!Servico.mudar(this, false)) Servico.atual?.disableSelf()
            Toast.makeText(this, "Depois do banco, religue o Sem Reels pelo botão do painel.", Toast.LENGTH_LONG).show()
        }
        limite = SystemClock.uptimeMillis() + 1500
        esperar()
    }

    private fun esperar() {
        if (Servico.atual != null && SystemClock.uptimeMillis() < limite) {
            mao.postDelayed({ esperar() }, 50)
        } else {
            mao.postDelayed({ abrir() }, 150)
        }
    }

    private fun abrir() {
        val i = packageManager.getLaunchIntentForPackage(Banco.PACOTE)
        if (i != null) startActivity(i)
        else Toast.makeText(this, "Não achei o Nubank neste celular.", Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onDestroy() {
        mao.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        /** Pede para pôr o ícone na tela inicial, com o desenho do Nubank instalado. False se não dá. */
        fun criarIcone(ctx: Context): Boolean {
            val atalhos = ctx.getSystemService(ShortcutManager::class.java)
            if (!atalhos.isRequestPinShortcutSupported) return false
            val desenho = try {
                ctx.packageManager.getApplicationIcon(Banco.PACOTE).toBitmap(192, 192)
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                return false
            }
            val atalho = ShortcutInfo.Builder(ctx, "banco")
                .setShortLabel("Nubank")
                .setLongLabel("Nubank, com o Sem Reels desligado")
                .setIcon(Icon.createWithBitmap(desenho))
                .setIntent(Intent(ctx, AbrirBanco::class.java).setAction(Intent.ACTION_VIEW))
                .build()
            return atalhos.requestPinShortcut(atalho, null)
        }
    }
}

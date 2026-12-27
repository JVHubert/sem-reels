package bancofalso

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityManager
import android.widget.TextView

/** Anota se havia serviço de Acessibilidade ligado em cada momento da abertura, como um banco faria. */
private fun conferir(ctx: Context, quando: String) {
    val n = ctx.getSystemService(AccessibilityManager::class.java)
        .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).size
    Log.i("BANCOFALSO", "$quando servicos=$n")
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        conferir(this, "processo")
    }
}

class Tela : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "Banco de teste" })
        conferir(this, "tela")
    }

    override fun onResume() {
        super.onResume()
        val mao = Handler(Looper.getMainLooper())
        for (ms in listOf(0L, 100, 250, 500, 1000, 2000)) mao.postDelayed({ conferir(this, "mais_$ms") }, ms)
    }
}

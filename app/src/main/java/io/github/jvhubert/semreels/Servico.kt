package io.github.jvhubert.semreels

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * O serviço de Acessibilidade. Só recebe eventos do Instagram e do Nubank (res/xml/servico.xml).
 * Do Nubank, usa só o aviso de que abriu, para se desligar ([Banco]).
 * Olha a tela, pergunta ao [Decisor] o que fazer e faz: volta, vai para o Início ou cobre a grade.
 * Enquanto uma gravação do modo detetive está aberta, o bloqueio pausa e o serviço só grava.
 */
class Servico : AccessibilityService() {
    private val mao = Handler(Looper.getMainLooper())
    private lateinit var regras: Regras
    private lateinit var decisor: Decisor
    private lateinit var capa: Capa
    private var pronto = false

    private var ultimaOlhada = 0L
    private val olharAtrasado = Runnable { olhar() }
    private val vigia = Runnable { vigiar() }

    /** Quando o Reel do chat abriu, ou 0 se não há nenhum esperando para tocar. */
    private var esperandoDesde = 0L
    private var mexeu = false

    /** Quando o Instagram avisou que abriu a janela do visualizador, ou 0. */
    private var janelaAbriuEm = 0L
    private val procura = Runnable { procurarVisualizador() }
    private val escuta = Runnable { escutar() }

    private var ultimaFoto = 0L
    private val fotoAtrasada = Runnable { foto("parou") }

    override fun onServiceConnected() {
        super.onServiceConnected()
        regras = Regras.ler(assets.open("regras.json").bufferedReader().use { it.readText() })
        decisor = Decisor(regras)
        capa = Capa(this)
        pronto = true
        atual = this
        Atalho.atualizar(this)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (!pronto) return
        if (e.packageName?.toString() == Banco.PACOTE) {
            // Só a janela abrindo conta. O resto pode chegar com o banco já em segundo plano.
            if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && Config.bancoAutomatico(this)) {
                Banco.desligar(this)
            }
            return
        }
        val g = Detetive.atual
        if (g != null) {
            capa.tirar()
            gravar(e, g)
            return
        }
        if (e.packageName?.toString() != Detetive.INSTAGRAM) return
        if (Config.pausado(this)) {
            capa.tirar()
            return
        }
        val agora = SystemClock.uptimeMillis()

        // Passou para outro Reel dentro do visualizador.
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && e.fromIndex >= 0 &&
            e.source?.viewIdResourceName == PREFIXO_ID + regras.paginador
        ) {
            executar(decisor.paginaDoVisualizador(e.fromIndex, agora))
        }

        // Mudança de janela e toque: olha na hora. O resto (vídeo tocando, rolagem) no máximo a cada 250 ms.
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && esperandoDesde > 0 && agora - esperandoDesde > 400) {
            mexeu = true
        }
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            e.className?.toString()?.endsWith(JANELA_DO_VISUALIZADOR) == true
        ) {
            janelaAbriuEm = agora
            mao.removeCallbacks(procura)
            mao.postDelayed(procura, 120)
        }

        val urgente = e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            e.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        if (urgente || agora - ultimaOlhada > 250) olhar()
        mao.removeCallbacks(olharAtrasado)
        mao.postDelayed(olharAtrasado, 200)
    }

    private fun olhar() {
        if (!pronto || Detetive.atual != null || Config.pausado(this)) return
        ultimaOlhada = SystemClock.uptimeMillis()
        val tela = montarTela()
        if (tela == null) {
            capa.tirar()
            return
        }
        val r = decisor.olhar(tela, ultimaOlhada)
        val c = r.capa?.let { it.copy(base = minOf(it.base, limiteDeBaixo())) }
        if (c != null && c.base - c.topo > 0) {
            capa.mostrar(c)
            mao.removeCallbacks(vigia)
            mao.postDelayed(vigia, 700)
        } else {
            capa.tirar()
        }
        executar(r.acao)
        if (decisor.esperandoSom()) {
            if (esperandoDesde == 0L) {
                // Conta desde que a janela abriu, não desde que ela foi vista.
                esperandoDesde = if (ultimaOlhada - janelaAbriuEm < PROCURA_MS) janelaAbriuEm else ultimaOlhada
                mexeu = false
                Log.i(TAG, "reel do chat visto em ${ultimaOlhada - esperandoDesde} ms")
                mao.removeCallbacks(escuta)
                mao.postDelayed(escuta, 50)
            }
        } else {
            esperandoDesde = 0L
        }
    }

    // ---- Reel do chat que abre parado (ver Decisor) ----

    /**
     * Logo que a janela abre, a lista de janelas que o Android entrega ainda é a antiga, e um Reel
     * parado não gera mais avisos. Por isso insiste, com a lista renovada, até o Reel aparecer.
     */
    private fun procurarVisualizador() {
        mao.removeCallbacks(procura)
        if (!pronto || Detetive.atual != null || Config.pausado(this)) return
        if (esperandoDesde > 0 || SystemClock.uptimeMillis() - janelaAbriuEm > PROCURA_MS) return
        if (Build.VERSION.SDK_INT >= 33) clearCache()
        olhar()
        if (esperandoDesde == 0L) mao.postDelayed(procura, 100)
    }

    /** Escuta se o Reel começou a tocar. Se passar do tempo em silêncio, destrava. */
    private fun escutar() {
        mao.removeCallbacks(escuta)
        if (!pronto || esperandoDesde == 0L || Detetive.atual != null || Config.pausado(this)) return
        if (temSom()) {
            decisor.tocou()
            if (!decisor.esperandoSom()) Log.i(TAG, "tocou em ${SystemClock.uptimeMillis() - esperandoDesde} ms")
        }
        if (!decisor.esperandoSom()) {
            esperandoDesde = 0L
            return
        }
        // Se a pessoa já tocou em algo (abriu os comentários, por exemplo), não arrasta por ela.
        if (!mexeu && SystemClock.uptimeMillis() - esperandoDesde >= SILENCIO_MS && visualizadorNaFrente()) {
            val a = decisor.semSom()
            if (a != Acao.NADA) Log.i(TAG, "parado, destravando em ${SystemClock.uptimeMillis() - esperandoDesde} ms")
            executar(a)
        }
        mao.postDelayed(escuta, 100)
    }

    /** Só diz se há mídia tocando no celular; o Android não conta de qual app. */
    private fun temSom() = getSystemService(AudioManager::class.java).activePlaybackConfigurations
        .any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }

    private fun visualizadorNaFrente() = montarTela()?.algumVisivel(regras.visualizador) == true

    private fun destravar() {
        arrastar(paraOProximo = true) { esperarOProximo(SystemClock.uptimeMillis()) }
    }

    /** A volta só vale depois que o próximo Reel entrou. */
    private fun esperarOProximo(desde: Long) {
        val passou = SystemClock.uptimeMillis() - desde
        if (passou >= 120 && decisor.passouParaOutro() || passou >= 1500) {
            retornar()
        } else {
            mao.postDelayed({ esperarOProximo(desde) }, 40)
        }
    }

    private fun retornar() {
        arrastar(paraOProximo = false) {
            mao.postDelayed({ if (pronto) executar(decisor.terminouDeDestravar(SystemClock.uptimeMillis())) }, 900)
        }
    }

    /** Arrasta o dedo no meio da tela. Só com o visualizador na frente, para não mexer em outra coisa. */
    private fun arrastar(paraOProximo: Boolean, depois: () -> Unit) {
        if (!pronto) return
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val (de, ate) = if (paraOProximo) 0.64f to 0.21f else 0.30f to 0.73f
        val caminho = Path().apply {
            moveTo(x, m.heightPixels * de)
            lineTo(x, m.heightPixels * ate)
        }
        val gesto = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(caminho, 0, 110))
            .build()
        val aviso = object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) = depois()
            // Cancelado (a pessoa pôs o dedo na tela): segue, e a conferência do fim decide.
            override fun onCancelled(g: GestureDescription?) = depois()
        }
        if (!visualizadorNaFrente() || !dispatchGesture(gesto, aviso, mao)) {
            executar(decisor.terminouDeDestravar(SystemClock.uptimeMillis()))
        }
    }

    /** Monta a [Tela] com as janelas do Instagram. Null se o Instagram não está na frente. */
    private fun montarTela(): Tela? {
        val apps = try {
            windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        } catch (_: RuntimeException) {
            return null
        }
        val frente = apps.maxByOrNull { it.layer } ?: return null
        if (frente.root?.packageName?.toString() != Detetive.INSTAGRAM) return null

        val raizes = apps.mapNotNull { j -> j.root?.takeIf { it.packageName?.toString() == Detetive.INSTAGRAM } }
        val r = Rect()
        var largura = 0
        var altura = 0
        for (j in apps) {
            j.getBoundsInScreen(r)
            largura = maxOf(largura, r.right)
            altura = maxOf(altura, r.bottom)
        }
        val tela = Tela(largura, altura)
        for (raiz in raizes) {
            for (id in regras.todos) {
                for (n in raiz.findAccessibilityNodeInfosByViewId(PREFIXO_ID + id)) {
                    n.getBoundsInScreen(r)
                    tela.anotar(id, n.isVisibleToUser, n.isSelected, Caixa(r.left, r.top, r.right, r.bottom))
                }
            }
        }
        return tela
    }

    /** Enquanto a capa está na tela: se o Instagram saiu da frente, tira a capa. */
    private fun vigiar() {
        if (!pronto || !capa.visivel) return
        val naFrente = try {
            windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .maxByOrNull { it.layer }?.root?.packageName?.toString() == Detetive.INSTAGRAM
        } catch (_: RuntimeException) {
            false
        }
        if (naFrente) mao.postDelayed(vigia, 700) else capa.tirar()
    }

    /** A capa não desce sobre a barra de navegação do Android. */
    private fun limiteDeBaixo(): Int {
        if (Build.VERSION.SDK_INT < 30) return Int.MAX_VALUE
        return try {
            val m = getSystemService(WindowManager::class.java).currentWindowMetrics
            m.bounds.bottom - m.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } catch (_: RuntimeException) {
            Int.MAX_VALUE
        }
    }

    private fun executar(a: Acao) {
        when (a) {
            Acao.NADA -> return
            Acao.DESTRAVAR -> {
                destravar()
                return
            }
            Acao.RETORNAR -> {
                esperarOProximo(SystemClock.uptimeMillis())
                return
            }
            Acao.VOLTAR -> performGlobalAction(GLOBAL_ACTION_BACK)
            Acao.IR_PARA_INICIO -> {
                val inicio = regras.abaInicio.firstNotNullOfOrNull { id ->
                    rootInActiveWindow?.findAccessibilityNodeInfosByViewId(PREFIXO_ID + id)?.firstOrNull()
                }
                if (inicio?.performAction(AccessibilityNodeInfo.ACTION_CLICK) != true) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            }
        }
        avisar()
    }

    /** "Reels bloqueado", só nas 3 primeiras vezes do dia, para não irritar. */
    private fun avisar() {
        val prefs = getSharedPreferences("avisos", Context.MODE_PRIVATE)
        val hoje = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val vezes = if (prefs.getString("dia", null) == hoje) prefs.getInt("vezes", 0) else 0
        if (vezes >= 3) return
        prefs.edit().putString("dia", hoje).putInt("vezes", vezes + 1).apply()
        Toast.makeText(this, "Reels bloqueado pelo Sem Reels", Toast.LENGTH_SHORT).show()
    }

    // ---- modo detetive ----

    private fun gravar(e: AccessibilityEvent, g: Gravacao) {
        if (Detetive.expirou(g)) {
            Detetive.parar()
            return
        }
        if (e.packageName?.toString() != Detetive.INSTAGRAM) return

        // Mudança de conteúdo acontece o tempo todo (vídeo tocando): não vira linha, só pede foto.
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            g.evento(descrever(e))
        }

        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                foto(nomeDoEvento(e.eventType))
                agendarFoto(600)
            }
            else -> {
                // Tela mexendo sem parar: tira foto pelo menos a cada 1,5 s; quando acalma, mais uma.
                if (SystemClock.uptimeMillis() - ultimaFoto > 1500) foto(nomeDoEvento(e.eventType))
                agendarFoto(400)
            }
        }
    }

    private fun descrever(e: AccessibilityEvent): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>("ev" to nomeDoEvento(e.eventType))
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // O nome da classe diz qual tela/janela abriu (ex.: uma janela de prévia).
            m["classe"] = e.className?.toString()
        }
        e.source?.let { m["fonte"] = Arvore.resumo(it) }
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (Build.VERSION.SDK_INT >= 28) {
                m["dx"] = e.scrollDeltaX
                m["dy"] = e.scrollDeltaY
            }
            m["de"] = e.fromIndex
            m["ate"] = e.toIndex
            m["itens"] = e.itemCount
        }
        return m
    }

    private fun agendarFoto(ms: Long) {
        mao.removeCallbacks(fotoAtrasada)
        mao.postDelayed(fotoAtrasada, ms)
    }

    private fun foto(motivo: String) {
        val g = Detetive.atual ?: return
        ultimaFoto = SystemClock.uptimeMillis()
        val janelas = try {
            windows.map { Arvore.janela(it) }
        } catch (_: RuntimeException) {
            emptyList()
        }
        val lista = janelas.ifEmpty { listOfNotNull(rootInActiveWindow?.let { Arvore.raizAvulsa(it) }) }
        if (lista.isNotEmpty()) g.foto(motivo, lista)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        sair()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        sair()
        super.onDestroy()
    }

    /** Desligado pela Acessibilidade ou pelo botão do painel ([Atalho]). */
    private fun sair() {
        mao.removeCallbacksAndMessages(null)
        if (pronto) capa.tirar()
        pronto = false
        if (atual === this) atual = null
        Atalho.atualizar(this)
    }

    private fun nomeDoEvento(tipo: Int) = when (tipo) {
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "janela"
        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "conteudo"
        AccessibilityEvent.TYPE_VIEW_SCROLLED -> "rolou"
        AccessibilityEvent.TYPE_VIEW_CLICKED -> "toque"
        AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "toque_longo"
        AccessibilityEvent.TYPE_VIEW_FOCUSED -> "foco"
        AccessibilityEvent.TYPE_VIEW_SELECTED -> "selecionou"
        AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> "digitou"
        else -> "evento$tipo"
    }

    companion object {
        private const val PREFIXO_ID = "com.instagram.android:id/"

        private const val TAG = "SemReels"

        /** A janela em que o Instagram abre o Reel do chat. */
        private const val JANELA_DO_VISUALIZADOR = "TransparentModalActivity"
        private const val PROCURA_MS = 2500L

        /** Medido no S25: um Reel que toca começa 0,1 a 0,2 s depois de abrir. */
        private const val SILENCIO_MS = 600L

        /** O serviço rodando agora, para o botão do painel conseguir desligá-lo. */
        @Volatile
        var atual: Servico? = null
            private set

        /** Se o serviço está ligado na Acessibilidade (mesmo que ainda não tenha conectado). */
        fun ligado(ctx: Context): Boolean {
            val meu = ComponentName(ctx, Servico::class.java)
            val ligados = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            return ligados.split(':').any { ComponentName.unflattenFromString(it) == meu }
        }

        /**
         * Permissão dada uma vez pelo computador (adb): deixa o app ligar e desligar o próprio
         * serviço, sem passar pela tela da Acessibilidade nem pelo aviso de confirmação.
         */
        fun podeMudarSozinho(ctx: Context) =
            ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED

        /** Liga ou desliga o serviço escrevendo na lista da Acessibilidade. False se não tem a permissão. */
        fun mudar(ctx: Context, ligar: Boolean): Boolean {
            val r = ctx.contentResolver
            val meu = ComponentName(ctx, Servico::class.java)
            val outros = (Settings.Secure.getString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
                .split(':')
                .filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != meu }
            val lista = if (ligar) outros + meu.flattenToString() else outros
            return try {
                Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, lista.joinToString(":"))
                if (ligar) Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }
}

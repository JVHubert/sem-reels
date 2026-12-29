package io.github.jvhubert.semreels

/**
 * [DESTRAVAR]: arrastar para o próximo Reel e voltar. [RETORNAR]: só a volta, porque a pessoa já arrastou.
 */
enum class Acao { NADA, IR_PARA_INICIO, VOLTAR, DESTRAVAR, RETORNAR }

enum class Lugar { CONVERSA, PERFIL, STORIES, EXPLORAR, FEED, DESCONHECIDO }

/** [capa]: área da tela a cobrir (a grade de vídeos), ou null para tirar a capa. */
data class Resposta(val acao: Acao, val capa: Caixa?)

/**
 * O cérebro do bloqueio, sem nada de Android, para dar para testar no PC com as gravações.
 *
 * - Aba Reels selecionada: vai para o Início.
 * - Reel em tela cheia vindo da lupinha, da busca ou de uma hashtag: volta na hora. De qualquer
 *   outro lugar (chat, perfil, feed, stories): toca, mas passar para o próximo volta.
 * - Grade de vídeos de desconhecidos: coberta pela capa, que engole os toques.
 * - Prévia do toque longo: se abrir mesmo assim, fecha.
 * - Reel do chat que abre parado (defeito do Instagram 452, que acontece até com o Sem Reels
 *   desligado): só toca depois de passar para o próximo e voltar. O serviço faz isso uma vez por
 *   Reel aberto ([semSom]); se a pessoa arrastar um Reel que ainda não tocou, só a volta é feita.
 */
class Decisor(private val r: Regras) {
    var origem = Lugar.DESCONHECIDO
        private set
    var reelLiberado = false
        private set
    private var visualizadorAberto = false
    private var paginaInicial: Int? = null
    private var paginaAtual: Int? = null

    /** A página avisada enquanto o visualizador abria, quando a tela ainda mostrava a anterior. */
    private var paginaAoAbrir: Int? = null
    private var paginaAoAbrirEm = 0L
    private var ouviuSom = false
    private var tentativas = 0
    private var destravando = false
    private var ultimoBloqueio = Long.MIN_VALUE / 2

    fun olhar(t: Tela, agora: Long): Resposta {
        if (t.algumSelecionado(r.abaReels)) return Resposta(bloquear(agora, Acao.IR_PARA_INICIO), null)

        if (t.algumVisivel(r.visualizador)) {
            val acao = when {
                !visualizadorAberto -> abriu(agora)
                reelLiberado -> Acao.NADA
                else -> bloquear(agora, Acao.VOLTAR) // o voltar anterior não funcionou
            }
            return Resposta(acao, null)
        }
        visualizadorAberto = false
        reelLiberado = false
        esquecerPaginas()

        // Telas de passagem (vazias, animação) não apagam de onde a pessoa veio.
        val lugar = lugar(t)
        if (lugar != Lugar.DESCONHECIDO) origem = lugar

        val capa = capa(t, lugar)
        if (t.algumVisivel(r.previa) && !origemLiberada()) return Resposta(bloquear(agora, Acao.VOLTAR), capa)
        return Resposta(Acao.NADA, capa)
    }

    /** O visualizador avisou que está mostrando o Reel número [pagina]. */
    fun paginaDoVisualizador(pagina: Int, agora: Long): Acao {
        if (!visualizadorAberto) {
            paginaAoAbrir = pagina
            paginaAoAbrirEm = agora
            return abriu(agora)
        }
        if (!reelLiberado) return bloquear(agora, Acao.VOLTAR)
        paginaAtual = pagina
        val inicial = paginaInicial ?: run {
            paginaInicial = pagina
            return Acao.NADA
        }
        if (pagina == inicial || destravando) return Acao.NADA
        if (podeDestravar()) {
            comecarADestravar()
            return Acao.RETORNAR
        }
        return bloquear(agora, Acao.VOLTAR)
    }

    /** O Reel aberto está tocando: não precisa destravar. */
    fun tocou() {
        if (visualizadorAberto && !destravando) ouviuSom = true
    }

    /** Ainda vale a pena escutar se o Reel aberto toca. */
    fun esperandoSom() = visualizadorAberto && podeDestravar()

    /** No meio do vaivém, o próximo Reel já entrou. */
    fun passouParaOutro() = destravando && paginaAtual != paginaInicial

    /** O Reel abriu há um tempo e nada tocou. */
    fun semSom(): Acao {
        // Sem saber em que página abriu, não daria para conferir a volta.
        if (!esperandoSom() || tentativas > 0 || destravando || paginaInicial == null || paginaAtual != paginaInicial) return Acao.NADA
        comecarADestravar()
        return Acao.DESTRAVAR
    }

    /** O vaivém acabou. Se a volta falhou e ficou no Reel de um desconhecido, fecha. */
    fun terminouDeDestravar(agora: Long): Acao {
        if (!destravando) return Acao.NADA
        destravando = false
        return if (paginaAtual != paginaInicial) bloquear(agora, Acao.VOLTAR) else Acao.NADA
    }

    private fun podeDestravar() = reelLiberado && origem == Lugar.CONVERSA && !ouviuSom && tentativas < 2

    private fun comecarADestravar() {
        tentativas++
        destravando = true
    }

    private fun esquecerPaginas() {
        paginaInicial = null
        paginaAtual = null
        ouviuSom = false
        tentativas = 0
        destravando = false
    }

    private fun abriu(agora: Long): Acao {
        visualizadorAberto = true
        esquecerPaginas()
        if (agora - paginaAoAbrirEm < 1500) {
            paginaInicial = paginaAoAbrir
            paginaAtual = paginaAoAbrir
        }
        reelLiberado = origemLiberada()
        return if (reelLiberado) Acao.NADA else bloquear(agora, Acao.VOLTAR)
    }

    private fun origemLiberada() = origem != Lugar.EXPLORAR

    /** Depois de bloquear, espera um pouco antes de bloquear de novo, para não entrar em loop. */
    private fun bloquear(agora: Long, acao: Acao): Acao {
        if (agora - ultimoBloqueio < ESPERA_MS) return Acao.NADA
        ultimoBloqueio = agora
        return acao
    }

    fun lugar(t: Tela): Lugar = when {
        t.algumVisivel(r.conversa) -> Lugar.CONVERSA
        t.algumVisivel(r.perfil) -> Lugar.PERFIL
        t.algumVisivel(r.stories) -> Lugar.STORIES
        t.algumVisivel(r.grade) || t.algumVisivel(r.topoDaGrade) || t.algumSelecionado(r.abaBusca) -> Lugar.EXPLORAR
        // Ao abrir o Instagram, a aba Início às vezes não vem marcada: o feed é reconhecido pelo conteúdo.
        t.algumSelecionado(r.abaInicio) || t.algumVisivel(r.feed) -> Lugar.FEED
        else -> Lugar.DESCONHECIDO
    }

    /** Cobre da barra de busca (ou das abas do resultado) até a barra de abas lá embaixo. */
    private fun capa(t: Tela, lugar: Lugar): Caixa? {
        if (lugar == Lugar.CONVERSA || lugar == Lugar.PERFIL) return null
        val celulas = t.caixas(r.grade)
        if (celulas.isEmpty()) return null
        val topo = t.caixas(r.topoDaGrade).maxOfOrNull { it.base } ?: celulas.minOf { it.topo }
        val base = t.caixas(r.barraDeAbas).minOfOrNull { it.topo } ?: t.altura
        if (base - topo < ALTURA_MINIMA) return null
        return Caixa(0, maxOf(0, topo), t.largura, base)
    }

    companion object {
        const val ESPERA_MS = 1500L
        private const val ALTURA_MINIMA = 100
    }
}

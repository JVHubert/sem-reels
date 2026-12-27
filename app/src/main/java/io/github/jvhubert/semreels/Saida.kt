package io.github.jvhubert.semreels

/**
 * Decide quando religar o Sem Reels depois do banco. Função pura, sem Android, para dar para testar.
 * Recebe, em ordem, quais telas entraram e saíram da frente. Reler eventos já vistos não faz mal:
 * só o estado final conta.
 */
class Saida(
    private val banco: String,
    private val instagram: String,
    private val esperaMs: Long,
) {
    private var pacote: String? = null
    private var tela: String? = null
    private var foraDesde: Long? = null

    fun entrou(pacote: String, tela: String?) {
        this.pacote = pacote
        this.tela = tela
    }

    fun saiu(pacote: String, tela: String?) {
        if (this.pacote == pacote && this.tela == tela) {
            this.pacote = null
            this.tela = null
        }
    }

    /**
     * True quando é hora de religar: o banco saiu da frente há [esperaMs] (folga para copiar uma chave
     * Pix e voltar) ou o Instagram abriu, e aí não há folga. [agora] é um relógio que nunca volta.
     */
    fun horaDeReligar(agora: Long): Boolean {
        if (pacote == banco) {
            foraDesde = null
            return false
        }
        if (pacote == instagram) return true
        val desde = foraDesde ?: agora.also { foraDesde = it }
        return agora - desde >= esperaMs
    }
}

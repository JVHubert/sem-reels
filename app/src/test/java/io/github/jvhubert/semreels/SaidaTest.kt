package io.github.jvhubert.semreels

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaidaTest {
    private val s = Saida("banco", "insta", 30_000)

    @Test fun `com o banco na frente nunca religa`() {
        s.entrou("banco", "A")
        assertFalse(s.horaDeReligar(0))
        assertFalse(s.horaDeReligar(3_600_000))
    }

    @Test fun `religa 30 s depois de sair`() {
        s.entrou("banco", "A")
        s.saiu("banco", "A")
        s.entrou("launcher", "L")
        assertFalse(s.horaDeReligar(1_000))
        assertFalse(s.horaDeReligar(30_999))
        assertTrue(s.horaDeReligar(31_000))
    }

    @Test fun `ida rapida ao WhatsApp zera a contagem`() {
        s.entrou("banco", "A")
        s.saiu("banco", "A")
        s.entrou("whats", "W")
        assertFalse(s.horaDeReligar(0))
        s.saiu("whats", "W")
        s.entrou("banco", "A")
        assertFalse(s.horaDeReligar(25_000))
        s.saiu("banco", "A")
        assertFalse(s.horaDeReligar(40_000))
        assertTrue(s.horaDeReligar(70_000))
    }

    @Test fun `trocar de tela dentro do banco nao conta como saida`() {
        s.entrou("banco", "A")
        s.saiu("banco", "A")
        s.entrou("banco", "B")
        s.saiu("banco", "A") // evento relido
        assertFalse(s.horaDeReligar(0))
        assertFalse(s.horaDeReligar(60_000))
    }

    @Test fun `apagar a tela conta como saida`() {
        s.entrou("banco", "A")
        s.saiu("banco", "A")
        assertFalse(s.horaDeReligar(0))
        assertTrue(s.horaDeReligar(30_000))
    }

    @Test fun `abrir o Instagram religa na hora`() {
        s.entrou("banco", "A")
        s.saiu("banco", "A")
        s.entrou("insta", "I")
        assertTrue(s.horaDeReligar(0))
    }

    @Test fun `do Instagram direto para o banco nao religa`() {
        s.entrou("insta", "I")
        s.saiu("insta", "I")
        assertFalse(s.horaDeReligar(0))
        s.entrou("banco", "A")
        assertFalse(s.horaDeReligar(60_000))
    }
}

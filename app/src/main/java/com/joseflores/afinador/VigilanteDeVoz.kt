package com.joseflores.afinador

/**
 * El vigilante de la voz: da por terminada una locucion que nunca aviso que
 * termino.
 *
 * El motor de voz de Android no siempre llama a onDone ni a onError: hay
 * reportes de sobra (Stack Overflow 52465605 y 48250896), y una locucion
 * cortada o vaciada de la cola termina en onStop, que la app no escuchaba. Una
 * app que espera ese aviso para desbloquearse se queda muda sola, y como la
 * sordera tambien colgaba de el, se queda sorda: no dice nada y no oye nada.
 *
 * Este vigilante no depende del motor. Sabe cuanto puede durar como mucho el
 * texto que se mando decir y, si se pasa, la da por terminada. La cuenta de
 * veces que se trabo va al diagnostico, para poder verlo.
 *
 * La duracion maxima sale del texto: 60 ms por caracter, con un minimo de
 * 1,5 s, que cubre una palabra suelta y deja aire para un motor lento.
 */
class VigilanteDeVoz(private val ahora: () -> Long = { System.currentTimeMillis() }) {

    companion object {
        /** Lo minimo que se le concede a cualquier locucion. */
        const val MINIMO_MS = 1500L
        /** Lo que se le concede a cada caracter. */
        const val MS_POR_CARACTER = 60L
        /** Cada cuanto conviene preguntarle si ya vencio. */
        const val REVISION_MS = 250L

        /** Cuanto puede durar como mucho decir TEXTO. */
        fun maximoMs(texto: String): Long = maxOf(MINIMO_MS, MS_POR_CARACTER * texto.length.toLong())
    }

    private var hablando = false
    private var desdeMs = 0L
    private var maximoMs = 0L

    /** Cuantas veces hubo que dar por terminada una voz que no aviso. */
    var trabadas = 0
        private set

    /** Cuanto lleva hablando, en milisegundos; 0 si no habla. */
    fun llevoMs(): Long = if (hablando) maxOf(0L, ahora() - desdeMs) else 0L

    fun hablando(): Boolean = hablando

    /** Se mando decir TEXTO: desde ahora corre su plazo. */
    fun empezo(texto: String) {
        hablando = true
        desdeMs = ahora()
        maximoMs = maximoMs(texto)
    }

    /** El motor aviso que termino (o la app la corto). */
    fun termino() {
        hablando = false
    }

    /**
     * Si hay que darla por terminada por su cuenta. Cuando devuelve true ya
     * dejo de estar hablando y sumo una trabada.
     */
    fun vencio(): Boolean {
        if (!hablando) return false
        if (ahora() - desdeMs < maximoMs) return false
        hablando = false
        trabadas++
        return true
    }

    fun reiniciar() {
        hablando = false
        desdeMs = 0L
        maximoMs = 0L
        trabadas = 0
    }
}

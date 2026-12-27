package com.joseflores.afinador

import kotlin.math.abs
import kotlin.math.ln

/**
 * Cual es la cuerda que suena, en la pestana Automatico, sin parpadear.
 *
 * El detector da una cuerda por cuadro, y en la cola de una nota la lectura
 * salta: un armonico, un subarmonico o un cuadro malo proponen otra cuerda y la
 * pantalla cambiaria de nota cada vez. Las reglas son las de py-tuner, escritas
 * otra vez aqui:
 *
 * - La cuerda que se sostiene no se cambia por un cuadro suelto: la nueva tiene
 *   que verse dos veces seguidas.
 * - Y tiene que durar: 0.3 s si viene del silencio, y 0.6 s si es un pariente
 *   armonico de la que sonaba (la octava, la quinta, la duodecima, la doble
 *   octava), porque esos son justo los que aparecen a ratos en la cola.
 * - Detras de una pulsacion no se espera: la nota nueva es la que se acaba de
 *   tocar.
 * - Un cuadro sin lectura borra el cambio que esperaba, y una nota se suelta
 *   tras 0.4 s sin verse.
 */
class NotaEstable {

    companion object {
        /** Segundos que se sostiene una nota sin lecturas antes de soltarla. */
        const val SOSTENER_S = 0.4
        /** Tiempo que tiene que durar una nota nueva que llega sin pulsacion. */
        const val SIN_PULSACION_S = 0.3
        /** Cuanto sigue contando una pulsacion como reciente (la regla de py-tuner). */
        const val PULSACION_RECIENTE_S = 0.3
        /** Y mas si es un armonico o un subarmonico de la que sonaba. */
        const val PARIENTE_S = 0.6
        /** Cuanto se recuerda la nota que acaba de sonar, para reconocer a sus parientes. */
        const val MEMORIA_S = 2.0
        /** Los cocientes que cuentan como pariente: octava, quinta, duodecima y doble octava. */
        val PARIENTES = doubleArrayOf(2.0, 1.5, 3.0, 4.0)
        /** Margen con el que una diferencia de cents cuenta como uno de esos parientes. */
        const val PARIENTE_CENTS = 50.0

        fun pariente(cents: Double): Boolean =
            PARIENTES.any { abs(abs(cents) - 1200.0 * ln(it) / ln(2.0)) <= PARIENTE_CENTS }
    }

    private var sostenida = -1
    private var objetivoSostenido = 0.0
    private var ultimaVezS = Double.NEGATIVE_INFINITY
    private var ultimaNotaS = Double.NEGATIVE_INFINITY
    private var ultimoObjetivo = 0.0
    private var candidata = -1
    private var candidataObjetivo = 0.0
    private var candidataDesdeS = 0.0
    private var candidataCuenta = 0
    private var ultimaPulsacionS = Double.NEGATIVE_INFINITY

    fun reiniciar() {
        sostenida = -1
        objetivoSostenido = 0.0
        ultimaVezS = Double.NEGATIVE_INFINITY
        ultimaNotaS = Double.NEGATIVE_INFINITY
        ultimoObjetivo = 0.0
        candidata = -1
        candidataCuenta = 0
        ultimaPulsacionS = Double.NEGATIVE_INFINITY
    }

    /**
     * Toma la cuerda que propone el detector (INDICE, -1 si no propone ninguna),
     * su frecuencia objetivo y si el cuadro traia una pulsacion. Devuelve la
     * cuerda que se sostiene, o null si todavia no hay ninguna.
     */
    fun actualizar(ahoraS: Double, indice: Int, objetivoHz: Double, pulsacion: Boolean): Int? {
        if (pulsacion) ultimaPulsacionS = ahoraS
        if (indice < 0 || objetivoHz <= 0.0) {
            candidata = -1
            candidataCuenta = 0
            if (sostenida >= 0 && ahoraS - ultimaVezS > SOSTENER_S) soltar()
            return if (sostenida >= 0) sostenida else null
        }
        if (sostenida >= 0 && indice == sostenida) {
            ultimaVezS = ahoraS
            ultimaNotaS = ahoraS
            ultimoObjetivo = objetivoSostenido
            candidata = -1
            candidataCuenta = 0
            return sostenida
        }
        if (candidata != indice) {
            candidata = indice
            candidataObjetivo = objetivoHz
            candidataDesdeS = ahoraS
            candidataCuenta = 1
        } else {
            candidataCuenta++
        }
        val referencia = objetivoDeReferencia(ahoraS)
        val espera = when {
            ahoraS - ultimaPulsacionS <= PULSACION_RECIENTE_S -> 0.0
            referencia > 0.0 && pariente(Musica.cents(objetivoHz, referencia)) -> PARIENTE_S
            else -> SIN_PULSACION_S
        }
        if (candidataCuenta >= 2 && ahoraS - candidataDesdeS >= espera - 1e-9) {
            sostenida = candidata
            objetivoSostenido = candidataObjetivo
            ultimaVezS = ahoraS
            ultimaNotaS = ahoraS
            ultimoObjetivo = candidataObjetivo
            candidata = -1
            candidataCuenta = 0
        }
        return if (sostenida >= 0) sostenida else null
    }

    private fun objetivoDeReferencia(ahoraS: Double): Double = when {
        sostenida >= 0 -> objetivoSostenido
        ahoraS - ultimaNotaS <= MEMORIA_S -> ultimoObjetivo
        else -> 0.0
    }

    private fun soltar() {
        if (sostenida >= 0) {
            ultimoObjetivo = objetivoSostenido
            ultimaNotaS = ultimaVezS
        }
        sostenida = -1
        candidata = -1
        candidataCuenta = 0
    }
}

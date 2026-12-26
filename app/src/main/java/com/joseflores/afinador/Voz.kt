package com.joseflores.afinador

import kotlin.math.abs

/**
 * Lo que dice la voz en el modo automatico.
 *
 * No dice solo la direccion: dice cuanto falta, y cada vez mas fino a medida
 * que se acerca. Es lo que hace que se pueda afinar de oido con precision: al
 * principio habla poco para no aturdir, y en los ultimos cents habla de uno en
 * uno, que es donde esta el ajuste.
 *
 * Cadencia:
 * - de 50 a 20 cents, cada 10: cuarenta, treinta, veinte
 * - de 20 a 5, cada 5: quince, diez, cinco
 * - de 5 a 1, cada 1: cuatro, tres, dos, uno
 * - al llegar: afinada
 */
object Voz {

    /** Escalon de cents que corresponde a un error, ya redondeado a la cadencia. */
    fun nivel(cents: Double): Int {
        val error = abs(cents)
        return when {
            error >= 20.0 -> (error / 10.0).toInt() * 10
            error >= 5.0 -> (error / 5.0).toInt() * 5
            // Dentro de la ventana de afinado no se dicen numeros: de ahi se
            // encarga el "Afinada", que solo sale cuando el estado lo confirma.
            error > Umbral.AFINADA -> error.toInt()
            else -> 0
        }
    }

    fun palabra(nivel: Int): String = when (nivel) {
        0 -> "Afinada"
        1 -> "Uno"
        2 -> "Dos"
        3 -> "Tres"
        4 -> "Cuatro"
        5 -> "Cinco"
        10 -> "Diez"
        15 -> "Quince"
        20 -> "Veinte"
        30 -> "Treinta"
        40 -> "Cuarenta"
        50 -> "Cincuenta"
        else -> nivel.toString()
    }
}

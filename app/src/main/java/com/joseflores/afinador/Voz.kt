package com.joseflores.afinador

import kotlin.math.abs
import kotlin.math.roundToInt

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

    /**
     * Las dos palabras de la accion. Van aparte porque puede que el quiera
     * otras: cambiar dos textos y nada mas.
     *
     * El verbo va primero: "Sube cinco" dice que hacer. "Cinco baja" no dice
     * si la cuerda esta baja o si hay que bajarla, y con el telefono hablando
     * deprisa se confunden.
     */
    const val VERBO_SUBE = "Sube"
    const val VERBO_BAJA = "Baja"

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

    /**
     * La frase de la accion: verbo y numero, con el verbo primero.
     *
     * La cuerda por debajo del tono hay que subirla, y por encima bajarla: el
     * signo de [cents] dice cual es cual (negativo es baja).
     */
    fun accion(cents: Double, nivel: Int): String =
        (if (cents < 0.0) VERBO_SUBE else VERBO_BAJA) + " " + palabra(nivel).lowercase()

    /**
     * Dentro de la ventana, el numero fino: 2, 1 o 0 cents.
     *
     * Sirve despues de "Afinada", cuando el sigue afinando y quiere llegar al
     * cero. La app no se lo pide: solo se lo dice si el sigue.
     */
    fun fino(cents: Double): Int = abs(cents).roundToInt().coerceIn(0, 2)

    fun palabraFina(nivel: Int): String = when (nivel) {
        0 -> "Cero"
        1 -> "Uno"
        else -> "Dos"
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

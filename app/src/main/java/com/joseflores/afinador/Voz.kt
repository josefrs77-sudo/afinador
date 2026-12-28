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

    /**
     * A partir de cuantos cents la voz deja de decir el numero.
     *
     * Medio semitono, 50 cents. Por encima de ahi la lectura esta mas cerca de
     * la nota vecina que de la cuerda, y decir "baja dos mil trescientos" no es
     * una instruccion: es un numero inventado sobre una cuerda que la app ni
     * siquiera ha identificado. Las zonas de afinado publicadas van de 2 a 10
     * cents (Tunable 10, 6 o 2 segun el nivel; Intoniva 3; chromatic-tuner 4;
     * GuitarTuner 5), asi que entre 10 y 50 no hay ninguna instruccion de
     * afinado que dar, y por encima de 50 ya no es esta cuerda.
     *
     * Los escalones de abajo (40, 30, 20, 15, 10, 5, 4, 3, 2, 1) no cambian.
     */
    const val TOPE_NUMERO = 50.0

    /** Escalon de cents que corresponde a un error, ya redondeado a la cadencia. */
    fun nivel(cents: Double): Int {
        val error = abs(cents)
        // Por encima del tope todo es el mismo escalon: asi la voz no repite
        // "Baja" en cada lectura disparatada, porque el numero ya no cambia.
        if (error > TOPE_NUMERO) return TOPE_NUMERO.toInt()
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
    fun accion(cents: Double, nivel: Int): String {
        val verbo = if (cents < 0.0) VERBO_SUBE else VERBO_BAJA
        // Por encima del tope no se dice el numero: solo la accion. Un "baja
        // 1890" no dice nada que se pueda usar y descontrola a quien afina.
        if (abs(cents) > TOPE_NUMERO) return verbo
        return verbo + " " + palabra(nivel).lowercase()
    }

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

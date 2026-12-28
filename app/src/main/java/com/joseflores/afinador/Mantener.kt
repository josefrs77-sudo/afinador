package com.joseflores.afinador

/**
 * La ultima lectura buena de una cuerda, para no enseñar ni anunciar un
 * disparate cuando la lectura se va.
 *
 * Es lo que hacen los afinadores que funcionan: cuando el detector no da una
 * lectura de fiar (se va de octava, los dos metodos no coinciden, no cae en
 * ninguna cuerda), no se enseña el disparate, se sigue enseñando la ultima
 * lectura buena de esa misma cuerda. chromatic-tuner-android lo llama "hold the
 * reading through an octave slip" y "hold the last reading"
 * (TuningProcessor.kt:113 y 159), y Robert Bristow-Johnson lo recomienda en DSP
 * Stack Exchange: "hold the last good pitch value... until the next good note is
 * detected" (https://dsp.stackexchange.com/questions/24061/).
 *
 * Tres limites para que no se quede clavada una lectura vieja:
 * - Solo vale para la misma cuerda: si la cuerda cambia, no hay nada que
 *   mantener.
 * - Caduca sola: pasado [caducaMs] sin lectura buena, no se mantiene nada. Es el
 *   mismo hueco de 1500 ms que ya usa Estabilidad.
 * - No decide nada: no crea avisos ni estados, solo repite lo que ya estaba
 *   confirmado con una lectura buena. Mientras se mantiene, no se anuncia.
 */
class Mantener(private val caducaMs: Long = 1500L) {

    /** Una lectura buena, con lo que hace falta para volver a enseñarla. */
    data class Buena(
        val cents: Double,
        val detalle: String,
        val aviso: Aviso,
        val cuerda: Int,
        val horaMs: Long
    )

    private var buena: Buena? = null

    /** Se guarda una lectura de fiar: es la que se mantendra si la siguiente falla. */
    fun guardar(cents: Double, detalle: String, aviso: Aviso, cuerda: Int, ahoraMs: Long) {
        buena = Buena(cents, detalle, aviso, cuerda, ahoraMs)
    }

    /** La lectura que se puede seguir enseñando, o null si no hay o ya caduco. */
    fun vigente(ahoraMs: Long, cuerda: Int): Buena? {
        val b = buena ?: return null
        if (b.cuerda != cuerda) return null
        if (ahoraMs - b.horaMs > caducaMs) return null
        return b
    }

    /** Se suelta todo: al empezar a escuchar, al cambiar de cuerda o al salir. */
    fun olvidar() {
        buena = null
    }
}

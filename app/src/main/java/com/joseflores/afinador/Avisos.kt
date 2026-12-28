package com.joseflores.afinador

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Una nota de un aviso: frecuencia, cuanto dura y cuanto pesa. */
data class NotaAviso(val frecuencia: Double, val ms: Int, val peso: Double = 1.0)

/**
 * Los tres avisos del afinador, hechos como earcons y no como bips de seno.
 *
 * Las reglas salen de las guias de earcons del Glasgow Multimodal Interaction
 * Group (https://www.dcs.gla.ac.uk/~stephen/earcon_guidelines.shtml):
 *
 * - Timbre de instrumento, con armonicos. Un seno pelado se enmascara con el
 *   ruido de la habitacion y suena a maquina.
 * - Ninguna nota por debajo de 82.5 ms, que es lo minimo para alcanzar a
 *   notarla.
 * - Lo que mas distingue dos avisos es el ritmo, o sea cuantas notas lleva
 *   cada uno: dos sonidos con el mismo ritmo se confunden aunque el espectro
 *   sea muy distinto. Por eso son 2, 2 y 3 notas.
 * - La primera nota se acentua y la ultima se alarga, para que el aviso se
 *   sienta completo.
 * - El volumen queda en la misma franja en los tres: el volumen es lo que
 *   molesta, y no sirve para distinguir.
 *
 * El contorno va con la direccion de la clavija: sube cuando hay que subir,
 * baja cuando hay que bajar, y las tres notas ascendentes solo salen al final,
 * cuando queda afinada.
 */
object Avisos {

    /** Hay que subir: dos notas que suben. */
    val SUBIR = listOf(
        NotaAviso(659.26, 90, 1.0),
        NotaAviso(783.99, 170, 0.85)
    )

    /** Hay que bajar: dos notas que bajan. */
    val BAJAR = listOf(
        NotaAviso(783.99, 90, 1.0),
        NotaAviso(659.26, 170, 0.85)
    )

    /** Afinada: tres notas que suben, la ultima larga. */
    val AFINADA = listOf(
        NotaAviso(523.25, 90, 1.0),
        NotaAviso(659.26, 90, 0.80),
        NotaAviso(783.99, 240, 0.90)
    )

    /** Octava equivocada: baja, sube, y una nota larga abajo. */
    val OCTAVA = listOf(
        NotaAviso(523.25, 90, 1.0),
        NotaAviso(440.00, 90, 0.85),
        NotaAviso(349.23, 200, 0.90)
    )

    /**
     * Casi: una sola nota, la que le faltaba al ritmo.
     *
     * Es el aviso de "ya casi", cuando la cuerda esta dentro de la ventana pero
     * todavia no se confirmo. Jose lo pidio: con una pulsacion sola, la cuerda
     * se muere antes de los 300 ms que hacen falta para "Afinada", asi que este
     * es el aviso que mas oye y era el unico que no sonaba.
     *
     * Una nota y no dos ni tres: lo que mas separa dos avisos es cuantas notas
     * lleva cada uno (la regla de las guias de earcons que ya sigue este
     * archivo). Con 1, 2, 2, 3 y 3 quedan cinco ritmos distintos. La nota es Re 5,
     * que no se usa en ningun otro aviso, y dura 140 ms para que se oiga entera.
     */
    val CASI = listOf(
        NotaAviso(587.33, 140, 0.90)
    )

    /** Silencio entre avisos seguidos. */
    const val SILENCIO_MS = 100

    /** Separacion entre las notas de un mismo aviso: corta, para que sea ritmo. */
    const val SEPARACION_MS = 30

    /** Fuerza comun de los tres avisos, medida como valor eficaz. */
    const val NIVEL = 0.15

    /** Armonicos del timbre: fundamental fuerte y parciales que le dan cuerpo. */
    val ARMONICOS = doubleArrayOf(1.0, 0.50, 0.28, 0.14, 0.07)

    /** Cuanto dura una secuencia, en milisegundos. */
    fun duracionMs(notas: List<NotaAviso>): Long {
        var total = 0L
        for ((i, n) in notas.withIndex()) {
            if (i > 0) total += SEPARACION_MS
            total += n.ms
        }
        return total
    }

    /** Convierte una secuencia en muestras listas para sonar. */
    fun muestras(notas: List<NotaAviso>, fs: Int = Sonidos.FS): FloatArray {
        val partes = ArrayList<FloatArray>()
        for ((i, n) in notas.withIndex()) {
            if (i > 0) partes.add(FloatArray(SEPARACION_MS * fs / 1000))
            partes.add(nota(n, fs))
        }
        return nivelar(Sonidos.unir(*partes.toTypedArray()), NIVEL)
    }

    /** Una nota con timbre de instrumento y envolvente suave, sin chasquido. */
    private fun nota(n: NotaAviso, fs: Int): FloatArray {
        val total = n.ms * fs / 1000
        val ataque = maxOf(1, (0.010 * fs).toInt())
        val caida = maxOf(1, (0.035 * fs).toInt())
        val salida = FloatArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / fs
            var s = 0.0
            for (h in ARMONICOS.indices) {
                val f = n.frecuencia * (h + 1)
                if (f < fs * 0.45) s += ARMONICOS[h] * sin(2.0 * PI * f * t)
            }
            var env = 1.0
            // Media coseno: arranca y termina en cero, sin escalon.
            if (i < ataque) env = 0.5 - 0.5 * cos(PI * i / ataque)
            if (i > total - caida) env = minOf(env, 0.5 - 0.5 * cos(PI * (total - i) / caida))
            salida[i] = (n.peso * env * s).toFloat()
        }
        return salida
    }

    /**
     * Deja la secuencia en el nivel comun. Se mide sobre lo que suena, no sobre
     * el silencio de en medio: si no, el aviso de tres notas saldria mas fuerte
     * solo por durar mas.
     */
    private fun nivelar(m: FloatArray, nivel: Double): FloatArray {
        var suma = 0.0
        var cuentan = 0
        for (v in m) {
            if (v != 0f) {
                suma += v.toDouble() * v
                cuentan++
            }
        }
        if (cuentan == 0 || suma <= 0.0) return m
        val rms = sqrt(suma / cuentan)
        val g = nivel / rms
        for (i in m.indices) m[i] = (m[i] * g).toFloat()
        return m
    }
}

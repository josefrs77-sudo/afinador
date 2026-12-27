package com.joseflores.afinador

import kotlin.math.abs

/**
 * La octava se corrige, no se anuncia.
 *
 * Un afinador que solo mira el periodo se equivoca de octava todo el tiempo:
 * cuando la fundamental de una cuerda llega floja al microfono, o cuando la
 * cuerda se esta apagando, el periodo que encuentra puede ser el doble del
 * verdadero y la lectura sale una octava abajo; al reves, un segundo armonico
 * fuerte la saca una octava arriba.
 *
 * La correccion es la que describe TuneLit: cada candidata se compara con las
 * cuerdas de la afinacion y se prueban el medio y el doble periodo, para que un
 * armonico fuerte no se confunda con la nota. En la pestana Sonidos la cuerda
 * esta elegida, asi que basta con plegar la lectura a la octava de su objetivo;
 * en la Automatica se prueba cada candidata contra las cuerdas y, si la cuerda
 * que ya venia sonando encaja, esa manda (la continuidad que usa py-tuner:
 * mientras la nota decae, un multiple o un submultiplo suyo aparece a ratos y no
 * hay que creerselo).
 */
object Octava {

    /**
     * Cuanto se admite para decir que una lectura cae en una cuerda: 60 cents,
     * el mismo radio con el que py-tuner le da continuidad a la nota que ya
     * sonaba.
     */
    const val ENCAJE_CENTS = 60.0

    /** Las relaciones de periodo que se prueban: la mitad, la propia y el doble. */
    val CANDIDATAS = doubleArrayOf(0.5, 1.0, 2.0)

    /** Una lectura ya corregida: su frecuencia, la cuerda en la que cae y sus cents. */
    data class Encaje(val frecuencia: Double, val indice: Int, val cents: Double)

    /** La cuerda cuya frecuencia queda mas cerca de F, con la diferencia en cents. */
    fun masCercana(f: Double, cuerdas: DoubleArray): Pair<Int, Double> {
        var indice = 0
        var cents = Double.MAX_VALUE
        for (i in cuerdas.indices) {
            val c = Musica.cents(f, cuerdas[i])
            if (abs(c) < abs(cents)) {
                indice = i
                cents = c
            }
        }
        return indice to cents
    }

    /**
     * La cuerda que esta sonando, probando la lectura tal cual y una octava
     * arriba y abajo. ANTERIOR es la cuerda que se venia sosteniendo (-1 si
     * ninguna). Devuelve null cuando ninguna candidata cae en una cuerda: eso
     * no es una nota de la afinacion, y la app se calla en vez de inventarla.
     */
    fun contraCuerdas(f0: Double, cuerdas: DoubleArray, anterior: Int): Encaje? {
        if (f0 <= 0.0 || cuerdas.isEmpty()) return null
        val (indiceTal, centsTal) = masCercana(f0, cuerdas)
        if (abs(centsTal) <= ENCAJE_CENTS) return Encaje(f0, indiceTal, centsTal)
        var mejor: Encaje? = null
        for (r in CANDIDATAS) {
            if (r == 1.0) continue
            val f = f0 * r
            val (i, c) = masCercana(f, cuerdas)
            if (abs(c) > ENCAJE_CENTS) continue
            val e = Encaje(f, i, c)
            mejor = when {
                mejor == null -> e
                // La que ya venia sonando manda sobre cualquier otra.
                e.indice == anterior && mejor.indice != anterior -> e
                mejor.indice == anterior -> mejor
                abs(e.cents) < abs(mejor.cents) -> e
                else -> mejor
            }
        }
        return mejor
    }

    /**
     * Modo Sonidos: la cuerda esta elegida, asi que la lectura se pliega a la
     * octava de su objetivo. Solo se pliega cuando de verdad es la misma nota
     * una octava arriba o abajo (dentro de [ENCAJE_CENTS]); una lectura lejana
     * se deja como esta, para que la app pueda decir que esta muy alta o muy
     * baja en vez de disimularlo.
     */
    fun contraObjetivo(f0: Double, objetivo: Double): Double {
        if (f0 <= 0.0 || objetivo <= 0.0) return f0
        val c = Musica.cents(f0, objetivo)
        if (abs(c + 1200.0) <= ENCAJE_CENTS) return f0 * 2.0
        if (abs(c - 1200.0) <= ENCAJE_CENTS) return f0 / 2.0
        return f0
    }
}

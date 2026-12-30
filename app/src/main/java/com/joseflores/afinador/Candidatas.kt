package com.joseflores.afinador

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.min

/**
 * Si la lectura del detector es de verdad la nota que se esta afinando, o es un
 * enganche a una fraccion de su periodo.
 *
 * El problema que resuelve: en las cuerdas graves el microfono del telefono casi
 * no recibe la fundamental, y el metodo de periodo se engancha a lo unico que
 * sobresale. Jose, 30 de diciembre, con la cuerda 6 en el diagnostico:
 * 137,35 Hz (+884 cents, "alta"), 45,71 (-1020) y 54,6 (-712). Los tres son
 * fracciones exactas del periodo del Mi: 5/3, 5/9 y 2/3. No son otra nota, son
 * la misma nota mal medida.
 *
 * La idea es la de py-tuner (Pitch.kt, harmonicScore): cada candidata se puntua
 * por como explica los armonicos que de verdad hay, mirando tambien los medios
 * armonicos, que es donde no debe haber nada. Lo que se copia es el metodo, no
 * el codigo: su licencia es GPL-3.0 y este afinador es cerrado.
 *
 * LO QUE CAMBIA RESPECTO DE py-tuner, y por que (medido el 30 de diciembre con
 * senales sinteticas, ver el informe):
 *
 * - Sus cinco candidatas son 1/3, 1/2, 1, 2 y 3 veces la lectura, y aplicadas al
 *   enganche 137,35 dan 45,78, 68,68, 137,35, 274,70 y 412,05: la verdad, 82,41,
 *   NO esta entre ellas. Aqui las candidatas se construyen sobre el objetivo de
 *   la cuerda elegida ([FRACCIONES]), asi que la verdad siempre esta en la lista.
 * - Aqui no se cambia la nota por otra: se confirma la lectura del detector o se
 *   descarta. Cuando se descarta, la app se queda con la ultima lectura buena
 *   ([Mantener]), que es lo que corta el brinco de raiz. Cambiar de nota desde
 *   aqui seria inventar, y en la cuerda elegida la nota ya la sabe la persona.
 * - La puntuacion se hace sobre los parciales que ya busca el detector
 *   ([Detector.buscarParciales]), no sobre un espectro nuevo: no cuesta ni una
 *   FFT mas.
 *
 * La escala: cada parcial vale su nivel en dB respecto a la mas fuerte, y un
 * hueco sin parcial vale [SIN_PARCAL_DB]. Asi un armonico flojo sigue ganandole a
 * un hueco, que es lo que hace falta cuando la fundamental viene hundida.
 */
object Candidatas {

    /** Lo que vale un lugar de armonico donde no hay ninguna parcial. */
    const val SIN_PARCAL_DB = -60.0

    /** Una parcial cuenta para un hueco si cae a menos de esto de su frecuencia. */
    const val TOLERANCIA = 0.012

    /** Cuantos armonicos se comparan. Los mismos doce de py-tuner. */
    const val ARMONICOS = 12

    /** Por encima de esto no hay nada que explicar. */
    const val TECHO_HZ = 5000.0

    /**
     * Cuantas parciales tiene que explicar la lectura para creersela.
     *
     * Medido: una cuerda pulsada de verdad explica 12 de 12 en el Mi grave, y los
     * enganches que reporto Jose explican 4 de 7 (el 5/3) y menos. Seis deja
     * margen para una cuerda floja o apagandose y corta todos los enganches
     * conocidos.
     */
    const val PARCIALES_MINIMAS = 6

    /** Cuanto tiene que ganarle la lectura a la mejor de las otras. */
    const val MARGEN_DB = 6.0

    /**
     * Las fracciones del objetivo que un metodo de periodo puede reportar en vez
     * de la nota: el tercio, la mitad, los dos tercios, los tres quintos (el
     * quinto armonico), la propia nota, la quinta, la octava, la quinta del
     * quinto y la docena.
     */
    val FRACCIONES = doubleArrayOf(1.0 / 3, 1.0 / 2, 2.0 / 3, 3.0 / 5, 1.0, 3.0 / 2, 2.0, 5.0 / 3, 3.0)

    /** Una candidata con lo que explico. */
    data class Puntuada(val hz: Double, val puntos: Double, val parciales: Int, val huecos: Int)

    /** Lo que se decidio sobre la lectura del detector. */
    data class Decision(
        val confiable: Boolean,
        val motivo: String,
        val lectura: Puntuada?,
        val ganadora: Puntuada?
    )

    /** El nivel de una parcial en dB respecto a la mas fuerte, o [SIN_PARCAL_DB]. */
    fun nivel(hz: Double, frecuencias: DoubleArray, amplitudes: DoubleArray): Double {
        var mejor = 0.0
        val margen = hz * TOLERANCIA
        for (i in frecuencias.indices) {
            if (abs(frecuencias[i] - hz) <= margen && amplitudes[i] > mejor) mejor = amplitudes[i]
        }
        return if (mejor <= 0.0) SIN_PARCAL_DB else maxOf(SIN_PARCAL_DB, 20.0 * log10(mejor))
    }

    /** Cuanto explica [hz] los parciales que hay. */
    fun puntuar(hz: Double, frecuencias: DoubleArray, amplitudes: DoubleArray): Puntuada {
        if (hz <= 0.0) return Puntuada(hz, Double.NEGATIVE_INFINITY, 0, 0)
        val cuantos = min(ARMONICOS, floor(TECHO_HZ / hz).toInt())
        if (cuantos < 1) return Puntuada(hz, Double.NEGATIVE_INFINITY, 0, 0)
        var puntos = 0.0
        var con = 0
        for (n in 1..cuantos) {
            val a = nivel(n * hz, frecuencias, amplitudes)
            val m = nivel((n - 0.5) * hz, frecuencias, amplitudes)
            if (a > SIN_PARCAL_DB) con++
            puntos += a - m
        }
        return Puntuada(hz, puntos, con, cuantos)
    }

    /** Las frecuencias que se prueban: la lectura del detector y las fracciones del objetivo. */
    fun lista(lectura: Double, objetivos: DoubleArray): DoubleArray {
        val salida = ArrayList<Double>()
        if (lectura > 0.0) salida.add(lectura)
        for (o in objetivos) {
            if (o <= 0.0) continue
            for (r in FRACCIONES) {
                val f = o * r
                var repetida = false
                for (v in salida) if (abs(Musica.cents(f, v)) < 10.0) repetida = true
                if (!repetida) salida.add(f)
            }
        }
        return DoubleArray(salida.size) { salida[it] }
    }

    /** A partir de aqui la lectura ya no es la cuerda que se esta afinando. */
    const val LEJOS_CENTS = 100.0

    /** Una lectura a menos de esto de una octava del objetivo la arregla [Octava]. */
    const val OCTAVA_CENTS = 100.0

    /** Cuantos multiplos de una frecuencia se prueban para ver que parciales explica. */
    const val MULTIPLOS = 20

    /** El objetivo mas cercano a [lectura] y lo que dista, en cents. */
    fun masCercano(lectura: Double, objetivos: DoubleArray): Pair<Double, Double> {
        var mejor = objetivos.firstOrNull() ?: 0.0
        var cents = Double.MAX_VALUE
        for (o in objetivos) {
            if (o <= 0.0) continue
            val c = Musica.cents(lectura, o)
            if (abs(c) < abs(cents)) { mejor = o; cents = c }
        }
        return Pair(mejor, cents)
    }

    /** Si la lectura es la misma nota una octava arriba o abajo: eso lo arregla [Octava], no se descarta. */
    fun esOctava(cents: Double): Boolean = abs(abs(cents) - 1200.0) <= OCTAVA_CENTS

    /**
     * Cuantas parciales caen en un multiplo entero de [hz].
     *
     * Es la pregunta al reves que la puntuacion: no cuanto explica [hz] de todo
     * lo que hay, sino cuantas de las parciales que hay son suyas. Sirve para
     * distinguir un enganche de una nota muy desafinada: si todas las parciales
     * de la lectura tambien son armonicos del objetivo, la lectura es un
     * enganche; si no, es otra frecuencia de verdad.
     */
    fun explica(hz: Double, frecuencias: DoubleArray, amplitudes: DoubleArray): Int {
        if (hz <= 0.0) return 0
        var cuenta = 0
        for (i in frecuencias.indices) {
            if (amplitudes[i] <= 0.0) continue
            val n = Math.round(frecuencias[i] / hz)
            if (n < 1 || n > MULTIPLOS) continue
            if (abs(Musica.cents(frecuencias[i], hz * n)) <= 40.0) cuenta++
        }
        return cuenta
    }

    /**
     * Confirma la lectura del detector o la descarta.
     *
     * El orden de las reglas:
     *
     * 1. La lectura tiene que ser la que mejor explica los armonicos que hay,
     *    entre ella y las fracciones del objetivo. Si otra gana por [MARGEN_DB],
     *    la lectura no es la nota.
     * 2. Si explica menos de [PARCIALES_MINIMAS] armonicos y esta a mas de
     *    [LEJOS_CENTS] del objetivo (sin ser una octava), se mira si sus
     *    parciales son todas armonicos del objetivo: si lo son, es un enganche a
     *    un armonico de la cuerda y no la cuerda. Asi cae el 137,35 Hz del Mi
     *    (+884 cents, explica 4 de 7 y sus parciales son el 5º y el 10º del Mi),
     *    y pasa una nota muy desafinada de verdad, cuyas parciales no son
     *    multiplos del objetivo.
     *
     * Cuando se descarta no se inventa otra nota: la app se queda con la ultima
     * lectura buena, que es lo que pidio Jose ("cuando la evidencia es pobre, no
     * cambiar").
     */
    fun confirmar(lectura: Double, objetivos: DoubleArray, frecuencias: DoubleArray, amplitudes: DoubleArray): Decision {
        if (lectura <= 0.0) return Decision(false, "sin lectura", null, null)
        val suya = puntuar(lectura, frecuencias, amplitudes)
        val (objetivo, cents) = masCercano(lectura, objetivos)
        val puntuadas = lista(lectura, objetivos).map { puntuar(it, frecuencias, amplitudes) }
        val otras = puntuadas.filter { abs(Musica.cents(it.hz, lectura)) >= 10.0 }
        val ganadora = otras.maxByOrNull { it.puntos }
        val lejos = abs(cents) > LEJOS_CENTS && !esOctava(cents)
        // 1. Otra candidata explica mejor los armonicos.
        if (ganadora != null && ganadora.puntos > suya.puntos + MARGEN_DB) {
            return Decision(
                false,
                "no es la mejor explicacion: gana " + fmt(ganadora.hz) + " Hz por " + fmt(ganadora.puntos - suya.puntos) + " dB",
                suya, ganadora
            )
        }
        // 2. Pocos armonicos y lejos: si sus parciales son del objetivo, es un enganche.
        if (lejos && suya.parciales < PARCIALES_MINIMAS) {
            val delObjetivo = explica(objetivo, frecuencias, amplitudes)
            if (delObjetivo >= suya.parciales && suya.parciales > 0) {
                return Decision(
                    false,
                    "enganche a un armonico de la cuerda: " + suya.parciales + " de " + suya.huecos +
                        " armonicos, todos del objetivo, y " + fmt(abs(cents)) + " cents lejos",
                    suya, ganadora
                )
            }
        }
        return Decision(true, "ok", suya, ganadora)
    }

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
}

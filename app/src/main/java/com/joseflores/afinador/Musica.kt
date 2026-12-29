package com.joseflores.afinador

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/** Una cuerda del instrumento: su numero (como la cuentan los guitarristas) y su nota. */
data class Cuerda(val numero: Int, val nota: String, val cientifica: String, val midi: Int)

data class Afinacion(val nombre: String, val cuerdas: List<Cuerda>) {
    val masGrave: Cuerda get() = cuerdas.first()
}

object Afinaciones {

    val guitarra = Afinacion(
        "Guitarra",
        listOf(
            Cuerda(6, "Mi 2", "E2", 40),
            Cuerda(5, "La 2", "A2", 45),
            Cuerda(4, "Re 3", "D3", 50),
            Cuerda(3, "Sol 3", "G3", 55),
            Cuerda(2, "Si 3", "B3", 59),
            Cuerda(1, "Mi 4", "E4", 64)
        )
    )

    val bajo4 = Afinacion(
        "Bajo de 4",
        listOf(
            Cuerda(4, "Mi 1", "E1", 28),
            Cuerda(3, "La 1", "A1", 33),
            Cuerda(2, "Re 2", "D2", 38),
            Cuerda(1, "Sol 2", "G2", 43)
        )
    )

    val bajo5 = Afinacion(
        "Bajo de 5",
        listOf(
            Cuerda(5, "Si 0", "B0", 23),
            Cuerda(4, "Mi 1", "E1", 28),
            Cuerda(3, "La 1", "A1", 33),
            Cuerda(2, "Re 2", "D2", 38),
            Cuerda(1, "Sol 2", "G2", 43)
        )
    )

    val bajo6 = Afinacion(
        "Bajo de 6",
        listOf(
            Cuerda(6, "Si 0", "B0", 23),
            Cuerda(5, "Mi 1", "E1", 28),
            Cuerda(4, "La 1", "A1", 33),
            Cuerda(3, "Re 2", "D2", 38),
            Cuerda(2, "Sol 2", "G2", 43),
            Cuerda(1, "Do 3", "C3", 48)
        )
    )

    /** Re grave: la sexta baja de Mi a Re. */
    val guitarraReGrave = Afinacion(
        "Guitarra en Re grave",
        listOf(
            Cuerda(6, "Re 2", "D2", 38),
            Cuerda(5, "La 2", "A2", 45),
            Cuerda(4, "Re 3", "D3", 50),
            Cuerda(3, "Sol 3", "G3", 55),
            Cuerda(2, "Si 3", "B3", 59),
            Cuerda(1, "Mi 4", "E4", 64)
        )
    )

    /** Medio tono abajo: todas las cuerdas bajan un semitono. */
    val guitarraMedioTonoAbajo = Afinacion(
        "Guitarra medio tono abajo",
        listOf(
            Cuerda(6, "Mi bemol 2", "Eb2", 39),
            Cuerda(5, "La bemol 2", "Ab2", 44),
            Cuerda(4, "Re bemol 3", "Db3", 49),
            Cuerda(3, "Sol bemol 3", "Gb3", 54),
            Cuerda(2, "Si bemol 3", "Bb3", 58),
            Cuerda(1, "Mi bemol 4", "Eb4", 63)
        )
    )

    /** DADGAD: la afinacion de la musica celta y de mucha guitarra acustica. */
    val guitarraDadgad = Afinacion(
        "Guitarra en DADGAD",
        listOf(
            Cuerda(6, "Re 2", "D2", 38),
            Cuerda(5, "La 2", "A2", 45),
            Cuerda(4, "Re 3", "D3", 50),
            Cuerda(3, "Sol 3", "G3", 55),
            Cuerda(2, "La 3", "A3", 57),
            Cuerda(1, "Re 4", "D4", 62)
        )
    )

    /** Sol abierto: la de los bluseros. */
    val guitarraSolAbierto = Afinacion(
        "Guitarra en Sol abierto",
        listOf(
            Cuerda(6, "Re 2", "D2", 38),
            Cuerda(5, "Sol 2", "G2", 43),
            Cuerda(4, "Re 3", "D3", 50),
            Cuerda(3, "Sol 3", "G3", 55),
            Cuerda(2, "Si 3", "B3", 59),
            Cuerda(1, "Re 4", "D4", 62)
        )
    )

    /** Bajo en Re grave: la cuarta baja de Mi a Re. */
    val bajoReGrave = Afinacion(
        "Bajo de 4 en Re grave",
        listOf(
            Cuerda(4, "Re 1", "D1", 26),
            Cuerda(3, "La 1", "A1", 33),
            Cuerda(2, "Re 2", "D2", 38),
            Cuerda(1, "Sol 2", "G2", 43)
        )
    )

    val todas = listOf(
        guitarra, guitarraReGrave, guitarraMedioTonoAbajo, guitarraDadgad, guitarraSolAbierto,
        bajo4, bajo5, bajo6, bajoReGrave
    )

    fun porNombre(nombre: String): Afinacion = todas.firstOrNull { it.nombre == nombre } ?: guitarra

    fun esBajo(a: Afinacion): Boolean = a.nombre.startsWith("Bajo")
}

object Musica {

    const val A4_DEFECTO = 440.0

    /** Frecuencia de una nota MIDI, con la referencia de La 4 que se elija. */
    fun frecuencia(midi: Int, a4: Double = A4_DEFECTO): Double =
        a4 * 2.0.pow((midi - 69) / 12.0)

    /** Diferencia en cents entre dos frecuencias. */
    fun cents(frecuencia: Double, objetivo: Double): Double =
        1200.0 * ln(frecuencia / objetivo) / ln(2.0)

    /**
     * Cuantos periodos de la nota tiene que abarcar la ventana de analisis.
     *
     * Eran dieciseis para todo, que es lo que usa py-tuner por defecto, y con la
     * guitarra salia una ventana de 16384 muestras: 341 ms antes de la primera
     * lectura, que es lo que se siente como "tarda". Con ocho periodos el error
     * mediano sigue por debajo de medio cent (con siete ya lo esta; TuneLit pide
     * cuatro como minimo absoluto) y la ventana de la guitarra baja a la mitad.
     * Al bajo se le dan diez: el mismo margen sobre el minimo, y el Si 0 queda
     * en 16384 (341 ms) en vez de 32768.
     *
     * La dispersion entre lecturas crece al bajar periodos; la mediana de cinco
     * de Estabilidad es lo que la contiene.
     */
    const val PERIODOS_GUITARRA = 8.0
    const val PERIODOS_BAJO = 10.0

    /** De aqui para abajo se considera cuerda grave de bajo: Mi 1 son 41,2 Hz. */
    const val CORTE_BAJO_HZ = 60.0

    /** Los periodos que se le piden a esta nota. */
    fun periodos(objetivo: Double): Double =
        if (objetivo >= CORTE_BAJO_HZ) PERIODOS_GUITARRA else PERIODOS_BAJO

    /**
     * Ventana de analisis: la mas chica que contiene los periodos de la nota,
     * redondeada a potencia de dos para poder usar la FFT. Con la cuenta nueva:
     * Mi 2 de guitarra 8192 (171 ms), La 2 y Re 3 4096 (85 ms), Sol 3 y arriba
     * 2048 (43 ms), Mi 1 y Si 0 del bajo 16384 (341 ms).
     */
    fun ventana(objetivo: Double, fs: Int = 48000): Int {
        val minimo = (periodos(objetivo) * fs / objetivo).toInt()
        var n = 2048
        while (n < minimo && n < 32768) n *= 2
        return n
    }

    /**
     * Salto entre lecturas: la ventana se refresca seguido sin recalcular todo
     * cada bloque. Va topado a 2048 muestras (42.7 ms, unas 23 lecturas por
     * segundo) para que alargar la ventana no haga mas lenta la respuesta: la
     * ventana larga da precision, el salto corto da frescura.
     */
    fun salto(ventana: Int): Int = minOf(2048, maxOf(512, ventana / 8))

    /**
     * Cual de las cuerdas de la afinacion es la que suena, para el modo
     * automatico. Devuelve el indice, los cents contra esa cuerda, y si la
     * coincidencia es de fiar. Si ninguna queda cerca, no se inventa: se
     * devuelve la mas cercana pero marcada como dudosa, para que la app lo diga
     * y el musico pueda corregir.
     */
    data class Coincidencia(val indice: Int, val cents: Double, val segura: Boolean)

    /**
     * Frecuencia contra la que se afina una cuerda, segun lo que se escuche.
     * En armonico es la misma nota una octava arriba.
     */
    fun objetivo(midi: Int, escucha: Escucha): Double = frecuencia(midi) * escucha.factor

    fun cuerdaMasCercana(f0: Double, afinacion: Afinacion, escucha: Escucha = Escucha.AL_AIR): Coincidencia? {
        if (f0 <= 0.0) return null
        var mejor = 0
        var mejorCents = Double.MAX_VALUE
        for ((i, c) in afinacion.cuerdas.withIndex()) {
            val d = cents(f0, frecuencia(c.midi) * escucha.factor)
            if (abs(d) < abs(mejorCents)) {
                mejor = i
                mejorCents = d
            }
        }
        var segura = abs(mejorCents) <= 100.0
        // En armonico hay un caso que se repite en las afinaciones abiertas: el
        // armonico de la cuerda grave cae justo donde la cuerda de arriba al
        // aire (en Re grave, el armonico del Re 2 es el Re 3 de la cuarta). Ahi
        // no se adivina: se marca dudosa y se le pide la cuerda.
        if (segura && escucha == Escucha.ARMONICO) {
            for ((i, c) in afinacion.cuerdas.withIndex()) {
                if (i == mejor) continue
                if (abs(cents(f0, frecuencia(c.midi))) <= 15.0) {
                    segura = false
                    break
                }
            }
        }
        return Coincidencia(mejor, mejorCents, segura)
    }

    /** Banda de entrada a "afinada". Sale de [Umbral], para que sea una sola constante. */
    fun bandaEntra(objetivo: Double): Double = Umbral.precision.cents.toDouble()

    /** Banda de salida de "afinada": mas ancha que la de entrada, por la histeresis. */
    fun bandaSale(objetivo: Double): Double = Umbral.SALIR

    /** Tiempo que la lectura tiene que mantenerse dentro de la ventana. Sale de [Umbral]. */
    fun sostenidoMs(objetivo: Double): Long = Umbral.ESTABLE_MS
}

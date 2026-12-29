package com.joseflores.afinador

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * El estrobo que se oye: pulsos que dicen donde esta la cuerda.
 *
 * Es el modelo del afinador Twangle. Jose lo encontro en su pagina y aprobo
 * copiarlo el 29 de diciembre: "si no es tan dificil creo que estaria bien
 * copiar el modelo".
 *
 * De Twangle se copia el modelo, NO el codigo. Su licencia es GPL-3.0 y este
 * afinador es cerrado, asi que ni una linea suya entra aqui: lo que se copia es
 * la idea, que no tiene dueno. Un pulso grave mientras la cuerda esta baja, uno
 * agudo mientras esta alta, mas espaciados segun se acerca, y un acorde suave
 * al llegar.
 *
 * Lo que dice cada pulso:
 * - La ALTURA dice el lado: grave si la cuerda esta baja, agudo si esta alta.
 *   Es lo mismo que hace Twangle ("the beat is where the string is",
 *   GuideSounds.kt:17-18) y lo que pide la sonificacion: decir el estado y no
 *   la correccion (Frontiers 2017, doi 10.3389/fnins.2017.00463).
 * - El TIEMPO entre pulsos dice la distancia: [INTERVALO_LEJOS_S] a
 *   [LEJOS_CENTS] cents o mas, [INTERVALO_CERCA_S] en el borde de la ventana.
 * - La DURACION del pulso acompaña: [DURACION_LEJOS_S] lejos,
 *   [DURACION_CERCA_S] cerca, en [NIVELES] escalones.
 *
 * POR QUE EL TEMPO NO ES EL DE ELLOS. Twangle pulsa cada 0,6 s lejos y 1,3 s
 * cerca, porque decide en 250 ms. Nosotros decidimos en [Umbral.ESTABLE_MS]
 * (400 ms), asi que entre pulso y pulso hay que dejar oir la cuerda ese tiempo.
 * Cada pulso nos deja sordos lo que dura mas la cola del altavoz
 * ([Umbral.COLA_SORDERA_MS]): 0,35 s con el pulso corto y 0,49 s con el largo.
 * Con 0,6 s de separacion quedarian 0,25 s de escucha, y no llega. Con 1,0 s
 * quedan 0,65. Cerca, los 1,3 s de ellos ya dejaban 0,81 s, asi que el 1,6 que
 * se le dijo a Jose solo da mas aire; si al probarlo le parece lento, 1,3 ya
 * cumplia.
 *
 * LA ALTURA. La nota grave es la de la cuerda una sexta mayor por encima (5/3),
 * subida o bajada de octava hasta caer entre [PISO_HZ] y el doble: asi no cae
 * sobre un parcial de la cuerda y el altavoz del telefono la da. La aguda es
 * exactamente una octava por encima de la grave, y va [AGUDO_DB] dB mas floja
 * porque el oido y el altavoz hacen mas caso a lo agudo (los mismos numeros que
 * Twangle, GuideSounds.kt:36-40).
 *
 * EL ACORDE. Va en la nota de la cuerda, no en la del pulso: la cuerda subida
 * de octava hasta que el altavoz la da, con su octava encima, una sola vez y
 * [ACORDE_S] segundos. Jose, 29 de diciembre: "el acorde final va en la nota de
 * la cuerda, no en un tono generico". Asi el "afinada" de las tres variantes
 * suena en la misma nota. El largo es decision nuestra: el doble del pulso mas
 * largo, para que no se pueda tomar por un pulso.
 */
object EstroboSonoro {

    /** Separacion entre pulsos lejos: 30 cents o mas. */
    const val INTERVALO_LEJOS_S = 1.0

    /** Separacion entre pulsos en el borde de la ventana de afinada. */
    const val INTERVALO_CERCA_S = 1.6

    /** Donde la separacion deja de crecer. */
    const val LEJOS_CENTS = 30.0

    /** Lo que dura un pulso lejos y cerca. */
    const val DURACION_LEJOS_S = 0.20
    const val DURACION_CERCA_S = 0.34

    /** Cuantos largos distintos hay entre el pulso de lejos y el de cerca. */
    const val NIVELES = 5

    /** La octava en la que se ponen los pulsos: de aqui al doble. */
    const val PISO_HZ = 305.0

    /** Cuanto mas flojo va el pulso agudo que el grave. */
    const val AGUDO_DB = 3.7

    /** Lo que dura el acorde de llegada. */
    const val ACORDE_S = 0.5

    /** Un pulso: la nota y un poco de su octava, como el de Twangle. */
    val ARMONICOS_PULSO = doubleArrayOf(1.0, 0.12)

    /** El acorde: la nota y su octava, mas floja. */
    val ARMONICOS_ACORDE = doubleArrayOf(1.0, 0.08)

    /** Cuanto mas flojo suena el agudo, en veces y no en dB. */
    val AGUDO_RELATIVO: Double = 10.0.pow(-AGUDO_DB / 20.0)

    /**
     * Que tan cerca esta la cuerda: 0 a [LEJOS_CENTS] cents o mas, 1 en el
     * borde de la ventana o dentro. NaN (sin lectura) cuenta como 0.
     */
    fun cercania(cents: Double, borde: Double): Double {
        if (cents.isNaN()) return 0.0
        val tramo = LEJOS_CENTS - borde
        if (tramo <= 0.0) return 0.0
        return 1.0 - ((abs(cents) - borde) / tramo).coerceIn(0.0, 1.0)
    }

    /** Segundos hasta el pulso siguiente. */
    fun intervaloS(cents: Double, borde: Double): Double {
        val t = 1.0 - cercania(cents, borde)
        return INTERVALO_CERCA_S + t * (INTERVALO_LEJOS_S - INTERVALO_CERCA_S)
    }

    /** Lo que dura el pulso, en segundos. */
    fun duracionS(cents: Double, borde: Double): Double =
        DURACION_LEJOS_S + cercania(cents, borde) * (DURACION_CERCA_S - DURACION_LEJOS_S)

    /** El escalon de duracion, de 0 (lejos) a [NIVELES] - 1 (cerca). */
    fun nivelDe(cents: Double, borde: Double): Int =
        (cercania(cents, borde) * (NIVELES - 1)).roundToInt()

    /**
     * La nota del pulso grave para una cuerda afinada en [objetivoHz]: una
     * sexta mayor por encima, en la octava que va de [PISO_HZ] a su doble.
     */
    fun graveHz(objetivoHz: Double): Double {
        var hz = objetivoHz * 5.0 / 3.0
        while (hz < PISO_HZ) hz *= 2.0
        while (hz >= 2.0 * PISO_HZ) hz /= 2.0
        return hz
    }

    /** La nota del pulso agudo: una octava por encima de la grave. */
    fun agudoHz(objetivoHz: Double): Double = 2.0 * graveHz(objetivoHz)

    /**
     * El pulso que toca: grave si la cuerda esta baja, agudo si esta alta. La
     * duracion sale de lo lejos que este, y el agudo va mas flojo.
     */
    fun pulso(objetivoHz: Double, grave: Boolean, cents: Double, borde: Double, fs: Int = Sonidos.FS): FloatArray {
        val ms = (duracionS(cents, borde) * 1000.0).roundToInt()
        val hz = if (grave) graveHz(objetivoHz) else agudoHz(objetivoHz)
        val nivel = Avisos.NIVEL * (if (grave) 1.0 else AGUDO_RELATIVO)
        return Avisos.muestras(listOf(NotaAviso(hz, ms)), fs, nivel, ARMONICOS_PULSO, 0)
    }

    /**
     * La nota de la cuerda subida de octava hasta que el altavoz del telefono la
     * da: la misma cuenta que hace el aviso de afinada de las otras dos
     * variantes (Avisos.PISO_ACORDE_HZ).
     */
    fun notaDeLaCuerdaHz(objetivoHz: Double): Double {
        var hz = objetivoHz
        while (hz < Avisos.PISO_ACORDE_HZ) hz *= 2.0
        return hz
    }

    /** El acorde de llegada: la nota de la cuerda con su octava, una sola vez. */
    fun acorde(objetivoHz: Double, fs: Int = Sonidos.FS): FloatArray {
        val ms = (ACORDE_S * 1000.0).roundToInt()
        return Avisos.muestras(
            listOf(NotaAviso(notaDeLaCuerdaHz(objetivoHz), ms)), fs, Avisos.NIVEL, ARMONICOS_ACORDE, 0
        )
    }
}

package com.joseflores.afinador

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Como se reparten y como se nombran los botones de cuerda.
 *
 * Las cuerdas se tocan de izquierda a derecha, tres por fila. Jose, 29 de
 * diciembre: lo vio en otro afinador y lo quiere asi, porque la lista de seis
 * botones seguidos le quitaba sitio a la barra de abajo.
 *
 * El boton muestra lo que cabe ("1 Mi 2") y el lector de pantalla dice la frase
 * completa ("Cuerda 1, Mi 2, elegida"). Asi cada boton se lee una sola vez, en
 * orden, y con letra grande del sistema no se corta el nombre: lo que se encoge
 * es el texto de dentro, no la palabra que se oye.
 *
 * Esta aqui, y no dentro de la pantalla, para poder probarlo sin telefono: el
 * reparto en filas y las dos frases son texto y numeros, nada de Compose.
 */
object Rotulos {

    /** Cuerdas por fila. Con seis cuerdas son dos filas de tres. */
    const val POR_FILA = 3

    /**
     * Reparte los indices de las cuerdas en filas de como mucho [porFila], lo
     * mas parejas posible: seis cuerdas dan 3 y 3, cinco dan 3 y 2, cuatro dan 2
     * y 2. Nunca deja una fila con una sola cuerda si se puede repartir mejor.
     *
     * Los indices salen en orden, asi que el lector de pantalla los lee del 1 al
     * 6 sin que haya que tocar nada.
     */
    fun filas(total: Int, porFila: Int = POR_FILA): List<List<Int>> {
        if (total <= 0 || porFila <= 0) return emptyList()
        val cuantas = (total + porFila - 1) / porFila
        val base = total / cuantas
        val sobran = total % cuantas
        val salida = ArrayList<List<Int>>(cuantas)
        var i = 0
        for (f in 0 until cuantas) {
            val tam = base + if (f < sobran) 1 else 0
            val fila = ArrayList<Int>(tam)
            for (k in 0 until tam) {
                fila.add(i)
                i++
            }
            salida.add(fila)
        }
        return salida
    }

    /** Lo que se ve en el boton: "1 Mi 2". */
    fun corta(c: Cuerda): String = c.numero.toString() + " " + c.nota

    /** Lo que dice el lector en la pestana de sonidos: "Cuerda 1, Mi 2, elegida". */
    fun descripcion(c: Cuerda, sufijo: String): String =
        "Cuerda " + c.numero + ", " + c.nota + sufijo

    /**
     * Lo que dice el lector de pantalla al llegar al indicador del afinador.
     *
     * Una sola frase con lo que la aguja muestra y el numero, porque lo que hay
     * dentro del indicador esta dibujado y no es un nodo accesible
     * (Indicador.kt:35-37). El numero va sin signo: el lado ya lo dice la
     * palabra.
     */
    fun indicador(aviso: Aviso, cents: Double, detalle: String): String {
        val cuantos = abs(cents).roundToInt()
        val frase = when (aviso) {
            Aviso.AFINADA -> "Indicador en el centro, afinada"
            Aviso.BAJA -> "Indicador a la izquierda, " + cuantos + " cents baja"
            Aviso.ALTA -> "Indicador a la derecha, " + cuantos + " cents alta"
            Aviso.NINGUNO -> "Indicador casi en el centro, " + cuantos + " cents"
            Aviso.SILENCIO, Aviso.INESTABLE -> "Indicador sin lectura"
        }
        // Del detalle solo se usa la frecuencia: los cents ya van dichos.
        val hz = soloHz(detalle)
        return if (hz.isEmpty()) frase + "." else frase + ", " + hz + "."
    }

    /**
     * La frecuencia del detalle, sin los cents: "110.0 Hz".
     *
     * El detalle viene como "+3 cents, 110.0 Hz"; la pantalla nueva los enseña
     * en dos renglones, el numero grande y la frecuencia debajo.
     */
    fun soloHz(detalle: String): String =
        if (detalle.endsWith(" Hz") && detalle.contains(", ")) detalle.substringAfter(", ") else detalle

    /**
     * El numero grande de cents que va debajo de la caja: "+3", "-3", "0".
     *
     * Vacio cuando no hay lectura: ahi la caja ya dice que nota espera, y un
     * cero seria mentira.
     */
    fun centsGrande(aviso: Aviso, cents: Double): String = when (aviso) {
        Aviso.SILENCIO, Aviso.INESTABLE -> ""
        Aviso.AFINADA -> "0"
        else -> String.format(java.util.Locale.US, "%+.0f", cents)
    }

    /** Lo que dice el lector al corregir la cuerda en automatico: "Es la cuerda 1, Mi 2". */
    fun descripcionAuto(c: Cuerda, marcada: Boolean): String =
        "Es la cuerda " + c.numero + ", " + c.nota + if (marcada) ", elegida" else ""
}

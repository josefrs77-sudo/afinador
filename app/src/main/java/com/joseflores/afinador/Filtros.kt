package com.joseflores.afinador

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class TipoFiltro { PASA_ALTOS, PASA_BAJOS, RANURA }

/**
 * Filtro de segundo orden (RBJ). Se usa para quitar el zumbido de la red, para
 * dejar pasar solo la zona de la cuerda y para amortiguar la resonancia de la
 * caja del instrumento.
 */
class Biquad(tipo: TipoFiltro, fs: Int, frecuencia: Double, q: Double = 0.707) {

    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    init {
        val f = min(frecuencia, fs * 0.49)
        val w0 = 2.0 * PI * f / fs
        val cw = cos(w0)
        val sw = sin(w0)
        val alfa = sw / (2.0 * q)
        val a0 = 1.0 + alfa
        when (tipo) {
            TipoFiltro.PASA_ALTOS -> {
                b0 = (1.0 + cw) / 2.0
                b1 = -(1.0 + cw)
                b2 = (1.0 + cw) / 2.0
            }
            TipoFiltro.PASA_BAJOS -> {
                b0 = (1.0 - cw) / 2.0
                b1 = 1.0 - cw
                b2 = (1.0 - cw) / 2.0
            }
            TipoFiltro.RANURA -> {
                b0 = 1.0
                b1 = -2.0 * cw
                b2 = 1.0
            }
        }
        a1 = -2.0 * cw / a0
        a2 = (1.0 - alfa) / a0
        b0 /= a0
        b1 /= a0
        b2 /= a0
    }

    fun procesar(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1
        x1 = x
        y2 = y1
        y1 = y
        return y
    }
}

/**
 * Cadena de limpieza previa a la deteccion: quita el zumbido de 50 y 60 Hz con
 * ranuras angostas (que no tocan los 55 Hz de la cuerda de la del bajo), deja
 * pasar de 0.5 veces la nota objetivo hacia arriba y corta arriba de doce
 * armonicos, para que los armonicos lejanos no confundan la octava.
 */
class Cadena(fs: Int, objetivo: Double, fsAnalisis: Int) {

    // Q 6: ranura ancha pero de timbre corto. Con Q alto la ranura sigue
    // sonando en 50/60 Hz un buen rato despues de cada puncion y ensucia la
    // lectura justo cuando empieza la nota.
    private val ranura50 = Biquad(TipoFiltro.RANURA, fs, 50.0, 6.0)
    private val ranura60 = Biquad(TipoFiltro.RANURA, fs, 60.0, 6.0)
    private val pasoAltos = Biquad(TipoFiltro.PASA_ALTOS, fs, maxOf(15.0, objetivo * 0.5))
    private val pasoBajos = Biquad(
        TipoFiltro.PASA_BAJOS,
        fs,
        min(objetivo * 12.0, fsAnalisis * 0.45)
    )

    fun procesar(x: Double): Double {
        var v = ranura50.procesar(x)
        v = ranura60.procesar(v)
        v = pasoAltos.procesar(v)
        return pasoBajos.procesar(v)
    }
}

/** Amortigua la resonancia de la caja del instrumento. */
class AmortiguadorCaja(fs: Int, frecuencia: Double, anchoCents: Double = 90.0) {

    private val filtro: Biquad

    init {
        val f = frecuencia.coerceIn(40.0, fs * 0.45)
        val q = (1.0 / (2.0 * Math.sinh(Math.log(2.0) / 2.0 * anchoCents / 100.0))).coerceIn(0.7, 12.0)
        filtro = Biquad(TipoFiltro.RANURA, fs, f, q)
    }

    fun procesar(x: Double): Double = filtro.procesar(x)
}

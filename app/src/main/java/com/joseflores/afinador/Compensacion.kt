package com.joseflores.afinador

import kotlin.math.log10
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * Compensacion de graves para el tono de referencia.
 *
 * El problema: un Mi grave y un Si medio, a la misma amplitud electrica, no
 * suenan igual de fuerte. El oido pierde sensibilidad en graves (curvas de
 * igual sonoridad de la norma ISO 226:2003) y el altavoz del telefono todavia
 * pierde mas. Jose lo describio exacto: Mi, La y Re se oyen bajos; Sol, Si y Mi
 * agudo estan bien. La norma dice lo mismo: respecto a Si 3 (247 Hz), a 60 fon
 * hacen falta +13.9 dB en Mi 2, +9.7 en La 2, +5.9 en Re 3 y solo +2.4 en Sol 3.
 *
 * Lo que se aplica: la curva de la norma, con dos limites de sentido comun.
 * Uno, no pasar de +9 dB, porque el altavoz de un telefono no da un Mi grave
 * fuerte sin deformarlo. Dos, no pasar de 2x (+6 dB) en la amplitud final, para
 * que la senal no sature. No se sube el volumen general de la app: solo se
 * empareja lo que suena mas bajo.
 */
object Compensacion {

    // Frecuencias y niveles de la norma ISO 226:2003 (tabla 1).
    private val frecuencias = doubleArrayOf(
        20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
        200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
        2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0
    )
    private val exponente = doubleArrayOf(
        0.532, 0.506, 0.480, 0.455, 0.432, 0.409, 0.387, 0.367, 0.349, 0.330,
        0.315, 0.301, 0.288, 0.276, 0.267, 0.259, 0.253, 0.250, 0.246, 0.244,
        0.243, 0.243, 0.243, 0.242, 0.242, 0.245, 0.254, 0.271, 0.301
    )
    private val nivelUmbral = doubleArrayOf(
        -31.6, -27.2, -23.0, -19.1, -15.9, -13.0, -10.3, -8.1, -6.2, -4.5,
        -3.1, -2.0, -1.1, -0.4, 0.0, 0.3, 0.5, 0.0, -2.7, -4.1,
        -1.0, 1.7, 2.5, 1.2, -2.1, -7.1, -11.2, -10.7, -3.1
    )
    private val umbralAudicion = doubleArrayOf(
        78.5, 68.7, 59.5, 51.1, 44.0, 37.5, 31.5, 26.5, 22.1, 17.9,
        14.4, 11.4, 8.6, 6.2, 4.4, 3.0, 2.2, 2.4, 3.5, 1.7,
        -1.3, -4.2, -6.0, -5.4, -1.5, 6.0, 12.6, 13.9, 12.3
    )

    /** Nivel de presion sonora de un tono puro para que suene a [fon] fon. */
    fun nivel(frecuencia: Double, fon: Double = 60.0): Double {
        val f = frecuencia.coerceIn(frecuencias.first(), frecuencias.last())
        var i = 0
        while (i < frecuencias.size - 2 && frecuencias[i + 1] < f) i++
        val j = i + 1
        val t = if (frecuencias[j] > frecuencias[i]) {
            (ln(f) - ln(frecuencias[i])) / (ln(frecuencias[j]) - ln(frecuencias[i]))
        } else {
            0.0
        }
        val a = exponente[i] + t * (exponente[j] - exponente[i])
        val l = nivelUmbral[i] + t * (nivelUmbral[j] - nivelUmbral[i])
        val tf = umbralAudicion[i] + t * (umbralAudicion[j] - umbralAudicion[i])
        val af = 4.47e-3 * (10.0.pow(0.025 * fon) - 1.15) +
            (0.4 * 10.0.pow((tf + l) / 10.0 - 9.0)).pow(a)
        return (10.0 / a) * log10(af) - l + 94.0
    }

    /** Cuanto hay que subir una nota grave, en dB, respecto a la referencia. */
    fun decibelios(frecuencia: Double, referencia: Double = 246.94): Double =
        (nivel(frecuencia) - nivel(referencia)).coerceAtLeast(0.0)

    /** Ganancia lineal, con los dos topes: +9 dB de correccion y 2x de amplitud. */
    fun factor(frecuencia: Double, referencia: Double = 246.94): Double {
        val db = min(decibelios(frecuencia, referencia), 9.0)
        return min(10.0.pow(db / 20.0), 2.0)
    }
}

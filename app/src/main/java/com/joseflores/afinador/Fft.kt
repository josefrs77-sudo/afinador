package com.joseflores.afinador

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Transformada de Fourier rapida, tamanos potencia de dos. */
object Fft {

    fun transformar(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        require(n > 0 && (n and (n - 1)) == 0) { "el tamano debe ser potencia de dos" }
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var largo = 2
        while (largo <= n) {
            val angulo = -2.0 * PI / largo
            val wr = cos(angulo)
            val wi = sin(angulo)
            var inicio = 0
            while (inicio < n) {
                var cr = 1.0
                var ci = 0.0
                val mitad = largo / 2
                for (k in 0 until mitad) {
                    val i1 = inicio + k
                    val i2 = i1 + mitad
                    val ur = re[i1]
                    val ui = im[i1]
                    val vr = re[i2] * cr - im[i2] * ci
                    val vi = re[i2] * ci + im[i2] * cr
                    re[i1] = ur + vr
                    im[i1] = ui + vi
                    re[i2] = ur - vr
                    im[i2] = ui - vi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                inicio += largo
            }
            largo = largo shl 1
        }
    }

    fun inversa(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        for (i in 0 until n) im[i] = -im[i]
        transformar(re, im)
        for (i in 0 until n) {
            re[i] /= n
            im[i] = -im[i] / n
        }
    }

    /** Magnitud del espectro de una senal, con ventana de Hann y relleno de ceros. */
    fun magnitudes(x: DoubleArray, n: Int): DoubleArray {
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        val copia = minOf(x.size, n)
        for (i in 0 until copia) {
            val w = if (copia > 1) 0.5 - 0.5 * cos(2.0 * PI * i / (copia - 1)) else 1.0
            re[i] = x[i] * w
        }
        transformar(re, im)
        val salida = DoubleArray(n / 2)
        for (i in salida.indices) salida[i] = sqrt(re[i] * re[i] + im[i] * im[i])
        return salida
    }
}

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
     * La variante de pitido: una nota sola por aviso, sin armonicos.
     *
     * Los numeros son los que Jose escucho en "avisos 4 pitido.wav" el 28 de
     * diciembre. El nivel y las duraciones todavia no son definitivos: estan
     * aqui juntos, en estas listas y en las dos constantes de abajo, para que
     * cambiarlos sea un solo sitio.
     *
     * Sin armonicos a proposito: un seno pelado suena a maquina, que es lo que
     * busca esta variante, corta y discreta. La direccion sigue siendo la misma
     * que en las notas: si la cuerda esta baja, el pitido es mas grave que el
     * de bajar, y se aprende igual.
     */
    val PITIDO_SUBIR = listOf(NotaAviso(466.16, 120))

    /** Hay que bajar: un pitido mas agudo y solo. */
    val PITIDO_BAJAR = listOf(NotaAviso(698.46, 120))

    /** Afinada: dos pitidos iguales, el segundo largo. */
    val PITIDO_AFINADA = listOf(NotaAviso(587.33, 90), NotaAviso(587.33, 140))

    /** Octava equivocada: dos pitidos que bajan. */
    val PITIDO_OCTAVA = listOf(NotaAviso(587.33, 120), NotaAviso(392.00, 120))

    /**
     * Fuerza de la variante de pitido, medida como valor eficaz.
     *
     * Jose, 28 de diciembre: el pitido "se oye mas bajo" que las notas. Se sube
     * de 0,10 a 0,14 (+2,9 dB), medido: de -20,0 a -17,1 dBFS de valor eficaz y
     * de -15,8 a -12,9 de pico, con 12,9 dB de margen hasta el fondo de escala.
     * Lo acerca a las notas (0,15) sin llegar: el pitido tiene que seguir siendo
     * mas discreto que el aviso de notas.
     *
     * El nivel de las notas no se toca.
     */
    const val NIVEL_PITIDO = 0.14

    /** El pitido es un seno: solo la fundamental, sin parciales. */
    val ARMONICOS_PITIDO = doubleArrayOf(1.0)

    /** Separacion entre pitidos de un mismo aviso: mas larga que entre notas, para que se cuenten. */
    const val SEPARACION_PITIDO_MS = 50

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
    fun muestras(
        notas: List<NotaAviso>,
        fs: Int = Sonidos.FS,
        nivel: Double = NIVEL,
        armonicos: DoubleArray = ARMONICOS,
        separacionMs: Int = SEPARACION_MS
    ): FloatArray {
        val partes = ArrayList<FloatArray>()
        for ((i, n) in notas.withIndex()) {
            if (i > 0) partes.add(FloatArray(separacionMs * fs / 1000))
            partes.add(nota(n, fs, armonicos))
        }
        return nivelar(Sonidos.unir(*partes.toTypedArray()), nivel)
    }

    /**
     * Las muestras del aviso que toca, en la variante elegida.
     *
     * Devuelve null cuando ese aviso no tiene sonido propio: NINGUNO, SILENCIO
     * e INESTABLE no suenan, y "casi" lo dice la voz, no un sonido.
     */
    fun muestras(aviso: Aviso, variante: VarianteAviso, fs: Int = Sonidos.FS): FloatArray? {
        if (variante == VarianteAviso.PITIDO) {
            val pitido = when (aviso) {
                Aviso.BAJA -> PITIDO_SUBIR
                Aviso.ALTA -> PITIDO_BAJAR
                Aviso.AFINADA -> PITIDO_AFINADA
                Aviso.OCTAVA_ABAJO, Aviso.OCTAVA_ARRIBA -> PITIDO_OCTAVA
                else -> return null
            }
            return muestras(pitido, fs, NIVEL_PITIDO, ARMONICOS_PITIDO, SEPARACION_PITIDO_MS)
        }
        val notas = when (aviso) {
            Aviso.BAJA -> SUBIR
            Aviso.ALTA -> BAJAR
            Aviso.AFINADA -> AFINADA
            Aviso.OCTAVA_ABAJO, Aviso.OCTAVA_ARRIBA -> OCTAVA
            else -> return null
        }
        return muestras(notas, fs)
    }

    /** Una nota con timbre de instrumento y envolvente suave, sin chasquido. */
    private fun nota(n: NotaAviso, fs: Int, armonicos: DoubleArray): FloatArray {
        val total = n.ms * fs / 1000
        val ataque = maxOf(1, (0.010 * fs).toInt())
        val caida = maxOf(1, (0.035 * fs).toInt())
        val salida = FloatArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / fs
            var s = 0.0
            for (h in armonicos.indices) {
                val f = n.frecuencia * (h + 1)
                if (f < fs * 0.45) s += armonicos[h] * sin(2.0 * PI * f * t)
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

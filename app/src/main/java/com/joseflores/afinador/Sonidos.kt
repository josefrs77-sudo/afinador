package com.joseflores.afinador

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Los timbres del tono de referencia.
 *
 * El organo suave es el de fabrica: fundamental fuerte y tres armonicos suaves,
 * que es lo que mejor se oye en el altavoz de un telefono y lo que deja contar
 * los batidos sin confusion de octava.
 *
 * El oscilador son las tres ondas clasicas, cada una con su contenido de
 * armonicos: el seno solo tiene la fundamental, el triangular tiene los
 * armonicos impares que caen muy rapido, y el diente de sierra los tiene todos
 * cayendo despacio. Es la misma nota con distinto brillo.
 */
enum class Timbre(val etiqueta: String) {
    ORGANO("Organo suave"),
    OSCILADOR_SENO("Oscilador, seno"),
    OSCILADOR_TRIANGULAR("Oscilador, triangular"),
    OSCILADOR_DIENTE("Oscilador, diente de sierra"),
    CUERDA("Cuerda sostenida");

    /** Las ondas que casi no tienen armonicos se pierden en el altavoz si la nota es grave. */
    val necesitaArmonicos: Boolean
        get() = this == OSCILADOR_SENO || this == OSCILADOR_TRIANGULAR

    companion object {
        /** Debajo de esta frecuencia el altavoz del telefono ya no da la fundamental. */
        const val LIMITE_ALTAVOZ = 200.0
    }
}

/**
 * Sonidos de la app, generados muestra por muestra (no hay archivos de audio).
 *
 * Los avisos son tres, distintos entre si y hechos como earcons (ver [Avisos]):
 * dos notas que suben cuando la cuerda esta baja, dos que bajan cuando esta
 * alta, y tres que suben, la ultima larga, cuando queda afinada. Se distinguen
 * de oido sin mirar la pantalla, y el ritmo es lo que mas los separa.
 */
object Sonidos {

    const val FS = 48000

    /** Hay que subir: dos notas que suben (ver [Avisos]). */
    fun avisoSubir(): FloatArray = Avisos.muestras(Avisos.SUBIR)

    /** Hay que bajar: dos notas que bajan. */
    fun avisoBajar(): FloatArray = Avisos.muestras(Avisos.BAJAR)

    /** Afinada: tres notas que suben, la ultima larga. */
    fun avisoAfinada(): FloatArray = Avisos.muestras(Avisos.AFINADA)

    fun avisoAfinadaDoble(): FloatArray = unir(bip(880.0, 80), silencio(50), bip(880.0, 80))

    /** Octava equivocada: su propio ritmo, para no confundirlo con los otros. */
    fun avisoOctava(): FloatArray = Avisos.muestras(Avisos.OCTAVA)

    /**
     * El aviso que toca, en la variante elegida (notas o pitido). null cuando
     * ese aviso no tiene sonido propio.
     */
    fun aviso(aviso: Aviso, variante: VarianteAviso): FloatArray? =
        Avisos.muestras(aviso, variante)

    /**
     * Chasquido del modo automatico: muy corto y seco, siempre a la misma nota.
     * Un batido de cuerda sube y baja de volumen; un chasquido es un golpecito,
     * y asi no se confunden. La frecuencia es alta para que se oiga en cualquier
     * altavoz y no se mezcle con la cuerda.
     */
    /**
     * Ritmo de los chasquidos del modo automatico, en chasquidos por segundo.
     * Proporcional al error: 0.6 por cent, con tope de 8 por segundo y minimo
     * de medio. El tope no es 12 porque cada chasquido deja sordo al detector
     * unos 18 ms: con 8 por segundo se pierde menos de una sexta parte del
     * tiempo, con 12 se perdia un tercio. Por debajo de un cent no hay
     * chasquido: ese silencio es el equivalente sonoro del estrobo congelado.
     *
     * No se confunde con los batidos de la cuerda: los batidos van a
     * 0.000578 x frecuencia x cents, que en cuerdas de 41 a 330 Hz es como mucho
     * 0.19 x cents, o sea al menos tres veces mas lento que este pulso.
     */
    /**
     * Cuantos chasquidos por segundo, segun lo lejos que este la cuerda.
     *
     * Un chasquido por segundo por cada cent, que es la escala del estrobo de
     * py-tuner: un cent de desviacion, una franja por segundo, en cualquier
     * nota. El tope de ocho por segundo no es del estrobo, es nuestro: cada
     * chasquido deja sordo al microfono 18 ms, y ocho por segundo ya son 144 ms
     * de cada segundo. Mas que eso deja de sonar a ritmo y suena a ruido.
     */
    fun ritmoChasquido(cents: Double): Double {
        val error = kotlin.math.abs(cents)
        if (error < 1.0) return 0.0
        return error.coerceIn(1.0, 8.0)
    }

    fun chasquido(fs: Int = FS): FloatArray {
        val n = (0.008 * fs).toInt()
        val salida = FloatArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / fs
            val env = sin(PI * i.toDouble() / n)
            salida[i] = (0.32 * env * sin(2.0 * PI * 1200.0 * t)).toFloat()
        }
        return salida
    }

    fun bip(frecuencia: Double, ms: Int, amplitud: Double = 0.35, fs: Int = FS): FloatArray {
        val n = (ms * fs / 1000)
        val salida = FloatArray(n)
        val ataque = maxOf(1, (0.006 * fs).toInt())
        val caida = maxOf(1, (0.030 * fs).toInt())
        for (i in 0 until n) {
            val t = i.toDouble() / fs
            var env = 1.0
            if (i < ataque) env = i.toDouble() / ataque
            if (i > n - caida) env = minOf(env, (n - i).toDouble() / caida)
            salida[i] = (amplitud * env * sin(2.0 * PI * frecuencia * t)).toFloat()
        }
        return salida
    }

    fun acorde(frecuencias: DoubleArray, ms: Int, amplitud: Double, fs: Int = FS): FloatArray {
        val n = (ms * fs / 1000)
        val salida = FloatArray(n)
        val ataque = maxOf(1, (0.012 * fs).toInt())
        val caida = maxOf(1, (0.120 * fs).toInt())
        for (i in 0 until n) {
            var suma = 0.0
            for (f in frecuencias) suma += sin(2.0 * PI * f * i / fs)
            suma /= frecuencias.size
            var env = 1.0
            if (i < ataque) env = i.toDouble() / ataque
            if (i > n - caida) env = minOf(env, (n - i).toDouble() / caida)
            salida[i] = (amplitud * env * suma).toFloat()
        }
        return salida
    }

    fun silencio(ms: Int, fs: Int = FS): FloatArray = FloatArray(ms * fs / 1000)

    fun unir(vararg partes: FloatArray): FloatArray {
        var total = 0
        for (p in partes) total += p.size
        val salida = FloatArray(total)
        var pos = 0
        for (p in partes) {
            System.arraycopy(p, 0, salida, pos, p.size)
            pos += p.size
        }
        return salida
    }
}

/**
 * Tono de referencia sostenido: suena hasta que se pare, no es una muestra que
 * se apaga. Con un tono sostenido se puede afinar de oido por batidos, que es
 * el metodo mas exacto y no depende de que la app acierte.
 *
 * El organo suave (fundamental y tres armonicos suaves) es el timbre por
 * defecto: la fundamental manda, asi que no se confunde la octava, y los
 * armonicos le dan cuerpo para oirlo y para compararlo con la cuerda.
 */
class GeneradorTono(
    private val fs: Int,
    private val f0: Double,
    private val timbre: Timbre,
    private val modoTono: ModoTono = ModoTono.SOSTENIDO
) {

    private class Componente(val frecuencia: Double, val ganancia: Double)

    private val componentes: List<Componente>
    private val fases: DoubleArray
    private val ataqueMuestras = maxOf(1, (0.030 * fs).toInt())
    private var generadas = 0L

    /** Cuales de los componentes son la fundamental: esos no se asientan. */
    private var fundamental = BooleanArray(0)

    /**
     * En sostenido las parciales altas se asientan (se quedan en el 55 % en
     * 1.2 s) y la fundamental no se mueve: asi suena a cuerda en vez de a
     * oscilador pelado, y el batido se sigue oyendo igual de firme.
     */
    private val asentadoMuestras = (1.2 * fs).toLong()

    /** Pulsado: 2.5 s de nota y 1.2 s de silencio, y otra vez. */
    private val cicloMuestras = (3.7 * fs).toLong()
    private val notaMuestras = (2.5 * fs).toLong()
    private val ataquePulsoMuestras = maxOf(1, (0.005 * fs).toInt())

    init {
        val crudos = ArrayList<Componente>()
        when (timbre) {
            Timbre.OSCILADOR_SENO -> crudos.add(Componente(f0, 1.0))
            Timbre.OSCILADOR_TRIANGULAR -> {
                // Impares, cayendo como 1/n^2 y alternando el signo: asi sale
                // la triangular de verdad.
                var n = 1
                var signo = 1.0
                while (n <= 40 && f0 * n < fs * 0.45) {
                    crudos.add(Componente(f0 * n, signo / (n.toDouble() * n)))
                    signo = -signo
                    n += 2
                }
            }
            Timbre.OSCILADOR_DIENTE -> {
                // Todos los armonicos, cayendo como 1/n: el diente de sierra.
                var n = 1
                while (n <= 40 && f0 * n < fs * 0.45) {
                    crudos.add(Componente(f0 * n, 1.0 / n))
                    n++
                }
            }
            Timbre.ORGANO -> {
                val ganancias = doubleArrayOf(1.0, 0.35, 0.18, 0.10)
                for (i in ganancias.indices) {
                    val f = f0 * (i + 1)
                    if (f < fs * 0.45) crudos.add(Componente(f, ganancias[i]))
                }
            }
            Timbre.CUERDA -> {
                for (n in 1..8) {
                    val f = f0 * n
                    if (f >= fs * 0.45) break
                    val g = 1.0 / n.toDouble().pow(1.1)
                    // Dos copias muy poco desafinadas: dan el batido lento de una cuerda.
                    crudos.add(Componente(f - 0.2, g * 0.5))
                    crudos.add(Componente(f + 0.2, g * 0.5))
                }
            }
        }
        // Debajo de 90 Hz el altavoz del telefono no reproduce la fundamental.
        // Se atenua y se dejan los armonicos: el oido reconstruye la nota.
        val ajustados = ArrayList<Componente>()
        for (c in crudos) {
            var g = c.ganancia
            // Debajo de 90 Hz el altavoz no da la fundamental: se atenua y se
            // dejan los armonicos para que el oido reconstruya la nota. En las
            // ondas que solo tienen fundamental no hay nada que dejar, asi que
            // se sube el nivel para que al menos se oiga algo.
            if (f0 < 90.0 && c.frecuencia < f0 * 1.5) {
                g = if (timbre.necesitaArmonicos) g * 1.6 else g * 0.25
            }
            ajustados.add(Componente(c.frecuencia, g))
        }
        val suma = ajustados.sumOf { it.ganancia }
        // La compensacion de graves sube el conjunto, no solo la fundamental: lo
        // que se empareja es la fuerza con la que suena la nota.
        val compensacion = Compensacion.factor(f0)
        val escala = if (suma > 0.0) 0.45 * compensacion / suma else 0.0
        componentes = ajustados.map { Componente(it.frecuencia, it.ganancia * escala) }
        fases = DoubleArray(componentes.size)
        fundamental = BooleanArray(componentes.size) { componentes[it].frecuencia < f0 * 1.5 }
    }

    /**
     * Llena el arreglo con el tono, continuando la fase donde quedo.
     *
     * La frecuencia nunca cambia: ni en el ataque ni en el pulsado. Un tono de
     * referencia que arranca alto y baja le da al oido un blanco que se mueve,
     * y el afinador estaria pidiendo perseguir algo que no es la nota.
     */
    fun siguiente(destino: FloatArray, desde: Int = 0, cuantas: Int = destino.size) {
        val dosPi = 2.0 * PI
        for (i in desde until desde + cuantas) {
            var muestra = 0.0
            // Cuanto llevan sonando las parciales altas, para asentarlas.
            val progreso = (generadas.toDouble() / asentadoMuestras).coerceIn(0.0, 1.0)
            for (c in componentes.indices) {
                val ganancia = if (fundamental[c]) {
                    componentes[c].ganancia
                } else {
                    componentes[c].ganancia * (1.0 - 0.45 * progreso)
                }
                muestra += ganancia * sin(fases[c])
                fases[c] += dosPi * componentes[c].frecuencia / fs
                if (fases[c] > dosPi) fases[c] -= dosPi
            }
            var env = 1.0
            if (modoTono == ModoTono.PULSADO) {
                val dentro = generadas % cicloMuestras
                if (dentro >= notaMuestras) {
                    env = 0.0
                } else {
                    val t = dentro.toDouble() / fs
                    // Ataque corto y caida: las altas se apagan antes, como en
                    // una cuerda de verdad. La frecuencia no se toca.
                    val ataque = if (dentro < ataquePulsoMuestras) {
                        dentro.toDouble() / ataquePulsoMuestras
                    } else {
                        1.0
                    }
                    env = ataque * exp(-3.0 * t)
                }
            } else if (generadas < ataqueMuestras) {
                env = generadas.toDouble() / ataqueMuestras
            }
            destino[i] = (muestra * env).toFloat()
            generadas++
        }
    }
}

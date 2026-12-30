package com.joseflores.afinador

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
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
 *   sea muy distinto. Por eso son uno, uno y dos.
 * - La nota se acentua y la ultima se alarga, para que el aviso se sienta
 *   completo.
 * - El volumen queda en la misma franja en los tres: el volumen es lo que
 *   molesta, y no sirve para distinguir.
 *
 * La altura dice donde esta la cuerda, no lo que hay que hacer con ella: grave
 * cuando la cuerda esta baja (y hay que subirla), agudo cuando esta alta (y hay
 * que bajarla). Dos toques en la misma nota son "afinada".
 *
 * Las dos variantes tienen la misma forma desde el 29 de diciembre: un toque
 * para arriba o para abajo y dos toques para afinada. Lo que cambia entre
 * ellas es el timbre, la altura y el nivel, no la forma. Jose decidira con cual
 * se queda.
 *
 * El aviso de octava se fue el 28 de diciembre: Jose, "no necesito mas sonidos,
 * con solo tres: cuerda arriba, cuerda abajo y afinada". Nunca llego a sonar
 * (ver [Octava]): el detector pliega la octava antes de clasificar, asi que una
 * lectura una octava arriba o abajo se dice como "sube" o "baja" y se sigue
 * afinando.
 */
object Avisos {

    /**
     * Lo que suben los avisos, en dB. Jose lo aprobo el 30 de diciembre: "para
     * el los avisos estan bajos aunque no haya tonos de referencia de por medio,
     * y Twangle le suena mas fuerte". Despues aclaro que el volumen multimedia
     * estaba al 80 %, no al 20, asi que su queja se sostiene y la subida sube a
     * 6 dB. Se queda en 5, y esta es la cuenta.
     *
     * Antes de subirlos se midio la guia de Twangle, que es con lo que el
     * compara: su pulso grave, el mas fuerte de los tres sonidos, tiene el pico
     * en -12 dBFS y el valor eficaz en -19,4; el nuestro estaba en -11,0 de pico
     * y -16,5 de valor eficaz, o sea 2,9 dB por encima. Lo que Jose oye no es
     * nivel de muestras: su pulso dura 340 ms y el nuestro 170, y el suyo se
     * repite hasta tres veces por segundo mientras la cuerda esta fuera.
     *
     * Aun asi manda su oido. Con 6 dB el pico mas alto de todos los avisos, que
     * es el de la afinada de la cuerda en la variante de notas (lleva encima sus
     * 4 dB, [SUBIDA_AFINADA_DB]), llegaba a +0,2 dBFS: recortaba. Con 5 queda en
     * -0,8 dBFS, sin recortar, y el resto muy por debajo: las notas de subir y
     * bajar en -6,0 de pico y -11,5 de valor eficaz, los pitidos en -8,5 y -12,1,
     * el estrobo en -8,1 y -11,5. Contra Twangle quedamos 7,9 dB por encima en
     * valor eficaz.
     */
    const val SUBIDA_AVISOS_DB = 5.0

    /** [SUBIDA_AVISOS_DB] en veces. */
    const val GANANCIA_AVISOS = 1.7782794100389228

    /**
     * Las duraciones del aviso de afinada, que son dos toques.
     *
     * Jose, 30 de diciembre: "los pitidos de subir y bajar a 250 ms, y el
     * afinada a 300 ms, para acercarnos a los 340 de Twangle". Los dos toques
     * suman 300 con su separacion: 90 + 30 + 180 en notas y 90 + 50 + 160 en
     * pitido. El segundo sigue siendo el largo, que es lo que hace que se oiga
     * como "ya esta".
     */
    const val AFINADA_CORTA_MS = 90
    const val AFINADA_LARGA_MS = 180
    const val AFINADA_LARGA_PITIDO_MS = 160

    /**
     * La cuerda esta baja, hay que subirla: un solo toque, el grave.
     *
     * El toque es grave porque la cuerda esta baja, no porque haya que subir.
     * Jose, 29 de diciembre: "un toque agudo cuando la cuerda esta ALTA (hay
     * que bajarla), un toque grave cuando esta BAJA (hay que subirla)".
     */
    val SUBIR = listOf(NotaAviso(659.26, 170))

    /** La cuerda esta alta, hay que bajarla: un solo toque, el agudo. */
    val BAJAR = listOf(NotaAviso(783.99, 170))

    /**
     * Afinada cuando no se sabe la cuerda: dos toques en la misma nota, el
     * segundo largo. Cuando se sabe la cuerda, los dos toques van en su nota
     * (ver [afinadaDeLaCuerda]).
     */
    val AFINADA = listOf(
        NotaAviso(880.00, AFINADA_CORTA_MS, 1.0),
        NotaAviso(880.00, AFINADA_LARGA_MS, 0.85)
    )

    /**
     * La variante de pitido: una nota sola por aviso, sin armonicos.
     *
     * Jose, 28 de diciembre: "ponlos como debe de ser; y no modifiques el primer
     * sonido, solamente el de pitidos". Las notas se quedan exactamente como
     * estaban y el pitido sube un tono y medio (factor 1,5), que es lo que se
     * llevo a las dos WAV de esa tarde.
     *
     * Por que sube: por debajo de 500 Hz el altavoz del telefono casi no da
     * nada (medido en dos moviles, jeremyallin.blogspot.com/2015/05/
     * mobile-phone-speaker-frequency-response.html) y su zona fuerte esta entre
     * 600 y 1400 Hz (HTC One, soundandvision.com/content/
     * htc-one-video-and-audio-measurements-page-2). El pitido de subir estaba
     * en 466 Hz, justo en la zona sorda. La nota mas aguda de G Strings, 1000
     * Hz, cae en medio de la banda nueva.
     *
     * Las duraciones suben el 30 de diciembre: subir y bajar de 120 a 250 ms y
     * el afinada de pitidos a 300 ms (dos toques, 90 y 160). Jose: "para
     * acercarnos a los 340 de Twangle", que es lo que el compara. Los
     * intervalos no cambian: todo esta un tono
     * y medio arriba, asi que la direccion se sigue oyendo igual (si la cuerda
     * esta baja, el pitido es mas grave que el de bajar).
     *
     * Sin armonicos a proposito: un seno pelado suena a maquina, que es lo que
     * busca esta variante, corta y discreta.
     */
    val PITIDO_SUBIR = listOf(NotaAviso(698.46, 250))

    /** Hay que bajar: un pitido mas agudo y solo. */
    val PITIDO_BAJAR = listOf(NotaAviso(1046.50, 250))

    /** Afinada sin saber la cuerda: dos pitidos iguales, el segundo largo. */
    val PITIDO_AFINADA = listOf(
        NotaAviso(880.00, AFINADA_CORTA_MS),
        NotaAviso(880.00, AFINADA_LARGA_PITIDO_MS)
    )

    /**
     * Por debajo de esta frecuencia la nota se sube de octava. El altavoz de un
     * telefono casi no da nada por debajo de 500 Hz, asi que una cuerda grave
     * tocada en su octava no se oiria.
     */
    const val PISO_ACORDE_HZ = 300.0

    /** Armonicos del acorde de afinada: la nota, su octava y su docena. */
    val ARMONICOS_ACORDE = doubleArrayOf(1.0, 0.5, 0.25)

    /**
     * Lo que sube la afinada de la cuerda, en dB. Jose lo aprobo el 30 de
     * diciembre: "el afinada de las cuerdas graves 4 dB arriba".
     *
     * Por que hace falta y por que 4: la afinada de la cuerda es el unico aviso
     * que suena en la nota de la cuerda, o sea entre 330 y 590 Hz, mientras los
     * otros dos suenan en 659 y 784. A la misma amplitud, lo grave se oye menos:
     * la norma ISO 226 (la misma tabla que usa [Compensacion]) pide, a 60 fon,
     * +4,4 dB en 330 Hz y +2,2 en 440 para igualar los 659 del aviso de subir.
     * O sea que las seis cuerdas estan al menos 4,4 dB por debajo de los otros
     * dos avisos, y 4 es el minimo que les falta. Medido en el telefono, la
     * afinada del Mi grave estaba 4,1 dB por debajo de los avisos de subir y
     * bajar en valor ponderado A.
     *
     * No rompe la regla de que los tres avisos van en la misma franja de
     * volumen: lo que se empareja es lo que se oye, no lo que sale del altavoz.
     * Y no se toca el nivel de subir ni el de bajar.
     */
    const val SUBIDA_AFINADA_DB = 4.0

    /** [SUBIDA_AFINADA_DB] en veces. */
    val GANANCIA_AFINADA: Double = 10.0.pow(SUBIDA_AFINADA_DB / 20.0)

    /**
     * Fuerza de la variante de pitido, medida como valor eficaz.
     *
     * Jose, 28 de diciembre: el pitido "se oye mas bajo" que las notas. Se sube
     * de 0,10 a 0,14 (+2,9 dB), medido: de -20,0 a -17,1 dBFS de valor eficaz y
     * de -15,8 a -12,9 de pico, con 12,9 dB de margen hasta el fondo de escala.
     * Lo acerca a las notas (0,15) sin llegar: el pitido tiene que seguir siendo
     * mas discreto que el aviso de notas.
     *
     * El 30 de diciembre Jose dijo que los avisos se siguen oyendo bajos, y se
     * suben los dos niveles [SUBIDA_AVISOS_DB].
     */
    const val NIVEL_PITIDO = 0.14 * GANANCIA_AVISOS

    /** El pitido es un seno: solo la fundamental, sin parciales. */
    val ARMONICOS_PITIDO = doubleArrayOf(1.0)

    /** Separacion entre pitidos de un mismo aviso: mas larga que entre notas, para que se cuenten. */
    const val SEPARACION_PITIDO_MS = 50

    /** Silencio entre avisos seguidos. */
    const val SILENCIO_MS = 100

    /** Separacion entre las notas de un mismo aviso: corta, para que sea ritmo. */
    const val SEPARACION_MS = 30

    /** Fuerza comun de los tres avisos, medida como valor eficaz. */
    const val NIVEL = 0.15 * GANANCIA_AVISOS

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
    fun muestras(
        aviso: Aviso,
        variante: VarianteAviso,
        fs: Int = Sonidos.FS,
        objetivoHz: Double = 0.0
    ): FloatArray? {
        // Afinada suena en la nota de la cuerda que se esta afinando, en LAS DOS
        // variantes: dos toques, con la misma subida de octava y los mismos
        // armonicos. Jose, 29 de diciembre: "el cambio de la nota de referencia
        // va en las dos variantes, no solo en la de pitidos... en las dos, el
        // aviso de afinada toca la nota de la cuerda dos veces, con la misma
        // logica de octava y armonicos". De la variante solo salen su nivel y su
        // separacion, que son los que ya tenia medidos cada una.
        //
        // Subir y bajar no cambian por saber la cuerda: en notas la secuencia que
        // sube o baja, en pitido el agudo o el grave.
        // El estrobo no tiene avisos sueltos: sus pulsos los pone el reloj de la
        // app, que es el unico que sabe los cents (EstroboSonoro.kt). Aqui solo
        // queda el acorde de llegada.
        if (variante == VarianteAviso.ESTROBO) {
            if (aviso == Aviso.AFINADA && objetivoHz > 0.0) return EstroboSonoro.acorde(objetivoHz, fs)
            return null
        }
        if (aviso == Aviso.AFINADA && objetivoHz > 0.0) return afinadaDeLaCuerda(objetivoHz, fs, variante)
        if (variante == VarianteAviso.PITIDO) {
            val pitido = when (aviso) {
                Aviso.BAJA -> PITIDO_SUBIR
                Aviso.ALTA -> PITIDO_BAJAR
                Aviso.AFINADA -> PITIDO_AFINADA
                else -> return null
            }
            return muestras(pitido, fs, NIVEL_PITIDO, ARMONICOS_PITIDO, SEPARACION_PITIDO_MS)
        }
        val notas = when (aviso) {
            Aviso.BAJA -> SUBIR
            Aviso.ALTA -> BAJAR
            Aviso.AFINADA -> AFINADA
            else -> return null
        }
        return muestras(notas, fs)
    }

    /**
     * El aviso de afinada a la nota de la cuerda: dos toques, el segundo largo,
     * con la nota, su octava y su docena.
     *
     * Por que esos tres: la fundamental sola no la da el altavoz del telefono en
     * las cuerdas graves (el Mi 2 son 82,41 Hz, y por debajo de 500 Hz el
     * altavoz casi no responde), y el oido reconstruye la nota que falta con los
     * armonicos: es la fundamental ausente. Con la nota, su octava y su docena
     * se oye la nota de la cuerda aunque la fundamental no suene.
     *
     * Y por que se sube de octava: para que la mas grave de las tres caiga en la
     * zona que el altavoz si da. Se sube hasta [PISO_ACORDE_HZ] como minimo, o
     * sea dos octavas en el Mi grave (329,63) y una en el La (440).
     *
     * La nota y la subida de octava son iguales en las dos variantes. Lo que
     * cambia es el timbre, el nivel y la separacion: cada variante pone lo que
     * ya tenia medido. Las notas llevan su timbre de instrumento, con sus cinco
     * armonicos; el pitido, los tres del acorde, que es lo que necesita para que
     * el altavoz de la nota en las cuerdas graves.
     *
     * Jose eligio el timbre de cinco armonicos para las notas el 29 de
     * diciembre, despues de oir los dos. Lo respalda la literatura: con mas
     * armonicos se discrimina mejor la altura (Trainor y cols., Perception &
     * Psychophysics, https://link.springer.com/article/10.3758/BF03213102), y
     * los armonicos que mandan sobre la altura estan siempre entre los seis mas
     * bajos (Moore, Glasberg y Peters 1985, JASA 77, 1853). De cinco no se pasa:
     * mas alla no mejora la altura y solo añade brillo.
     *
     * El nivel de las dos variantes sube [SUBIDA_AFINADA_DB], y solo el de este
     * aviso: subir y bajar se quedan como estaban.
     */
    private fun afinadaDeLaCuerda(objetivoHz: Double, fs: Int, variante: VarianteAviso): FloatArray {
        var f = objetivoHz
        while (f < PISO_ACORDE_HZ) f *= 2.0
        val pitido = variante == VarianteAviso.PITIDO
        val larga = if (pitido) AFINADA_LARGA_PITIDO_MS else AFINADA_LARGA_MS
        val notas = listOf(NotaAviso(f, AFINADA_CORTA_MS, 1.0), NotaAviso(f, larga, 0.85))
        val nivel = if (pitido) NIVEL_PITIDO else NIVEL
        val separacion = if (pitido) SEPARACION_PITIDO_MS else SEPARACION_MS
        val armonicos = if (pitido) ARMONICOS_ACORDE else ARMONICOS
        return muestras(notas, fs, nivel * GANANCIA_AFINADA, armonicos, separacion)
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

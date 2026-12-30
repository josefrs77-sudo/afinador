package com.joseflores.afinador

import kotlin.math.abs

/** Lo que la app termina avisando: ya con histeresis y confirmacion sostenida. */
enum class Aviso { NINGUNO, BAJA, ALTA, AFINADA, SILENCIO, INESTABLE }

/**
 * Convierte lecturas sueltas en un aviso estable.
 *
 * Tres reglas: la mediana de las ultimas cinco lecturas (un bloque malo no
 * mueve nada), histeresis de dos umbrales (entra a la banda con +-2 cents y no
 * sale hasta +-3) y confirmacion sostenida (no dice "afinada" hasta que la
 * lectura se queda dentro de la banda 300 ms seguidos). Los tres numeros
 * viven en Umbral.kt. Con una sola banda, la pantalla parpadea aunque el
 * musico no haga nada malo.
 */
class Estabilidad(
    private val bandaEntra: Double,
    private val bandaSale: Double,
    private val sostenidoMs: Long
) {

    /** Desde cuando la lectura no es de fiar, para no avisarlo con un cuadro suelto. */
    private var desdeInestableMs = 0L

    private var historial = ArrayDeque<Double>()
    private var estado = Aviso.SILENCIO
    private var desdeCerca = 0L
    private var ultimaValida = 0L
    /** Lecturas seguidas dentro de la banda desde la ultima pulsacion. */
    private var lecturasDentro = 0

    /**
     * Nivel (dBFS) mas alto desde la ultima pulsacion: la referencia contra la
     * que se mide si la cuerda se esta muriendo. NaN mientras no hay ninguna.
     */
    private var nivelDelAviso = Double.NaN

    /**
     * La mediana con la que se decidio el ultimo aviso: EL numero de la app.
     *
     * Es el unico valor que debe llegar a la persona, tanto por el pitido como
     * por la voz. Antes la voz decia la lectura instantanea y el pitido salia de
     * la mediana, y con la banda en +-3 cents las dos cosas se contradedian en
     * el mismo instante: Jose lo reporto el 28 de diciembre ("da el cero con la
     * voz pero el sonido dice que le falta subir o bajar", y al reves). Un solo
     * numero, el que ya gobierna el aviso, y se acabo la contradiccion.
     *
     * Vale NaN cuando todavia no hay ninguna lectura de esta nota.
     */
    var ultimaMediana: Double = Double.NaN
        private set

    /**
     * La mediana pasada por la EMA: EL numero que decide el aviso y el que
     * dicen la voz y el pitido.
     *
     * La mediana quita los picos de un cuadro; la EMA quita el temblor que
     * queda. Twangle hace las dos cosas en ese orden (PitchSmoother: mediana de
     * 5 y despues alfa 0,3). Nosotros solo teniamos la mediana, y su escalon
     * llegaba tal cual a la voz: eso es lo que Jose oia como vaiven.
     *
     * Vale NaN cuando todavia no hay ninguna lectura de esta nota.
     */
    var ultimaSuavizada: Double = Double.NaN
        private set

    companion object {
        /**
         * Cuantas lecturas entran en la mediana. Nueve, no cinco: la ventana
         * cubre unos 100 ms a 11 ms por cuadro, y el vaiven de una cuerda
         * recien pulsada se queda dentro.
         */
        const val MEDIANA_LECTURAS = 9

        /**
         * Hasta donde llega la guardia de deriva. Mas lejos, la lectura es otra
         * nota y manda ella.
         */
        const val DISTANCIA_MAXIMA_CENTS = 100.0

        /** Peso de la lectura nueva en la EMA. El de Twangle (PitchSmoother.kt:383). */
        const val ALFA_EMA = 0.3

        /**
         * Si la mediana se va mas de esto de la EMA, la EMA salta en vez de
         * arrastrarse: es otra nota, no temblor. El de Twangle es 50 cents
         * (PitchSmoother.kt:384).
         */
        const val SALTO_EMA_CENTS = 50.0
    }

    /**
     * Si la ultima lectura venia de una cuerda que se muere: nivel muy por
     * debajo del que puso el aviso y pegado a la compuerta.
     *
     * Es solo informacion, para el registro del diagnostico. NO bloquea nada:
     * una regla que puede callar la guia es peor que la deriva que evita, y la
     * deriva ya la contienen la mediana de cinco y la histeresis.
     */
    var ultimaDeriva: Boolean = false
        private set

    fun reiniciar() {
        reiniciarAviso()
        historial.clear()
        ultimaMediana = Double.NaN
        ultimaSuavizada = Double.NaN
    }

    /**
     * Borra el aviso, el contador de los 300 ms y el nivel de referencia, y
     * CONSERVA la mediana de cinco.
     *
     * Se llama en cada pulsacion. Antes se borraba todo, y eso dejaba las
     * primeras lecturas de cada pulsacion sin filtrar: la mediana de una sola
     * lectura es la lectura cruda, tiembla, y cada vez que se salia de la banda
     * ponia el contador de los 300 ms a cero (ver [actualizar]). Por eso
     * "afinada" tardaba o no llegaba, aunque la cuerda durase segundos.
     *
     * La mediana no puede arrastrar lecturas de otra cuerda: cuando la cuerda
     * cambia, la app arma una Estabilidad nueva y vacia.
     */
    fun reiniciarAviso() {
        estado = Aviso.SILENCIO
        desdeCerca = 0L
        desdeInestableMs = 0L
        ultimaValida = 0L
        nivelDelAviso = Double.NaN
        lecturasDentro = 0
    }

    /** Deja el aviso en NUEVO y se acuerda del nivel que lo puso. */
    private fun fijar(nuevo: Aviso, nivelDb: Double): Aviso {
        estado = nuevo
        // La referencia es el nivel mas alto desde la ultima pulsacion, no el de
        // la ultima vez que cambio el aviso: si se actualizara con cada cambio,
        // la primera lectura de la caida rebajaria la referencia y la guardia de
        // deriva se apagaria sola justo cuando hace falta.
        if (!nivelDb.isNaN() && (nivelDelAviso.isNaN() || nivelDb > nivelDelAviso)) nivelDelAviso = nivelDb
        return nuevo
    }

    fun actualizar(a: Analisis, ahoraMs: Long, pulsacionNueva: Boolean = false): Aviso {
        if (pulsacionNueva) {
            lecturasDentro = 0
            // Pulsacion nueva: la referencia de nivel se toma otra vez, que la
            // cuerda de antes ya no suena.
            nivelDelAviso = Double.NaN
        }
        // El ataque no es lectura, y va ANTES que el silencio: el detector manda
        // los cuadros del ataque como silencio con la marca puesta, asi que con
        // el orden de antes cada pulsacion reiniciaba la mediana y el aviso, y
        // la app volvia a promediar con lo que ya se estaba moviendo. Ese era el
        // primer numero que decia.
        //
        // Twangle hace lo mismo: los cuadros de asentamiento no empiezan ni
        // mueven la lectura (PitchSmoother, 9 cuadros de 21 ms = 190 ms;
        // FundamentalLead SETTLE_FRAMES). Se sostiene el aviso que ya habia, sin
        // tocar la mediana ni la EMA, y se renueva la marca de señal viva para
        // que el ataque no cuente como nota perdida. Una cuerda afinada que se
        // vuelve a pulsar sigue diciendo "afinada" durante su ataque.
        if (a.enAtaque) {
            ultimaValida = ahoraMs
            return estado
        }
        if (a.estado == EstadoLectura.SILENCIO || (ultimaValida > 0L && ahoraMs - ultimaValida > 1500L)) {
            reiniciar()
            return Aviso.SILENCIO
        }
        // La octava ya no llega hasta aqui: el detector la corrige antes de
        // clasificar. Lo que queda es la lectura que no es de fiar, y esa pasa
        // por el mismo criterio de persistencia que "afinada": un cuadro suelto
        // con los dos metodos en desacuerdo no cambia nada, y el aviso de
        // lectura inestable sale solo si la condicion se sostiene.
        if (a.estado == EstadoLectura.FUERA) {
            if (desdeInestableMs == 0L) desdeInestableMs = ahoraMs
            if (ahoraMs - desdeInestableMs >= sostenidoMs) estado = Aviso.INESTABLE
            return estado
        }
        desdeInestableMs = 0L

        ultimaValida = ahoraMs
        historial.addLast(a.cents)
        // Nueve lecturas, no cinco. Jose, 29 de diciembre: en el mismo Mi las
        // lecturas iban de -1,5 a -5,9 y la mediana de cinco se movia lo
        // suficiente para que el aviso parpadeara. Con nueve la ventana cubre
        // unos 100 ms en vez de 55 y el vaiven se queda dentro.
        while (historial.size > MEDIANA_LECTURAS) historial.removeFirst()
        val ordenadas = historial.sorted()
        val mediana = ordenadas[ordenadas.size / 2]
        ultimaMediana = mediana
        // La EMA, con salto cuando la mediana se va lejos: eso es otra nota, y
        // arrastrarse hasta ella seria mentir durante medio segundo.
        ultimaSuavizada = when {
            ultimaSuavizada.isNaN() -> mediana
            abs(mediana - ultimaSuavizada) > SALTO_EMA_CENTS -> mediana
            else -> ultimaSuavizada + ALFA_EMA * (mediana - ultimaSuavizada)
        }
        val cents = ultimaSuavizada

        if (estado == Aviso.AFINADA && abs(cents) <= bandaSale) {
            return Aviso.AFINADA
        }

        // La cuerda se esta muriendo: el nivel cae y los cents se van solos. Con
        // mas de CAIDA_DB por debajo del nivel que puso el aviso actual, no se
        // cambia de aviso hasta que llegue una pulsacion nueva. Si no, la app
        // persigue una deriva que no es de la clavija.
        val nivelDb = if (a.rmsEntrada > 0.0) PisoRuido.nivelDb(a.rmsEntrada) else Double.NaN
        val cercaDeLaPuerta = nivelDb - a.puertaDb < Umbral.CAIDA_CERCA_DB
        ultimaDeriva = !nivelDb.isNaN() && !nivelDelAviso.isNaN() && estado != Aviso.SILENCIO &&
            cercaDeLaPuerta && nivelDb < nivelDelAviso - Umbral.CAIDA_DB

        // Y se cumple lo que dice el comentario de arriba. La guardia se
        // calculaba y no se usaba, y por eso Jose oia "sube" y "baja" con la
        // misma cuerda ya apagandose (28 de diciembre). Mientras la cuerda se
        // muere no se cambia de direccion: el aviso se queda en el que estaba.
        // Tampoco se sale de "casi" hacia una direccion con la cuerda muriendose:
        // pasar de baja a casi y de ahi a alta es el mismo vaiven con un paso
        // mas. No se congela todo: entrar en la banda sigue su curso, y con la
        // cuerda otra vez arriba la lectura vuelve a mandar.
        // Pero la guardia solo vale mientras la lectura siga cerca. Mas lejos
        // no es una cuerda que se muere: es otra nota, casi siempre un armonico
        // que aparece cuando la cuerda decae. Con la guardia sin limite, Jose
        // se quedo con la cuerda 6 (Mi 2) en "afinada" leyendo 329,9 Hz, que son
        // 2400 cents: le decia que estaba bien cuando estaba dos octavas arriba.
        // Jose, 30 de diciembre, en el diagnostico: "Cuerda 6, Mi 2, medida
        // 329.9 Hz, +2401 cents, Afinada". Cien cents es el mismo radio con el
        // que el automatico dice que esta seguro de una cuerda.
        if (ultimaDeriva && abs(cents) > bandaEntra && abs(cents) <= DISTANCIA_MAXIMA_CENTS &&
            estado != Aviso.SILENCIO
        ) {
            return estado
        }

        if (abs(cents) <= bandaEntra) {
            if (desdeCerca == 0L) desdeCerca = ahoraMs
            lecturasDentro++
            // Camino rapido: dos lecturas seguidas dentro de la banda y con el
            // nivel bien sobre la compuerta. Sin esperar los 300 ms, que es lo
            // que hacia que "afinada" llegara tarde o no llegara. Las dos
            // lecturas son la de ahora y la anterior, y la mediana conservada
            // (que ya incluye la pulsacion anterior) es la tercera opinion.
            //
            // El nivel importa: una cuerda muriendose pegada a la compuerta da
            // cents que se van solos, y ahi no se declara nada.
            val nivelBueno = !nivelDb.isNaN() && nivelDb - a.puertaDb >= Umbral.PULSACION_DB_MINIMO
            if (nivelBueno && lecturasDentro >= 2) {
                return fijar(Aviso.AFINADA, nivelDb)
            }
            if (ahoraMs - desdeCerca >= sostenidoMs) {
                return fijar(Aviso.AFINADA, nivelDb)
            }
            return fijar(Aviso.NINGUNO, nivelDb)
        }

        desdeCerca = 0L
        lecturasDentro = 0
        return fijar(if (cents < 0.0) Aviso.BAJA else Aviso.ALTA, nivelDb)
    }
}

package com.joseflores.afinador

import kotlin.math.abs

/** Lo que la app termina avisando: ya con histeresis y confirmacion sostenida. */
enum class Aviso { NINGUNO, BAJA, ALTA, AFINADA, OCTAVA_ABAJO, OCTAVA_ARRIBA, SILENCIO, INESTABLE }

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

    private val historial = ArrayDeque<Double>()
    private var estado = Aviso.SILENCIO
    private var desdeCerca = 0L
    private var ultimaValida = 0L

    /** Nivel (dBFS) de la lectura con la que se puso el aviso que hay ahora. */
    private var nivelDelAviso = 0.0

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
        historial.clear()
        estado = Aviso.SILENCIO
        desdeCerca = 0L
        desdeInestableMs = 0L
        ultimaValida = 0L
        nivelDelAviso = 0.0
    }

    /** Deja el aviso en NUEVO y se acuerda del nivel que lo puso. */
    private fun fijar(nuevo: Aviso, nivelDb: Double): Aviso {
        estado = nuevo
        if (!nivelDb.isNaN()) nivelDelAviso = nivelDb
        return nuevo
    }

    fun actualizar(a: Analisis, ahoraMs: Long): Aviso {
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
        while (historial.size > 5) historial.removeFirst()
        val ordenadas = historial.sorted()
        val cents = ordenadas[ordenadas.size / 2]

        if (estado == Aviso.AFINADA && abs(cents) <= bandaSale) {
            return Aviso.AFINADA
        }

        // La cuerda se esta muriendo: el nivel cae y los cents se van solos. Con
        // mas de CAIDA_DB por debajo del nivel que puso el aviso actual, no se
        // cambia de aviso hasta que llegue una pulsacion nueva. Si no, la app
        // persigue una deriva que no es de la clavija.
        val nivelDb = if (a.rmsEntrada > 0.0) PisoRuido.nivelDb(a.rmsEntrada) else Double.NaN
        val cercaDeLaPuerta = nivelDb - a.puertaDb < Umbral.CAIDA_CERCA_DB
        ultimaDeriva = !nivelDb.isNaN() && estado != Aviso.SILENCIO && cercaDeLaPuerta &&
            nivelDb < nivelDelAviso - Umbral.CAIDA_DB

        if (abs(cents) <= bandaEntra) {
            if (desdeCerca == 0L) desdeCerca = ahoraMs
            if (ahoraMs - desdeCerca >= sostenidoMs) {
                return fijar(Aviso.AFINADA, nivelDb)
            }
            return fijar(Aviso.NINGUNO, nivelDb)
        }

        desdeCerca = 0L
        return fijar(if (cents < 0.0) Aviso.BAJA else Aviso.ALTA, nivelDb)
    }
}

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

    fun reiniciar() {
        historial.clear()
        estado = Aviso.SILENCIO
        desdeCerca = 0L
        desdeInestableMs = 0L
        ultimaValida = 0L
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

        if (abs(cents) <= bandaEntra) {
            if (desdeCerca == 0L) desdeCerca = ahoraMs
            if (ahoraMs - desdeCerca >= sostenidoMs) {
                estado = Aviso.AFINADA
                return estado
            }
            estado = Aviso.NINGUNO
            return estado
        }

        desdeCerca = 0L
        estado = if (cents < 0.0) Aviso.BAJA else Aviso.ALTA
        return estado
    }
}

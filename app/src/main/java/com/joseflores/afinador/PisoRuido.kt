package com.joseflores.afinador

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * El ruido de fondo del cuarto, aprendido mientras no suena nada, y la puerta
 * que deja pasar solo lo que sobresale de el.
 *
 * Un piso fijo no sirve para las dos cosas: en un cuarto callado deja pasar el
 * ruido, y en uno ruidoso se come una cuerda floja. La idea es la de py-tuner:
 * el piso sigue al nivel mientras no hay nota, y mientras hay nota solo baja,
 * nunca sube (si no, una nota sostenida se volveria el fondo). Un sonido cuenta
 * si queda diez decibeles sobre ese piso.
 *
 * Se escribe aqui de nuevo, con los mismos criterios y otro codigo: su licencia
 * es GPL y la nuestra Apache, asi que se lee el metodo y se reescribe.
 */
class PisoRuido {

    companion object {
        /** Cuanto tiene que sobresalir un sonido sobre el fondo para analizarse. */
        const val PUERTA_DB = 10.0
        /** Cuanto tiene que sobresalir para que se considere que algo suena y el fondo no lo aprenda. */
        const val SUENA_DB = 6.0
        /** Segundos de fondo que hacen falta antes de cerrar la puerta: al arrancar no se sabe nada. */
        const val APRENDER_S = 0.5
        /** Con esta constante de tiempo el piso sigue al nivel cuando no suena nada. */
        const val SEGUIR_S = 1.0
        /** Y con esta se arrastra hacia un sonido, para alcanzar un cuarto que se volvio ruidoso. */
        const val ARRASTRAR_S = 20.0
        /** Una nota cuenta este tiempo despues de su ultima lectura: su cola no es fondo. */
        const val COLA_NOTA_S = 0.5
        /** Nivel en dBFS de un valor eficaz, con un suelo para no dar infinitos. */
        fun nivelDb(rms: Double): Double = if (rms <= 1e-9) -180.0 else 20.0 * log10(rms)
    }

    /** El fondo del cuarto en dBFS, o null mientras no se conoce. */
    var pisoDb: Double? = null
        private set

    private var aprendidoS = 0.0
    private var ultimaNotaS = Double.NEGATIVE_INFINITY
    private var ultimoS: Double? = null

    /** Toma el nivel del cuadro y si ese cuadro traia nota. */
    fun actualizar(nivelDb: Double, hayNota: Boolean, ahoraS: Double) {
        val anterior = ultimoS
        val dt = if (anterior == null) 0.025 else min(0.2, max(0.0, ahoraS - anterior))
        ultimoS = ahoraS
        val nivel = max(nivelDb, -140.0)
        if (hayNota) ultimaNotaS = ahoraS
        val piso = pisoDb
        if (hayNota || ahoraS - ultimaNotaS < COLA_NOTA_S) {
            // Suena algo: lo que se oye no es fondo, asi que el piso solo puede bajar.
            if (piso != null && nivel < piso) pisoDb = nivel
            return
        }
        if (piso == null) {
            pisoDb = nivel
            aprendidoS = dt
            return
        }
        val tau = if (nivel - piso > SUENA_DB) ARRASTRAR_S else SEGUIR_S
        pisoDb = piso + (nivel - piso) * (1.0 - exp(-dt / tau))
        aprendidoS += dt
    }

    /**
     * El nivel que tiene que alcanzar un sonido para analizarse, o null
     * mientras no se conoce el fondo.
     *
     * MINIMO_DB es el piso de senal del detector (el que mueve la sensibilidad)
     * y ESCALA dice cuanto pesa el fondo aprendido por encima de ese minimo:
     * con 1 pesa entero, con 0 no pesa nada. Asi la sensibilidad si mueve la
     * puerta cuando el cuarto tiene fondo, que era justo lo que no pasaba.
     */
    fun puertaDb(minimoDb: Double, escala: Double = 1.0): Double? {
        val piso = pisoDb ?: return null
        if (aprendidoS < APRENDER_S) return null
        val aprendida = piso + PUERTA_DB
        return minimoDb + maxOf(0.0, aprendida - minimoDb) * escala.coerceIn(0.0, 1.0)
    }

    fun reiniciar() {
        pisoDb = null
        aprendidoS = 0.0
        ultimaNotaS = Double.NEGATIVE_INFINITY
        ultimoS = null
    }
}

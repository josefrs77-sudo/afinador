package com.joseflores.afinador

/**
 * Que se dice cuando no hay lectura, y solo cuando la condicion dura.
 *
 * Un aviso que aparece y desaparece cada segundo es peor que el silencio. Por
 * eso el texto no sale en el cuadro en que aparece la condicion, sino cuando
 * lleva durando lo mismo que se le pide a "afinada": 300 ms.
 *
 * Y la diferencia entre "no te oigo" y "señal baja" importa: lo primero es que
 * no hay nada que oir, lo segundo es que hay sonido pero no alcanza para
 * medirlo. Antes se decia "señal baja" con solo ruido de cuarto, y eso manda a
 * la persona a acercar el telefono cuando el problema es otro.
 */
class AvisoDeSilencio {

    companion object {
        /** La condicion tiene que durar lo mismo que se le pide a "afinada". */
        const val DURACION_MS = Umbral.ESTABLE_MS
        const val NO_TE_OIGO = "No te oigo."
        const val SENAL_BAJA = "Señal baja"
        const val ZUMBIDO = "Solo oigo el zumbido de la luz, no la cuerda."

        /** El texto que corresponde a un cuadro sin lectura. */
        fun texto(motivo: String, haySonido: Boolean): String = when {
            motivo == "zumbido de la red" -> ZUMBIDO
            haySonido -> SENAL_BAJA
            else -> NO_TE_OIGO
        }
    }

    private var candidato = ""
    private var desdeMs = 0L
    private var emitido = ""

    fun reiniciar() {
        candidato = ""
        desdeMs = 0L
        emitido = ""
    }

    /** Devuelve el texto cuando la condicion ya duro, y solo si cambio. */
    fun actualizar(ahoraMs: Long, texto: String): String? {
        if (texto != candidato) {
            candidato = texto
            desdeMs = ahoraMs
            return null
        }
        if (ahoraMs - desdeMs < DURACION_MS) return null
        if (texto == emitido) return null
        emitido = texto
        return texto
    }
}

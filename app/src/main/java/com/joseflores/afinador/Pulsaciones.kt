package com.joseflores.afinador

/**
 * Cuando una pulsacion es de verdad y cuando es el rebote del propio pitido.
 *
 * El detector reconoce una pulsacion por un salto del nivel sobre la envolvente
 * de los ultimos 0,3 s. El arranque de un pitido es exactamente eso: un salto
 * brusco. La app es sorda mientras dura su sonido mas la cola, pero el rebote
 * de la sala llega justo al borde y pasa por pulsacion.
 *
 * Y ahi se cierra el circulo: la pulsacion falsa vuelve a anunciar "afinada",
 * ese anuncio vuelve a sonar, y ese pitido crea la pulsacion siguiente. Jose,
 * 30 de diciembre: "se quedo en el Mi y en el Si y estuvo sonando y diciendo
 * afinada una y otra vez".
 *
 * La regla es de tiempo, no de nivel: un toque de verdad no puede llegar antes
 * de que la app haya callado del todo, porque para tocar hay que oir el pitido
 * antes. Se espera el pitido, su cola y una guarda corta. Pasado eso, todo
 * toque cuenta como siempre: no se pierde ninguna confirmacion real.
 *
 * Ojo: esto solo decide si una pulsacion se ANUNCIA. La lectura sigue su curso
 * en cada cuadro, y el cambio de estado se sigue diciendo igual.
 */
object Pulsaciones {

    /**
     * Lo que se espera despues de que la app calle. Es mas corto que una
     * reaccion humana: nadie toca la cuerda 250 ms despues de oir el pitido.
     */
    const val GUARDA_MS = 250L

    /**
     * @param ahoraMs el reloj de ahora.
     * @param sonidoPropioHastaMs hasta cuando la app se considera sorda de su
     *   propio sonido (pitido mas cola del altavoz). Cero si no sono nada.
     */
    fun esReal(ahoraMs: Long, sonidoPropioHastaMs: Long): Boolean {
        // Sin sonido propio (al arrancar, o cuando hace rato que no suena nada)
        // no hay rebote que confundir: todo toque cuenta.
        if (sonidoPropioHastaMs <= 0L) return true
        return ahoraMs >= sonidoPropioHastaMs + GUARDA_MS
    }
}

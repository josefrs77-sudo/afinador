package com.joseflores.afinador

/**
 * Que se escucha para afinar cada cuerda.
 *
 * Al aire: la cuerda suelta, como siempre.
 *
 * Armonico del traste 12: se toca el armonico y se afina contra la misma nota
 * una octava arriba. Sirve porque el microfono de un telefono oye mal el
 * fundamental de las cuerdas graves: el mi y el la del bajo se sienten flojos
 * aunque esten bien. El armonico del traste 12 suena una octava arriba, donde
 * el microfono si oye bien.
 *
 * El error en cents es el mismo en las dos: subir una octava multiplica la
 * frecuencia por dos, y los cents son una proporcion, no una diferencia. Por
 * eso la ventana de afinado y la histeresis no cambian con el ajuste.
 */
enum class Escucha(val nombre: String, val factor: Double) {
    AL_AIR("Cuerda al aire", 1.0),
    ARMONICO("Armónico, traste 12", 2.0);

    fun siguiente(): Escucha = if (this == AL_AIR) ARMONICO else AL_AIR
}

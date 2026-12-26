package com.joseflores.afinador

/**
 * Como suena el tono de referencia de cada cuerda.
 *
 * Sostenido (de fabrica): suena firme hasta que se para. Es el que sirve para
 * afinar de oido, porque el oido afina por batidos: cuando el tono de la app y
 * la cuerda suenan juntos, el batido se oye y se va cerrando. El batido
 * necesita que los dos tonos esten sonando: uno que se apaga cada pocos
 * segundos corta el batido justo cuando se esta oyendo.
 *
 * Pulsado: suena unos segundos, se apaga y vuelve, como una cuerda pulsada.
 * Util para reconocer la nota de un vistazo, menos para afinar fino.
 */
enum class ModoTono(val nombre: String) {
    SOSTENIDO("Sostenido"),
    PULSADO("Pulsado");

    fun siguiente(): ModoTono = if (this == SOSTENIDO) PULSADO else SOSTENIDO
}

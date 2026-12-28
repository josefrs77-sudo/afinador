package com.joseflores.afinador

/**
 * Como suena el aviso del modo automatico.
 *
 * Dos formas de decir lo mismo, y la persona elige:
 *
 * - NOTAS: dos o tres notas con timbre de instrumento que suben o bajan segun
 *   la direccion de la clavija, y tres ascendentes al quedar afinada (Avisos.kt).
 *   Es la de fabrica y la que Jose aprobo el 27 de diciembre.
 * - PITIDO: una nota corta y sola, sin armonicos, mas corta y mas discreta.
 *
 * Jose aprobo el ajuste el 28 de diciembre, con estas palabras: una sola linea
 * en Mas opciones que dice "Aviso: notas" y al tocar cambia a "Aviso: pitido",
 * con el valor en la etiqueta. El nivel y las duraciones del pitido siguen
 * pendientes de su decision; por eso viven en un solo sitio en Avisos.kt.
 *
 * Esto no toca la voz ni la afinacion: solo que sonido se oye en el modo
 * automatico.
 */
enum class VarianteAviso(val nombre: String) {
    NOTAS("notas"),
    PITIDO("pitido");

    /** La otra variante: es un boton de dos, y tocar cambia de una a otra. */
    fun siguiente(): VarianteAviso = if (this == NOTAS) PITIDO else NOTAS
}

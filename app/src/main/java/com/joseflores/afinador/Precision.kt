package com.joseflores.afinador

/**
 * Cuanto tiene que acercarse la lectura para darla por afinada.
 *
 * Jose lo vio en un afinador de codigo abierto y lo pidio asi el 29 de
 * diciembre: dos niveles con nombre en vez de un numero de 1 a 10, "lo ponemos
 * asi para elegir y listo".
 *
 * - RELAJADO: 5 cents. Es el de fabrica y el mismo que usa G Strings por
 *   defecto (su constante CENT_DIST_ORCHESTRA vale 5,0).
 * - ESTRICTO: 2 cents, para dejar la cuerda fina cuando ya esta asentada.
 *
 * Es un boton de dos, como el aviso: el valor va en la etiqueta y un toque
 * cambia al otro.
 */
enum class Precision(val nombre: String, val cents: Int) {
    RELAJADO("relajado", 5),
    ESTRICTO("estricto", 2);

    /** El otro nivel: tocar cambia de uno al otro. */
    fun siguiente(): Precision = if (this == RELAJADO) ESTRICTO else RELAJADO
}

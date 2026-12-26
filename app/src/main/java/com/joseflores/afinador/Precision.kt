package com.joseflores.afinador

/**
 * Cuanta precision se le pide a la afinacion.
 *
 * Dos modos y nada mas: el normal, que es el que trae la app, y uno fino para
 * cuando la cuerda ya esta cerca y se quiere apretar. La salida de la
 * histeresis no se escribe aparte: siempre es un cent arriba del umbral, asi
 * que no hay forma de que los dos numeros se despeguen.
 *
 * Lo que NO cambia con el modo: los 300 ms de estabilidad y los 60 ms que se
 * descartan del ataque del pulso. Esos son iguales en los dos, porque tienen
 * que ver con la cuerda y con el pulso, no con lo exigente que sea el modo.
 */
enum class Precision(val afinada: Double, val nombre: String) {
    NORMAL(2.0, "Normal"),
    PRECISO(1.0, "Preciso");

    /** La banda de salida: un cent mas ancha que la de entrada. */
    val salir: Double get() = afinada + 1.0

    fun siguiente(): Precision = if (this == NORMAL) PRECISO else NORMAL
}

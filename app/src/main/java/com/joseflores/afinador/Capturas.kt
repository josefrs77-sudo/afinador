package com.joseflores.afinador

/**
 * Cuantas capturas de audio hay abiertas a la vez.
 *
 * El microfono de Android no admite dos entradas a la vez sin consecuencias: si
 * una queda abierta y se abre otra, la segunda recibe una entrada contendida y
 * con menos nivel, y la primera no se cierra nunca. Eso fue lo que dejo la app
 * cada vez mas sorda: cambiar de pestana sin parar dejaba la captura anterior
 * viva, y al pulsar Escuchar se abria otra.
 *
 * Esta clase es la regla, en un solo sitio y sin Android, para poder probarla:
 * no puede haber mas de una captura abierta, y abrir dos veces seguidas falla
 * en vez de acumular.
 */
object Capturas {

    /** Cuantas pueden estar abiertas a la vez. Una. */
    const val MAXIMO = 1

    private var abiertas = 0

    /** Pide permiso para abrir una captura. Falso si ya habia una abierta. */
    @Synchronized
    fun abrir(): Boolean {
        if (abiertas >= MAXIMO) return false
        abiertas++
        return true
    }

    /** Cierra una captura. Cerrar de mas no deja el contador en negativo. */
    @Synchronized
    fun cerrar() {
        if (abiertas > 0) abiertas--
    }

    @Synchronized
    fun abiertas(): Int = abiertas

    /** Solo para las pruebas: deja el contador como al arrancar la app. */
    @Synchronized
    fun reiniciar() {
        abiertas = 0
    }
}

package com.joseflores.afinador

/**
 * Si el telefono tiene un lector de pantalla con voz corriendo.
 *
 * Sirve para una sola cosa: decidir el valor inicial de las casillas de voz.
 * A quien ve, una voz que le lee cada aviso le estorba; a quien no ve, la voz
 * es la diferencia entre enterarse y no enterarse. Pero la eleccion de la
 * persona manda: la deteccion solo decide la primera vez, cuando todavia no ha
 * tocado la casilla.
 */
object LectorPantalla {

    /**
     * La decision, aparte de Android para poder probarla.
     *
     * Lo que manda son los servicios de accesibilidad que dan voz; el toque por
     * exploracion cuenta como senal de apoyo, porque va con el lector.
     */
    fun hayVozDelSistema(serviciosConVoz: Int, toqueExploracion: Boolean): Boolean =
        serviciosConVoz > 0 || toqueExploracion

    /** La voz arranca encendida si hay lector, salvo que la persona ya haya elegido. */
    fun vozInicial(elegida: Boolean?, hayLector: Boolean): Boolean = elegida ?: hayLector
}

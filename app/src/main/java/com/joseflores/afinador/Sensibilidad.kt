package com.joseflores.afinador

/**
 * Cuanta senal se le pide al microfono para atreverse a medir.
 *
 * Normal: cuarto con algo de ruido, lo habitual en casa.
 *
 * Alta: guitarra callada o electrica sin amplificar, y cuartos muy silenciosos.
 * Baja el piso de ruido que hace falta para creer que hay una nota, a costa de
 * que en un cuarto ruidoso se cuele mas ruido como si fuera cuerda.
 *
 * El factor multiplica el piso de senal del detector, que es el mismo en las
 * dos pestanas.
 */
enum class Sensibilidad(val nombre: String, val factor: Double) {
    NORMAL("Normal", 1.0),
    ALTA("Alta", 0.35);

    fun siguiente(): Sensibilidad = if (this == NORMAL) ALTA else NORMAL
}

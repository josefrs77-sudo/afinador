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
 * dos pestanas. Y la escala dice cuanto pesa el ruido aprendido del cuarto
 * sobre ese piso: con 1 el piso aprendido manda entero, y con menos se acerca
 * al piso minimo. Sin eso, en un cuarto con fondo alto el piso aprendido tapaba
 * el ajuste y la sensibilidad no hacia nada.
 *
 * La formula es la de Intoniva (AdaptiveNoiseFloor.kt): la puerta es
 * minimo + (aprendido - minimo) * escala, y la escala baja al subir la
 * sensibilidad.
 */
enum class Sensibilidad(val nombre: String, val factor: Double, val escala: Double) {
    NORMAL("Normal", 1.0, 1.0),
    ALTA("Alta", 0.35, 0.4);

    fun siguiente(): Sensibilidad = if (this == NORMAL) ALTA else NORMAL
}

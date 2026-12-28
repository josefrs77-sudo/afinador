package com.joseflores.afinador

/**
 * De donde se toma el sonido del microfono.
 *
 * Automatico: se pide primero la fuente sin procesar, que es la que no trae
 * ganancia automatica ni supresion de ruido. Si el telefono no la da, se cae a
 * la de reconocimiento de voz y despues al microfono normal.
 *
 * Alternativa: se salta la fuente sin procesar y se usa la estandar del
 * sistema. Sirve para los telefonos donde la sin procesar no esta bien
 * implementada (a veces da un nivel bajisimo o no abre), y para comparar
 * cuando una cuerda no se deja leer.
 *
 * No hay una tercera opcion de forzar la sin procesar: si el aparato no la
 * admite, da error, y un error a media afinada no sirve.
 */
enum class FuenteAudio(val nombre: String) {
    AUTOMATICO("Automático"),
    ALTERNATIVA("Alternativa");

    fun siguiente(): FuenteAudio = if (this == AUTOMATICO) ALTERNATIVA else AUTOMATICO
}

/** Las fuentes de Android, en el orden en que se prueban. */
enum class Fuente { SIN_PROCESAR, VOZ, MICROFONO }

/**
 * Que fuentes se prueban, en orden, segun el ajuste y lo que declara el telefono.
 *
 * La fuente sin procesar solo se pide si el telefono dice que la tiene
 * (AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED). Si dice que no, no
 * se pide: el constructor de AudioRecord la acepta igual y devuelve una entrada
 * con el nivel por los suelos, y eso se ve como "no te oigo". Con
 * soportaSinProcesar en null (el telefono no lo dice) se mantiene el orden de
 * siempre.
 *
 * Es una funcion aparte de la captura para poder probarla sin telefono.
 */
fun candidatasFuente(alternativa: Boolean, soportaSinProcesar: Boolean? = null): List<Fuente> = when {
    alternativa -> listOf(Fuente.VOZ, Fuente.MICROFONO)
    soportaSinProcesar == false -> listOf(Fuente.VOZ, Fuente.MICROFONO)
    else -> listOf(Fuente.SIN_PROCESAR, Fuente.VOZ, Fuente.MICROFONO)
}

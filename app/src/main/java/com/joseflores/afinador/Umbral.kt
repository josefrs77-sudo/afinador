package com.joseflores.afinador

/**
 * Cuando se declara que la cuerda esta afinada. Los numeros viven aqui y
 * cambian todo (el estado, la histeresis y la voz) cuando se cambia el modo de
 * [Precision].
 *
 * Por que +-2: el estandar de la industria son +-3 cents, los afinadores de
 * pedal +-1 y los de estrobo +-0.1. El oido distingue unos 5 cents en una nota
 * sola y 2 o 3 en un unisono por el batido. Y el microfono de un telefono se
 * equivoca el solo alrededor de 1 cent en notas normales y hasta 2 en las
 * graves, asi que exigir cero exacto no significa nada.
 *
 * La salida es mas ancha que la entrada a proposito: una vez que dice
 * "Afinada", no lo quita hasta pasarse de [SALIR]. Sin eso, la pantalla y la
 * voz parpadearian con cualquier vibracion de la cuerda.
 */
object Umbral {

    /**
     * El modo en uso. Arranca en [Precision.NORMAL]: quien no configure nada
     * tiene lo razonable. La pantalla de opciones lo cambia con un toque.
     */
    @Volatile
    var precision: Precision = Precision.NORMAL

    /**
     * Cuanta senal se le pide al microfono. Cambia el piso de ruido del
     * detector, no el umbral de afinado.
     */
    @Volatile
    var sensibilidad: Sensibilidad = Sensibilidad.NORMAL

    /** Cents dentro de los cuales se declara afinada, segun el modo. */
    val AFINADA: Double get() = precision.afinada

    /** Una vez afinada, no se quita hasta pasarse de esto: siempre un cent mas. */
    val SALIR: Double get() = precision.salir

    /**
     * Cuanto tiene que mantenerse la lectura dentro de la ventana antes de
     * declarar afinada. No se declara en un instante: si la lectura sale de la
     * ventana o se pierde la nota, el contador arranca de cero.
     *
     * Es lo que hacen los afinadores que funcionan: HeyTuner usa +-2 cents
     * sostenidos 300 ms, el Boss TU-3 espera a que la afinacion este "correcta
     * y estable" antes de encender la confirmacion, y TuneLit no quita la
     * palomita hasta pasarse 2 cents. Sin esto, un temblor de la cuerda hace
     * decir "Afinada" y despues arrepentirse.
     */
    const val ESTABLE_MS = 300L

    /**
     * Cuanto se descarta al entrar una nota nueva.
     *
     * Al pulsar, la vibracion grande estira la cuerda, sube la tension y el
     * tono arranca alto; despues se relaja y baja. Es fisica de la cuerda, no
     * un defecto del microfono (paper de CCRMA, DAFx 2009), y por eso el otro
     * afinador "se mueve" al pulsar. Ademas en los primeros milisegundos esta
     * el ruido del dedo o de la una. Los afinadores que funcionan no miden ahi:
     * HeyTuner tira los primeros 60 ms.
     *
     * Con esto el contador de [ESTABLE_MS] arranca despues del ataque, no
     * antes.
     */
    const val ATAQUE_MS = 60L

    /**
     * Piso de senal para creer que hay una nota, con sensibilidad Normal. La
     * sensibilidad Alta lo baja; el detector y el aviso de "Senal baja" leen
     * los dos de aqui.
     */
    const val PISO_RMS = 0.0012

    /**
     * Que parte de la energia tiene que caer en armonicos de la nota elegida
     * para creer que hay una sola cuerda sonando.
     *
     * Con dos cuerdas a la vez, o con ruido, los parciales que no son de la
     * nota se comen una parte grande de la energia. Cuando pasa, la app se
     * calla: no da numero y no inventa cuerda. Es distinto de la ambiguedad de
     * una nota limpia (el armonico del Re grave en Re abierto), donde si hay
     * que preguntar cual es.
     */
    const val PUREZA_MINIMA = 0.70
}

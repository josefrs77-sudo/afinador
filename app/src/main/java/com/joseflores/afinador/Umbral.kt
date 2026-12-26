package com.joseflores.afinador

/**
 * Cuando se declara que la cuerda esta afinada. Dos numeros, y nada mas: se
 * cambian aqui y cambia todo (el estado, la histeresis y la voz).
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
    /** Cents dentro de los cuales se declara afinada. */
    const val AFINADA = 2.0

    /** Una vez afinada, no se quita hasta pasarse de esto. */
    const val SALIR = 3.0
}

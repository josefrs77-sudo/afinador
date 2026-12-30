package com.joseflores.afinador

/**
 * Cuando se declara que la cuerda esta afinada. Los numeros viven aqui y
 * cambian todo (el estado, la histeresis y la voz) cuando se cambia el ajuste
 * [precision].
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
     * A partir de cuantos cents se considera afinada, en dos niveles con nombre
     * ([Precision]): relajado, 5 cents, y estricto, 2.
     *
     * Antes era un numero de 1 a 10. Jose lo cambio el 29 de diciembre por dos
     * niveles con nombre, como el afinador de codigo abierto que usa: "lo
     * ponemos asi para elegir y listo".
     *
     * El margen de salida sigue siendo dos cents mas que el de entrada: se entra
     * a N y no se sale hasta N + 2, para que la pantalla y la voz no parpadeen
     * con cualquier vibracion. Y los cents se siguen viendo, para poder bajar a
     * 1 o a 0 aunque la app ya lo marque afinado.
     */
    @Volatile
    var precision: Precision = Precision.RELAJADO

    /** Lo que hay que pasarse por encima del umbral para dejar de estar afinada. */
    const val MARGEN_SALIDA = 2.0

    /**
     * Cuanta senal se le pide al microfono. Cambia el piso de ruido del
     * detector, no el umbral de afinado.
     */
    @Volatile
    var sensibilidad: Sensibilidad = Sensibilidad.NORMAL

    /** Cents dentro de los cuales se declara afinada, segun el nivel elegido. */
    val AFINADA: Double get() = precision.cents.toDouble()

    /** Una vez afinada, no se quita hasta pasarse de esto: siempre dos cents mas. */
    val SALIR: Double get() = AFINADA + MARGEN_SALIDA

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
     *
     * Jose, 29 de diciembre: 400 ms. Con 300 el estado cambiaba con el vaiven
     * de una cuerda recien pulsada (lecturas de -1,5 a -5,9 en el mismo Mi), y
     * el aviso parpadeaba. Cien milisegundos mas es lo que hace falta para que
     * el cambio signifique algo.
     */
    const val ESTABLE_MS = 400L

    /**
     * Cuanto se descarta al entrar una nota nueva.
     *
     * Al pulsar, la vibracion grande estira la cuerda, sube la tension y el
     * tono arranca alto; despues se relaja y baja. Es fisica de la cuerda, no
     * un defecto del microfono (paper de CCRMA, DAFx 2009), y por eso el otro
     * afinador "se mueve" al pulsar. Ademas en los primeros milisegundos esta
     * el ruido del dedo o de la una. Los afinadores que funcionan no miden ahi:
     * HeyTuner tira los primeros 60 ms y TuneLit los primeros 150, porque "una
     * cuerda recien pulsada suena alta". Se toman los 150 de TuneLit: con la
     * ventana larga y la mediana que ya hay, 90 ms mas de espera no se notan y
     * ahorran el arranque agudo.
     *
     * El ataque ya no se descarta en cada cuadro que sube de nivel, sino solo
     * cuando de verdad hay una pulsacion (ver [PULSACION_VECES]). Con esto el
     * contador de [ESTABLE_MS] arranca despues del ataque, no antes.
     */
    const val ATAQUE_MS = 150L

    /**
     * Piso de senal para creer que hay una nota, con sensibilidad Normal. La
     * sensibilidad Alta lo baja; el detector y el aviso de "Senal baja" leen
     * los dos de aqui.
     *
     * 0,0003 es -70 dBFS, y sale de un afinador abierto que usa la misma fuente
     * sin procesar: chromatic-tuner-android, TuningProcessor.kt, MIN_RMS =
     * 0.0003 "about -70 dBFS; the UNPROCESSED source runs quiet". Antes eran
     * 0,0012 (-58 dBFS), doce decibelios mas exigentes, y con la fuente sin
     * procesar de un Samsung eso deja la cuerda por debajo de la puerta.
     * https://github.com/chrischaps/chromatic-tuner-android
     */
    const val PISO_RMS = 0.0003

    /**
     * Cuanto tiene que subir el nivel sobre la envolvente de los ultimos
     * [PULSACION_ENVOLVENTE_S] segundos para reconocer una pulsacion nueva.
     *
     * Es la regla con la que py-tuner encuentra sus pulsaciones (1.5 veces la
     * envolvente de 0.3 s), y es mejor que un umbral fijo: una cuerda que decae
     * nunca lo dispara, y un pulso de verdad, si.
     */
    const val PULSACION_VECES = 1.5

    /** Constante de tiempo de esa envolvente, en segundos. */
    const val PULSACION_ENVOLVENTE_S = 0.3

    /**
     * Y ademas de saltar sobre la envolvente, la pulsacion tiene que quedar este
     * numero de decibelios por encima de la compuerta.
     *
     * Sin esto, un portazo o un golpe en la mesa cruza la compuerta, salta sobre
     * la envolvente de un cuarto callado y se anuncia como si fuera una cuerda:
     * la app dice "Sube treinta" con el instrumento en la mano. El margen sale
     * de los afinadores que lo publican: Intoniva pide 1,8 veces el nivel
     * anterior para llamarlo ataque (unos 5,1 dB, PitchTracker.kt, ONSET_RATIO)
     * y py-tuner 1,5 veces (unos 3,5 dB). Se toma 6 dB, que es el mismo margen
     * que ya usa la guardia de deriva ([CAIDA_DB]) contra la misma compuerta.
     */
    const val PULSACION_DB_MINIMO = 6.0

    /**
     * Cola de sordera despues de que la app, o el lector de pantalla, terminan
     * de hablar: el altavoz no se calla en el mismo instante en que el motor de
     * voz dice que termino.
     *
     * Sube de 150 a 190 ms el 30 de diciembre, cuando los avisos suben de nivel:
     * un aviso mas fuerte tarda mas en caer por debajo de la compuerta en un
     * cuarto con eco, y la app tiene que seguir sorda mientras su propio sonido
     * siga llegando al microfono.
     */
    const val COLA_SORDERA_MS = 190L

    /**
     * Lo minimo entre dos frases seguidas de la voz.
     *
     * Una frase corta tarda en decirse unos 600 ms. Si se empieza otra antes, la
     * anterior se corta a medias y no se entiende ninguna: con pulsaciones muy
     * seguidas eso es peor que decir solo la ultima. Antes habia 2000 ms para
     * todo, y con el aviso en cada pulsacion ese minimo dejaba sin voz a la
     * mitad de las pulsaciones.
     */
    const val MINIMO_ENTRE_PULSACIONES_MS = 600L

    /**
     * Lo minimo entre dos frases de estado seguidas: los mismos 400 ms que
     * entre avisos sonoros, para no encadenar dos frases a medias sin perder la
     * noticia. Antes eran dos segundos, y con el afinador moviendose se comia la
     * mitad de los cambios de estado.
     */
    const val MINIMO_ENTRE_ESTADOS_MS = 400L

    /**
     * Cuanto puede caer el nivel respecto al que puso el aviso de ahora antes de
     * dejar de creerle a la lectura.
     *
     * Una cuerda que se muere baja de nivel y los cents se van solos: a 5 dB
     * sobre la compuerta la lectura deriva cent y medio sin que nadie toque la
     * clavija. Con esta guardia el aviso no cambia mientras el nivel venga de
     * mas de 6 dB abajo, y se espera a una pulsacion nueva.
     */
    const val CAIDA_DB = 6.0

    /**
     * Y solo cuenta si la lectura esta cerca de la compuerta: a menos de esto
     * por encima de ella. Una cuerda sana que decae sigue estando lejos del
     * ruido y se tiene que poder seguir afinando; la que deriva es la que se
     * muere contra el fondo.
     */
    const val CAIDA_CERCA_DB = 10.0

    /**
     * Que parte de la energia de los parciales cae en armonicos de la nota.
     *
     * Ya NO decide nada: se mide y se anota en el diagnostico. Con el umbral
     * puesto (0.70) una sola cuerda limpia se rechazaba, porque una cuerda real
     * tiene los parciales corridos por su rigidez y porque el aplanado del
     * espectro hace que un pico de ruido cuente como parcial. Quien decide si
     * hay una nota es la claridad y el acuerdo entre los dos metodos, que ya
     * estaban.
     */
    const val PUREZA_MINIMA = 0.70
}

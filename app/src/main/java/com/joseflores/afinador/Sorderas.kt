package com.joseflores.afinador

/**
 * Las esperas de la app, separadas a proposito.
 *
 * Sonido propio: mientras la app misma suena (sus pitidos), el microfono la
 * oiria y volveria a decidir sobre su propio sonido. Esa espera dura lo que dura
 * el pitido y nada mas, y NO para el analisis: la pantalla se sigue pintando y
 * las lecturas se siguen midiendo. Lo unico que se calla es el aviso.
 *
 * Voz propia: mientras la app esta hablando, un cambio de estado que no venga de
 * una pulsacion nueva no se anuncia, para no contestarse a si misma. Una
 * pulsacion si manda: calla lo que se estaba diciendo y dice lo suyo.
 *
 * Lector: cuando otra app habla por el altavoz (el lector de pantalla), el
 * microfono tambien la oye, pero eso NO es razon para dejar de analizar ni para
 * dejar de pintar la pantalla: solo para que la voz del afinador no hable encima
 * del lector. En cuanto el lector calla, la voz vuelve, sin plazo.
 *
 * Antes habia una sola sordera que lo apagaba todo, y ademas la ponia la propia
 * voz con el largo de la frase: con el lector hablando cada pocos segundos, la
 * app se quedaba segundos sin analizar y sin avisar, y eso se sentia como "los
 * sonidos a veces no suenan" y como que la app se quedaba muda. Estas funciones
 * son la regla, en un solo sitio y sin Android, para poder probarlas.
 */
object Sorderas {

    /**
     * Red de seguridad mientras el lector habla: Android no avisa cuando otra
     * app deja de hablar, asi que si el aviso de que termino no llega, a los 3 s
     * la voz vuelve igual. No es un tiempo de espera normal.
     */
    const val TOPE_LECTOR_MS = 3000L

    /**
     * Se puede sonar salvo que la app misma este sonando un pitido.
     *
     * Ojo: esto no apaga el analisis. El detector sigue midiendo y la pantalla
     * sigue pintando mientras dura el pitido; lo que espera es el aviso.
     */
    fun puedeSonar(ahoraMs: Long, sonidoPropioHastaMs: Long): Boolean = ahoraMs >= sonidoPropioHastaMs

    /**
     * Un cambio de estado que no viene de una pulsacion nueva se anuncia solo si
     * la app no esta sonando ni hablando: si se anunciara lo que ella misma
     * acaba de decir, se contestaria sola.
     *
     * Una pulsacion no pasa por aqui: esa se anuncia siempre, porque la pidio la
     * persona, y su voz calla la anterior.
     */
    fun puedeAnunciar(ahoraMs: Long, sonidoPropioHastaMs: Long, vozPropia: Boolean): Boolean =
        puedeSonar(ahoraMs, sonidoPropioHastaMs) && !vozPropia

    /** La voz espera a que el lector calle. La sordera propia ya no la calla. */
    fun puedeHablar(ahoraMs: Long, lectorHastaMs: Long): Boolean = ahoraMs >= lectorHastaMs

    /**
     * Si este aviso de audio ajeno abre un episodio nuevo del lector.
     *
     * Android avisa cada vez que cambia la lista de lo que esta sonando, y eso
     * pasa decenas de veces por segundo: cada pitido nuestro es una reproduccion
     * de multimedia que aparece y desaparece, y el motor de voz cambia de estado
     * todo el rato. Si cada aviso rearmara la ventana, el tope de 3 s no caducaria
     * nunca y la voz del afinador no volveria nunca.
     *
     * Se arma solo cuando antes no lo estaba, o cuando la ventana ya caduco: eso
     * segundo cubre el caso de que el aviso de "el lector callo" no llegue.
     */
    fun nuevoEpisodio(armada: Boolean, ahoraMs: Long, lectorHastaMs: Long): Boolean =
        !armada || ahoraMs >= lectorHastaMs

    /**
     * Armar la ventana del lector cuando aparece audio de accesibilidad.
     *
     * Solo si el que suena NO es la app: su propia voz tambien puede llegar
     * marcada como audio de accesibilidad, y armarla con el propio eco dejaria
     * al afinador callado detras de cada frase suya.
     */
    fun armarLector(sonandoOtro: Boolean, appHablando: Boolean): Boolean = sonandoOtro && !appHablando

    /**
     * Lo que la voz no pudo decir porque el lector estaba hablando.
     *
     * Se guarda una sola frase, la ultima: si el estado cambio mientras el lector
     * hablaba, lo que interesa es el estado de ahora, no la cola entera.
     */
    class Pendiente {

        private var texto: String? = null

        fun guardar(frase: String) {
            if (frase.isNotEmpty()) texto = frase
        }

        fun hay(): Boolean = texto != null

        /** Devuelve lo guardado y lo borra: no se dice dos veces. */
        fun tomar(): String? {
            val t = texto
            texto = null
            return t
        }

        fun limpiar() {
            texto = null
        }
    }
}

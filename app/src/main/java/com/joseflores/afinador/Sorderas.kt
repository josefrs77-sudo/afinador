package com.joseflores.afinador

/**
 * Las dos esperas de la app, separadas a proposito.
 *
 * Sordera propia: mientras la app misma suena (su voz o sus avisos), el
 * microfono la oiria y volveria a decidir sobre su propio sonido. Esa espera
 * dura lo que dura el sonido y nada mas.
 *
 * Lector: cuando otra app habla por el altavoz (el lector de pantalla), el
 * microfono tambien la oye, pero eso NO es razon para dejar de analizar ni para
 * dejar de pintar la pantalla: solo para que la voz del afinador no hable encima
 * del lector. En cuanto el lector calla, la voz vuelve, sin plazo.
 *
 * Antes habia una sola sordera que lo apagaba todo: con el lector hablando cada
 * pocos segundos, la app se quedaba 10 s sin analizar y sin avisar, y eso se
 * sentia como "los sonidos a veces no suenan". Estas dos funciones son la regla,
 * en un solo sitio y sin Android, para poder probarlas.
 */
object Sorderas {

    /**
     * Red de seguridad mientras el lector habla: Android no avisa cuando otra
     * app deja de hablar, asi que si el aviso de que termino no llega, a los 3 s
     * la voz vuelve igual. No es un tiempo de espera normal.
     */
    const val TOPE_LECTOR_MS = 3000L

    /** Se puede analizar salvo que la app misma este sonando. */
    fun puedeAnalizar(ahoraMs: Long, sorderaPropiaHastaMs: Long): Boolean = ahoraMs >= sorderaPropiaHastaMs

    /**
     * Armar la ventana del lector cuando aparece audio de accesibilidad.
     *
     * Solo si el que suena NO es la app: su propia voz tambien puede llegar
     * marcada como audio de accesibilidad, y armarla con el propio eco dejaria
     * al afinador callado detras de cada frase suya.
     */
    fun armarLector(sonandoOtro: Boolean, appHablando: Boolean): Boolean = sonandoOtro && !appHablando

    /** La voz espera tambien a que el lector calle. */
    fun puedeHablar(ahoraMs: Long, sorderaPropiaHastaMs: Long, lectorHastaMs: Long): Boolean =
        ahoraMs >= sorderaPropiaHastaMs && ahoraMs >= lectorHastaMs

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

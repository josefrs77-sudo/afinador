package com.joseflores.afinador

import android.content.Context

/**
 * Los ajustes que sobreviven a cerrar la app.
 *
 * Un ajuste que se pierde obliga a volver a ponerlo cada vez, y eso es trabajo
 * para el usuario. Se guardan en el telefono y se leen al arrancar; la primera
 * vez valen los predeterminados: precision relajada, cuerda al aire y
 * sensibilidad normal.
 */
class Ajustes(contexto: Context) {

    private val prefs = contexto.getSharedPreferences("afinador-ajustes", Context.MODE_PRIVATE)

    /**
     * El nivel de precision: relajado (5 cents) o estricto (2).
     *
     * Antes fue un numero de 1 a 10 y, mas atras, dos modos con nombre (Normal
     * y Preciso). Los dos se traducen sin perder nada: un numero de 1 o 2 era
     * una eleccion a proposito de apretar mas, asi que va a estricto; de 3 en
     * adelante era el valor de fabrica de entonces, que ahora es relajado. Y
     * Preciso (1 cent) tambien va a estricto.
     */
    var precision: Precision
        get() {
            val guardado = prefs.getString(CLAVE_PRECISION, null)
            if (guardado != null) return valor(guardado, Precision.RELAJADO)
            if (prefs.contains(CLAVE_AFINADO)) {
                val viejo = prefs.getInt(CLAVE_AFINADO, 3)
                return if (viejo <= 2) Precision.ESTRICTO else Precision.RELAJADO
            }
            return Precision.RELAJADO
        }
        set(v) { prefs.edit().putString(CLAVE_PRECISION, v.name).apply() }

    var escucha: Escucha
        get() = valor(prefs.getString(CLAVE_ESCUCHA, null), Escucha.AL_AIR)
        set(v) { prefs.edit().putString(CLAVE_ESCUCHA, v.name).apply() }

    var sensibilidad: Sensibilidad
        get() = valor(prefs.getString(CLAVE_SENSIBILIDAD, null), Sensibilidad.NORMAL)
        set(v) { prefs.edit().putString(CLAVE_SENSIBILIDAD, v.name).apply() }

    var fuenteAudio: FuenteAudio
        get() = valor(prefs.getString(CLAVE_FUENTE, null), FuenteAudio.AUTOMATICO)
        set(v) { prefs.edit().putString(CLAVE_FUENTE, v.name).apply() }

    var modoTono: ModoTono
        get() = valor(prefs.getString(CLAVE_TONO, null), ModoTono.SOSTENIDO)
        set(v) { prefs.edit().putString(CLAVE_TONO, v.name).apply() }

    /**
     * Mantener la pantalla encendida mientras escucha. De fabrica, si.
     *
     * Es lo que le deja afinar sin tocar el telefono. Se suelta sola a los diez
     * minutos para no dejarse la bateria si se va y lo deja escuchando.
     */
    var mantenerPantalla: Boolean
        get() = prefs.getBoolean(CLAVE_PANTALLA, true)
        set(v) { prefs.edit().putBoolean(CLAVE_PANTALLA, v).apply() }

    /**
     * Mantener la pantalla encendida mientras escucha. De fabrica, si.
     *
     * Es lo que le deja afinar sin tocar el telefono. Se suelta sola a los diez
     * minutos para no dejarse la bateria si se va y lo deja escuchando.
     */
    var mantenerPantalla: Boolean
        get() = prefs.getBoolean(CLAVE_PANTALLA, true)
        set(v) { prefs.edit().putBoolean(CLAVE_PANTALLA, v).apply() }

    /** Avisos por sonido en el modo automatico. De fabrica, marcada. */
    var avisosSonido: Boolean
        get() = prefs.getBoolean(CLAVE_AVISOS_SONIDO, true)
        set(v) { prefs.edit().putBoolean(CLAVE_AVISOS_SONIDO, v).apply() }

    /**
     * Que aviso suena en el modo automatico: notas o pitido. De fabrica, notas,
     * que es la que Jose aprobo primero. Si el telefono tiene guardado un valor
     * que ya no existe, cae en notas.
     */
    var varianteAviso: VarianteAviso
        get() = valor(prefs.getString(CLAVE_AVISO_VARIANTE, null), VarianteAviso.NOTAS)
        set(v) { prefs.edit().putString(CLAVE_AVISO_VARIANTE, v.name).apply() }

    /** null = no la ha elegido a mano: manda la deteccion de lector de pantalla. */
    var vozElegida: Boolean?
        get() = if (prefs.contains(CLAVE_VOZ)) prefs.getBoolean(CLAVE_VOZ, false) else null
        set(v) {
            if (v == null) prefs.edit().remove(CLAVE_VOZ).apply()
            else prefs.edit().putBoolean(CLAVE_VOZ, v).apply()
        }

    var vozAutoElegida: Boolean?
        get() = if (prefs.contains(CLAVE_VOZ_AUTO)) prefs.getBoolean(CLAVE_VOZ_AUTO, false) else null
        set(v) {
            if (v == null) prefs.edit().remove(CLAVE_VOZ_AUTO).apply()
            else prefs.edit().putBoolean(CLAVE_VOZ_AUTO, v).apply()
        }

    /** Un nombre guardado que ya no existe (version vieja) cae en el predeterminado. */
    private inline fun <reified T : Enum<T>> valor(guardado: String?, porDefecto: T): T {
        if (guardado == null) return porDefecto
        return try {
            enumValueOf<T>(guardado)
        } catch (e: IllegalArgumentException) {
            porDefecto
        }
    }

    private companion object {
        const val CLAVE_PRECISION = "precision"
        /** Vieja clave del numero de 1 a 10: solo se lee para migrar. */
        const val CLAVE_AFINADO = "afinadoCents"
        const val CLAVE_ESCUCHA = "escucha"
        const val CLAVE_SENSIBILIDAD = "sensibilidad"
        const val CLAVE_FUENTE = "fuente"
        const val CLAVE_TONO = "tono"
        const val CLAVE_AVISOS_SONIDO = "avisosSonido"
        const val CLAVE_AVISO_VARIANTE = "avisoVariante"
        const val CLAVE_VOZ = "voz"
        const val CLAVE_VOZ_AUTO = "vozAuto"
        const val CLAVE_PANTALLA = "mantenerPantalla"
        const val CLAVE_PANTALLA = "mantenerPantalla"
    }
}

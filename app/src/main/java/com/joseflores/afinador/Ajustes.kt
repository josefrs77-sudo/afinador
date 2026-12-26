package com.joseflores.afinador

import android.content.Context

/**
 * Los ajustes que sobreviven a cerrar la app.
 *
 * Un ajuste que se pierde obliga a volver a ponerlo cada vez, y eso es trabajo
 * para el usuario. Se guardan en el telefono y se leen al arrancar; la primera
 * vez valen los predeterminados: Normal, Cuerda al aire y Normal.
 */
class Ajustes(contexto: Context) {

    private val prefs = contexto.getSharedPreferences("afinador-ajustes", Context.MODE_PRIVATE)

    var precision: Precision
        get() = valor(prefs.getString(CLAVE_PRECISION, null), Precision.NORMAL)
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
        const val CLAVE_ESCUCHA = "escucha"
        const val CLAVE_SENSIBILIDAD = "sensibilidad"
        const val CLAVE_FUENTE = "fuente"
        const val CLAVE_TONO = "tono"
    }
}

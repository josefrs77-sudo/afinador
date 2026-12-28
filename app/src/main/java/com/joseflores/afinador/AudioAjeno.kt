package com.joseflores.afinador

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper

/**
 * El audio de otros que esta sonando por el altavoz, como la voz del lector de
 * pantalla.
 *
 * Cuando Jose desliza el dedo, Jieshuo habla, el altavoz suena, y el microfono
 * lo oye: no es un error de calculo, es acoplamiento acustico. Android deja
 * saber que audio esta sonando y con que uso, y el uso de accesibilidad esta
 * definido justamente como "el de un lector de pantalla"
 * (AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY). Con eso la app se calla
 * mientras el lector habla, y 150 ms mas.
 *
 * Si un lector no marca su audio con ese uso, esto no lo ve; por eso el resto
 * del afinador tampoco depende de esto: los avisos esperan a que la condicion
 * dure, y una frase corta no alcanza a cambiar la pantalla.
 *
 * En Android 36 la unica consulta publica es el uso del reproductor
 * (getAudioAttributes); si el reproductor sigue activo o en pausa
 * (isActive/getPlayerState) no es API publica, asi que aqui se mira solo el uso
 * y la app pone un tope de tiempo por su cuenta (Sorderas.TOPE_LECTOR_MS): si un
 * lector deja su reproductor en la lista aunque no hable, la voz vuelve a los
 * 3 s en vez de quedarse callada para siempre. El tope es solo la red de
 * seguridad: lo normal es que la voz vuelva en cuanto llega el aviso de que el
 * lector termino.
 */
class AudioAjeno(contexto: Context, private val alCambiar: (Boolean) -> Unit) {

    private val gestor = contexto.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var puesto = false

    private val devolucion = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configuraciones: MutableList<AudioPlaybackConfiguration>?) {
            alCambiar(hayVozDeOtro(configuraciones ?: emptyList()))
        }
    }

    fun empezar() {
        val g = gestor ?: return
        if (puesto) return
        try {
            g.registerAudioPlaybackCallback(devolucion, Handler(Looper.getMainLooper()))
            puesto = true
        } catch (e: Exception) {
            puesto = false
        }
        alCambiar(hayVozDeOtro(configuracionesActivas()))
    }

    fun parar() {
        val g = gestor ?: return
        if (!puesto) return
        try { g.unregisterAudioPlaybackCallback(devolucion) } catch (e: Exception) { }
        puesto = false
        alCambiar(false)
    }

    private fun configuracionesActivas(): List<AudioPlaybackConfiguration> = try {
        gestor?.activePlaybackConfigurations ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    /** Los usos de audio que hay sonando ahora mismo, en palabras. */
    fun usosAhora(): String = usosTexto(configuracionesActivas())

    companion object {

        /** Nombre corto de un uso de audio, para el diagnostico. */
        fun nombreUso(uso: Int): String = when (uso) {
            AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY -> "accesibilidad"
            AudioAttributes.USAGE_ASSISTANT -> "asistente"
            AudioAttributes.USAGE_MEDIA -> "multimedia"
            AudioAttributes.USAGE_VOICE_COMMUNICATION -> "llamada"
            AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING -> "senal de llamada"
            AudioAttributes.USAGE_NOTIFICATION -> "notificacion"
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE -> "timbre"
            AudioAttributes.USAGE_ALARM -> "alarma"
            AudioAttributes.USAGE_ASSISTANCE_SONIFICATION -> "sonidos del sistema"
            AudioAttributes.USAGE_GAME -> "juego"
            else -> "uso " + uso
        }

        /** Los usos de una lista, sin repetir y en palabras. */
        fun usosTexto(configuraciones: List<AudioPlaybackConfiguration>): String {
            val usos = ArrayList<String>()
            for (c in configuraciones) {
                val nombre = try { nombreUso(c.audioAttributes.usage) } catch (e: Exception) { null }
                if (nombre != null && !usos.contains(nombre)) usos.add(nombre)
            }
            return if (usos.isEmpty()) "ninguno" else usos.joinToString(", ")
        }

        /** Si alguna de esas reproducciones es audio de accesibilidad o de un asistente. */
        fun hayVozDeOtro(configuraciones: List<AudioPlaybackConfiguration>): Boolean = configuraciones.any { c ->
            try {
                val uso = c.audioAttributes.usage
                uso == AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY || uso == AudioAttributes.USAGE_ASSISTANT
            } catch (e: Exception) {
                false
            }
        }
    }
}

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

    companion object {
        /** Si alguna de esas reproducciones es audio de accesibilidad o de un asistente. */
        fun hayVozDeOtro(configuraciones: List<AudioPlaybackConfiguration>): Boolean = configuraciones.any { c ->
            try {
                val uso = c.audioAttributes.usage
                c.isActive && (uso == AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY || uso == AudioAttributes.USAGE_ASSISTANT)
            } catch (e: Exception) {
                false
            }
        }
    }
}

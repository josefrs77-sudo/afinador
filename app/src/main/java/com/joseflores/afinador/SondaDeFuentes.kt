package com.joseflores.afinador

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.Locale
import kotlin.math.sqrt

/**
 * Mide el nivel que da cada fuente de microfono del telefono, para saber cual
 * conviene antes de decidir a ciegas.
 *
 * Es lo que hace falta cuando la app no oye: la fuente "sin procesar" puede
 * abrir y dar un nivel bajisimo en un telefono, y la de reconocimiento de voz o
 * la normal pueden dar mas. Se abre cada una dos segundos, se mide el valor
 * eficaz y se cierra en el mismo sitio: nunca queda una abierta.
 *
 * No usa el contador de [Capturas] porque corre con el afinador parado y no es
 * una captura de escucha; aun asi abre y cierra una cada vez.
 */
object SondaDeFuentes {

    /** Lo que dio una fuente: su nombre, la frecuencia y el nivel, o el error. */
    data class Medida(val nombre: String, val tasa: Int, val db: Double?, val error: String) {
        /** Una linea, para la pantalla y para el diagnostico. */
        fun texto(): String = if (db == null) {
            nombre + ": " + (if (error.isEmpty()) "no dio nivel" else error)
        } else {
            nombre + ": " + String.format(Locale.US, "%.1f dBFS", db)
        }
    }

    private val FUENTES = listOf(
        MediaRecorder.AudioSource.UNPROCESSED to "sin procesar",
        MediaRecorder.AudioSource.VOICE_RECOGNITION to "reconocimiento de voz",
        MediaRecorder.AudioSource.MIC to "microfono normal"
    )

    /** Las tres fuentes, a 48 kHz y, si esa no da nivel, a 44,1 kHz. */
    fun medirTodas(ms: Int = 2000): List<Medida> = FUENTES.map { (codigo, nombre) ->
        val a48 = medir(codigo, nombre, 48000, ms)
        if (a48.db != null) a48 else medir(codigo, nombre, 44100, ms)
    }

    private fun medir(fuente: Int, nombre: String, tasa: Int, ms: Int): Medida {
        val minimo = try {
            AudioRecord.getMinBufferSize(tasa, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        } catch (e: Exception) {
            -1
        }
        if (minimo <= 0) return Medida(nombre, tasa, null, "el telefono no dio tamano de bufer")
        val r = try {
            AudioRecord(
                fuente,
                tasa,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimo * 2, 8192)
            )
        } catch (e: Exception) {
            return Medida(nombre, tasa, null, e.message ?: "no abrio")
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            try { r.release() } catch (e: Exception) { }
            return Medida(nombre, tasa, null, "no se pudo iniciar")
        }
        try {
            r.startRecording()
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return Medida(nombre, tasa, null, "no arranco")
            }
            val bufer = ShortArray(2048)
            var suma = 0.0
            var cuentas = 0L
            val fin = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < fin) {
                val leidos = r.read(bufer, 0, bufer.size)
                if (leidos <= 0) break
                for (i in 0 until leidos) {
                    val v = bufer[i] / 32768.0
                    suma += v * v
                    cuentas++
                }
            }
            if (cuentas == 0L) return Medida(nombre, tasa, null, "no dio muestras")
            return Medida(nombre, tasa, PisoRuido.nivelDb(sqrt(suma / cuentas)), "")
        } catch (e: Exception) {
            return Medida(nombre, tasa, null, e.message ?: "fallo la lectura")
        } finally {
            try { r.stop() } catch (e: Exception) { }
            try { r.release() } catch (e: Exception) { }
        }
    }
}

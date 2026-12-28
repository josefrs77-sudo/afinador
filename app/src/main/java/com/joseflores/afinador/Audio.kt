package com.joseflores.afinador

import android.media.audiofx.AcousticEchoCanceler
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor

/**
 * Entrada de microfono. Se pide la fuente sin procesar: la reduccion de ruido y
 * el control automatico de ganancia del telefono cambian el nivel mientras la
 * cuerda suena y descolocan la lectura. Si el telefono no la tiene, se usa la
 * que haya y se dice en el diagnostico.
 */
class CapturaAudio(
    private val alLeer: (FloatArray, Int) -> Unit,
    /** Alternativa: se salta la fuente sin procesar y se usa la del sistema. */
    private val alternativa: Boolean = false,
    /** Lo que declara el telefono: true, false, o null si no lo dice. */
    private val soportaSinProcesar: Boolean? = null
) {

    private var hilo: Thread? = null
    @Volatile private var activo = false
    private var record: AudioRecord? = null

    var frecuencia = 0
        private set
    var fuente = ""
        private set
    var ultimoError = ""
        private set
    /** Que efectos se apagaron en la entrada, para el diagnostico. */
    var efectos = ""
        private set
    private val efectosVivos = mutableListOf<AudioEffect>()

    /**
     * Abre la entrada. Garantiza dos cosas: que no haya otra captura abierta
     * (si la hay, falla en vez de acumular) y que cualquier fallo libere el
     * AudioRecord y el contador, tambien cuando `startRecording()` lanza.
     */
    fun iniciar(): Boolean {
        if (activo) return true
        if (!Capturas.abrir()) {
            ultimoError = "ya hay una captura de audio abierta"
            return false
        }
        var exito = false
        try {
            exito = abrirDeVerdad()
            return exito
        } finally {
            if (!exito) Capturas.cerrar()
        }
    }

    private fun abrirDeVerdad(): Boolean {
        val candidatas = ArrayList<Triple<Int, Int, String>>()
        for (fuente in candidatasFuente(alternativa, soportaSinProcesar)) {
            val codigo = when (fuente) {
                Fuente.SIN_PROCESAR -> MediaRecorder.AudioSource.UNPROCESSED
                Fuente.VOZ -> MediaRecorder.AudioSource.VOICE_RECOGNITION
                Fuente.MICROFONO -> MediaRecorder.AudioSource.MIC
            }
            val nombre = when (fuente) {
                Fuente.SIN_PROCESAR -> "sin procesar"
                Fuente.VOZ -> "reconocimiento de voz"
                Fuente.MICROFONO -> "microfono normal"
            }
            candidatas.add(Triple(codigo, 48000, nombre))
            candidatas.add(Triple(codigo, 44100, nombre))
        }
        for (candidata in candidatas) {
            val fuenteAudio = candidata.first
            val tasa = candidata.second
            val nombreFuente = candidata.third
            val minimo = AudioRecord.getMinBufferSize(
                tasa,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minimo <= 0) continue
            val tamano = maxOf(minimo * 2, tasa / 2 * 2)
            val r = try {
                AudioRecord(fuenteAudio, tasa, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, tamano)
            } catch (e: Exception) {
                ultimoError = e.message ?: "no se pudo crear la entrada"
                null
            }
            if (r == null || r.state != AudioRecord.STATE_INITIALIZED) {
                r?.release()
                continue
            }
            record = r
            frecuencia = tasa
            fuente = nombreFuente
            break
        }
        val r = record ?: run {
            ultimoError = "este telefono no dio acceso al microfono"
            return false
        }
        apagarEfectos(r)
        val arranco = try {
            r.startRecording()
            true
        } catch (e: Exception) {
            ultimoError = e.message ?: "el microfono no arranco"
            false
        }
        if (!arranco || r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            if (ultimoError.isEmpty()) ultimoError = "el microfono no arranco"
            liberarEfectos()
            r.release()
            record = null
            return false
        }
        activo = true
        val h = Thread {
            val salto = Musica.salto(Musica.ventana(Musica.frecuencia(23), frecuencia))
            val hop = ShortArray(salto)
            val flotantes = FloatArray(salto)
            while (activo) {
                val leidos = try {
                    r.read(hop, 0, hop.size)
                } catch (e: Exception) {
                    ultimoError = e.message ?: "fallo la lectura"
                    -1
                }
                if (leidos <= 0) {
                    if (leidos < 0) break
                    continue
                }
                for (i in 0 until leidos) flotantes[i] = hop[i] / 32768f
                val bloque = if (leidos == flotantes.size) flotantes else flotantes.copyOf(leidos)
                alLeer(bloque, frecuencia)
            }
        }
        h.name = "captura"
        h.priority = Thread.MAX_PRIORITY
        hilo = h
        h.start()
        return true
    }

    /**
     * Apaga lo que el telefono pueda tener encendido en esta entrada.
     *
     * La documentacion de Android pide que VOICE_RECOGNITION venga con el
     * procesamiento apagado, pero no todos los telefonos lo cumplen: la
     * ganancia automatica sube y baja sola y se come una cuerda delgada y
     * callada, que es justo el caso del mi agudo. Se apaga a mano y se deja
     * dicho en el diagnostico.
     */
    private fun apagarEfectos(r: AudioRecord) {
        val sesion = r.audioSessionId
        val apagados = mutableListOf<String>()
        try {
            val agc = AutomaticGainControl.create(sesion)
            if (agc != null) {
                agc.enabled = false
                efectosVivos.add(agc)
                apagados.add("ganancia automatica")
            }
        } catch (e: Exception) { }
        try {
            val eco = AcousticEchoCanceler.create(sesion)
            if (eco != null) {
                eco.enabled = false
                efectosVivos.add(eco)
                apagados.add("cancelacion de eco")
            }
        } catch (e: Exception) { }
        try {
            val ruido = NoiseSuppressor.create(sesion)
            if (ruido != null) {
                ruido.enabled = false
                efectosVivos.add(ruido)
                apagados.add("supresion de ruido")
            }
        } catch (e: Exception) { }
        efectos = if (apagados.isEmpty()) "el telefono no reporta efectos" else "apagados: " + apagados.joinToString(", ")
    }

    fun detener() {
        val estabaAbierta = activo
        activo = false
        hilo?.let { try { it.join(400) } catch (e: InterruptedException) { } }
        hilo = null
        record?.let {
            try { it.stop() } catch (e: Exception) { }
            it.release()
        }
        record = null
        liberarEfectos()
        if (estabaAbierta) Capturas.cerrar()
    }

    private fun liberarEfectos() {
        for (e in efectosVivos) {
            try { e.release() } catch (ex: Exception) { }
        }
        efectosVivos.clear()
    }
}

/** Sonidos cortos de aviso y tono de referencia sostenido. */
object Reproductor {

    private var corto: AudioTrack? = null

    /** Devuelve si el sonido llego a sonar: el AudioTrack puede no crearse. */
    fun sonar(fs: Int, muestras: FloatArray): Boolean {
        try {
            // Bajar el volumen antes de parar: cortar en seco un sonido que
            // esta sonando hace un chasquido.
            corto?.let {
                try {
                    it.setVolume(0f)
                    it.stop()
                    it.release()
                } catch (e: Exception) { }
            }
            val pcm = ShortArray(muestras.size) { (muestras[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
            // Los avisos van por el flujo de multimedia, el mismo del tono de
            // referencia. Con el flujo de sonidos del sistema el control de
            // volumen de multimedia no los toca, y no hay forma de bajarle el
            // volumen a la app sin bajarle el de las notificaciones.
            val pista = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(fs)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            pista.write(pcm, 0, pcm.size)
            pista.play()
            corto = pista
            return true
        } catch (e: Exception) {
            // Un aviso que no suena no debe tumbar la app, pero queda anotado.
            return false
        }
    }

    /** Chasquido del modo automatico, por el mismo flujo que los avisos. */
    fun chasquido() {
        sonar(48000, Sonidos.chasquido())
    }

    fun callar() {
        corto?.let {
            try {
                it.setVolume(0f)
                it.stop()
                it.release()
            } catch (e: Exception) { }
        }
        corto = null
    }
}

/**
 * Tono sostenido: suena hasta que se para. Es lo que hace falta para afinar de
 * oido por batidos, y lo que Jose pidio en lugar de una muestra que se apaga.
 */
class TonoSostenido(
    private val fs: Int,
    private val f0: Double,
    private val timbre: Timbre,
    private val modoTono: ModoTono = ModoTono.SOSTENIDO
) {

    private var hilo: Thread? = null
    @Volatile private var activo = false
    private var pista: AudioTrack? = null

    fun iniciar() {
        detener()
        val minimo = AudioTrack.getMinBufferSize(
            fs,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val tamano = maxOf(minimo, fs / 2)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(fs)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(tamano)
            .build()
        pista = t
        activo = true
        val generador = GeneradorTono(fs, f0, timbre, modoTono)
        val bloque = FloatArray(1024)
        val pcm = ShortArray(1024)
        val h = Thread {
            try {
                t.play()
                while (activo) {
                    generador.siguiente(bloque, 0, bloque.size)
                    for (i in bloque.indices) pcm[i] = (bloque[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    t.write(pcm, 0, pcm.size)
                }
            } catch (e: Exception) {
                // Si el audio falla, se apaga solo.
            } finally {
                try { t.stop() } catch (e: Exception) { }
                t.release()
            }
        }
        h.name = "tono"
        h.priority = Thread.MAX_PRIORITY
        hilo = h
        h.start()
    }

    fun detener() {
        val estabaAbierta = activo
        activo = false
        hilo?.let { try { it.join(400) } catch (e: InterruptedException) { } }
        hilo = null
        pista = null
    }
}

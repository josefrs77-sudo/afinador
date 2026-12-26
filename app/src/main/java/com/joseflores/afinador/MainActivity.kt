package com.joseflores.afinador

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var estado by mutableStateOf(EstadoUi())

    private var captura: CapturaAudio? = null
    private var detector: Detector? = null
    private var estabilidad: Estabilidad? = null
    private var tono: TonoSostenido? = null
    private var tts: TextToSpeech? = null
    private var vozLista = false

    private var objetivo = 0.0
    private var ultimoAviso = Aviso.SILENCIO
    private var contador = 0

    /**
     * Hasta cuando la app no debe decidir nada porque esta sonando ella misma.
     * El microfono va sin procesar (sin cancelacion de eco), asi que todo lo que
     * suena por el altavoz entra al microfono: si se sigue decidiendo mientras
     * suena un aviso, la app se oye, se cree una cuerda y vuelve a sonar. Ese
     * bucle es el ruido de laboratorio.
     */
    @Volatile private var sorderaHastaMs = 0L
    private var ultimoAvisoSonadoMs = 0L
    private val avisosRecientes = ArrayDeque<Long>()
    @Volatile private var reiniciarEstabilidad = false

    private var ultimaVozMs = 0L
    private var hablando = false
    private var ultimoAvisoEmitido = Aviso.SILENCIO
    private var cascadaAnotada = false
    private val diagnostico = Diagnostico()

    private val pedirPermiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
        if (concedido) {
            estado = estado.copy(mensaje = "Permiso concedido. Toca una cuerda.")
            empezarAEscuchar()
        } else {
            estado = estado.copy(
                error = "Sin permiso del microfono no puedo oir la cuerda. Puedes afinar de oido con los tonos.",
                mensaje = "Sin microfono. Los tonos siguen funcionando."
            )
            hablar("Sin permiso del microfono. Puedes afinar de oido con los tonos.")
        }
    }

    /**
     * Con la pantalla apagada el sistema no siempre avisa con onStop, asi que
     * ademas de atar el audio a la vida de la actividad se escucha el aviso de
     * pantalla apagada. Un afinador no tiene nada que hacer sonando con el
     * telefono en el bolsillo.
     */
    private val receptorPantalla = object : BroadcastReceiver() {
        override fun onReceive(contexto: Context?, intento: Intent?) {
            if (intento?.action == Intent.ACTION_SCREEN_OFF) {
                callarTodo()
            }
        }
    }
    private var receptorPuesto = false

    override fun onStart() {
        super.onStart()
        if (!receptorPuesto) {
            try {
                ContextCompat.registerReceiver(
                    this,
                    receptorPantalla,
                    IntentFilter(Intent.ACTION_SCREEN_OFF),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                receptorPuesto = true
            } catch (e: Exception) {
                // Si no se puede, queda el corte de onStop.
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (receptorPuesto) {
            try { unregisterReceiver(receptorPantalla) } catch (e: Exception) { }
            receptorPuesto = false
        }
        callarTodo()
    }

    /** Corta tono, microfono y voz: al salir de la app o al apagarse la pantalla. */
    private fun callarTodo() {
        detenerTodo()
        try { tts?.stop() } catch (e: Exception) { }
        hablando = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0"
        } catch (e: Exception) {
            "0.1.0"
        }
        diagnostico.version = version
        estado = estado.copy(version = version)

        tts = TextToSpeech(this) { resultado ->
            vozLista = resultado == TextToSpeech.SUCCESS
            if (vozLista) {
                try { tts?.setLanguage(Locale("es", "MX")) } catch (e: Exception) { }
                tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { hablando = true }
                    override fun onDone(utteranceId: String?) { hablando = false }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { hablando = false }
                })
            }
        }

        setContent {
            MaterialTheme {
                Surface {
                    Pantalla(
                        estado = estado,
                        onElegirAfinacion = { a -> elegirAfinacion(a) },
                        onElegirCuerda = { i -> elegirCuerda(i) },
                        onAlternarEscucha = { alternarEscucha() },
                        onAlternarModo = { alternarModo() },
                        onAlternarTono = { alternarTono() },
                        onElegirTimbre = { t -> elegirTimbre(t) },
                        onAlternarVoz = { alternarVoz() },
                        onAbrir = { d -> abrir(d) },
                        onCerrar = { estado = estado.copy(dialogo = Dialogo.NINGUNO) },
                        onCopiar = { copiar() },
                        onPedirPermiso = { pedirPermiso.launch(Manifest.permission.RECORD_AUDIO) },
                        onIrA = { v -> estado = estado.copy(ventana = v) }
                    )
                }
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            abrir(Dialogo.PERMISO)
        }
    }

    private fun elegirAfinacion(a: Afinacion) {
        detenerTodo()
        estado = estado.copy(afinacion = a, indiceCuerda = 0, mensaje = a.nombre + " elegido. Cuerda " + a.cuerdas[0].numero + ", " + a.cuerdas[0].nota + ".", aviso = Aviso.SILENCIO)
        hablar(a.nombre + ". Cuerda " + a.cuerdas[0].numero + ", " + a.cuerdas[0].nota)
        prepararObjetivo()
    }

    private fun elegirCuerda(indice: Int) {
        val c = estado.afinacion.cuerdas.getOrNull(indice) ?: return
        // Tocar la cuerda que ya esta sonando la para; tocar otra la elige y suena.
        if (indice == estado.indiceCuerda && estado.tonando) {
            pararTono()
            return
        }
        pararTono()
        estado = estado.copy(indiceCuerda = indice, mensaje = "Cuerda " + c.numero + ", " + c.nota + ".", aviso = Aviso.SILENCIO, detalle = "")
        prepararObjetivo()
        // Un toque en la cuerda la elige y suena: elegir y despues ir a otro
        // boton a que suene es un paso de mas.
        empezarTono()
    }

    private fun prepararObjetivo() {
        val c = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda) ?: return
        objetivo = Musica.frecuencia(c.midi)
        detector?.reiniciar()
        estabilidad?.reiniciar()
        ultimoAviso = Aviso.SILENCIO
        diagnostico.afinacion = estado.afinacion.nombre
        diagnostico.cuerda = c.numero.toString() + " " + c.nota
        diagnostico.timbre = etiquetaTimbre(estado.timbre, Musica.frecuencia(c.midi))
    }

    private fun alternarModo() {
        val nuevo = !estado.modoOido
        if (nuevo) detenerEscucha()
        estado = estado.copy(modoOido = nuevo, mensaje = if (nuevo) "Afinar de oido: solo tonos." else "Afinar con el microfono.", aviso = Aviso.SILENCIO)
        hablar(if (nuevo) "Afinar de oido. Solo tonos." else "Afinar con el microfono.")
    }

    private fun alternarVoz() {
        val nuevo = !estado.voz
        estado = estado.copy(voz = nuevo)
        hablar(if (nuevo) "Avisos por voz encendidos." else "Avisos por voz apagados.")
    }

    private fun elegirTimbre(t: Timbre) {
        estado = estado.copy(timbre = t)
        val f = Musica.frecuencia(estado.afinacion.cuerdas[estado.indiceCuerda].midi)
        val etiqueta = etiquetaTimbre(t, f)
        diagnostico.timbre = etiqueta
        if (estado.tonando) {
            pararTono()
            empezarTono()
        }
        hablar(etiqueta)
    }

    private fun alternarTono() {
        if (estado.tonando) pararTono() else empezarTono()
    }

    /**
     * El tono y el microfono no son excluyentes. Antes, tocar una cuerda apagaba
     * el microfono y habia que volver a encenderlo: tres pasos para afinar otra
     * cuerda. Ahora el microfono sigue abierto y solo se queda sordo mientras el
     * tono suena; al pararlo retoma solo, con la cuerda ya elegida.
     */
    private fun empezarTono() {
        val c = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda) ?: return
        val f = Musica.frecuencia(c.midi)
        val t = TonoSostenido(48000, f, estado.timbre)
        tono = t
        t.iniciar()
        // Mientras el tono suena, el microfono no decide nada.
        sorderaHastaMs = Long.MAX_VALUE
        val mensaje = if (estado.escuchando) {
            "Tono de " + c.nota + " sonando. Tócala otra vez y sigo escuchando."
        } else {
            "Tono de " + c.nota + " sonando. Suena hasta que lo pares."
        }
        estado = estado.copy(tonando = true, mensaje = mensaje)
        hablar("Tono de " + c.nota)
        if (PARAR_TONO_SOLO_MS > 0L) {
            reloj.postDelayed(pararTonoAutomatico, PARAR_TONO_SOLO_MS)
        }
    }

    private fun pararTono() {
        reloj.removeCallbacks(pararTonoAutomatico)
        tono?.detener()
        tono = null
        // La cola del tono no debe entrar en la proxima lectura.
        sorderaHastaMs = System.currentTimeMillis() + 300L
        reiniciarEstabilidad = true
        if (estado.tonando) {
            val c = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda)
            val nombre = if (c != null) "Cuerda " + c.numero + ", " + c.nota + "." else ""
            val mensaje = if (estado.escuchando) {
                "Escuchando. " + nombre
            } else {
                "Tono parado."
            }
            estado = estado.copy(tonando = false, mensaje = mensaje)
        }
    }

    private val reloj = android.os.Handler(android.os.Looper.getMainLooper())
    private val pararTonoAutomatico = Runnable { pararTono() }

    private fun alternarEscucha() {
        if (estado.escuchando) detenerEscucha() else empezarAEscuchar()
    }

    private fun empezarAEscuchar() {
        if (estado.modoOido) {
            estado = estado.copy(mensaje = "Estas en modo de oido. Apaga ese modo para usar el microfono.")
            hablar("Estas en modo de oido. Apaga ese modo para usar el microfono.")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pedirPermiso.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        pararTono()
        Reproductor.callar()
        val c = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda) ?: return
        objetivo = Musica.frecuencia(c.midi)
        diagnostico.limpiar()
        diagnostico.afinacion = estado.afinacion.nombre
        diagnostico.cuerda = c.numero.toString() + " " + c.nota

        val cap = CapturaAudio { hop, fs ->
            procesar(hop, fs)
        }
        if (!cap.iniciar()) {
            estado = estado.copy(
                error = "No pude abrir el microfono: " + cap.ultimoError,
                mensaje = "No te oigo. Revisa el permiso del microfono."
            )
            hablar("No te oigo. Revisa el permiso del microfono.")
            return
        }
        captura = cap
        detector = Detector(cap.frecuencia, 1)
        detector?.depurar = false
        estabilidad = Estabilidad(Musica.bandaEntra(objetivo), Musica.bandaSale(objetivo), Musica.sostenidoMs(objetivo))
        ultimoAviso = Aviso.SILENCIO
        ultimoAvisoEmitido = Aviso.SILENCIO
        ultimoAvisoSonadoMs = 0L
        avisosRecientes.clear()
        cascadaAnotada = false
        sorderaHastaMs = 0L
        diagnostico.frecuenciaCaptura = cap.frecuencia
        diagnostico.fuente = cap.fuente
        estado = estado.copy(escuchando = true, error = "", mensaje = "Escuchando la cuerda " + c.numero + ", " + c.nota + ".", detalle = "")
        hablar("Escuchando la cuerda " + c.numero + ", " + c.nota)
    }

    private fun detenerEscucha() {
        captura?.detener()
        captura = null
        detector = null
        estabilidad = null
        if (estado.escuchando) {
            estado = estado.copy(escuchando = false, mensaje = "Deje de escuchar.", aviso = Aviso.SILENCIO, detalle = "")
        }
    }

    private fun detenerTodo() {
        detenerEscucha()
        pararTono()
        Reproductor.callar()
    }

    /** Corre en el hilo del audio: no toca la pantalla directamente. */
    private fun procesar(hop: FloatArray, fs: Int) {
        val d = detector ?: return
        val e = estabilidad ?: return
        val a = d.analizar(hop, objetivo)
        val ahora = System.currentTimeMillis()

        // Mientras la app esta sonando no se decide nada: si se decidiera, el
        // microfono oiria el propio aviso y volveria a sonar.
        if (ahora < sorderaHastaMs) {
            reiniciarEstabilidad = true
            return
        }
        if (reiniciarEstabilidad) {
            // Se sale del silencio: el historial de antes ya no vale.
            e.reiniciar()
            reiniciarEstabilidad = false
            ultimoAviso = Aviso.SILENCIO
        }

        val aviso = e.actualizar(a, ahora)
        contador++
        if (aviso != ultimoAviso || contador % 40 == 0) {
            diagnostico.anotar(a, objetivo, aviso, ahora)
        }
        // La pantalla se refresca ocho veces por segundo, no en cada salto: mas
        // rapido no se lee y solo hace parpadear al lector de pantalla.
        if (aviso == ultimoAviso && contador % 8 != 0) return
        ultimoAviso = aviso
        val mensaje = mensajeDe(aviso, a)
        val detalle = if (a.f0 > 0) {
            val cents = Musica.cents(a.f0, objetivo)
            String.format(Locale.US, "%+.0f cents, %.1f Hz", cents, a.f0)
        } else {
            ""
        }
        val cambio = aviso != ultimoAvisoEmitido
        if (cambio) ultimoAvisoEmitido = aviso
        runOnUiThread {
            estado = estado.copy(aviso = aviso, mensaje = mensaje, detalle = detalle, cents = if (a.f0 > 0) Musica.cents(a.f0, objetivo) else 0.0)
            if (cambio) {
                val ahoraSonido = System.currentTimeMillis()
                // Un minimo entre avisos y un tope de avisos seguidos: si algo
                // hiciera que la lectura oscile, esto corta la cascada en vez
                // de dejar que se encadene sola.
                val demasiadoSeguido = ahoraSonido - ultimoAvisoSonadoMs < 400L
                avisosRecientes.addLast(ahoraSonido)
                while (avisosRecientes.isNotEmpty() && ahoraSonido - avisosRecientes.first() > 5000L) {
                    avisosRecientes.removeFirst()
                }
                val cascada = avisosRecientes.size > 6
                if (cascada && !cascadaAnotada) {
                    cascadaAnotada = true
                    diagnostico.nota("Se corto una cascada de avisos: mas de 6 en 5 segundos.")
                    sorderaHastaMs = ahoraSonido + 3000L
                    avisosRecientes.clear()
                } else if (!demasiadoSeguido && !cascada) {
                    val duracion = sonarAviso(aviso)
                    if (duracion > 0) {
                        ultimoAvisoSonadoMs = ahoraSonido
                        sorderaHastaMs = ahoraSonido + duracion + 250
                    }
                }
                hablarSiConviene(mensaje)
            }
        }
    }

    private fun mensajeDe(aviso: Aviso, a: Analisis): String {
        val c = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda)
        val nombre = if (c != null) "Cuerda " + c.numero + ", " + c.nota + ": " else ""
        return when (aviso) {
            Aviso.BAJA -> nombre + "baja"
            Aviso.ALTA -> nombre + "alta"
            Aviso.AFINADA -> nombre + "afinada"
            Aviso.OCTAVA_ABAJO -> nombre + "estas una octava abajo"
            Aviso.OCTAVA_ARRIBA -> nombre + "estas una octava arriba"
            Aviso.INESTABLE -> nombre + "lectura inestable, toca de nuevo"
            Aviso.SILENCIO -> if (a.motivo == "zumbido de la red") "Solo oigo el zumbido de la luz, no la cuerda." else "No te oigo."
            Aviso.NINGUNO -> nombre + "casi"
        }
    }

    /** Suena el aviso y devuelve cuanto dura, en milisegundos. */
    private fun sonarAviso(aviso: Aviso): Long {
        val fs = 48000
        val sonido = when (aviso) {
            Aviso.BAJA -> Sonidos.avisoBaja()
            Aviso.ALTA -> Sonidos.avisoAlta()
            Aviso.AFINADA -> Sonidos.avisoAfinada()
            Aviso.OCTAVA_ABAJO, Aviso.OCTAVA_ARRIBA -> Sonidos.avisoOctava()
            else -> null
        }
        if (sonido == null) return 0L
        Reproductor.sonar(fs, sonido)
        return (sonido.size.toLong() * 1000L / fs)
    }

    /**
     * La voz solo habla cuando la lectura se asienta: no en cada cambio, no
     * encima de una frase a medias y no dos veces seguidas. Con el afinador
     * variando, hablar en cada lectura es un tartamudeo incomprensible.
     */
    private fun hablarSiConviene(texto: String) {
        if (!estado.voz || !vozLista || hablando) return
        val ahora = System.currentTimeMillis()
        if (ahora - ultimaVozMs < 2000L) return
        ultimaVozMs = ahora
        try {
            hablando = true
            tts?.speak(texto, TextToSpeech.QUEUE_ADD, null, "afinador")
        } catch (e: Exception) {
            hablando = false
        }
    }

    /** Habla por algo que hizo la persona (tocar una cuerda, cambiar de modo). */
    private fun hablar(texto: String) {
        if (!estado.voz || !vozLista) return
        ultimaVozMs = System.currentTimeMillis()
        try {
            tts?.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "afinador")
        } catch (e: Exception) {
            // Si la voz falla, los sonidos siguen.
        }
    }

    private fun abrir(d: Dialogo) {
        val texto = when (d) {
            Dialogo.AYUDA -> TEXTO_AYUDA
            Dialogo.LIMITES -> TEXTO_LIMITES
            Dialogo.PERMISO -> TEXTO_PERMISO
            Dialogo.DIAGNOSTICO -> diagnostico.texto()
            Dialogo.NINGUNO -> ""
        }
        estado = estado.copy(dialogo = d, textoDialogo = texto)
    }

    private fun copiar() {
        val texto = diagnostico.texto()
        val portapapeles = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        portapapeles.setPrimaryClip(ClipData.newPlainText("diagnostico afinador", texto))
        estado = estado.copy(textoDialogo = texto, mensaje = "Diagnostico copiado.")
        hablar("Diagnostico copiado")
    }

    override fun onDestroy() {
        super.onDestroy()
        detenerTodo()
        tts?.shutdown()
        tts = null
    }

    companion object {
        /**
         * Si es mayor que cero, el tono se apaga solo a los pocos segundos y el
         * microfono retoma sin tocar nada. Jose todavia no eligio entre eso y
         * apagarlo con otro toque, asi que esta apagado.
         */
        const val PARAR_TONO_SOLO_MS = 0L

        const val TEXTO_PERMISO = "Para oir la cuerda necesito el microfono. No se graba nada y no sale del telefono: la app no tiene permiso de internet. Si prefieres no darlo, puedes afinar de oido con los tonos."

        const val TEXTO_AYUDA = "Elige el instrumento y la afinación en Más opciones.\n\n" +
            "Toca una cuerda y suena el tono en el acto; tócala otra vez y se para.\n\n" +
            "Para afinar con el micrófono, toca \"Escuchar\" y pulsa la cuerda cerca del micrófono. " +
            "Baja: dos notas que suben. Alta: dos notas que bajan. Afinada: un acorde corto.\n\n" +
            "Para afinar de oído, toca la cuerda para oír el tono, gira la clavija despacio y escucha " +
            "los batidos: se hacen más lentos hasta desaparecer cuando está afinada.\n\n" +
            "Si no te oigo, acerca el teléfono a la cuerda, toca más fuerte y espera un segundo a que la nota se asiente."

        const val TEXTO_LIMITES = "Lo que la app no puede arreglar:\n\n" +
            "1. Una cuerda vieja, oxidada o con la entonacion gastada no se puede afinar en todos los trastes. La app afina la cuerda al aire.\n" +
            "2. Un telefono con el microfono tapado o muy lejos de la cuerda no oye nada. No hay forma de inventar la nota.\n" +
            "3. El zumbido de la instalacion electrica (50 o 60 Hz) se confunde con cuerdas muy graves si suena mas fuerte que la cuerda. La app lo detecta y lo descarta, pero no puede separarlos si el zumbido tapa la nota.\n" +
            "4. En las cuerdas mas graves el altavoz del telefono no reproduce la fundamental: el tono suena por sus armonicos y el oido reconstruye la nota.\n" +
            "5. La app no puede saber si la cuerda esta afinada al gusto de otra persona ni cambiar la referencia: usa La 4 en 440 Hz."
    }
}

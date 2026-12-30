package com.joseflores.afinador

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityManager
import android.accessibilityservice.AccessibilityServiceInfo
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
import kotlin.math.abs

class MainActivity : ComponentActivity() {

    private var estado by mutableStateOf(EstadoUi())

    private var captura: CapturaAudio? = null
    private var detector: Detector? = null
    private var estabilidad: Estabilidad? = null
    private var tono: TonoSostenido? = null
    private var tts: TextToSpeech? = null
    private var vozLista = false

    /** Lo que se espera entre dos frases seguidas que no son de estado. */
    private val MINIMO_FRASE_MS = 2000L

    private var objetivo = 0.0
    private var ultimoAviso = Aviso.SILENCIO
    private var contador = 0

    /**
     * Hasta cuando la app tiene un pitido propio sonando. El microfono va sin
     * procesar (sin cancelacion de eco), asi que todo lo que suena por el
     * altavoz entra al microfono.
     *
     * Esto NO para el analisis: la pantalla sigue pintando y las lecturas se
     * siguen midiendo. Lo unico que espera es el aviso, para no contestarse a si
     * misma. Antes esta misma espera se ponia con el largo de la frase de la voz
     * y con el plazo del lector, y de ahi salia la app que se quedaba muda.
     */
    @Volatile private var sonidoPropioHastaMs = 0L
    /**
     * La frecuencia de la cuerda que se esta afinando, para el aviso de afinada:
     * suena en esa nota. La pone el hilo del audio en cada cuadro.
     */
    @Volatile private var objetivoAviso = 0.0
    /**
     * Una pulsacion que llego mientras el detector descartaba el ataque.
     *
     * El detector marca la pulsacion en el cuadro del golpe, y ese cuadro no da
     * lectura todavia: se descarta el ataque. Sin este relevo, la pulsacion se
     * perdia y no habia forma de anunciar en cada pulsacion.
     */
    @Volatile private var pulsacionPendiente = false
    private var ultimoAvisoSonadoMs = 0L
    private val avisosRecientes = ArrayDeque<Long>()
    @Volatile private var reiniciarEstabilidad = false

    private var detectorAuto: Detector? = null
    private var estabilidadAuto: Estabilidad? = null
    private var objetivoAuto = 0.0
    private var cuerdaDetectada = -1
    private var cuerdaFijada = -1
    private var ultimoNivelVoz = -1
    /** Ya se dijo "Afinada" para esta nota: ahora tocan los numeros finos. */
    private var afinadaDicha = false
    private var ultimoNivelFino = -1
    /** Ajustes que se guardan en el telefono. */
    private lateinit var ajustes: Ajustes
    /** Ultimo texto de silencio dicho, para no repetirlo en bucle. */
    private var ultimoSilencio = ""
    private var ultimoSilencioHabladoMs = 0L

    private var ultimaVozMs = 0L
    /**
     * El vigilante de la voz. La bandera de "hablando" ya no se baja solo con
     * el aviso del motor de voz: si el motor no avisa, el vigilante la da por
     * terminada y libera la app.
     */
    private val vigilanteVoz = VigilanteDeVoz()
    /** Lo ultimo que se mando decir y cuando, para el diagnostico. */
    private var ultimaFrase = ""
    private var ultimaFraseMs = 0L
    /** Lo que dio la sonda de fuentes, si se corrio. */
    private var sondas: List<SondaDeFuentes.Medida> = emptyList()
    private var sondaCorriendo = false
    /** El piso del cuarto de la ultima lectura, para la pantalla "Como me oye". */
    private var ultimoPisoDb: Double? = null
    /** La ultima lectura del detector, para la pantalla "Como me oye". */
    @Volatile private var ultimoAnalisis: Analisis? = null
    /** Cuando hubo lectura valida, para contar las de los ultimos 10 s. */
    private val lecturasRecientes = ArrayDeque<Long>()
    /** Reloj del vigilante. */
    private val tareaVigilante = object : Runnable {
        override fun run() {
            val llevaba = vigilanteVoz.llevoMs()
            if (vigilanteVoz.vencio()) {
                diagnostico.nota("La voz no aviso que termino y se dio por terminada a los " + llevaba + " ms.")
            }
            if (vigilanteVoz.hablando()) reloj.postDelayed(this, VigilanteDeVoz.REVISION_MS)
        }
    }
    private var ultimoAvisoEmitido = Aviso.SILENCIO
    /** La ultima razon por la que la voz no hablo, para no repetirla en el registro. */
    private var ultimaRazonVoz: String? = null
    private var cascadaAnotada = false
    private val diagnostico = Diagnostico()
    /** Elige la cuerda en la pestana Automatico sin que parpadee. */
    private val notaEstable = NotaEstable()
    /** Los avisos de silencio, solo cuando la condicion dura. */
    private val avisoSilencio = AvisoDeSilencio()
    /** El audio de otro que suena por el altavoz, como la voz del lector de pantalla. */
    private var audioAjeno: AudioAjeno? = null
    /**
     * La ventana del lector de pantalla. NO apaga el analisis y, desde el 28 de
     * diciembre, tampoco la voz: Jose decidio que la voz es de la app y no espera
     * al lector. Queda como dato del diagnostico y para saber que lecturas se
     * tomaron con el lector sonando.
     * Se rearma con cada aviso de que otra app esta hablando y caduca sola a los
     * Sorderas.TOPE_LECTOR_MS como red de seguridad.
     */
    @Volatile private var lectorHastaMs = 0L
    /** Veces que aparecio audio de accesibilidad mientras hablaba la propia app. */
    private var audioAjenoMientrasHablaba = 0
    /** Los ultimos cambios, para poder revisar despues por que no sono. */
    private val registro = RegistroAvisos()
    /** Lo ultimo que paso en cada cuerda, para la seccion "Las seis cuerdas". */
    private val seisCuerdas = SeisCuerdas()
    /**
     * La ultima lectura buena, una por pestana: lo que se sigue enseñando cuando
     * la lectura de ahora no es de fiar. No decide nada ni crea avisos.
     */
    private val mantenerAuto = Mantener()
    private val mantenerGuiada = Mantener()
    /** Cuando se armo la ventana del lector, para anotar cuanto duro. */
    private var lectorArmadoMs = 0L
    /**
     * Si ahora mismo hay un episodio del lector abierto.
     *
     * Android avisa en cada cambio de la lista de lo que suena, no una vez por
     * episodio, asi que sin esta memoria la ventana se rearmaba sin parar y el
     * tope de 3 s no caducaba nunca. Es lo que dejo la app muda el 28 de
     * diciembre: 1350 avisos mientras hablaba ella misma.
     */
    private var lectorSonando = false
    /** Cuantos avisos del sistema trajo el episodio abierto, para anotar uno solo. */
    private var lectorAvisos = 0
    /** La ultima vez que se anoto un aviso de audio ajeno mientras hablaba la app. */
    private var ultimoAjenoAnotadoMs = 0L
    /**
     * Hasta cuando se calcula que dura la voz propia que se acaba de mandar decir.
     *
     * Sirve SOLO para clasificar como nuestra una reproduccion de accesibilidad:
     * el motor de voz del sistema marca su audio como USAGE_ASSISTANCE_ACCESSIBILITY,
     * igual que el lector de pantalla, y sin esto la app se toma por el lector. No
     * para el analisis ni la pantalla: eso es cosa de [sonidoPropioHastaMs].
     */
    @Volatile private var vozPropiaHastaMs = 0L
    /** La hora del ultimo cambio de mensaje en pantalla. */
    @Volatile private var ultimoCambioDeEstadoMs = 0L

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
        audioAjeno?.empezar()
    }

    override fun onStop() {
        super.onStop()
        if (receptorPuesto) {
            try { unregisterReceiver(receptorPantalla) } catch (e: Exception) { }
            receptorPuesto = false
        }
        audioAjeno?.parar()
        callarTodo()
    }

    /** Corta tono, microfono y voz: al salir de la app o al apagarse la pantalla. */
    private fun callarTodo() {
        detenerTodo()
        try { tts?.stop() } catch (e: Exception) { }
        vigilanteVoz.termino()
        reloj.removeCallbacks(tareaVigilante)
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
        // Los ajustes se recuerdan: un ajuste que se pierde hay que volver a
        // ponerlo cada vez, y eso es trabajo para el usuario.
        ajustes = Ajustes(this)
        Umbral.precision = ajustes.precision
        Umbral.sensibilidad = ajustes.sensibilidad
        val hayLector = hayLectorPantalla()
        estado = estado.copy(
            precision = ajustes.precision,
            escucha = ajustes.escucha,
            sensibilidad = ajustes.sensibilidad,
            fuenteAudio = ajustes.fuenteAudio,
            modoTono = ajustes.modoTono,
            avisosSonido = ajustes.avisosSonido,
            varianteAviso = ajustes.varianteAviso,
            // La voz arranca encendida si hay lector de pantalla, salvo que la
            // persona ya la haya encendido o apagado a mano: eso manda.
            voz = LectorPantalla.vozInicial(ajustes.vozElegida, hayLector),
            vozAuto = LectorPantalla.vozInicial(ajustes.vozAutoElegida, hayLector),
            mantenerPantalla = ajustes.mantenerPantalla
        )

        tts = TextToSpeech(this) { resultado ->
            vozLista = resultado == TextToSpeech.SUCCESS
            if (vozLista) {
                try { tts?.setLanguage(Locale("es", "MX")) } catch (e: Exception) { }
                // El motor de voz de Android marca su audio con el uso de
                // accesibilidad, el mismo que el lector de pantalla. Por eso la
                // app no podia distinguir su propia voz de la de Jieshuo: se
                // contaba a si misma como "audio de otro" (945 veces en el
                // diagnostico de Jose del 30 de diciembre) y no armaba la
                // ventana cuando el lector hablaba de verdad. Con el uso de
                // indicaciones, que es el que le pega a una guia hablada, el
                // audio de accesibilidad que aparezca es del lector y de nadie
                // mas.
                try {
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                } catch (e: Exception) { }
                tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    // La app se oye a si misma: mientras habla no se decide
                    // nada, y se espera la cola del altavoz al terminar.
                    override fun onStart(utteranceId: String?) {
                        // La sordera ya se puso al mandar decir la frase, con
                        // su plazo: aqui no se pone "para siempre".
                    }

                    override fun onDone(utteranceId: String?) {
                        terminoDeHablar()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        terminoDeHablar()
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        // Una locucion cortada o vaciada de la cola termina
                        // aqui, no en onDone.
                        terminoDeHablar()
                    }
                })
            }
        }

        // El audio de otro (la voz del lector de pantalla) tambien entra al
        // microfono, pero ya NO para el analisis: la app sigue midiendo y
        // pintando. Lo unico que se calla es su voz, y vuelve en cuanto el
        // lector calla. El tope de Sorderas.TOPE_LECTOR_MS es solo la red de
        // seguridad, porque Android no deja preguntar si ese reproductor sigue
        // sonando y un lector puede dejar el suyo en la lista.
        audioAjeno = AudioAjeno(this) { sonando ->
            val ahora = System.currentTimeMillis()
            // La voz de la app tambien llega marcada como audio de accesibilidad:
            // el motor de voz del sistema usa ese uso, igual que el lector. Si el
            // que suena es el propio afinador, no se arma la ventana.
            val hablaLaApp = vigilanteVoz.hablando() || ahora < vozPropiaHastaMs || ahora < sonidoPropioHastaMs
            if (!sonando) {
                if (lectorSonando) {
                    registro.anotar(
                        Entrada(
                            ahora, "El lector calló",
                            nota = "duró " + (ahora - lectorArmadoMs) + " ms · avisos seguidos: " + lectorAvisos
                        )
                    )
                    lectorSonando = false
                    lectorArmadoMs = 0L
                    lectorAvisos = 0
                }
                lectorHastaMs = ahora + Umbral.COLA_SORDERA_MS
            } else if (Sorderas.armarLector(sonandoOtro = true, appHablando = hablaLaApp)) {
                // Un renglon por episodio, no uno por aviso: los avisos del
                // sistema llegan decenas por segundo y llenaban el registro.
                if (Sorderas.nuevoEpisodio(lectorSonando, ahora, lectorHastaMs)) {
                    lectorSonando = true
                    lectorArmadoMs = ahora
                    lectorAvisos = 0
                    lectorHastaMs = ahora + Sorderas.TOPE_LECTOR_MS
                    // Que audio la armo, a que hora y cuanto dura. Si el cambio
                    // de pantalla fue justo antes, se anota el dato sin sacar
                    // conclusiones: la API no dice por que hablo el lector.
                    val desdeCambio = if (ultimoCambioDeEstadoMs > 0L) ahora - ultimoCambioDeEstadoMs else -1L
                    val cuando = if (desdeCambio in 0L..1000L) {
                        " · cambió el estado " + desdeCambio + " ms antes"
                    } else {
                        ""
                    }
                    registro.anotar(
                        Entrada(
                            ahora, "Ventana del lector armada",
                            nota = Sorderas.lineaDeVentana(
                                armadores = audioAjeno?.usosQueArman() ?: "no se pudo saber",
                                otros = audioAjeno?.usosQueNoArman() ?: "",
                                topeSegundos = Sorderas.TOPE_LECTOR_MS / 1000L
                            ) + cuando
                        )
                    )
                } else {
                    // Ya estaba armada: no se extiende, para que el tope caduque
                    // de verdad, y no se anota nada.
                    lectorAvisos++
                }
            } else {
                audioAjenoMientrasHablaba++
                // Uno cada dos segundos como mucho: esto tambien llega a rafagas.
                if (ahora - ultimoAjenoAnotadoMs >= 2000L) {
                    ultimoAjenoAnotadoMs = ahora
                    registro.anotar(
                        Entrada(
                            ahora, "Audio de otro mientras la app hablaba",
                            nota = "la app estaba hablando · sonaba: " +
                                (audioAjeno?.usosQueArman() ?: "no se pudo saber") +
                                " · no se armó la ventana · veces: " + audioAjenoMientrasHablaba
                        )
                    )
                }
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
                        onAlternarPantalla = { alternarPantalla() },
                        onCambiarPrecision = { cambiarPrecision() },
                        onCambiarEscucha = { cambiarEscucha() },
                        onCambiarSensibilidad = { cambiarSensibilidad() },
                        onCambiarFuenteAudio = { cambiarFuenteAudio() },
                        onCambiarModoTono = { cambiarModoTono() },
                        onAbrir = { d -> abrir(d) },
                        onCerrar = { cerrarDialogo() },
                        onCopiar = { copiar() },
                        onPedirPermiso = { pedirPermiso.launch(Manifest.permission.RECORD_AUDIO) },
                        onProbarFuentes = { probarFuentes() },
                        onBorrarRegistro = { borrarRegistro() },
                        onIrA = { v -> estado = estado.copy(ventana = v) },
                        onIrAPestana = { p -> cambiarPestana(p) },
                        onAlternarAvisosSonido = { alternarAvisosSonido() },
                        onAlternarVozAuto = { alternarVozAuto() },
                        onCambiarVarianteAviso = { cambiarVarianteAviso() },
                        onCorregirAuto = { i -> corregirAuto(i) }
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
        objetivo = Musica.objetivo(c.midi, estado.escucha)
        detector?.reiniciar()
        estabilidad?.reiniciar()
        ultimoAviso = Aviso.SILENCIO
        diagnostico.afinacion = estado.afinacion.nombre
        diagnostico.cuerda = c.numero.toString() + " " + c.nota +
            if (estado.escucha == Escucha.ARMONICO) " (armonico)" else ""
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
        ajustes.vozElegida = nuevo
        estado = estado.copy(voz = nuevo)
        // El nombre dice en que pestana manda, porque hay otra casilla igual en
        // el automatico y con el mismo nombre no habia forma de saber cual es
        // cual.
        hablar(if (nuevo) "Avisos por voz en sonidos, encendidos." else "Avisos por voz en sonidos, apagados.")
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
        val f = Musica.objetivo(c.midi, estado.escucha)
        val etiqueta = if (estado.escucha == Escucha.ARMONICO) c.nota + ", armónico" else c.nota
        val t = TonoSostenido(48000, f, estado.timbre, estado.modoTono)
        tono = t
        t.iniciar()
        // Mientras el tono suena, el microfono no decide nada: es la app la que
        // esta metiendo una nota por el altavoz, a proposito y sin parar.
        sonidoPropioHastaMs = Long.MAX_VALUE
        val mensaje = if (estado.escuchando) {
            "Tono de " + etiqueta + " sonando. Tócala otra vez y sigo escuchando."
        } else {
            "Tono de " + etiqueta + " sonando. Suena hasta que lo pares."
        }
        estado = estado.copy(tonando = true, mensaje = mensaje)
        hablar("Tono de " + etiqueta)
        if (PARAR_TONO_SOLO_MS > 0L) {
            reloj.postDelayed(pararTonoAutomatico, PARAR_TONO_SOLO_MS)
        }
    }

    private fun pararTono() {
        reloj.removeCallbacks(pararTonoAutomatico)
        tono?.detener()
        tono = null
        // La cola del tono no debe entrar en la proxima lectura.
        sonidoPropioHastaMs = System.currentTimeMillis() + 300L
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

    // --- la pantalla encendida mientras se afina ------------------------
    //
    // La casilla evita que la pantalla se apague sola por tiempo, que es lo que
    // hoy obliga a tocar el telefono cada medio minuto. No cambia la regla de
    // siempre: si el telefono se apaga con el boton, ACTION_SCREEN_OFF sigue
    // llegando y todo se calla igual (ver receptorPantalla).
    //
    // Se suelta sola a los diez minutos, con un aviso veinte segundos antes: un
    // afinador no tiene por que dejar el telefono encendido toda la tarde si se
    // lo dejan escuchando. Es la advertencia de la guia de Android sobre
    // mantener la pantalla encendida.
    private val TOPE_PANTALLA_MS = 10L * 60L * 1000L
    private val AVISO_PANTALLA_MS = 20L * 1000L
    private var pasoPantalla = 0
    private val tareaPantalla = object : Runnable {
        override fun run() {
            if (pasoPantalla == 0) {
                pasoPantalla = 1
                hablar("La pantalla se apaga en veinte segundos.")
                reloj.postDelayed(this, AVISO_PANTALLA_MS)
            } else {
                pasoPantalla = 0
                if (estado.pantallaEncendida) estado = estado.copy(pantallaEncendida = false)
            }
        }
    }
    private val pararTonoAutomatico = Runnable { pararTono() }

    // --- el estrobo: pulsos que dicen donde esta la cuerda

    /** Cuando toca el proximo pulso del estrobo, en milisegundos del reloj. */
    @Volatile private var proximoPulsoMs = 0L

    /**
     * Mira cada 100 ms si toca pulso y lo toca. Es barato: solo lee el estado
     * que ya esta pintado y, cuando toca, sintetiza y suena.
     *
     * El pulso dice el lado con la altura y la distancia con la espera, y cada
     * uno deja sordo al detector lo que dura mas la cola del altavoz, como
     * cualquier sonido propio (ver Sorderas).
     */
    private val tareaEstrobo = object : Runnable {
        override fun run() {
            if (estado.varianteAviso != VarianteAviso.ESTROBO) return
            if (!estado.avisosSonido) return
            if (!estado.escuchando && !estado.escuchandoAuto) return
            val ahora = System.currentTimeMillis()
            if (ahora >= proximoPulsoMs) {
                val objetivo = objetivoAviso
                val grave = when (estado.aviso) {
                    Aviso.BAJA -> true
                    Aviso.ALTA -> false
                    else -> null
                }
                if (objetivo > 0.0 && grave != null) {
                    val cents = estado.cents
                    val borde = Musica.bandaEntra(objetivo)
                    val sonido = EstroboSonoro.pulso(objetivo, grave, cents, borde)
                    if (Reproductor.sonar(48000, sonido)) {
                        sonidoPropioHastaMs = ahora +
                            sonido.size * 1000L / 48000 + Umbral.COLA_SORDERA_MS
                    }
                    proximoPulsoMs = ahora +
                        (EstroboSonoro.intervaloS(cents, borde) * 1000.0).toLong()
                } else {
                    // Afinada, silencio o casi: no hay pulso que dar.
                    proximoPulsoMs = ahora + 250L
                }
            }
            reloj.postDelayed(this, 100L)
        }
    }

    private fun arrancarEstrobo() {
        reloj.removeCallbacks(tareaEstrobo)
        proximoPulsoMs = 0L
        if (estado.varianteAviso == VarianteAviso.ESTROBO) reloj.postDelayed(tareaEstrobo, 100L)
    }

    private fun pararEstrobo() {
        reloj.removeCallbacks(tareaEstrobo)
    }

    private fun cambiarPestana(p: Pestana) {
        if (p == estado.pestana) return
        detenerTodo()
        estado = estado.copy(
            pestana = p,
            aviso = Aviso.SILENCIO,
            cents = 0.0,
            detalle = "",
            notaAuto = "",
            cuerdaAuto = -1,
            autoSegura = false,
            escuchando = false,
            escuchandoAuto = false,
            // Sin el nombre de la pestaña delante: el titulo ya lo dice, y
            // repetirlo era la primera linea de la pantalla dos veces.
            mensaje = if (p == Pestana.AUTOMATICO) "Toca Escuchar y pulsa una cuerda." else "Toca una cuerda cuando quieras."
        )
        hablar(if (p == Pestana.AUTOMATICO) "Afinador automático" else "Afinador de sonidos")
    }

    private fun alternarAvisosSonido() {
        val nuevo = !estado.avisosSonido
        ajustes.avisosSonido = nuevo
        estado = estado.copy(avisosSonido = nuevo)
        if (nuevo) {
            // Que se oiga el aviso que se acaba de encender.
            arrancarEstrobo()
            sonarAviso(Aviso.BAJA)
        } else {
            pararEstrobo()
        }
        hablar(if (nuevo) "Avisos por sonido, marcada" else "Avisos por sonido, desmarcada")
    }

    private fun alternarVozAuto() {
        val nuevo = !estado.vozAuto
        ajustes.vozAutoElegida = nuevo
        estado = estado.copy(vozAuto = nuevo)
        hablar(if (nuevo) "Avisos por voz en automatico, encendidos." else "Avisos por voz en automatico, apagados.")
    }

    /**
     * Mantener la pantalla encendida. Si se enciende con el microfono abierto,
     * el reloj de los diez minutos arranca en ese momento, no al abrir la app.
     */
    private fun alternarPantalla() {
        val nuevo = !estado.mantenerPantalla
        ajustes.mantenerPantalla = nuevo
        estado = estado.copy(mantenerPantalla = nuevo)
        if (nuevo && (estado.escuchando || estado.escuchandoAuto)) armarPantalla() else soltarPantalla()
        hablar(
            if (nuevo) "Mantener la pantalla encendida, encendida."
            else "Mantener la pantalla encendida, apagada."
        )
    }

    /** Arranca el reloj de la pantalla encendida. Se llama al empezar a escuchar. */
    private fun armarPantalla() {
        reloj.removeCallbacks(tareaPantalla)
        pasoPantalla = 0
        val quiere = estado.mantenerPantalla
        if (estado.pantallaEncendida != quiere) estado = estado.copy(pantallaEncendida = quiere)
        if (quiere) reloj.postDelayed(tareaPantalla, TOPE_PANTALLA_MS - AVISO_PANTALLA_MS)
    }

    /** Suelta la pantalla: al dejar de escuchar, al apagarse el telefono o al cerrar. */
    private fun soltarPantalla() {
        reloj.removeCallbacks(tareaPantalla)
        pasoPantalla = 0
        if (estado.pantallaEncendida) estado = estado.copy(pantallaEncendida = false)
    }

    /**
     * Si hay un lector de pantalla con voz corriendo. Manda la lista de
     * servicios de accesibilidad que dan voz; el toque por exploracion cuenta
     * como senal de apoyo.
     */
    private fun hayLectorPantalla(): Boolean {
        return try {
            val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
            val conVoz = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).size
            LectorPantalla.hayVozDelSistema(conVoz, am.isTouchExplorationEnabled)
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Cambia el nivel de precision: relajado (5 cents) o estricto (2).
     *
     * Las bandas de afinado salen de Umbral, asi que al cambiar el nivel se
     * rehacen las dos estabilidades (la de sonidos y la del automatico): si no,
     * la que ya estaba andando seguiria con las bandas viejas.
     */
    private fun cambiarPrecision() {
        val nuevo = estado.precision.siguiente()
        Umbral.precision = nuevo
        ajustes.precision = nuevo
        val frase = "Precisión " + nuevo.nombre + ", " + nuevo.cents + " cents"
        estado = estado.copy(precision = nuevo, mensaje = frase)
        prepararObjetivo()
        // La del automatico se rehace sola cuando cambia la cuerda: se olvida
        // cual estaba sonando para que la proxima lectura arme bandas nuevas.
        cuerdaDetectada = -1
        estabilidadAuto?.reiniciar()
        // Como los demas ajustes: se dice el valor nuevo, que es la unica forma
        // de saber donde quedo el numero sin ir a mirar la pantalla.
        hablar(frase)
    }

    /**
     * Cambia entre cuerda al aire y armonico del traste 12.
     *
     * En armonico el objetivo de cada cuerda es la misma nota una octava
     * arriba, y el techo del modo automatico sube con el (el armonico de la
     * primera cuerda de la guitarra ya esta en 659 Hz).
     */
    private fun cambiarEscucha() {
        val nueva = estado.escucha.siguiente()
        ajustes.escucha = nueva
        estado = estado.copy(escucha = nueva, mensaje = "Escucha: " + nueva.nombre)
        prepararObjetivo()
        cuerdaDetectada = -1
        estabilidadAuto?.reiniciar()
        val cap = captura
        if (cap != null) {
            detectorAuto = nuevoDetectorAuto(cap.frecuencia)
            notaEstable.reiniciar()
            avisoSilencio.reiniciar()
        }
        hablar("Escucha: " + nueva.nombre)
    }

    /**
     * Cambia la sensibilidad. Alta baja el piso de senal del detector: sirve
     * para una guitarra callada o una electrica sin amplificar. El precio es
     * que en un cuarto ruidoso se cuele mas ruido.
     */
    /**
     * Cambia el aviso del modo automatico entre notas y pitido, y lo guarda.
     *
     * Suena el aviso nuevo en el acto: es la unica forma de saber como sono lo
     * que se acaba de elegir sin salir de la pantalla. Va con el aviso de
     * "subir", el mismo que suena al encender los avisos por sonido.
     */
    private fun cambiarVarianteAviso() {
        val nueva = estado.varianteAviso.siguiente()
        ajustes.varianteAviso = nueva
        estado = estado.copy(varianteAviso = nueva, mensaje = "Aviso: " + nueva.nombre)
        // Si se sale del estrobo, el reloj para; si se entra, arranca y el
        // propio aviso que suena debajo es el primer pulso o el acorde.
        arrancarEstrobo()
        if (estado.avisosSonido) sonarAviso(Aviso.BAJA)
        hablar("Aviso: " + nueva.nombre)
    }

    private fun cambiarSensibilidad() {
        val nueva = estado.sensibilidad.siguiente()
        Umbral.sensibilidad = nueva
        ajustes.sensibilidad = nueva
        estado = estado.copy(sensibilidad = nueva, mensaje = "Sensibilidad: " + nueva.nombre)
        prepararObjetivo()
        hablar("Sensibilidad: " + nueva.nombre)
    }

    /**
     * Cambia la fuente de audio. Alternativa se salta la fuente sin procesar:
     * sirve cuando la de este telefono da un nivel bajisimo o no abre.
     */
    private fun cambiarFuenteAudio() {
        val nueva = estado.fuenteAudio.siguiente()
        ajustes.fuenteAudio = nueva
        estado = estado.copy(fuenteAudio = nueva, mensaje = "Fuente de audio: " + nueva.nombre)
        // Si estaba escuchando, se vuelve a abrir la entrada con la otra fuente.
        if (estado.escuchandoAuto) {
            detenerEscucha()
            empezarAuto()
        } else if (estado.escuchando) {
            detenerEscucha()
            empezarAEscuchar()
        }
        hablar("Fuente de audio: " + nueva.nombre)
    }

    /** Cambia el tono de referencia entre sostenido y pulsado. */
    private fun cambiarModoTono() {
        val nuevo = estado.modoTono.siguiente()
        ajustes.modoTono = nuevo
        estado = estado.copy(modoTono = nuevo, mensaje = "Tono de referencia: " + nuevo.nombre)
        // Si el tono esta sonando, se vuelve a arrancar con el modo nuevo.
        if (estado.tonando) {
            pararTono()
            empezarTono()
        }
        hablar("Tono de referencia: " + nuevo.nombre)
    }

    /**
     * Que se dice cuando no hay lectura: puede que no haya nada, o que haya
     * algo demasiado bajo para medirlo. Para quien no ve la pantalla, la
     * diferencia entre silencio y "acercate" es la diferencia entre pensar que
     * la app no sirve y saber que hacer.
     */
    private fun mensajeSilencio(a: Analisis): String = AvisoDeSilencio.texto(a.motivo, a.haySonido)

    /**
     * El texto que toca cuando no hay lectura, o null si todavia no toca
     * decirlo: los cuadros de transicion (llenar la ventana, descartar el
     * ataque) no son silencio, y una condicion que acaba de aparecer tampoco se
     * anuncia hasta que dura.
     */
    private fun silencioPersistente(a: Analisis, ahoraMs: Long): String? {
        if (a.motivo == "llenando la ventana" || a.motivo == "descartando el ataque") return null
        return avisoSilencio.actualizar(ahoraMs, AvisoDeSilencio.texto(a.motivo, a.haySonido))
    }

    /** Hasta donde busca el modo automatico, segun lo que se escuche. */
    /**
     * Hasta que frecuencia se busca en el modo automatico.
     *
     * Es la cuerda mas aguda de la afinacion con un 10% de margen, y nada mas.
     * Antes eran 600 Hz fijos (1300 en armonicos) con la cuerda mas aguda en
     * 329,6: entraba cualquier pico espurio por encima de la cuerda mas aguda y
     * el plegado de octava lo convertia en otra cuerda. El diagnostico del 28 de
     * diciembre trae tres lecturas de 392 Hz en tres cuerdas distintas, y las
     * tres acabaron en "cree que es Sol 3".
     *
     * El 10% son unos 1,65 semitonos. Una cuerda mas pasada que eso no se ve, y
     * antes se veia como otra cuerda: es a proposito, mejor no decir nada que
     * decir la cuerda equivocada.
     */
    private fun techoAuto(): Double {
        val aguda = estado.afinacion.cuerdas.lastOrNull()
            ?.let { Musica.objetivo(it.midi, estado.escucha) }
            ?: return 600.0
        return aguda * 1.1
    }

    /** El nombre de la cuerda, tal como se dice cuando cambia. */
    private fun etiquetaCuerda(nota: String): String =
        if (estado.escucha == Escucha.ARMONICO) nota + ": armónico" else nota

    /** El nombre de la cuerda para la voz. */
    private fun etiquetaHablada(nota: String): String =
        if (estado.escucha == Escucha.ARMONICO) "el armónico de " + nota else nota

    /** Si el musico dice que la cuerda no es la que la app creyo, se fija esa. */
    private fun corregirAuto(indice: Int) {
        cuerdaFijada = indice
        cuerdaDetectada = -1
        ultimoNivelVoz = -1
        afinadaDicha = false
        ultimoNivelFino = -1
        estabilidadAuto?.reiniciar()
        notaEstable.reiniciar()
        val c = estado.afinacion.cuerdas.getOrNull(indice) ?: return
        estado = estado.copy(cuerdaAuto = indice, notaAuto = c.nota, autoSegura = true)
        hablar("Ahora " + c.nota)
    }

    private fun alternarEscucha() {
        if (estado.pestana == Pestana.AUTOMATICO) {
            if (estado.escuchandoAuto) detenerEscucha() else empezarAuto()
            return
        }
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
        detenerEscucha()
        pararTono()
        Reproductor.callar()
        val c = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda) ?: return
        objetivo = Musica.objetivo(c.midi, estado.escucha)
        diagnostico.limpiar()
        seisCuerdas.reiniciar()
        diagnostico.afinacion = estado.afinacion.nombre
        diagnostico.cuerda = c.numero.toString() + " " + c.nota

        val cap = CapturaAudio(
            { hop, fs -> procesar(hop, fs) },
            alternativa = estado.fuenteAudio == FuenteAudio.ALTERNATIVA,
            soportaSinProcesar = soportaSinProcesar()
        )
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
        notaEstable.reiniciar()
        mantenerGuiada.olvidar()
        avisoSilencio.reiniciar()
        estabilidad = Estabilidad(Musica.bandaEntra(objetivo), Musica.bandaSale(objetivo), Musica.sostenidoMs(objetivo))
        ultimoAviso = Aviso.SILENCIO
        ultimoAvisoEmitido = Aviso.SILENCIO
        ultimoAvisoSonadoMs = 0L
        avisosRecientes.clear()
        cascadaAnotada = false
        sonidoPropioHastaMs = 0L
        pulsacionPendiente = false
        diagnostico.frecuenciaCaptura = cap.frecuencia
        diagnostico.fuente = cap.fuente + "; " + cap.efectos
        estado = estado.copy(escuchando = true, error = "", mensaje = "Escuchando la cuerda " + c.numero + ", " + c.nota + ".", detalle = "")
        hablar("Escuchando la cuerda " + c.numero + ", " + c.nota)
        arrancarEstrobo()
        armarPantalla()
    }

    private fun detenerEscucha() {
        captura?.detener()
        captura = null
        detector = null
        estabilidad = null
        detectorAuto = null
        estabilidadAuto = null
        cuerdaDetectada = -1
        notaEstable.reiniciar()
        mantenerAuto.olvidar()
        mantenerGuiada.olvidar()
        avisoSilencio.reiniciar()
        pararEstrobo()
        soltarPantalla()
        if (estado.escuchando || estado.escuchandoAuto) {
            estado = estado.copy(
                escuchando = false,
                escuchandoAuto = false,
                mensaje = "Deje de escuchar.",
                aviso = Aviso.SILENCIO,
                detalle = ""
            )
        }
    }

    /**
     * Afinador automatico: no se elige cuerda, la app la adivina. Por eso usa un
     * detector de rango abierto y despues busca la cuerda mas cercana; si duda,
     * lo dice y deja corregir con un toque.
     */
    private fun empezarAuto() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pedirPermiso.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        detenerEscucha()
        pararTono()
        Reproductor.callar()
        objetivoAuto = Musica.objetivo(estado.afinacion.masGrave.midi, estado.escucha)
        cuerdaDetectada = -1
        ultimoNivelVoz = -1
        afinadaDicha = false
        ultimoNivelFino = -1
        diagnostico.limpiar()
        seisCuerdas.reiniciar()
        diagnostico.afinacion = estado.afinacion.nombre
        diagnostico.cuerda = "automatico"

        val cap = CapturaAudio(
            { hop, fs -> procesarAuto(hop) },
            alternativa = estado.fuenteAudio == FuenteAudio.ALTERNATIVA,
            soportaSinProcesar = soportaSinProcesar()
        )
        if (!cap.iniciar()) {
            estado = estado.copy(
                error = "No pude abrir el microfono: " + cap.ultimoError,
                mensaje = "No te oigo. Revisa el permiso del microfono."
            )
            hablar("No te oigo. Revisa el permiso del microfono.")
            return
        }
        captura = cap
        detectorAuto = nuevoDetectorAuto(cap.frecuencia)
        estabilidadAuto = null
        notaEstable.reiniciar()
        avisoSilencio.reiniciar()
        ultimoAvisoEmitido = Aviso.SILENCIO
        sonidoPropioHastaMs = 0L
        pulsacionPendiente = false
        reiniciarEstabilidad = false
        diagnostico.frecuenciaCaptura = cap.frecuencia
        diagnostico.fuente = cap.fuente + "; " + cap.efectos
        estado = estado.copy(
            escuchandoAuto = true,
            error = "",
            mensaje = "Escuchando. Pulsa una cuerda y te digo cuál es.",
            detalle = "",
            notaAuto = "",
            cuerdaAuto = -1,
            autoSegura = false
        )
        hablar("Escuchando")
        arrancarEstrobo()
        armarPantalla()
    }

    /**
     * El detector de la pestana Automatico, con las cuerdas de la afinacion como
     * mapa: la lectura se compara con la cuerda en la que cae, no con la mas
     * grave, y la busqueda queda acotada a la afinacion.
     */
    private fun nuevoDetectorAuto(frecuencia: Int): Detector {
        val cuerdas = estado.afinacion.cuerdas
            .map { Musica.objetivo(it.midi, estado.escucha) }
            .sorted()
            .toDoubleArray()
        return Detector(frecuencia, 1, rangoAmplio = true, techoAmplio = techoAuto(), cuerdas = cuerdas)
    }

    /** Corre en el hilo del audio. */
    private fun procesarAuto(hop: FloatArray) {
        val d = detectorAuto ?: return
        val a = d.analizar(hop, objetivoAuto)
        val ahora = System.currentTimeMillis()
        anotarLectura(a, ahora, d.pisoAprendidoDb())
        // Una pulsacion cuenta solo si llega despues de que la app haya callado:
        // si no, el rebote del propio pitido se toma por un toque y el "afinada"
        // se realimenta solo (ver Pulsaciones).
        if (a.pulsacion && Pulsaciones.esReal(ahora, sonidoPropioHastaMs)) pulsacionPendiente = true
        // Mientras la app suena, no se lee: el microfono la oye a ella. Con el
        // aviso de afinada en la nota de la cuerda, leer aqui seria creerse la
        // cuerda afinada por el propio pitido.
        if (!Sorderas.puedeLeer(ahora, sonidoPropioHastaMs)) return
        // El lector de pantalla ya no para el analisis: solo la voz. Se sigue
        // midiendo y pintando aunque el lector este hablando.
        //
        // El tono sostenido es otra cosa: es la app metiendo una nota por el
        // altavoz a proposito, y el microfono la oye entera. Mientras dura, la
        // pantalla no decide.
        if (estado.tonando) {
            reiniciarEstabilidad = true
            return
        }
        if (a.enAtaque) {
            // Todavia es el ataque del pulso: no hay lectura, y el contador de
            // los 400 ms arranca despues del ataque, no antes. Antes se
            // reiniciaba el aviso aqui, y cada pulsacion borraba el estado: el
            // primer numero que decia la app era el del ataque. Ahora se
            // conserva todo, como hace Twangle con sus cuadros de asentamiento.
            return
        }
        if (reiniciarEstabilidad) {
            estabilidadAuto?.reiniciar()
            reiniciarEstabilidad = false
            ultimoAvisoEmitido = Aviso.SILENCIO
        }
        // La pulsacion se recoge aqui y se borra: la pidio esta lectura. Se usa
        // para la cuerda (notaEstable), para el aviso y para el registro.
        val dePulsacion = pulsacionPendiente
        pulsacionPendiente = false

        if (a.f0 <= 0.0 || a.estado == EstadoLectura.SILENCIO) {
            notaEstable.actualizar(ahora / 1000.0, -1, 0.0, false)
            val texto = silencioPersistente(a, ahora)
            if (texto != null && texto != ultimoSilencio) {
                ultimoAvisoEmitido = Aviso.SILENCIO
                ultimoSilencio = texto
                ultimoSilencioHabladoMs = ahora
                runOnUiThread {
                    estado = estado.copy(aviso = Aviso.SILENCIO, cents = 0.0, mensaje = texto, detalle = "")
                    hablarSiConviene(texto, estado.vozAuto)
                }
            }
            return
        }
        avisoSilencio.reiniciar()
        if (a.estado == EstadoLectura.FUERA) {
            notaEstable.actualizar(ahora / 1000.0, -1, 0.0, false)
            // No se pinta nada de esta lectura: la pantalla se queda como estaba,
            // que es la ultima lectura buena. Se anota para no volver a adivinar.
            val mantenida = mantenerAuto.vigente(ahora, cuerdaDetectada)
            if (mantenida != null) {
                diagnostico.nota(
                    "Se mantiene la lectura de las " + RegistroAvisos.hora(mantenida.horaMs) +
                        ": la de ahora no es de fiar (" + a.motivo + ")"
                )
            }
            return
        }

        val co = Musica.cuerdaMasCercana(a.f0, estado.afinacion, estado.escucha) ?: return
        val propuesta = if (cuerdaFijada >= 0) cuerdaFijada else a.indiceCuerda
        val candidata = estado.afinacion.cuerdas.getOrNull(propuesta) ?: return
        // La cuerda no cambia por un cuadro suelto, y menos si la que aparece es
        // un armonico de la que venia sonando.
        val sostenida = notaEstable.actualizar(
            ahora / 1000.0, propuesta, Musica.objetivo(candidata.midi, estado.escucha), dePulsacion
        )
        val indice = if (cuerdaFijada >= 0) cuerdaFijada else (sostenida ?: return)
        val cuerda = estado.afinacion.cuerdas.getOrNull(indice) ?: return
        val objetivoCuerda = Musica.objetivo(cuerda.midi, estado.escucha)
        objetivoAviso = objetivoCuerda

        if (indice != cuerdaDetectada) {
            cuerdaDetectada = indice
            // Otra cuerda: lo que se mantenia era de la anterior.
            mantenerAuto.olvidar()
            estabilidadAuto = Estabilidad(
                Musica.bandaEntra(objetivoCuerda),
                Musica.bandaSale(objetivoCuerda),
                Musica.sostenidoMs(objetivoCuerda)
            )
            ultimoAvisoEmitido = Aviso.SILENCIO
            ultimoNivelVoz = -1
            afinadaDicha = false
            ultimoNivelFino = -1
            runOnUiThread {
                estado = estado.copy(
                    cuerdaAuto = indice,
                    notaAuto = etiquetaCuerda(cuerda.nota),
                    autoSegura = co.segura || cuerdaFijada >= 0
                )
                // Si la coincidencia no es de fiar, no se afirma: se pregunta.
                val dicho = if (co.segura || cuerdaFijada >= 0) {
                    "Ahora " + etiquetaHablada(cuerda.nota)
                } else {
                    "No estoy seguro. ¿Es " + etiquetaHablada(cuerda.nota) + "?"
                }
                hablarSiConviene(dicho, estado.vozAuto)
            }
        }

        // Si la cuerda esta fijada a mano, la lectura se pliega a su octava:
        // una cuerda floja o un armonico no deben cambiar de cuerda la pantalla.
        val f0Mostrada = if (cuerdaFijada >= 0) Octava.contraObjetivo(a.f0, objetivoCuerda) else a.f0
        val cents = Musica.cents(f0Mostrada, objetivoCuerda)
        val banda = Musica.bandaEntra(objetivoCuerda)
        val estadoLectura = when {
            cents < -banda -> EstadoLectura.BAJA
            cents > banda -> EstadoLectura.ALTA
            else -> EstadoLectura.CERCA
        }
        val para = a.copy(estado = estadoLectura, cents = cents)
        val est = estabilidadAuto ?: return
        val aviso = est.actualizar(para, ahora, pulsacionNueva = dePulsacion)
        // El numero de la app es la mediana con la que se decidio el aviso: el
        // mismo que suena por el altavoz y el mismo que dice la voz. Antes la voz
        // decia la lectura de ahora y el pitido salia de la mediana, y con la
        // banda en +-3 cents las dos se contradedian en el mismo instante (Jose,
        // 28 de diciembre). Si todavia no hay mediana, la primera lectura de la
        // nota, se usa la de ahora.
        val centsVoz = if (est.ultimaSuavizada.isNaN()) cents else est.ultimaSuavizada
        val f0Voz = if (f0Mostrada > 0.0) objetivoCuerda * Math.pow(2.0, centsVoz / 1200.0) else f0Mostrada
        diagnostico.anotar(
            para, objetivoCuerda, aviso, ahora, lectorArmado = ahora < lectorHastaMs,
            recorte = d.recorteUltimo, mediana = centsVoz
        )

        val cambio = aviso != ultimoAvisoEmitido
        if (cambio) ultimoAvisoEmitido = aviso
        // La voz dice la accion y el numero, con el verbo primero: "Sube
        // cinco". "Afinada" solo cuando el estado lo confirma, no por estar
        // cerca. Y despues de "Afinada", si el sigue afinando, se dicen los
        // numeros finos sin verbo ("uno", "cero") para poder llegar al cero.
        // Esto no toca la histeresis: la salida sigue en Umbral.SALIR.
        var textoVoz: String? = null
        if (aviso == Aviso.AFINADA) {
            afinadaDicha = true
            ultimoNivelFino = -1
            if (ultimoNivelVoz != 0) textoVoz = Voz.palabra(0)
            ultimoNivelVoz = 0
        } else if (afinadaDicha && aviso == Aviso.NINGUNO) {
            val fino = Voz.fino(centsVoz)
            if (fino != ultimoNivelFino) {
                // Solo se dicen uno y cero: el dos ya lo cubre el "Afinada".
                if (fino <= 1) textoVoz = Voz.palabraFina(fino)
                ultimoNivelFino = fino
            }
        } else {
            if (aviso != Aviso.NINGUNO) afinadaDicha = false
            val nivel = Voz.nivel(centsVoz)
            if (nivel != 0 && nivel != ultimoNivelVoz) {
                textoVoz = Voz.accion(centsVoz, nivel)
                ultimoNivelVoz = nivel
            }
        }
        val detalle = String.format(Locale.US, "%+.0f cents, %.1f Hz", centsVoz, f0Voz)
        // Esta lectura si es de fiar: es la que se mantendra si la siguiente falla.
        mantenerAuto.guardar(centsVoz, detalle, aviso, indice, ahora)
        runOnUiThread {
            estado = estado.copy(aviso = aviso, cents = centsVoz, detalle = detalle, mensaje = mensajeAuto(aviso))
            ultimoCambioDeEstadoMs = ahora
            var sono: String? = null
            var motivo: MotivoSinSonido? = null
            var detalleMotivo: String? = null
            var dijo: String? = null
            val ahoraSonido = System.currentTimeMillis()
            // Una pulsacion nueva se anuncia siempre, aunque el estado no haya
            // cambiado: Jose lo pidio asi, sonido y voz cada vez que pulsa, para
            // no quedarse sin confirmacion. Un cambio de estado que no viene de
            // una pulsacion espera a que la app calle, para no contestarse sola.
            val porPulsacion = dePulsacion && Sorderas.puedeSonar(ahoraSonido, sonidoPropioHastaMs)
            // El pitido ya no espera a la voz de la app. Antes, un cambio de estado
            // solo sonaba si la app estaba callada, y como la voz dice el numero en
            // cada pulsacion, el "afinada" que llega medio segundo despues se
            // quedaba sin sonido: Jose, 28 de diciembre, "aunque este en cero cents
            // no me marca como afinada". El pitido solo tiene que esperar a su
            // propio sonido anterior, para que el microfono no se oiga a si mismo.
            // El "afinada" no se deja callar por la sordera del aviso anterior
            // (ver la pestana de sonidos).
            val anunciar = porPulsacion ||
                (cambio && (Sorderas.puedeSonar(ahoraSonido, sonidoPropioHastaMs) || aviso == Aviso.AFINADA))
            // La anticascada y el corte de 6 en 5 s cuentan solo cambios de
            // estado: una pulsacion la pide la persona y no puede hacer cascada.
            // El afinada tambien se salta la anticascada: es un solo sonido y
            // es el que cierra la afinada, no una cascada.
            val demasiadoSeguido = cambio && !porPulsacion && aviso != Aviso.AFINADA &&
                ahoraSonido - ultimoAvisoSonadoMs < 400L
            if (anunciar) {
                if (!estado.avisosSonido) {
                    motivo = MotivoSinSonido.AVISOS_APAGADOS
                } else if (demasiadoSeguido) {
                    motivo = MotivoSinSonido.ANTICASCADA
                } else {
                    val sonado = sonarAviso(aviso)
                    if (sonado.duracionMs > 0L && sonado.sono) {
                        sono = sonado.nombre
                        ultimoAvisoSonadoMs = ahoraSonido
                        // Solo el pitido calla el aviso, y solo lo que dura el
                        // pitido mas la cola del altavoz. El analisis sigue y la
                        // pantalla sigue.
                        sonidoPropioHastaMs = ahoraSonido + sonado.duracionMs + Umbral.COLA_SORDERA_MS
                    } else {
                        motivo = if (sonado.duracionMs <= 0L) {
                            MotivoSinSonido.SIN_SONIDO_PROPIO
                        } else {
                            MotivoSinSonido.SIN_AUDIOTRACK
                        }
                    }
                }
            } else {
                motivo = when {
                    dePulsacion -> MotivoSinSonido.SORDERA_APP
                    cambio -> MotivoSinSonido.SORDERA_APP
                    else -> MotivoSinSonido.NO_CAMBIO
                }
                // Si el que corto fue el sonido propio, cuanto faltaba para poder
                // sonar. Sin ese numero, "sordera de la app" no dice nada: puede
                // ser el pitido de hace 100 ms o una frase de la voz.
                if (motivo == MotivoSinSonido.SORDERA_APP && sonidoPropioHastaMs > ahoraSonido) {
                    detalleMotivo = "faltaban " + (sonidoPropioHastaMs - ahoraSonido) + " ms"
                }
            }
            val frase = textoVoz ?: if (porPulsacion) fraseDePulsacion(aviso, centsVoz) else null
            if (anunciar && frase != null) {
                val hablado = when {
                    porPulsacion -> decirDePulsacion(frase, estado.vozAuto)
                    aviso == Aviso.AFINADA -> hablarAfinada(frase, estado.vozAuto)
                    else -> hablarSiConviene(frase, estado.vozAuto)
                }
                if (hablado) dijo = frase
            }
            if (cambio || porPulsacion) {
                val deriva = if (est.ultimaDeriva) " (cuerda que se muere)" else ""
                registro.anotar(
                    Entrada(
                        ahora, RegistroAvisos.nombreAviso(aviso) + deriva,
                        pantalla = mensajeAuto(aviso), voz = dijo, sonido = sono, motivo = motivo,
                        motivoDetalle = detalleMotivo
                    )
                )
            }
            // Las seis cuerdas: aqui la cuerda la adivina la app, y si se
            // equivoco queda anotado cual creyo. Una lectura tomada con la
            // ventana del lector armada es la voz del altavoz, no la cuerda: se
            // pinta, pero no se apunta.
            if (a.f0 > 0.0 && ahora >= lectorHastaMs) {
                val creyo = estado.afinacion.cuerdas.getOrNull(a.indiceCuerda)
                seisCuerdas.actualizar(
                    DatoCuerda(
                        numero = cuerda.numero,
                        nota = cuerda.nota,
                        deberiaHz = objetivoCuerda,
                        medidaHz = a.f0,
                        cents = Musica.cents(a.f0, objetivoCuerda),
                        estado = RegistroAvisos.nombreAviso(aviso),
                        sono = sono,
                        motivo = motivo,
                        horaMs = ahora,
                        creyo = if (creyo != null && creyo.numero != cuerda.numero) creyo.nota else null
                    )
                )
            }
        }
    }

    /**
     * El aviso, sin el nombre de la cuerda: el nombre se dice solo cuando
     * cambia (lo dice la linea de la nota detectada). Repetirlo en cada aviso
     * hace que el lector y la voz digan lo mismo dos veces en cada cambio.
     */
    private fun mensajeAuto(aviso: Aviso): String = when (aviso) {
        Aviso.BAJA -> "Esta baja"
        Aviso.ALTA -> "Esta alta"
        Aviso.AFINADA -> "Afinada"
        Aviso.NINGUNO -> "Casi"
        Aviso.SILENCIO -> "No te oigo."
        Aviso.INESTABLE -> "Lectura inestable, pulsa otra vez."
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
        objetivoAviso = objetivo
        val ahora = System.currentTimeMillis()
        anotarLectura(a, ahora, d.pisoAprendidoDb())
        // Una pulsacion cuenta solo si llega despues de que la app haya callado:
        // si no, el rebote del propio pitido se toma por un toque y el "afinada"
        // se realimenta solo (ver Pulsaciones).
        if (a.pulsacion && Pulsaciones.esReal(ahora, sonidoPropioHastaMs)) pulsacionPendiente = true
        // La app no se escucha a si misma (ver procesarAuto).
        if (!Sorderas.puedeLeer(ahora, sonidoPropioHastaMs)) return

        // El tono sostenido: mientras dura, la pantalla no decide (ver
        // procesarAuto). Lo que diga el lector de pantalla no entra aqui: eso
        // solo calla la voz.
        if (estado.tonando) {
            reiniciarEstabilidad = true
            return
        }
        // Ataque del pulso: los primeros 150 ms no son la cuerda. La mediana se
        // conserva, igual que en el modo automatico.
        if (a.enAtaque) {
            // El ataque no es lectura: se sostiene lo que ya habia (ver
            // procesarAuto).
            return
        }
        if (reiniciarEstabilidad) {
            // Se sale del silencio: el historial de antes ya no vale.
            e.reiniciar()
            reiniciarEstabilidad = false
            ultimoAviso = Aviso.SILENCIO
        }
        // La pulsacion se recoge aqui y se borra: la pidio esta lectura.
        val dePulsacion = pulsacionPendiente
        pulsacionPendiente = false

        val aviso = e.actualizar(a, ahora, pulsacionNueva = dePulsacion)
        val fiable = a.estado != EstadoLectura.FUERA && a.f0 > 0.0
        contador++
        if (aviso != ultimoAviso || contador % 40 == 0) {
            diagnostico.anotar(
                a, objetivo, aviso, ahora, lectorArmado = ahora < lectorHastaMs,
                recorte = d.recorteUltimo, manteniendo = !fiable, mediana = e.ultimaSuavizada
            )
        }
        // Sin lectura, el mensaje sale solo cuando la condicion dura: un aviso
        // que aparece y desaparece cada segundo es peor que el silencio.
        val silencio = if (aviso == Aviso.SILENCIO) silencioPersistente(a, ahora) else null
        if (aviso == Aviso.SILENCIO) {
            if (silencio == null) return
        } else {
            avisoSilencio.reiniciar()
        }
        // La pantalla se refresca ocho veces por segundo, no en cada salto: mas
        // rapido no se lee y solo hace parpadear al lector de pantalla.
        if (aviso == ultimoAviso && contador % 8 != 0) return
        ultimoAviso = aviso
        val mensaje = silencio ?: mensajeDe(aviso, a)
        // Mantener la ultima lectura buena: una lectura que no es de fiar no se
        // enseña ni se anuncia. Se sigue enseñando la ultima buena de esta
        // cuerda, y el diagnostico dice desde cuando.
        // El numero de la app: la mediana con la que se decidio el aviso, la
        // misma que suena y la que dice la voz. Si todavia no hay mediana, la
        // lectura de ahora.
        val centsAhora = when {
            !e.ultimaSuavizada.isNaN() -> e.ultimaSuavizada
            a.f0 > 0.0 -> Musica.cents(a.f0, objetivo)
            else -> 0.0
        }
        val f0Ahora = if (a.f0 > 0.0) objetivo * Math.pow(2.0, centsAhora / 1200.0) else a.f0
        val detalleAhora = if (a.f0 > 0.0) {
            String.format(Locale.US, "%+.0f cents, %.1f Hz", centsAhora, f0Ahora)
        } else {
            ""
        }
        val buena = if (fiable) {
            mantenerGuiada.guardar(centsAhora, detalleAhora, aviso, estado.indiceCuerda, ahora)
            null
        } else {
            mantenerGuiada.vigente(ahora, estado.indiceCuerda)
        }
        val manteniendo = !fiable && buena != null
        if (manteniendo) {
            diagnostico.nota(
                "Se mantiene la lectura de las " + RegistroAvisos.hora(buena!!.horaMs) +
                    ": la de ahora no es de fiar (" + a.motivo + ")"
            )
        }
        val detalle = buena?.detalle ?: detalleAhora
        val centsPintados = buena?.cents ?: centsAhora
        val cambio = aviso != ultimoAvisoEmitido
        if (cambio) ultimoAvisoEmitido = aviso
        runOnUiThread {
            estado = estado.copy(aviso = aviso, mensaje = mensaje, detalle = detalle, cents = centsPintados)
            ultimoCambioDeEstadoMs = ahora
            var sono: String? = null
            var motivo: MotivoSinSonido? = null
            var detalleMotivo: String? = null
            var dijo: String? = null
            val ahoraSonido = System.currentTimeMillis()
            // Una pulsacion nueva se anuncia siempre, aunque el estado no haya
            // cambiado: es la confirmacion que Jose pidio. Un cambio que no
            // viene de una pulsacion espera a que la app calle. Mientras se
            // mantiene una lectura vieja no se anuncia nada: seria decir el
            // estado de hace un momento como si fuera el de ahora.
            val porPulsacion = dePulsacion && !manteniendo && Sorderas.puedeSonar(ahoraSonido, sonidoPropioHastaMs)
            // Igual que en el automatico: el pitido no espera a la voz, solo a su
            // propio sonido. Mientras se mantiene una lectura vieja si se calla.
            // El "afinada" no se deja callar por la sordera del aviso anterior.
            // Llega medio segundo despues, cuando ese aviso todavia tiene a la
            // app sorda, y se quedaba sin sonar justo el que mas importa: Jose,
            // 29 de diciembre, en el diagnostico, "Cuerda 6, Mi 2, +2 cents,
            // Afinada, no sono: sordera de la app".
            val anunciar = porPulsacion ||
                (cambio && !manteniendo &&
                    (Sorderas.puedeSonar(ahoraSonido, sonidoPropioHastaMs) || aviso == Aviso.AFINADA))
            if (anunciar) {
                // Un minimo entre avisos y un tope de avisos seguidos: si algo
                // hiciera que la lectura oscile, esto corta la cascada en vez
                // de dejar que se encadene sola. Cuenta solo cambios de estado:
                // una pulsacion la pide la persona y no puede hacer cascada.
                // El afinada tambien se salta la anticascada: es un solo sonido
                // y es el que cierra la afinada, no una cascada.
                val demasiadoSeguido = cambio && !porPulsacion && aviso != Aviso.AFINADA &&
                    ahoraSonido - ultimoAvisoSonadoMs < 400L
                if (cambio && !porPulsacion) {
                    avisosRecientes.addLast(ahoraSonido)
                    while (avisosRecientes.isNotEmpty() && ahoraSonido - avisosRecientes.first() > 5000L) {
                        avisosRecientes.removeFirst()
                    }
                }
                val cascada = !porPulsacion && avisosRecientes.size > 6
                if (cascada) {
                    // El corte se anota una vez y calla los avisos mientras
                    // siga habiendo mas de 6 cambios en 5 s. Ya no deja la app
                    // sin analizar: el analisis nunca se para.
                    if (!cascadaAnotada) {
                        cascadaAnotada = true
                        diagnostico.nota("Se corto una cascada de avisos: mas de 6 en 5 segundos.")
                        avisosRecientes.clear()
                    }
                    motivo = MotivoSinSonido.CASCADA
                } else if (demasiadoSeguido) {
                    motivo = MotivoSinSonido.ANTICASCADA
                } else {
                    val sonado = sonarAviso(aviso)
                    if (sonado.duracionMs > 0L && sonado.sono) {
                        sono = sonado.nombre
                        ultimoAvisoSonadoMs = ahoraSonido
                        sonidoPropioHastaMs = ahoraSonido + sonado.duracionMs + Umbral.COLA_SORDERA_MS
                    } else {
                        motivo = if (sonado.duracionMs <= 0L) {
                            MotivoSinSonido.SIN_SONIDO_PROPIO
                        } else {
                            MotivoSinSonido.SIN_AUDIOTRACK
                        }
                    }
                }
            } else {
                motivo = when {
                    dePulsacion -> MotivoSinSonido.SORDERA_APP
                    cambio -> MotivoSinSonido.SORDERA_APP
                    else -> MotivoSinSonido.NO_CAMBIO
                }
                // Si el que corto fue el sonido propio, cuanto faltaba para poder
                // sonar. Sin ese numero, "sordera de la app" no dice nada: puede
                // ser el pitido de hace 100 ms o una frase de la voz.
                if (motivo == MotivoSinSonido.SORDERA_APP && sonidoPropioHastaMs > ahoraSonido) {
                    detalleMotivo = "faltaban " + (sonidoPropioHastaMs - ahoraSonido) + " ms"
                }
            }
            // La voz no depende de que el aviso haya sonado. Antes iba dentro
            // del bloque del sonido, asi que cada vez que el sonido se callaba
            // (sordera de la app, anticascada o lectura mantenida) la voz se
            // callaba con el, y Jose se quedo sin oir el estado: "la voz de la
            // app tampoco las dice", 29 de diciembre. Ahora, si el estado
            // cambio, se dice.
            if ((cambio || porPulsacion) && !manteniendo) {
                val hablado = when {
                    porPulsacion -> decirDePulsacion(mensaje, estado.voz)
                    // "Afinada" y "no te oigo" son las dos noticias que no
                    // pueden esperar: se dicen aunque haya que cortar la frase
                    // de antes, porque la de antes ya no vale.
                    aviso == Aviso.AFINADA || aviso == Aviso.SILENCIO ->
                        hablarAfinada(mensaje, estado.voz)
                    // El minimo corto, el de un cambio de estado: con los dos
                    // segundos de las frases normales se comia la mitad.
                    else -> hablarSiConviene(mensaje, estado.voz, Umbral.MINIMO_ENTRE_ESTADOS_MS)
                }
                if (hablado) {
                    dijo = mensaje
                    ultimaRazonVoz = null
                } else {
                    val razon = razonDeNoHablar(estado.voz, Umbral.MINIMO_ENTRE_ESTADOS_MS)
                    if (razon != ultimaRazonVoz) {
                        ultimaRazonVoz = razon
                        diagnostico.nota("La voz no dijo \"" + mensaje + "\": " + razon + ".")
                    }
                }
            }
            // Se anota un cambio de aviso y tambien cada pulsacion nueva: asi
            // una pulsacion que no cambio nada deja su renglon con el motivo.
            if (cambio || porPulsacion) {
                val deriva = if (e.ultimaDeriva) " (cuerda que se muere)" else ""
                registro.anotar(
                    Entrada(
                        ahora, RegistroAvisos.nombreAviso(aviso) + deriva,
                        pantalla = mensaje, voz = dijo, sonido = sono, motivo = motivo,
                        motivoDetalle = detalleMotivo
                    )
                )
            }
            // Las seis cuerdas: en esta pestana la cuerda es la elegida. Con la
            // ventana del lector armada no se apunta: esa lectura es del altavoz.
            val cuerdaAhora = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda)
            if (cuerdaAhora != null && a.f0 > 0.0 && ahora >= lectorHastaMs) {
                val deberia = Musica.objetivo(cuerdaAhora.midi, estado.escucha)
                seisCuerdas.actualizar(
                    DatoCuerda(
                        numero = cuerdaAhora.numero,
                        nota = cuerdaAhora.nota,
                        deberiaHz = deberia,
                        medidaHz = a.f0,
                        cents = Musica.cents(a.f0, deberia),
                        estado = RegistroAvisos.nombreAviso(aviso),
                        sono = sono,
                        motivo = motivo,
                        horaMs = ahora
                    )
                )
            }
        }
    }

    /**
     * El aviso del modo de sonidos, sin el nombre de la cuerda: la cuerda se
     * dice cuando se elige (al elegirla y al parar su tono), no en cada aviso.
     */
    private fun mensajeDe(aviso: Aviso, a: Analisis): String = when (aviso) {
        Aviso.BAJA -> "Esta baja"
        Aviso.ALTA -> "Esta alta"
        Aviso.AFINADA -> "Afinada"
        Aviso.INESTABLE -> "Lectura inestable, toca de nuevo"
        Aviso.SILENCIO -> mensajeSilencio(a)
        Aviso.NINGUNO -> "Casi"
    }

    /** Lo que paso al intentar sonar un aviso: cuanto duro, como se llama y si sono. */
    private data class Sonado(val duracionMs: Long, val nombre: String?, val sono: Boolean)

    /** Suena el aviso y dice cuanto duro, como se llama y si sono de verdad. */
    private fun sonarAviso(aviso: Aviso): Sonado {
        val fs = 48000
        // La altura del sonido dice donde esta la cuerda: si esta baja, el tono
        // es grave. La forma (notas, pitido o estrobo) la elige la persona en
        // Mas opciones, y las tres dicen lo mismo.
        // "Casi" no tiene sonido propio: Jose lo pidio asi el 28 de diciembre
        // ("creo que no hace falta, lo dejariamos para un aviso por voz tal vez").
        // La voz lo sigue diciendo.
        val sonido = if (estado.varianteAviso == VarianteAviso.ESTROBO) {
            sonidoEstrobo(aviso)
        } else {
            Avisos.muestras(aviso, estado.varianteAviso, Sonidos.FS, objetivoAviso)
        }
        val nombre = when (aviso) {
            Aviso.BAJA -> "subir"
            Aviso.ALTA -> "bajar"
            Aviso.AFINADA -> "afinada"
            else -> null
        }
        if (sonido == null) return Sonado(0L, null, false)
        val sono = Reproductor.sonar(fs, sonido)
        return Sonado(sonido.size.toLong() * 1000L / fs, nombre, sono)
    }

    /**
     * El sonido del aviso en la variante de estrobo.
     *
     * Un cambio de estado toca su pulso en el acto, y el reloj lo sigue
     * repitiendo mientras el estado no cambie (tareaEstrobo). El acorde de
     * llegada suena una sola vez. La nota y el tempo salen de EstroboSonoro.
     */
    private fun sonidoEstrobo(aviso: Aviso): FloatArray? {
        val objetivo = objetivoAviso
        if (objetivo <= 0.0) return null
        return when (aviso) {
            Aviso.AFINADA -> EstroboSonoro.acorde(objetivo)
            Aviso.BAJA, Aviso.ALTA -> {
                val cents = estado.cents
                val borde = Musica.bandaEntra(objetivo)
                // El pulso ya sono: el reloj espera su turno entero para no
                // pisarlo con otro pulso encima.
                proximoPulsoMs = System.currentTimeMillis() +
                    (EstroboSonoro.intervaloS(cents, borde) * 1000.0).toLong()
                EstroboSonoro.pulso(objetivo, aviso == Aviso.BAJA, cents, borde)
            }
            else -> null
        }
    }

    /**
     * La voz solo habla cuando la lectura se asienta: no en cada cambio, no
     * encima de una frase a medias y no dos veces seguidas. Con el afinador
     * variando, hablar en cada lectura es un tartamudeo incomprensible.
     */
    /**
     * Por que la voz no dijo lo que tenia que decir, en palabras.
     *
     * Es para el diagnostico: sin esto, un renglon con "voz" vacio no dice si
     * la casilla estaba apagada, si el motor no arranco o si la app estaba
     * hablando todavia. Jose, 29 de diciembre: con la casilla marcada no se oia
     * nada, y habia que poder saber por que.
     */
    private fun razonDeNoHablar(activo: Boolean, minimoMs: Long): String = when {
        !vozLista -> "el motor de voz no esta listo"
        !activo -> "la casilla de voz esta apagada"
        vigilanteVoz.hablando() -> "la app todavia estaba hablando"
        System.currentTimeMillis() - ultimaVozMs < minimoMs ->
            "hacia menos de " + minimoMs + " ms de la frase anterior"
        else -> "no se sabe por que"
    }

    private fun hablarSiConviene(
        texto: String,
        activo: Boolean = estado.voz,
        minimoMs: Long = MINIMO_FRASE_MS
    ): Boolean {
        if (texto.isEmpty() || !activo || !vozLista || vigilanteVoz.hablando()) return false
        val ahora = System.currentTimeMillis()
        if (ahora - ultimaVozMs < minimoMs) return false
        return mandarDecir(texto, TextToSpeech.QUEUE_ADD)
    }

    /**
     * Dice "Afinada" sin esperar los dos segundos de las frases normales.
     *
     * Es la noticia que importa, y llega medio segundo despues de la pulsacion,
     * justo cuando la voz todavia esta diciendo el numero de antes. Con el
     * minimo de dos segundos se quedaba sin decir, y Jose lo reporto el 28 de
     * diciembre: "aunque este en cero cents no me marca como afinada". Aqui solo
     * se respeta el minimo corto, para no cortar una frase a medias, y si hay
     * que cortarla se corta: el numero de antes ya no vale.
     */
    private fun hablarAfinada(texto: String, activo: Boolean = estado.voz): Boolean {
        if (texto.isEmpty() || !activo || !vozLista) return false
        val ahora = System.currentTimeMillis()
        if (vigilanteVoz.hablando() && ahora - ultimaVozMs < Umbral.MINIMO_ENTRE_PULSACIONES_MS) {
            return false
        }
        return mandarDecir(texto, TextToSpeech.QUEUE_FLUSH)
    }

    /**
     * Lo que se dice cuando la persona pulsa y el estado no cambio.
     *
     * Es el estado de ahora, con la misma cadencia de siempre: la accion y el
     * numero, o "Afinada". Asi cada pulsacion tiene su confirmacion aunque nada
     * se haya movido.
     */
    private fun fraseDePulsacion(aviso: Aviso, cents: Double): String {
        if (aviso == Aviso.AFINADA) return Voz.palabra(0)
        val nivel = Voz.nivel(cents)
        if (nivel != 0) return Voz.accion(cents, nivel)
        if (aviso == Aviso.NINGUNO) return Voz.palabraFina(Voz.fino(cents))
        return mensajeAuto(aviso)
    }

    /**
     * La voz de una pulsacion nueva: calla lo que se estaba diciendo y dice lo
     * suyo, sin esperar a que termine la frase anterior ni al minimo de dos
     * segundos. La pulsacion la pidio la persona; esperar seria dejarla sin
     * respuesta.
     */
    private fun decirDePulsacion(texto: String, activo: Boolean): Boolean {
        if (texto.isEmpty() || !activo || !vozLista) return false
        val ahora = System.currentTimeMillis()
        // Sin el minimo de dos segundos: si el pulso, ya hay motivo para hablar.
        // Queda un minimo corto, solo para no encadenar dos frases a medias.
        if (ahora - ultimaVozMs < Umbral.MINIMO_ENTRE_PULSACIONES_MS) return false
        return mandarDecir(texto, TextToSpeech.QUEUE_FLUSH)
    }

    /**
     * Manda decir TEXTO. La voz ya no ensordece la app: antes se ponia aqui una
     * espera del largo de la frase, y con el lector hablando cada pocos segundos
     * eso dejaba el analisis parado y la app muda. Despues se quito tambien la
     * espera del lector: Jose, 28 de diciembre, "la voz es de la app y no espera
     * al lector". Aqui ya no hay ninguna condicion de audio: la voz habla cuando
     * toca.
     */
    private fun mandarDecir(texto: String, modo: Int): Boolean {
        val ahora = System.currentTimeMillis()
        ultimaVozMs = ahora
        ultimaFrase = texto
        ultimaFraseMs = ahora
        vigilanteVoz.empezo(texto)
        // Cuanto se calcula que dura esta frase. Sirve para saber que el audio de
        // accesibilidad que aparezca en ese rato es nuestro, y no del lector.
        vozPropiaHastaMs = ahora + VigilanteDeVoz.maximoMs(texto) + Umbral.COLA_SORDERA_MS
        reloj.removeCallbacks(tareaVigilante)
        reloj.postDelayed(tareaVigilante, VigilanteDeVoz.REVISION_MS)
        val resultado = try {
            tts?.speak(texto, modo, null, "afinador") ?: TextToSpeech.ERROR
        } catch (e: Exception) {
            TextToSpeech.ERROR
        }
        if (resultado == TextToSpeech.ERROR) {
            terminoDeHablar()
            return false
        }
        return true
    }

    /** El motor aviso que termino, o la app dio la locucion por terminada. */
    private fun terminoDeHablar() {
        vigilanteVoz.termino()
        vozPropiaHastaMs = 0L
        reloj.removeCallbacks(tareaVigilante)
    }

    /** Habla por algo que hizo la persona (tocar una cuerda, cambiar de modo). */
    private fun hablar(texto: String) {
        if (!estado.voz || !vozLista) return
        // Si la voz falla, los sonidos siguen.
        mandarDecir(texto, TextToSpeech.QUEUE_FLUSH)
    }

    /** Borra el registro y las seis cuerdas, para empezar de cero. */
    private fun borrarRegistro() {
        registro.limpiar()
        seisCuerdas.reiniciar()
        estado = estado.copy(textoDialogo = textoComoMeOye())
        hablar("Registro borrado")
    }

    private fun abrir(d: Dialogo) {
        val texto = when (d) {
            Dialogo.AYUDA -> TEXTO_AYUDA
            Dialogo.LIMITES -> TEXTO_LIMITES
            Dialogo.PERMISO -> TEXTO_PERMISO
            Dialogo.DIAGNOSTICO -> diagnostico.texto(textoComoMeOye())
            Dialogo.COMO_ME_OYE -> textoComoMeOye()
            Dialogo.NINGUNO -> ""
        }
        estado = estado.copy(dialogo = d, textoDialogo = texto)
        if (d == Dialogo.COMO_ME_OYE) arrancarLatidoDiagnostico() else pararLatidoDiagnostico()
    }

    private fun cerrarDialogo() {
        pararLatidoDiagnostico()
        estado = estado.copy(dialogo = Dialogo.NINGUNO)
    }

    /**
     * Mientras la pantalla "Como me oye" esta abierta, los numeros se refrescan
     * cinco veces por segundo. El texto NO es region viva: el lector no lo lee
     * solo, para que no parloteé mientras los numeros se mueven; se lee cuando
     * él llega, y se copia con el boton.
     */
    private val latidoDiagnostico = object : Runnable {
        override fun run() {
            if (estado.dialogo != Dialogo.COMO_ME_OYE) return
            estado = estado.copy(textoDialogo = textoComoMeOye())
            reloj.postDelayed(this, 200L)
        }
    }

    private fun arrancarLatidoDiagnostico() {
        reloj.removeCallbacks(latidoDiagnostico)
        reloj.post(latidoDiagnostico)
    }

    private fun pararLatidoDiagnostico() {
        reloj.removeCallbacks(latidoDiagnostico)
    }

    /**
     * Lo que la pantalla "Como me oye" muestra y lo que se copia: numeros, sin
     * voz, para que él pueda mandarlos tal cual. Distingue las dos fallas: si no
     * hay lecturas y la voz no ha dicho nada, es que la app no oye; si la voz
     * dijo "no te oigo" o "señal baja", es el nivel o la compuerta.
     */
    private fun textoComoMeOye(): String {
        val ahora = System.currentTimeMillis()
        val a = ultimoAnalisis
        val sb = StringBuilder()
        sb.appendLine("Fuente: " + (if (captura != null) captura?.fuente else "sin captura abierta"))
        sb.appendLine("El teléfono la declara: " + fuenteDeclarada())
        sb.appendLine("Frecuencia: " + (if (captura != null) captura?.frecuencia.toString() + " Hz" else "-"))
        sb.appendLine("Efectos: " + (captura?.efectos ?: "-"))
        if (a != null) {
            sb.appendLine("Nivel que entra: " + dB(PisoRuido.nivelDb(a.rmsEntrada)) + " (" + String.format(Locale.US, "%.4f", a.rmsEntrada) + ")")
            sb.appendLine("Compuerta: " + dB(a.puertaDb) + " · " + if (a.haySonido) "ABIERTA" else "CERRADA")
        } else {
            sb.appendLine("Nivel que entra: sin lecturas todavía")
        }
        sb.appendLine("Piso de señal: " + dB(PisoRuido.nivelDb(Umbral.PISO_RMS * Umbral.sensibilidad.factor)) +
            " · sensibilidad: " + Umbral.sensibilidad.nombre)
        if (a != null) {
            sb.appendLine("Piso del cuarto: " + (ultimoPisoDb?.let { dB(it) } ?: "aprendiendo"))
            sb.appendLine("Última lectura: " + a.estado.name.lowercase(Locale.US) + " f0=" + String.format(Locale.US, "%.2f", a.f0) + " Hz")
            sb.appendLine("Motivo: " + a.motivo)
        }
        sb.appendLine("Lecturas válidas en los últimos 10 s: " + lecturasEnLosUltimos10s(ahora))
        sb.appendLine("Capturas de audio abiertas: " + Capturas.abiertas())
        sb.appendLine("Veces que la voz se trabó: " + vigilanteVoz.trabadas)
        sb.appendLine("Voz: " + if (vigilanteVoz.hablando()) "hablando desde hace " + vigilanteVoz.llevoMs() + " ms" else "callada")
        sb.appendLine("Sonido propio: " + restante(sonidoPropioHastaMs, ahora))
        sb.appendLine("Sordera por el lector: " + restante(lectorHastaMs, ahora))
        sb.appendLine("Las seis cuerdas:")
        sb.appendLine(SeisCuerdas.texto(seisCuerdas.todas(estado.afinacion, estado.escucha)))
        sb.appendLine(RegistroAvisos.resumen(registro.ultimoAviso()))
        val listado = RegistroAvisos.listado(registro.ultimas())
        if (listado.isNotEmpty()) {
            sb.appendLine("Últimos cambios:")
            sb.appendLine(listado)
        }
        sb.appendLine("Audio que arma la ventana ahora: " + (audioAjeno?.usosQueArman() ?: "no se puede saber"))
        sb.appendLine("Otro audio sonando ahora (no arma nada): " + (audioAjeno?.usosQueNoArman() ?: "no se puede saber"))
        sb.appendLine("Veces que el lector hablaba mientras la app hablaba: " + audioAjenoMientrasHablaba)
        // Las dos casillas, cada una con su nombre, y si el motor de voz
        // arranco. Antes esta linea decia "Voz de la app" y leia la casilla del
        // automatico: con la de sonidos marcada decia "apagada", y desde fuera
        // parecia que la voz estaba apagada cuando no lo estaba. Jose, 29 de
        // diciembre, con el diagnostico en la mano.
        sb.appendLine("Voz de la app en sonidos: " + if (estado.voz) "encendida" else "apagada" +
            " · en automático: " + if (estado.vozAuto) "encendida" else "apagada" +
            " · motor de voz: " + if (vozLista) "listo" else "no arrancó" +
            " · voz del lector: " + if (hayLectorPantalla()) "sí" else "no")
        sb.appendLine("Pantalla encendida al afinar: " + if (estado.mantenerPantalla) "sí" else "no" +
            (if (estado.pantallaEncendida) " (ahora sí)" else " (ahora no)"))
        sb.appendLine("Última frase de la app: " + if (ultimaFrase.isEmpty()) "ninguna" else "\"" + ultimaFrase + "\" hace " + ((ahora - ultimaFraseMs) / 1000L) + " s")
        sb.appendLine("En pantalla dice: " + estado.mensaje)
        if (sondas.isNotEmpty()) {
            sb.appendLine("Prueba de fuentes:")
            for (m in sondas) sb.appendLine("  " + m.texto())
        }
        return sb.toString().trimEnd()
    }

    private fun dB(v: Double): String = if (v <= -180.0) "-" else String.format(Locale.US, "%.1f dBFS", v)

    /** Lo que queda de una espera, en texto: "ninguna" si ya paso. */
    private fun restante(hastaMs: Long, ahoraMs: Long): String =
        if (hastaMs > ahoraMs) (hastaMs - ahoraMs).toString() + " ms" else "ninguna"

    /** Guarda la ultima lectura y cuenta las validas de los ultimos 10 s. */
    private fun anotarLectura(a: Analisis, ahora: Long, pisoDb: Double?) {
        ultimoAnalisis = a
        if (pisoDb != null) ultimoPisoDb = pisoDb
        if (a.f0 > 0.0 && a.estado != EstadoLectura.SILENCIO) {
            synchronized(lecturasRecientes) {
                lecturasRecientes.addLast(ahora)
                while (lecturasRecientes.isNotEmpty() && ahora - lecturasRecientes.first() > 10_000L) {
                    lecturasRecientes.removeFirst()
                }
            }
        }
    }

    private fun lecturasEnLosUltimos10s(ahora: Long): Int = synchronized(lecturasRecientes) {
        while (lecturasRecientes.isNotEmpty() && ahora - lecturasRecientes.first() > 10_000L) {
            lecturasRecientes.removeFirst()
        }
        lecturasRecientes.size
    }

    /**
     * Lo que el teléfono declara sobre la fuente sin procesar: true, false, o
     * null si no lo dice. Es lo que decide si se pide o no (FuenteAudio.kt).
     */
    private fun soportaSinProcesar(): Boolean? = try {
        val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        when (am?.getProperty(android.media.AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)) {
            "true" -> true
            "false" -> false
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    /** Como se cuenta en el diagnóstico. */
    private fun fuenteDeclarada(): String = when (soportaSinProcesar()) {
        true -> "sí"
        false -> "no"
        null -> "no lo dice"
    }

    /** Abre las tres fuentes dos segundos cada una y dice qué nivel da cada una. */
    private fun probarFuentes() {
        if (sondaCorriendo) return
        sondaCorriendo = true
        detenerTodo()
        estado = estado.copy(
            dialogo = Dialogo.COMO_ME_OYE,
            textoDialogo = "Probando las tres fuentes. Toca una cuerda o habla mientras mide, y espera."
        )
        hablar("Probando las tres fuentes. Toca una cuerda.")
        Thread {
            val medidas = try {
                SondaDeFuentes.medirTodas(2000)
            } catch (e: Exception) {
                emptyList()
            }
            runOnUiThread {
                sondas = medidas
                sondaCorriendo = false
                estado = estado.copy(textoDialogo = textoComoMeOye())
                val mejor = medidas.filter { it.db != null }.maxByOrNull { it.db!! }
                val resumen = if (mejor == null) {
                    "Ninguna fuente dio nivel. El micrófono puede estar ocupado por otra aplicación."
                } else {
                    "La que más nivel da es " + mejor.nombre + ", " + String.format(Locale.US, "%.1f", mejor.db) + " dBFS."
                }
                hablar(resumen)
            }
        }.start()
    }

    private fun copiar() {
        val texto = if (estado.dialogo == Dialogo.COMO_ME_OYE) textoComoMeOye() else diagnostico.texto(textoComoMeOye())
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

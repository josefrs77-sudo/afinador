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

    private var detectorAuto: Detector? = null
    private var estabilidadAuto: Estabilidad? = null
    private var objetivoAuto = 0.0
    private var cuerdaDetectada = -1
    private var cuerdaFijada = -1
    @Volatile private var ultimoCentsAuto = 0.0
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
    /** La ultima lectura del detector, para la pantalla "Como me oye". */
    @Volatile private var ultimoAnalisis: Analisis? = null
    /** Cuando hubo lectura valida, para contar las de los ultimos 10 s. */
    private val lecturasRecientes = ArrayDeque<Long>()
    /** Reloj del vigilante. */
    private val tareaVigilante = object : Runnable {
        override fun run() {
            val llevaba = vigilanteVoz.llevoMs()
            if (vigilanteVoz.vencio()) {
                sorderaHastaMs = System.currentTimeMillis() + Umbral.COLA_SORDERA_MS
                diagnostico.nota("La voz no aviso que termino y se dio por terminada a los " + llevaba + " ms.")
            }
            if (vigilanteVoz.hablando()) reloj.postDelayed(this, VigilanteDeVoz.REVISION_MS)
        }
    }
    private var ultimoAvisoEmitido = Aviso.SILENCIO
    private var cascadaAnotada = false
    private val diagnostico = Diagnostico()
    /** Elige la cuerda en la pestana Automatico sin que parpadee. */
    private val notaEstable = NotaEstable()
    /** Los avisos de silencio, solo cuando la condicion dura. */
    private val avisoSilencio = AvisoDeSilencio()
    /** El audio de otro que suena por el altavoz, como la voz del lector de pantalla. */
    private var audioAjeno: AudioAjeno? = null
    @Volatile private var audioAjenoHastaMs = 0L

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
            // La voz arranca encendida si hay lector de pantalla, salvo que la
            // persona ya la haya encendido o apagado a mano: eso manda.
            voz = LectorPantalla.vozInicial(ajustes.vozElegida, hayLector),
            vozAuto = LectorPantalla.vozInicial(ajustes.vozAutoElegida, hayLector)
        )

        tts = TextToSpeech(this) { resultado ->
            vozLista = resultado == TextToSpeech.SUCCESS
            if (vozLista) {
                try { tts?.setLanguage(Locale("es", "MX")) } catch (e: Exception) { }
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
        // microfono: mientras suena, la app no decide nada.
        // Mientras dura la voz del lector, la app no decide; con un tope de
        // AudioAjeno.TOPE_MS, porque Android no deja preguntar si ese
        // reproductor sigue sonando y un lector puede dejar el suyo en la lista.
        audioAjeno = AudioAjeno(this) { sonando ->
            audioAjenoHastaMs =
                if (sonando) System.currentTimeMillis() + AudioAjeno.TOPE_MS
                else System.currentTimeMillis() + Umbral.COLA_SORDERA_MS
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
                        onIrA = { v -> estado = estado.copy(ventana = v) },
                        onIrAPestana = { p -> cambiarPestana(p) },
                        onAlternarChasquidos = { alternarChasquidos() },
                        onAlternarAvisosSonido = { alternarAvisosSonido() },
                        onAlternarVozAuto = { alternarVozAuto() },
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
        val f = Musica.objetivo(c.midi, estado.escucha)
        val etiqueta = if (estado.escucha == Escucha.ARMONICO) c.nota + ", armónico" else c.nota
        val t = TonoSostenido(48000, f, estado.timbre, estado.modoTono)
        tono = t
        t.iniciar()
        // Mientras el tono suena, el microfono no decide nada.
        sorderaHastaMs = Long.MAX_VALUE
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

    private fun cambiarPestana(p: Pestana) {
        if (p == estado.pestana) return
        detenerTodo()
        pararChasquidos()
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
            mensaje = if (p == Pestana.AUTOMATICO) "Afinador automático. Toca Escuchar y pulsa una cuerda." else "Toca una cuerda cuando quieras."
        )
        hablar(if (p == Pestana.AUTOMATICO) "Afinador automático" else "Afinador de sonidos")
    }

    private fun alternarChasquidos() {
        val nuevo = !estado.chasquidos
        estado = estado.copy(chasquidos = nuevo)
        if (!nuevo) pararChasquidos()
        hablar(if (nuevo) "Chasquidos encendidos" else "Chasquidos apagados")
    }

    private fun alternarAvisosSonido() {
        val nuevo = !estado.avisosSonido
        ajustes.avisosSonido = nuevo
        estado = estado.copy(avisosSonido = nuevo)
        if (nuevo) {
            // Que se oiga el aviso que se acaba de encender.
            sonarAviso(Aviso.BAJA)
        }
        hablar(if (nuevo) "Avisos por sonido, marcada" else "Avisos por sonido, desmarcada")
    }

    private fun alternarVozAuto() {
        val nuevo = !estado.vozAuto
        ajustes.vozAutoElegida = nuevo
        estado = estado.copy(vozAuto = nuevo)
        hablar(if (nuevo) "Voz encendida" else "Voz apagada")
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
     * Cambia entre Normal y Preciso. Un toque, y la etiqueta dice el valor.
     *
     * Las bandas de afinado salen de Umbral, asi que al cambiar el modo se
     * rehacen las dos estabilidades (la de sonidos y la del automatico): si no,
     * la que ya estaba andando seguiria con las bandas viejas.
     */
    private fun cambiarPrecision() {
        val nueva = estado.precision.siguiente()
        Umbral.precision = nueva
        ajustes.precision = nueva
        estado = estado.copy(precision = nueva, mensaje = "Precisión: " + nueva.nombre)
        prepararObjetivo()
        // La del automatico se rehace sola cuando cambia la cuerda: se olvida
        // cual estaba sonando para que la proxima lectura arme bandas nuevas.
        cuerdaDetectada = -1
        estabilidadAuto?.reiniciar()
        hablar("Precisión: " + nueva.nombre)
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
    private fun techoAuto(): Double = if (estado.escucha == Escucha.ARMONICO) 1300.0 else 600.0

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
        diagnostico.afinacion = estado.afinacion.nombre
        diagnostico.cuerda = c.numero.toString() + " " + c.nota

        val cap = CapturaAudio(
            { hop, fs -> procesar(hop, fs) },
            alternativa = estado.fuenteAudio == FuenteAudio.ALTERNATIVA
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
        avisoSilencio.reiniciar()
        estabilidad = Estabilidad(Musica.bandaEntra(objetivo), Musica.bandaSale(objetivo), Musica.sostenidoMs(objetivo))
        ultimoAviso = Aviso.SILENCIO
        ultimoAvisoEmitido = Aviso.SILENCIO
        ultimoAvisoSonadoMs = 0L
        avisosRecientes.clear()
        cascadaAnotada = false
        sorderaHastaMs = 0L
        diagnostico.frecuenciaCaptura = cap.frecuencia
        diagnostico.fuente = cap.fuente + "; " + cap.efectos
        estado = estado.copy(escuchando = true, error = "", mensaje = "Escuchando la cuerda " + c.numero + ", " + c.nota + ".", detalle = "")
        hablar("Escuchando la cuerda " + c.numero + ", " + c.nota)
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
        avisoSilencio.reiniciar()
        pararChasquidos()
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
        diagnostico.afinacion = estado.afinacion.nombre
        diagnostico.cuerda = "automatico"

        val cap = CapturaAudio(
            { hop, fs -> procesarAuto(hop) },
            alternativa = estado.fuenteAudio == FuenteAudio.ALTERNATIVA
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
        sorderaHastaMs = 0L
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
        if (estado.chasquidos) arrancarChasquidos()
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
        anotarLectura(a, ahora)
        if (ahora < maxOf(sorderaHastaMs, audioAjenoHastaMs)) {
            reiniciarEstabilidad = true
            return
        }
        if (a.enAtaque) {
            // Todavia es el ataque del pulso: no hay lectura, y el contador de
            // los 300 ms arranca despues del ataque, no antes.
            reiniciarEstabilidad = true
            afinadaDicha = false
            ultimoNivelFino = -1
            return
        }
        if (reiniciarEstabilidad) {
            estabilidadAuto?.reiniciar()
            reiniciarEstabilidad = false
            ultimoAvisoEmitido = Aviso.SILENCIO
        }

        if (a.f0 <= 0.0 || a.estado == EstadoLectura.SILENCIO) {
            ultimoCentsAuto = 0.0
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
            ultimoCentsAuto = 0.0
            notaEstable.actualizar(ahora / 1000.0, -1, 0.0, false)
            return
        }

        val co = Musica.cuerdaMasCercana(a.f0, estado.afinacion, estado.escucha) ?: return
        val propuesta = if (cuerdaFijada >= 0) cuerdaFijada else a.indiceCuerda
        val candidata = estado.afinacion.cuerdas.getOrNull(propuesta) ?: return
        // La cuerda no cambia por un cuadro suelto, y menos si la que aparece es
        // un armonico de la que venia sonando.
        val sostenida = notaEstable.actualizar(
            ahora / 1000.0, propuesta, Musica.objetivo(candidata.midi, estado.escucha), a.pulsacion
        )
        val indice = if (cuerdaFijada >= 0) cuerdaFijada else (sostenida ?: return)
        val cuerda = estado.afinacion.cuerdas.getOrNull(indice) ?: return
        val objetivoCuerda = Musica.objetivo(cuerda.midi, estado.escucha)

        if (indice != cuerdaDetectada) {
            cuerdaDetectada = indice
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
        ultimoCentsAuto = cents
        val banda = Musica.bandaEntra(objetivoCuerda)
        val estadoLectura = when {
            cents < -banda -> EstadoLectura.BAJA
            cents > banda -> EstadoLectura.ALTA
            else -> EstadoLectura.CERCA
        }
        val para = a.copy(estado = estadoLectura, cents = cents)
        val est = estabilidadAuto ?: return
        val aviso = est.actualizar(para, ahora)
        diagnostico.anotar(para, objetivoCuerda, aviso, ahora)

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
            val fino = Voz.fino(cents)
            if (fino != ultimoNivelFino) {
                // Solo se dicen uno y cero: el dos ya lo cubre el "Afinada".
                if (fino <= 1) textoVoz = Voz.palabraFina(fino)
                ultimoNivelFino = fino
            }
        } else {
            if (aviso != Aviso.NINGUNO) afinadaDicha = false
            val nivel = Voz.nivel(cents)
            if (nivel != 0 && nivel != ultimoNivelVoz) {
                textoVoz = Voz.accion(cents, nivel)
                ultimoNivelVoz = nivel
            }
        }
        val detalle = String.format(Locale.US, "%+.0f cents, %.1f Hz", cents, f0Mostrada)
        runOnUiThread {
            estado = estado.copy(aviso = aviso, cents = cents, detalle = detalle, mensaje = mensajeAuto(aviso))
            if (cambio && estado.avisosSonido) {
                val ahoraSonido = System.currentTimeMillis()
                if (ahoraSonido - ultimoAvisoSonadoMs >= 400L) {
                    val duracion = sonarAviso(aviso)
                    if (duracion > 0) {
                        ultimoAvisoSonadoMs = ahoraSonido
                        // El microfono oye el propio aviso: se deja sordo un
                        // momento para no contestarse solo.
                        sorderaHastaMs = ahoraSonido + duracion + 250
                    }
                }
            }
            val dicho = textoVoz
            if (dicho != null) {
                hablarSiConviene(dicho, estado.vozAuto)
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
        Aviso.OCTAVA_ABAJO -> "Estas una octava abajo"
        Aviso.OCTAVA_ARRIBA -> "Estas una octava arriba"
    }

    // --- chasquidos que se frenan al acercarse

    private val tareaChasquido = object : Runnable {
        override fun run() {
            if (!estado.escuchandoAuto || !estado.chasquidos) return
            val ritmo = Sonidos.ritmoChasquido(ultimoCentsAuto)
            if (ritmo <= 0.0) {
                reloj.postDelayed(this, 120L)
                return
            }
            Reproductor.chasquido()
            // El chasquido entra al microfono: sordera durante el golpe y 10 ms
            // mas. Con el tope de 8 por segundo son 144 ms por segundo.
            sorderaHastaMs = System.currentTimeMillis() + 8L + 10L
            reloj.postDelayed(this, (1000.0 / ritmo).toLong().coerceAtLeast(70L))
        }
    }

    private fun arrancarChasquidos() {
        reloj.removeCallbacks(tareaChasquido)
        reloj.post(tareaChasquido)
    }

    private fun pararChasquidos() {
        reloj.removeCallbacks(tareaChasquido)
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
        anotarLectura(a, ahora)

        // Mientras la app esta sonando no se decide nada: si se decidiera, el
        // microfono oiria el propio aviso y volveria a sonar.
        if (ahora < maxOf(sorderaHastaMs, audioAjenoHastaMs)) {
            reiniciarEstabilidad = true
            return
        }
        // Ataque del pulso: los primeros 150 ms no son la cuerda.
        if (a.enAtaque) {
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

    /**
     * El aviso del modo de sonidos, sin el nombre de la cuerda: la cuerda se
     * dice cuando se elige (al elegirla y al parar su tono), no en cada aviso.
     */
    private fun mensajeDe(aviso: Aviso, a: Analisis): String = when (aviso) {
        Aviso.BAJA -> "Esta baja"
        Aviso.ALTA -> "Esta alta"
        Aviso.AFINADA -> "Afinada"
        Aviso.OCTAVA_ABAJO -> "Estas una octava abajo"
        Aviso.OCTAVA_ARRIBA -> "Estas una octava arriba"
        Aviso.INESTABLE -> "Lectura inestable, toca de nuevo"
        Aviso.SILENCIO -> mensajeSilencio(a)
        Aviso.NINGUNO -> "Casi"
    }

    /** Suena el aviso y devuelve cuanto dura, en milisegundos. */
    private fun sonarAviso(aviso: Aviso): Long {
        val fs = 48000
        val sonido = when (aviso) {
            // La direccion del sonido es la direccion que se le da a la
            // clavija: si la cuerda esta baja, el aviso sube.
            Aviso.BAJA -> Sonidos.avisoSubir()
            Aviso.ALTA -> Sonidos.avisoBajar()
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
    private fun hablarSiConviene(texto: String, activo: Boolean = estado.voz) {
        if (texto.isEmpty() || !activo || !vozLista || vigilanteVoz.hablando()) return
        val ahora = System.currentTimeMillis()
        if (ahora - ultimaVozMs < 2000L) return
        ultimaVozMs = ahora
        mandarDecir(texto, TextToSpeech.QUEUE_ADD)
    }

    /**
     * Manda decir TEXTO y arma el plazo. La sordera se pone aqui, acotada, y no
     * en el aviso de "empezo a hablar": si ese aviso no llega, la app se queda
     * sorda para siempre. Si el motor rechaza la locucion, se libera en el acto.
     */
    private fun mandarDecir(texto: String, modo: Int) {
        val ahora = System.currentTimeMillis()
        ultimaFrase = texto
        ultimaFraseMs = ahora
        vigilanteVoz.empezo(texto)
        sorderaHastaMs = ahora + VigilanteDeVoz.maximoMs(texto) + Umbral.COLA_SORDERA_MS
        reloj.removeCallbacks(tareaVigilante)
        reloj.postDelayed(tareaVigilante, VigilanteDeVoz.REVISION_MS)
        val resultado = try {
            tts?.speak(texto, modo, null, "afinador") ?: TextToSpeech.ERROR
        } catch (e: Exception) {
            TextToSpeech.ERROR
        }
        if (resultado == TextToSpeech.ERROR) terminoDeHablar()
    }

    /** El motor aviso que termino, o la app dio la locucion por terminada. */
    private fun terminoDeHablar() {
        vigilanteVoz.termino()
        sorderaHastaMs = System.currentTimeMillis() + Umbral.COLA_SORDERA_MS
        reloj.removeCallbacks(tareaVigilante)
    }

    /** Habla por algo que hizo la persona (tocar una cuerda, cambiar de modo). */
    private fun hablar(texto: String) {
        if (!estado.voz || !vozLista) return
        ultimaVozMs = System.currentTimeMillis()
        // Si la voz falla, los sonidos siguen.
        mandarDecir(texto, TextToSpeech.QUEUE_FLUSH)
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
        val sordera = maxOf(sorderaHastaMs, audioAjenoHastaMs)
        val sb = StringBuilder()
        sb.appendLine("Fuente: " + (if (captura != null) captura?.fuente else "sin captura abierta"))
        sb.appendLine("El teléfono la declara: " + fuenteDeclarada())
        sb.appendLine("Frecuencia: " + (if (captura != null) captura?.frecuencia.toString() + " Hz" else "-"))
        sb.appendLine("Efectos: " + (captura?.efectos ?: "-"))
        if (a != null) {
            sb.appendLine("Nivel que entra: " + dB(a.rmsEntrada) + " (" + String.format(Locale.US, "%.4f", a.rmsEntrada) + ")")
            sb.appendLine("Compuerta: " + dB(a.puertaDb) + " · " + if (a.haySonido) "ABIERTA" else "CERRADA")
        } else {
            sb.appendLine("Nivel que entra: sin lecturas todavía")
        }
        sb.appendLine("Piso de señal: " + dB(PisoRuido.nivelDb(Umbral.PISO_RMS * Umbral.sensibilidad.factor)) +
            " · sensibilidad: " + Umbral.sensibilidad.nombre)
        if (a != null) {
            sb.appendLine("Piso del cuarto: " + (detector?.pisoAprendidoDb()?.let { dB(it) } ?: "aprendiendo"))
            sb.appendLine("Última lectura: " + a.estado.name.lowercase(Locale.US) + " f0=" + String.format(Locale.US, "%.2f", a.f0) + " Hz")
            sb.appendLine("Motivo: " + a.motivo)
        }
        sb.appendLine("Lecturas válidas en los últimos 10 s: " + lecturasEnLosUltimos10s(ahora))
        sb.appendLine("Capturas de audio abiertas: " + Capturas.abiertas())
        sb.appendLine("Veces que la voz se trabó: " + vigilanteVoz.trabadas)
        sb.appendLine("Voz: " + if (vigilanteVoz.hablando()) "hablando desde hace " + vigilanteVoz.llevoMs() + " ms" else "callada")
        sb.appendLine("Sordera: " + if (sordera > ahora) (sordera - ahora).toString() + " ms" else "ninguna")
        sb.appendLine("Voz de la app: " + if (estado.vozAuto) "encendida" else "apagada" +
            " · voz del lector: " + if (hayLectorPantalla()) "sí" else "no")
        sb.appendLine("Última frase de la app: " + if (ultimaFrase.isEmpty()) "ninguna" else "\"" + ultimaFrase + "\" hace " + ((ahora - ultimaFraseMs) / 1000L) + " s")
        sb.appendLine("En pantalla dice: " + estado.mensaje)
        if (sondas.isNotEmpty()) {
            sb.appendLine("Prueba de fuentes:")
            for (m in sondas) sb.appendLine("  " + m.texto())
        }
        return sb.toString().trimEnd()
    }

    private fun dB(v: Double): String = if (v <= -180.0) "-" else String.format(Locale.US, "%.1f dBFS", v)

    /** Guarda la ultima lectura y cuenta las validas de los ultimos 10 s. */
    private fun anotarLectura(a: Analisis, ahora: Long) {
        ultimoAnalisis = a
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

    /** Si el teléfono declara que tiene la fuente sin procesar. */
    private fun fuenteDeclarada(): String = try {
        val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        when (am?.getProperty(android.media.AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)) {
            "true" -> "sí"
            "false" -> "no"
            else -> "no lo dice"
        }
    } catch (e: Exception) {
        "no lo dice"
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

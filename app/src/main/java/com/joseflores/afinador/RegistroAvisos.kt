package com.joseflores.afinador

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Por que un aviso no sono. Lista cerrada: lo que no este aqui no es un motivo.
 *
 * Los motivos van en el orden en que la app los mira, para que quede anotado el
 * primero que corto, que es el que explica el silencio.
 */
enum class MotivoSinSonido(val texto: String) {
    SORDERA_APP("sordera de la app"),
    SORDERA_LECTOR("sordera del lector"),
    AVISOS_APAGADOS("interruptor de avisos apagado"),
    CHASQUIDOS_APAGADOS("chasquidos apagados"),
    CASCADA("corte por cascada de 6 en 5 s"),
    ANTICASCADA("anticascada de 400 ms"),
    NO_CAMBIO("no cambió el estado"),
    SIN_SONIDO_PROPIO("este aviso no tiene sonido propio"),
    SIN_AUDIOTRACK("el AudioTrack no se pudo crear")
}

/**
 * Una linea del registro: lo que paso en un instante, con la pantalla, la voz y
 * el sonido en la misma entrada.
 *
 * Va asi, y no en tres listas, porque lo que hay que poder ver es si la pantalla
 * dijo "Casi" y el sonido no salio, o si no hubo ni una cosa ni la otra.
 */
data class Entrada(
    val horaMs: Long,
    val titulo: String,
    val pantalla: String? = null,
    val voz: String? = null,
    val sonido: String? = null,
    val motivo: MotivoSinSonido? = null,
    /** Lo que falte para que el motivo se entienda: "faltaban 120 ms", por ejemplo. */
    val motivoDetalle: String? = null,
    val nota: String? = null
)

/**
 * Los ultimos cambios de la app, para revisarlos DESPUES.
 *
 * Jose no puede diagnosticar a pulso: con el lector de pantalla, cuando llega a
 * mirar, el aviso ya cambio. Por eso la app se acuerda de los ultimos doce
 * cambios y los cuenta en el diagnostico, uno por renglon y con palabras, para
 * poder leerlos de corrido o copiarlos enteros.
 */
class RegistroAvisos(private val maximo: Int = 12) {

    private val cola = ArrayDeque<Entrada>()

    fun anotar(e: Entrada) {
        cola.addLast(e)
        while (cola.size > maximo) cola.removeFirst()
    }

    fun ultimo(): Entrada? = cola.lastOrNull()

    /** El ultimo que fue un aviso de verdad (no una entrada de la ventana del lector). */
    fun ultimoAviso(): Entrada? = cola.lastOrNull { it.sonido != null || it.motivo != null }

    fun ultimas(): List<Entrada> = cola.toList()

    fun limpiar() = cola.clear()

    companion object {

        /** La hora en formato corto, la del telefono. */
        fun hora(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))

        /** El nombre del aviso, como se dice en pantalla. */
        fun nombreAviso(aviso: Aviso): String = when (aviso) {
            Aviso.BAJA -> "Baja"
            Aviso.ALTA -> "Alta"
            Aviso.AFINADA -> "Afinada"
            Aviso.NINGUNO -> "Casi"
            Aviso.INESTABLE -> "Inestable"
            Aviso.SILENCIO -> "Silencio"
        }

        /**
         * El motivo del silencio, mirando las condiciones en el orden en que las
         * mira la app: gana la primera que corto.
         */
        fun motivo(
            sorderaApp: Boolean = false,
            sorderaLector: Boolean = false,
            avisosApagados: Boolean = false,
            chasquidosApagados: Boolean = false,
            cascada: Boolean = false,
            demasiadoSeguido: Boolean = false,
            cambio: Boolean = true,
            tieneSonidoPropio: Boolean = true,
            audioTrackOk: Boolean = true
        ): MotivoSinSonido? = when {
            sorderaApp -> MotivoSinSonido.SORDERA_APP
            sorderaLector -> MotivoSinSonido.SORDERA_LECTOR
            avisosApagados -> MotivoSinSonido.AVISOS_APAGADOS
            chasquidosApagados -> MotivoSinSonido.CHASQUIDOS_APAGADOS
            cascada -> MotivoSinSonido.CASCADA
            demasiadoSeguido -> MotivoSinSonido.ANTICASCADA
            !cambio -> MotivoSinSonido.NO_CAMBIO
            !tieneSonidoPropio -> MotivoSinSonido.SIN_SONIDO_PROPIO
            !audioTrackOk -> MotivoSinSonido.SIN_AUDIOTRACK
            else -> null
        }

        /** Una entrada en un renglon, con palabras y sin columnas. */
        fun linea(e: Entrada): String {
            val sb = StringBuilder()
            sb.append(hora(e.horaMs)).append(' ').append(e.titulo)
            if (e.pantalla != null) sb.append(" · pantalla: ").append(e.pantalla)
            if (e.voz != null) sb.append(" · voz: ").append(e.voz)
            if (e.sonido != null) sb.append(" · sonó: ").append(e.sonido)
            if (e.sonido == null && e.motivo != null) {
                sb.append(" · no sonó: ").append(e.motivo.texto)
                if (e.motivoDetalle != null) sb.append(" · ").append(e.motivoDetalle)
            }
            if (e.nota != null) sb.append(" · ").append(e.nota)
            return sb.toString()
        }

        /** El resumen del ultimo aviso, para la primera linea del diagnostico. */
        fun resumen(e: Entrada?): String {
            if (e == null) return "Último aviso: todavía ninguno."
            val sono = if (e.sonido != null) "sí (" + e.sonido + ")" else "no"
            val motivo = if (e.sonido != null) {
                "ninguno"
            } else {
                val base = e.motivo?.texto ?: "sin motivo anotado"
                if (e.motivoDetalle != null) base + " · " + e.motivoDetalle else base
            }
            return "Último aviso: " + e.titulo + " a las " + hora(e.horaMs) + ". Sonó: " + sono + ". Motivo: " + motivo + "."
        }

        /** Todas las entradas, una por renglon. */
        fun listado(entradas: List<Entrada>): String = entradas.joinToString("\n") { linea(it) }
    }
}

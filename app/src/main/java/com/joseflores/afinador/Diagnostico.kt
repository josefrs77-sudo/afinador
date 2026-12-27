package com.joseflores.afinador

import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guarda las ultimas lecturas con todo lo que hizo el motor, para que se pueda
 * copiar y mandar cuando algo no anda. Sin esto, "no me oye" es todo lo que se
 * puede decir; con esto se ve si el microfono no llega, si la nota se descarto
 * por octava, por zumbido o porque los dos metodos no coincidieron.
 */
class Diagnostico {

    private val lineas = ArrayDeque<String>()
    private val notas = ArrayDeque<String>()
    private val formato = SimpleDateFormat("HH:mm:ss", Locale.US)

    var version = ""
    var afinacion = ""
    var cuerda = ""
    var frecuenciaCaptura = 0
    var fuente = ""
    var modoBlanqueo = 1
    var timbre = ""
    var error = ""

    fun anotar(a: Analisis, objetivo: Double, aviso: Aviso, ahoraMs: Long) {
        val texto = buildString {
            append(formato.format(Date(ahoraMs)))
            append("  ")
            append(a.estado.name.lowercase(Locale.US))
            append("  f0=")
            append(fmt(a.f0, 2))
            append("  cents=")
            append(fmt(if (a.f0 > 0) Musica.cents(a.f0, objetivo) else 0.0, 1))
            append("  claridad=")
            append(fmt(a.claridad, 2))
            append("  nsdf=")
            append(fmt(a.f0Nsdf, 2))
            append("  yin=")
            append(fmt(a.f0Yin, 2))
            append("  twm=")
            append(fmt(a.f0Twm, 2))
            append("  rms=")
            append(fmt(a.rms, 4))
            append("  rmsEntrada=")
            append(fmt(a.rmsEntrada, 4))
            append("  puerta=")
            append(fmt(a.puertaDb, 0))
            append("  pureza=")
            append(fmt(a.pureza, 2))
            append("  aviso=")
            append(aviso.name.lowercase(Locale.US))
            append("  ventana=")
            append(a.ventana)
            append("  fsAnalisis=")
            append(a.fsAnalisis)
            if (a.motivo.isNotEmpty() && a.motivo != "ok") {
                append("  motivo=")
                append(a.motivo)
            }
        }
        lineas.addLast(texto)
        while (lineas.size > 40) lineas.removeFirst()
    }

    fun limpiar() {
        lineas.clear()
        notas.clear()
    }

    /** Anotaciones de cosas raras (cascadas de avisos, fallos de audio). */
    fun nota(texto: String) {
        notas.addLast(formato.format(Date()) + "  " + texto)
        while (notas.size > 10) notas.removeFirst()
    }

    fun texto(extra: String = ""): String = buildString {
        appendLine("Afinador " + version)
        appendLine("Telefono: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
        appendLine("Afinacion: " + afinacion + ", cuerda elegida: " + cuerda)
        appendLine("Captura: " + frecuenciaCaptura + " Hz, fuente: " + fuente)
        appendLine("Aplanado del espectro: " + modoBlanqueo + ", timbre del tono: " + timbre)
        if (error.isNotEmpty()) appendLine("Ultimo error: " + error)
        if (extra.isNotEmpty()) appendLine(extra)
        if (notas.isNotEmpty()) {
            appendLine("Anotaciones:")
            for (n in notas) appendLine(n)
        }
        appendLine("Ultimas lecturas (la mas nueva al final):")
        for (l in lineas) appendLine(l)
    }

    private fun fmt(v: Double, decimales: Int): String =
        if (v.isNaN() || v.isInfinite()) "-" else String.format(Locale.US, "%." + decimales + "f", v)
}

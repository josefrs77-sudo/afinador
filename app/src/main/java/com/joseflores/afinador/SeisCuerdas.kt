package com.joseflores.afinador

import java.util.Locale

/**
 * Lo que se sabe de una cuerda para la seccion "Las seis cuerdas" del
 * diagnostico.
 *
 * Jose lo pidio asi: no quedarse con la ultima impresion (el Re) y no enterarse
 * de lo que paso en el Mi o en el Sol. Por eso se guarda una por cuerda y se
 * cuentan siempre las seis, tocadas o no.
 */
data class DatoCuerda(
    val numero: Int,
    val nota: String,
    val deberiaHz: Double,
    /** null cuando la cuerda no se ha tocado: es distinto de "la toque y no paso nada". */
    val medidaHz: Double? = null,
    val cents: Double? = null,
    val estado: String? = null,
    val sono: String? = null,
    val motivo: MotivoSinSonido? = null,
    val horaMs: Long = 0L,
    /** En Automatico, la cuerda que la app creyo al principio, si se equivoco. */
    val creyo: String? = null
)

/**
 * Las seis cuerdas de la afinacion, cada una con lo ultimo que le paso.
 *
 * Se reinicia con el diagnostico y se puede borrar a mano, para empezar de cero
 * sin cerrar la app.
 */
class SeisCuerdas {

    private val datos = LinkedHashMap<Int, DatoCuerda>()

    fun actualizar(d: DatoCuerda) {
        datos[d.numero] = d
    }

    fun de(numero: Int): DatoCuerda? = datos[numero]

    /** Siempre las seis, en el orden de la afinacion, con "sin tocar" en las que faltan. */
    fun todas(afinacion: Afinacion, escucha: Escucha): List<DatoCuerda> =
        afinacion.cuerdas.map { c ->
            datos[c.numero] ?: DatoCuerda(
                numero = c.numero,
                nota = c.nota,
                deberiaHz = Musica.objetivo(c.midi, escucha)
            )
        }

    fun reiniciar() = datos.clear()

    companion object {

        fun hz(v: Double): String = String.format(Locale.US, "%.1f Hz", v)

        /** Una cuerda en un renglon, con palabras y sin columnas. */
        fun linea(d: DatoCuerda): String {
            val sb = StringBuilder()
            sb.append("Cuerda ").append(d.numero).append(", ").append(d.nota)
            sb.append(" · debería ").append(hz(d.deberiaHz))
            if (d.medidaHz == null) {
                sb.append(" · sin tocar")
                return sb.toString()
            }
            sb.append(" · medida ").append(hz(d.medidaHz))
            if (d.cents != null) {
                sb.append(" · ").append(String.format(Locale.US, "%+.0f", d.cents)).append(" cents")
            }
            if (d.estado != null) sb.append(" · ").append(d.estado)
            if (d.sono != null) {
                sb.append(" · sonó ").append(d.sono)
            } else if (d.motivo != null) {
                sb.append(" · no sonó: ").append(d.motivo.texto)
            }
            if (d.creyo != null) sb.append(" · la app creyó ").append(d.creyo)
            if (d.horaMs > 0L) sb.append(" · ").append(RegistroAvisos.hora(d.horaMs))
            return sb.toString()
        }

        /** Las seis, una por renglon. */
        fun texto(lista: List<DatoCuerda>): String = lista.joinToString("\n") { linea(it) }
    }
}

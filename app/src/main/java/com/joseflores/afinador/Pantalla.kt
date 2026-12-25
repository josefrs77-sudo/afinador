package com.joseflores.afinador

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Dialogo { NINGUNO, AYUDA, DIAGNOSTICO, PERMISO, LIMITES }

data class EstadoUi(
    val afinacion: Afinacion = Afinaciones.guitarra,
    val indiceCuerda: Int = 0,
    val escuchando: Boolean = false,
    val modoOido: Boolean = false,
    val aviso: Aviso = Aviso.SILENCIO,
    val cents: Double = 0.0,
    val mensaje: String = "Toca una cuerda cuando quieras.",
    val detalle: String = "",
    val tonando: Boolean = false,
    val timbre: Timbre = Timbre.ORGANO,
    val voz: Boolean = false,
    val dialogo: Dialogo = Dialogo.NINGUNO,
    val textoDialogo: String = "",
    val version: String = "",
    val error: String = ""
)

@Composable
fun Pantalla(
    estado: EstadoUi,
    onElegirAfinacion: (Afinacion) -> Unit,
    onElegirCuerda: (Int) -> Unit,
    onAlternarEscucha: () -> Unit,
    onAlternarModo: () -> Unit,
    onAlternarTono: () -> Unit,
    onElegirTimbre: (Timbre) -> Unit,
    onAlternarVoz: () -> Unit,
    onAbrir: (Dialogo) -> Unit,
    onCerrar: () -> Unit,
    onCopiar: () -> Unit,
    onPedirPermiso: () -> Unit
) {
    val cuerda = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda) ?: estado.afinacion.cuerdas[0]
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Afinador",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { contentDescription = "Afinador. Version " + estado.version }
        )

        Text(
            text = estado.mensaje,
            fontSize = 24.sp,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = estado.mensaje
            }
        )
        IndicadorAfinacion(
            cents = estado.cents,
            aviso = estado.aviso,
            bandaEntra = Musica.bandaEntra(Musica.frecuencia(cuerda.midi))
        )
        if (estado.detalle.isNotEmpty()) {
            Text(text = estado.detalle, fontSize = 18.sp)
        }
        if (estado.error.isNotEmpty()) {
            Text(
                text = estado.error,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        Button(
            onClick = onAlternarEscucha,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .semantics {
                    contentDescription = if (estado.escuchando) "Parar de escuchar" else "Escuchar el microfono"
                }
        ) {
            Text(if (estado.escuchando) "Parar" else "Escuchar", fontSize = 22.sp)
        }

        Text("Instrumento", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        for (a in Afinaciones.todas) {
            OutlinedButton(
                onClick = { onElegirAfinacion(a) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .semantics {
                        contentDescription = "Afinacion " + a.nombre + if (a.nombre == estado.afinacion.nombre) ", elegida" else ""
                    }
            ) {
                Text(a.nombre + if (a.nombre == estado.afinacion.nombre) "  (elegida)" else "", fontSize = 18.sp)
            }
        }

        Text("Cuerda", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        for ((indice, c) in estado.afinacion.cuerdas.withIndex()) {
            OutlinedButton(
                onClick = { onElegirCuerda(indice) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .semantics {
                        contentDescription = "Cuerda " + c.numero + ", " + c.nota +
                            if (indice == estado.indiceCuerda) ", elegida" else ""
                    }
            ) {
                Text(
                    "Cuerda " + c.numero + ": " + c.nota + if (indice == estado.indiceCuerda) "  (elegida)" else "",
                    fontSize = 18.sp
                )
            }
        }

        Button(
            onClick = onAlternarTono,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .semantics {
                    contentDescription = if (estado.tonando) "Parar el tono de " + cuerda.nota else "Oir el tono de " + cuerda.nota
                }
        ) {
            Text(if (estado.tonando) "Parar el tono" else "Oir el tono de " + cuerda.nota, fontSize = 20.sp)
        }

        Text("Timbre del tono", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        for (t in Timbre.values()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = estado.timbre == t,
                    onClick = { onElegirTimbre(t) },
                    modifier = Modifier.semantics { contentDescription = "Timbre " + nombreTimbre(t) }
                )
                Text(nombreTimbre(t), fontSize = 18.sp)
            }
        }

        Card {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = estado.modoOido,
                        onCheckedChange = { onAlternarModo() },
                        modifier = Modifier.semantics {
                            contentDescription = "Afinar de oido, sin microfono"
                        }
                    )
                    Text("  Afinar de oido: solo tonos, sin microfono", fontSize = 18.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = estado.voz,
                        onCheckedChange = { onAlternarVoz() },
                        modifier = Modifier.semantics { contentDescription = "Avisos por voz" }
                    )
                    Text("  Avisos por voz", fontSize = 18.sp)
                }
            }
        }

        OutlinedButton(
            onClick = { onAbrir(Dialogo.AYUDA) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics { contentDescription = "Ayuda" }
        ) { Text("Ayuda", fontSize = 18.sp) }

        OutlinedButton(
            onClick = { onAbrir(Dialogo.LIMITES) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics { contentDescription = "Que no puede hacer esta app" }
        ) { Text("Que no puede hacer esta app", fontSize = 18.sp) }

        OutlinedButton(
            onClick = { onAbrir(Dialogo.DIAGNOSTICO) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics { contentDescription = "Diagnostico, con boton para copiar" }
        ) { Text("Diagnostico", fontSize = 18.sp) }

        Spacer(Modifier.height(24.dp))
    }

    if (estado.dialogo != Dialogo.NINGUNO) {
        AlertDialog(
            onDismissRequest = onCerrar,
            title = { Text(tituloDialogo(estado.dialogo), fontSize = 22.sp) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(estado.textoDialogo, fontSize = 18.sp)
                }
            },
            confirmButton = {
                when (estado.dialogo) {
                    Dialogo.DIAGNOSTICO -> TextButton(
                        onClick = onCopiar,
                        modifier = Modifier.semantics { contentDescription = "Copiar el diagnostico" }
                    ) { Text("Copiar", fontSize = 18.sp) }
                    Dialogo.PERMISO -> TextButton(
                        onClick = onPedirPermiso,
                        modifier = Modifier.semantics { contentDescription = "Dar permiso del microfono" }
                    ) { Text("Dar permiso", fontSize = 18.sp) }
                    else -> TextButton(
                        onClick = onCerrar,
                        modifier = Modifier.semantics { contentDescription = "Entendido" }
                    ) { Text("Entendido", fontSize = 18.sp) }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onCerrar,
                    modifier = Modifier.semantics { contentDescription = "Cerrar" }
                ) { Text("Cerrar", fontSize = 18.sp) }
            }
        )
    }
}

fun nombreTimbre(t: Timbre): String = when (t) {
    Timbre.ORGANO -> "Organo suave (recomendado)"
    Timbre.SENO -> "Seno puro"
    Timbre.CUERDA -> "Cuerda pulsada"
}

fun tituloDialogo(d: Dialogo): String = when (d) {
    Dialogo.AYUDA -> "Como se usa"
    Dialogo.DIAGNOSTICO -> "Diagnostico"
    Dialogo.LIMITES -> "Que no puede hacer"
    Dialogo.PERMISO -> "Permiso del microfono"
    Dialogo.NINGUNO -> ""
}

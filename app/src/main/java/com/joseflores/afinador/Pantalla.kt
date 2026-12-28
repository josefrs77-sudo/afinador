package com.joseflores.afinador

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Dialogo { NINGUNO, AYUDA, DIAGNOSTICO, PERMISO, LIMITES, COMO_ME_OYE }

/** Dos pantallas: lo de todos los dias y el resto por categorias. */
enum class Ventana { PRINCIPAL, OPCIONES }

/** Las dos pestañas de abajo: afinar con los tonos, o afinar automatico. */
enum class Pestana { SONIDOS, AUTOMATICO }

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
    val afinadoCents: Int = Umbral.AFINADO_DE_FABRICA,
    val escucha: Escucha = Escucha.AL_AIR,
    val sensibilidad: Sensibilidad = Sensibilidad.NORMAL,
    val fuenteAudio: FuenteAudio = FuenteAudio.AUTOMATICO,
    val modoTono: ModoTono = ModoTono.SOSTENIDO,
    val voz: Boolean = false,
    val ventana: Ventana = Ventana.PRINCIPAL,
    val pestana: Pestana = Pestana.SONIDOS,
    val chasquidos: Boolean = true,
    val avisosSonido: Boolean = true,
    val varianteAviso: VarianteAviso = VarianteAviso.NOTAS,
    val vozAuto: Boolean = false,
    val escuchandoAuto: Boolean = false,
    val notaAuto: String = "",
    val cuerdaAuto: Int = -1,
    val autoSegura: Boolean = false,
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
    onCambiarAfinadoCents: (Int) -> Unit,
    onCambiarEscucha: () -> Unit,
    onCambiarSensibilidad: () -> Unit,
    onCambiarFuenteAudio: () -> Unit,
    onCambiarModoTono: () -> Unit,
    onAbrir: (Dialogo) -> Unit,
    onCerrar: () -> Unit,
    onCopiar: () -> Unit,
    onPedirPermiso: () -> Unit,
    onProbarFuentes: () -> Unit,
    onBorrarRegistro: () -> Unit,
    onIrA: (Ventana) -> Unit,
    onIrAPestana: (Pestana) -> Unit,
    onAlternarChasquidos: () -> Unit,
    onAlternarAvisosSonido: () -> Unit,
    onAlternarVozAuto: () -> Unit,
    onCambiarVarianteAviso: () -> Unit,
    onCorregirAuto: (Int) -> Unit
) {
    // Atras vuelve a la pantalla anterior, no cierra la app.
    BackHandler(enabled = estado.ventana == Ventana.OPCIONES) {
        onIrA(Ventana.PRINCIPAL)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            when {
                estado.ventana == Ventana.OPCIONES ->
                    PantallaOpciones(
                        estado, onElegirAfinacion, onElegirTimbre, onAlternarVoz,
                        onCambiarAfinadoCents, onCambiarEscucha, onCambiarSensibilidad,
                        onCambiarFuenteAudio, onCambiarModoTono, onAlternarModo,
                        onCambiarVarianteAviso, onAbrir, onIrA
                    )
                estado.pestana == Pestana.AUTOMATICO ->
                    PantallaAutomatico(
                        estado, onAlternarEscucha, onAlternarChasquidos,
                        onAlternarAvisosSonido, onAlternarVozAuto, onCorregirAuto
                    )
                else ->
                    PantallaSonidos(estado, onElegirCuerda, onAlternarEscucha, onAlternarTono)
            }
        }
        // La barra de abajo es el unico sitio desde donde se abre "Mas
        // opciones": dentro de las pantallas ya no hay otro boton que lleve
        // alli, para no tener dos caminos a lo mismo.
        if (estado.ventana != Ventana.OPCIONES) {
            BarraInferior(estado, onIrAPestana, onIrA)
        }
    }

    if (estado.dialogo != Dialogo.NINGUNO) {
        AlertDialog(
            onDismissRequest = onCerrar,
            title = { Text(tituloDialogo(estado.dialogo), fontSize = 22.sp) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(estado.textoDialogo, fontSize = 18.sp)
                    if (estado.dialogo == Dialogo.DIAGNOSTICO || estado.dialogo == Dialogo.COMO_ME_OYE) {
                        Spacer(Modifier.height(12.dp))
                        TextButton(
                            onClick = onBorrarRegistro,
                            modifier = Modifier.semantics {
                                contentDescription = "Borrar el registro y empezar de cero"
                            }
                        ) { Text("Borrar el registro", fontSize = 18.sp) }
                    }
                }
            },
            confirmButton = {
                when (estado.dialogo) {
                    Dialogo.DIAGNOSTICO, Dialogo.COMO_ME_OYE -> TextButton(
                        onClick = onCopiar,
                        modifier = Modifier.semantics { contentDescription = "Copiar el diagnóstico" }
                    ) { Text("Copiar", fontSize = 18.sp) }
                    Dialogo.PERMISO -> TextButton(
                        onClick = onPedirPermiso,
                        modifier = Modifier.semantics { contentDescription = "Dar permiso del micrófono" }
                    ) { Text("Dar permiso", fontSize = 18.sp) }
                    else -> TextButton(
                        onClick = onCerrar,
                        modifier = Modifier.semantics { contentDescription = "Entendido" }
                    ) { Text("Entendido", fontSize = 18.sp) }
                }
            },
            dismissButton = {
                if (estado.dialogo == Dialogo.PERMISO) {
                    TextButton(
                        onClick = onCerrar,
                        modifier = Modifier.semantics { contentDescription = "Ahora no" }
                    ) { Text("Ahora no", fontSize = 18.sp) }
                }
                if (estado.dialogo == Dialogo.COMO_ME_OYE) {
                    TextButton(
                        onClick = onProbarFuentes,
                        modifier = Modifier.semantics {
                            contentDescription = "Probar las tres fuentes de micrófono"
                        }
                    ) { Text("Probar fuentes", fontSize = 18.sp) }
                }
            }
        )
    }
}

@Composable
private fun PantallaSonidos(
    estado: EstadoUi,
    onElegirCuerda: (Int) -> Unit,
    onAlternarEscucha: () -> Unit,
    onAlternarTono: () -> Unit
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
            modifier = Modifier
                .semantics {
                    heading()
                    contentDescription = "Afinador. Versión " + estado.version
                }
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
                    contentDescription = if (estado.escuchando) "Parar de escuchar" else "Escuchar el micrófono"
                }
        ) {
            Text(if (estado.escuchando) "Parar" else "Escuchar", fontSize = 22.sp)
        }

        Text(
            "Cuerdas de " + estado.afinacion.nombre,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        for ((indice, c) in estado.afinacion.cuerdas.withIndex()) {
            val elegida = indice == estado.indiceCuerda
            val sonando = elegida && estado.tonando
            // El boton dice en cual de los dos estados esta: tono sonando o
            // escuchando. Asi se sabe que hace el proximo toque sin adivinar.
            val sufijo = when {
                sonando -> ", tono sonando"
                elegida && estado.escuchando -> ", escuchando"
                elegida -> ", elegida"
                else -> ""
            }
            val visible = when {
                sonando -> "  (tono sonando)"
                elegida && estado.escuchando -> "  (escuchando)"
                elegida -> "  (elegida)"
                else -> ""
            }
            Button(
                onClick = { onElegirCuerda(indice) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .semantics {
                        contentDescription = "Cuerda " + c.numero + ", " + c.nota + sufijo
                    }
            ) {
                Text("Cuerda " + c.numero + ": " + c.nota + visible, fontSize = 20.sp)
            }
        }

        if (estado.tonando) {
            OutlinedButton(
                onClick = onAlternarTono,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .semantics { contentDescription = "Parar el tono" }
            ) { Text("Parar el tono", fontSize = 20.sp) }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PantallaOpciones(
    estado: EstadoUi,
    onElegirAfinacion: (Afinacion) -> Unit,
    onElegirTimbre: (Timbre) -> Unit,
    onAlternarVoz: () -> Unit,
    onCambiarAfinadoCents: (Int) -> Unit,
    onCambiarEscucha: () -> Unit,
    onCambiarSensibilidad: () -> Unit,
    onCambiarFuenteAudio: () -> Unit,
    onCambiarModoTono: () -> Unit,
    onAlternarModo: () -> Unit,
    onCambiarVarianteAviso: () -> Unit,
    onAbrir: (Dialogo) -> Unit,
    onIrA: (Ventana) -> Unit
) {
    val cuerda = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda) ?: estado.afinacion.cuerdas[0]
    val f0 = Musica.frecuencia(cuerda.midi)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Button(
            onClick = { onIrA(Ventana.PRINCIPAL) },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics { contentDescription = "Volver al afinador" }
        ) { Text("Volver al afinador", fontSize = 20.sp) }

        Text(
            "Instrumento y afinación",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        for (a in Afinaciones.todas) {
            OutlinedButton(
                onClick = { onElegirAfinacion(a) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .semantics {
                        contentDescription = "Afinación " + a.nombre + if (a.nombre == estado.afinacion.nombre) ", elegida" else ""
                    }
            ) {
                Text(a.nombre + if (a.nombre == estado.afinacion.nombre) "  (elegida)" else "", fontSize = 18.sp)
            }
        }

        Text(
            "Afinado a partir de",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        // Un numero, y dos botones para moverlo de cent en cent. El valor se
        // dice en la etiqueta y en los dos botones, para no tener que adivinar
        // donde esta el limite.
        val valor = estado.afinadoCents
        Text(
            "Afinado a partir de " + valor + if (valor == 1) " cent" else " cents",
            fontSize = 20.sp,
            modifier = Modifier.semantics {
                contentDescription = "Afinado a partir de " + valor +
                    (if (valor == 1) " cent" else " cents")
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onCambiarAfinadoCents(-1) },
                enabled = valor > Umbral.AFINADO_MINIMO,
                modifier = Modifier
                    .weight(1f)
                    // Altura minima, no fija: con la letra grande del telefono el
                    // texto crece y una altura fija lo cortaria.
                    .defaultMinSize(minHeight = 56.dp)
                    .semantics { contentDescription = "Un cent menos, " + (valor - 1) }
            ) { Text("Menos", fontSize = 18.sp) }
            OutlinedButton(
                onClick = { onCambiarAfinadoCents(1) },
                enabled = valor < Umbral.AFINADO_MAXIMO,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 56.dp)
                    .semantics { contentDescription = "Un cent más, " + (valor + 1) }
            ) { Text("Más", fontSize = 18.sp) }
        }

        Text(
            "Escucha",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        // Al aire o el armonico del traste 12. Se anuncia el valor en la misma
        // etiqueta y se cambia de un toque, como la precision.
        val siguienteEscucha = estado.escucha.siguiente()
        Button(
            onClick = { onCambiarEscucha() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = "Escucha: " + estado.escucha.nombre +
                        ". Toca para cambiar a " + siguienteEscucha.nombre
                }
        ) {
            Text("Escucha: " + estado.escucha.nombre, fontSize = 20.sp)
        }


        Text(
            "Sonidos y avisos",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = estado.voz,
                onCheckedChange = { onAlternarVoz() },
                modifier = Modifier.semantics { contentDescription = "Avisos por voz" }
            )
            Text("  Avisos por voz", fontSize = 18.sp)
        }
        // El aviso del modo automatico, en una linea con el valor dentro de la
        // etiqueta: un toque cambia de notas a pitido y al reves, igual que
        // Sensibilidad o Fuente de audio. Es un boton, asi el lector de pantalla
        // dice "boton" y no hay que adivinar que se puede tocar.
        // Va desactivado mientras los avisos por sonido estan desmarcados, y la
        // etiqueta dice por que: un boton apagado sin motivo confunde.
        val siguienteVariante = estado.varianteAviso.siguiente()
        Button(
            onClick = { onCambiarVarianteAviso() },
            enabled = estado.avisosSonido,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = "Aviso: " + estado.varianteAviso.nombre +
                        if (estado.avisosSonido) {
                            ". Toca para cambiar a " + siguienteVariante.nombre
                        } else {
                            ". Desactivado: los avisos por sonido están apagados"
                        }
                }
        ) {
            Text("Aviso: " + estado.varianteAviso.nombre, fontSize = 20.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = estado.modoOido,
                onCheckedChange = { onAlternarModo() },
                modifier = Modifier.semantics { contentDescription = "Afinar de oído, sin micrófono" }
            )
            Text("  Afinar de oído: solo tonos, sin micrófono", fontSize = 18.sp)
        }
        for (t in Timbre.values()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = estado.timbre == t,
                    onClick = { onElegirTimbre(t) },
                    modifier = Modifier.semantics { contentDescription = "Timbre " + etiquetaTimbre(t, f0) }
                )
                Text(etiquetaTimbre(t, f0), fontSize = 17.sp)
            }
        }

        val siguienteTono = estado.modoTono.siguiente()
        Button(
            onClick = { onCambiarModoTono() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = "Tono de referencia: " + estado.modoTono.nombre +
                        ". Toca para cambiar a " + siguienteTono.nombre
                }
        ) {
            Text("Tono de referencia: " + estado.modoTono.nombre, fontSize = 20.sp)
        }

        Text(
            "Micrófono",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        // Los dos ajustes del microfono juntos, en un solo bloque.
        val siguienteSensibilidad = estado.sensibilidad.siguiente()
        Button(
            onClick = { onCambiarSensibilidad() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = "Sensibilidad: " + estado.sensibilidad.nombre +
                        ". Toca para cambiar a " + siguienteSensibilidad.nombre
                }
        ) {
            Text("Sensibilidad: " + estado.sensibilidad.nombre, fontSize = 20.sp)
        }
        val siguienteFuente = estado.fuenteAudio.siguiente()
        Button(
            onClick = { onCambiarFuenteAudio() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = "Fuente de audio: " + estado.fuenteAudio.nombre +
                        ". Toca para cambiar a " + siguienteFuente.nombre
                }
        ) {
            Text("Fuente de audio: " + estado.fuenteAudio.nombre, fontSize = 20.sp)
        }
        OutlinedButton(
            onClick = { onAbrir(Dialogo.COMO_ME_OYE) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics { contentDescription = "Cómo me oye: nivel, piso, compuerta y capturas abiertas" }
        ) { Text("Cómo me oye", fontSize = 18.sp) }
        OutlinedButton(
            onClick = { onAbrir(Dialogo.DIAGNOSTICO) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics { contentDescription = "Diagnóstico, con botón para copiar" }
        ) { Text("Diagnóstico", fontSize = 18.sp) }

        Text(
            "Ayuda",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        OutlinedButton(
            onClick = { onAbrir(Dialogo.AYUDA) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics { contentDescription = "Cómo se usa" }
        ) { Text("Cómo se usa", fontSize = 18.sp) }
        OutlinedButton(
            onClick = { onAbrir(Dialogo.LIMITES) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics { contentDescription = "Qué no puede hacer esta app" }
        ) { Text("Qué no puede hacer esta app", fontSize = 18.sp) }

        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Etiqueta del timbre. Si la cuerda es tan grave que el altavoz del teléfono no
 * reproduce la onda, se dice ahí mismo: es mejor que enterarse oyendo un tono
 * flojo y no saber por qué.
 */
@Composable
private fun BarraInferior(
    estado: EstadoUi,
    onIrAPestana: (Pestana) -> Unit,
    onIrA: (Ventana) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (p in Pestana.values()) {
            val elegida = estado.pestana == p
            val nombre = if (p == Pestana.SONIDOS) "Sonidos" else "Automático"
            // El ancho se reparte segun lo que mide cada palabra, para que los
            // tres rotulos queden del mismo tamano y se encogan por igual.
            val peso = if (p == Pestana.SONIDOS) 0.8f else 1.1f
            val modificador = Modifier
                .weight(peso)
                .height(60.dp)
                .semantics {
                    contentDescription = "Pestaña " + nombre + if (elegida) ", elegida" else ""
                }
            // La elegida va rellena y la otra solo con borde: asi se ve cual
            // esta puesta sin gastar sitio en la palabra "(elegida)".
            if (elegida) {
                Button(
                    onClick = { onIrAPestana(p) },
                    modifier = modificador,
                    contentPadding = RellenoDeBarra
                ) { RotuloQueCabe(nombre) }
            } else {
                OutlinedButton(
                    onClick = { onIrAPestana(p) },
                    modifier = modificador,
                    contentPadding = RellenoDeBarra
                ) { RotuloQueCabe(nombre) }
            }
        }
        OutlinedButton(
            onClick = { onIrA(Ventana.OPCIONES) },
            modifier = Modifier
                .weight(1.3f)
                .height(60.dp)
                .semantics { contentDescription = "Más opciones" },
            contentPadding = RellenoDeBarra
        ) { RotuloQueCabe("Más opciones") }
    }
}

private val RellenoDeBarra = PaddingValues(horizontal = 4.dp, vertical = 0.dp)

/**
 * Un rotulo de la barra que nunca se corta.
 *
 * Con la letra grande del sistema (1,5 o 2,0) tres palabras en una fila no
 * caben al tamano normal: antes el texto se partia y se salia del boton. Aqui
 * se mide la palabra con la letra ya escalada y se baja de medio punto en
 * medio hasta que entra, con un suelo de 9 sp. Es lo mismo que hace la barra
 * de navegacion de Android con sus rotulos.
 */
@Composable
private fun RotuloQueCabe(texto: String) {
    val medidor = rememberTextMeasurer()
    val densidad = LocalDensity.current
    BoxWithConstraints {
        val disponible = maxWidth
        val tamano = remember(texto, disponible, densidad.fontScale, densidad.density) {
            val tope = with(densidad) { (disponible - 6.dp).toPx() }
            var puntos = 18f
            while (puntos > 9f) {
                val ancho = medidor.measure(
                    AnnotatedString(texto),
                    style = TextStyle(fontSize = puntos.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1
                ).size.width
                if (ancho <= tope) break
                puntos -= 0.5f
            }
            puntos
        }
        Text(texto, fontSize = tamano.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun PantallaAutomatico(
    estado: EstadoUi,
    onAlternarEscucha: () -> Unit,
    onAlternarChasquidos: () -> Unit,
    onAlternarAvisosSonido: () -> Unit,
    onAlternarVozAuto: () -> Unit,
    onCorregirAuto: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Afinador automático",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = estado.mensaje,
            fontSize = 24.sp,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = estado.mensaje
            }
        )
        Estrobo(
            cents = estado.cents,
            hayLectura = estado.aviso == Aviso.BAJA || estado.aviso == Aviso.ALTA ||
                estado.aviso == Aviso.AFINADA || estado.aviso == Aviso.NINGUNO,
            afinada = estado.aviso == Aviso.AFINADA
        )
        if (estado.detalle.isNotEmpty()) {
            Text(text = estado.detalle, fontSize = 18.sp)
        }

        Button(
            onClick = onAlternarEscucha,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .semantics {
                    contentDescription = if (estado.escuchandoAuto) "Parar de escuchar" else "Escuchar y detectar la cuerda"
                }
        ) {
            Text(if (estado.escuchandoAuto) "Parar" else "Escuchar", fontSize = 22.sp)
        }

        if (estado.notaAuto.isNotEmpty()) {
            // Sin region viva a proposito: esta nota cambia a menudo y la voz ya
            // la dice. Una region viva aqui hace que el lector hable, la app
            // oiga al lector y se calle sola (el bucle del 28 de diciembre).
            Text(
                text = if (estado.autoSegura) "Creo que es " + estado.notaAuto else "No reconozco la cuerda. Es " + estado.notaAuto + "?",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics {
                    contentDescription = if (estado.autoSegura) "Creo que es " + estado.notaAuto else "No reconozco la cuerda"
                }
            )
            Text("Si me equivoqué, toca la cuerda que es:", fontSize = 17.sp)
            for ((indice, c) in estado.afinacion.cuerdas.withIndex()) {
                val marcada = indice == estado.cuerdaAuto
                OutlinedButton(
                    onClick = { onCorregirAuto(indice) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .semantics {
                            contentDescription = "Es la cuerda " + c.numero + ", " + c.nota + if (marcada) ", elegida" else ""
                        }
                ) {
                    Text("Es " + c.nota + if (marcada) "  (elegida)" else "", fontSize = 18.sp)
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Tres casillas independientes: con las tres marcadas hay sonido
                // y voz a la vez. Cada una dice en su etiqueta si esta marcada.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = estado.chasquidos,
                        onCheckedChange = { onAlternarChasquidos() },
                        modifier = Modifier.semantics {
                            contentDescription = "Chasquidos del estrobo, " +
                                if (estado.chasquidos) "marcada" else "desmarcada"
                        }
                    )
                    Text("  Chasquidos del estrobo", fontSize = 18.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = estado.avisosSonido,
                        onCheckedChange = { onAlternarAvisosSonido() },
                        modifier = Modifier.semantics {
                            contentDescription = "Avisos por sonido, " +
                                if (estado.avisosSonido) "marcada" else "desmarcada"
                        }
                    )
                    Text("  Avisos por sonido", fontSize = 18.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = estado.vozAuto,
                        onCheckedChange = { onAlternarVozAuto() },
                        modifier = Modifier.semantics {
                            contentDescription = "Avisos por voz, " +
                                if (estado.vozAuto) "marcada" else "desmarcada"
                        }
                    )
                    Text("  Avisos por voz", fontSize = 18.sp)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

fun etiquetaTimbre(t: Timbre, f0: Double): String {
    val base = when (t) {
        Timbre.ORGANO -> "Órgano suave (de fábrica)"
        Timbre.OSCILADOR_SENO -> "Oscilador, seno"
        Timbre.OSCILADOR_TRIANGULAR -> "Oscilador, triangular"
        Timbre.OSCILADOR_DIENTE -> "Oscilador, diente de sierra"
        Timbre.CUERDA -> "Cuerda sostenida"
    }
    return if (t.necesitaArmonicos && f0 < Timbre.LIMITE_ALTAVOZ) {
        base + ". En esta cuerda el altavoz del teléfono no da la nota: se oye flojo"
    } else {
        base
    }
}

fun tituloDialogo(d: Dialogo): String = when (d) {
    Dialogo.AYUDA -> "Cómo se usa"
    Dialogo.DIAGNOSTICO -> "Diagnóstico"
    Dialogo.LIMITES -> "Qué no puede hacer"
    Dialogo.PERMISO -> "Permiso del micrófono"
    Dialogo.COMO_ME_OYE -> "Cómo me oye"
    Dialogo.NINGUNO -> ""
}

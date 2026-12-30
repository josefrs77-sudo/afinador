package com.joseflores.afinador

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
    val precision: Precision = Precision.RELAJADO,
    val escucha: Escucha = Escucha.AL_AIR,
    val sensibilidad: Sensibilidad = Sensibilidad.NORMAL,
    val fuenteAudio: FuenteAudio = FuenteAudio.AUTOMATICO,
    val modoTono: ModoTono = ModoTono.SOSTENIDO,
    val voz: Boolean = false,
    val ventana: Ventana = Ventana.PRINCIPAL,
    val pestana: Pestana = Pestana.SONIDOS,
    val avisosSonido: Boolean = true,
    val varianteAviso: VarianteAviso = VarianteAviso.NOTAS,
    val vozAuto: Boolean = false,
    /** Mantener la pantalla encendida mientras escucha (se suelta sola a los 10 min). */
    val pantallaEncendida: Boolean = false,
    /** El ajuste tal cual: la casilla, no el estado de ahora. */
    val mantenerPantalla: Boolean = true,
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
    onCambiarPrecision: () -> Unit,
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
    onAlternarAvisosSonido: () -> Unit,
    onAlternarPantalla: () -> Unit,
    onAlternarVozAuto: () -> Unit,
    onCambiarVarianteAviso: () -> Unit,
    onCorregirAuto: (Int) -> Unit
) {
    // La pantalla se queda encendida mientras el microfono esta abierto, si la
    // casilla esta puesta. Es lo que le permite afinar sin tocar el telefono:
    // Jose, 29 de diciembre. Se ata a la vista y no a una bandera de ventana
    // para que se suelte sola al salir de la pantalla, sin fugas.
    val vista = LocalView.current
    val mantener = estado.pantallaEncendida && (estado.escuchando || estado.escuchandoAuto)
    DisposableEffect(mantener) {
        vista.keepScreenOn = mantener
        onDispose { vista.keepScreenOn = false }
    }

    // Atras vuelve a la pantalla anterior, no cierra la app.
    BackHandler(enabled = estado.ventana == Ventana.OPCIONES) {
        onIrA(Ventana.PRINCIPAL)
    }

    // Las barras del sistema se reservan aqui, una sola vez para toda la app:
    // Android obliga a dibujar de borde a borde desde targetSdk 35 y sin esto el
    // titulo sale cortado por arriba y la barra de abajo se mete debajo de la
    // barra del telefono. Jose, 30 de diciembre: "la barra inferior esta mal
    // acomodada", y en la captura se veian solo 20 dp de los 60.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            when {
                estado.ventana == Ventana.OPCIONES ->
                    PantallaOpciones(
                        estado, onElegirAfinacion, onElegirTimbre,
                        onCambiarPrecision, onCambiarEscucha, onCambiarSensibilidad,
                        onCambiarFuenteAudio, onCambiarModoTono, onAlternarModo,
                        onCambiarVarianteAviso, onAbrir, onIrA, onAlternarPantalla
                    )
                estado.pestana == Pestana.AUTOMATICO ->
                    PantallaAutomatico(
                        estado, onAlternarEscucha,
                        onAlternarAvisosSonido, onAlternarVozAuto, onCorregirAuto
                    )
                else ->
                    PantallaSonidos(
                        estado, onElegirCuerda, onAlternarEscucha, onAlternarTono,
                        onAlternarVoz
                    )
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
    onAlternarTono: () -> Unit,
    onAlternarVoz: () -> Unit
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

        // Sin region viva: se probo y no anuncia. Jose, 29 de diciembre, con
        // TalkBack: "tampoco anuncia el estado". La documentacion de Compose
        // dice que una region viva anuncia los cambios del nodo, pero hay
        // reportes de que no dispara (issuetracker.google.com/issues/225780131),
        // y en este telefono no lo hace. El estado lo dice la voz de la app, que
        // no depende del lector: el lector lo lee al pasar, y ya esta.
        Text(
            text = estado.mensaje,
            fontSize = 24.sp,
            modifier = Modifier.semantics { contentDescription = estado.mensaje }
        )
        // La aguja y su numero son una sola parada para el lector de pantalla:
        // lo que la aguja dibuja (el lado, el centro) y el numero, en una frase.
        // Antes no se leia nada de aqui, porque el indicador esta dibujado y se
        // marcaba como decorado a proposito. Jose lo pregunto el 29 de
        // diciembre. Una parada y una frase: ni dos veces lo mismo ni un toque
        // de mas.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = Rotulos.indicador(estado.aviso, estado.cents, estado.detalle)
                }
        ) {
            IndicadorAfinacion(
                cents = estado.cents,
                aviso = estado.aviso,
                bandaEntra = Musica.bandaEntra(Musica.frecuencia(cuerda.midi)),
                objetivo = cuerda.nota + " · " +
                    SeisCuerdas.hz(Musica.objetivo(cuerda.midi, estado.escucha))
            )
            if (estado.detalle.isNotEmpty()) {
                // El numero grande y la frecuencia debajo. Antes era un
                // renglon de 18 sp con las dos cosas, y la mitad de abajo de la
                // pantalla se quedaba vacia. Jose, 30 de diciembre: "el espacio
                // vacio" es lo que mas le molesta. Su texto ya va en la frase de
                // arriba, asi que aqui no se lee dos veces.
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clearAndSetSemantics { }
                ) {
                    Text(
                        text = Rotulos.centsGrande(estado.aviso, estado.cents),
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (estado.aviso == Aviso.AFINADA) Color(0xFF00A03E)
                        else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = Rotulos.soloHz(estado.detalle),
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
            }
        }
        if (estado.error.isNotEmpty()) {
            // Lo que importa del error ya lo dice la voz al aparecer; aqui
            // queda el detalle tecnico, que se lee al pasar. Sin region viva por
            // lo mismo que el mensaje.
            Text(
                text = estado.error,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.error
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
        // De izquierda a derecha, tres por fila: con seis cuerdas son dos filas
        // en vez de seis botones seguidos, y la pantalla se recorre en la mitad.
        // Jose, 29 de diciembre: lo vio en otro afinador y lo quiere asi.
        //
        // El boton muestra "1 Mi 2", que es lo que cabe. La palabra "Cuerda" y
        // el estado los dice el lector en la descripcion, asi que cada boton se
        // sigue oyendo una sola vez y en orden, del 1 al 6. Con letra grande del
        // sistema el texto de dentro se encoge hasta caber (RotuloQueCabe) y el
        // nombre no se corta.
        //
        // La elegida va rellena y las otras solo con borde, como en la barra de
        // abajo: se ve cual esta puesta sin gastar el sitio en "(elegida)".
        for (fila in Rotulos.filas(estado.afinacion.cuerdas.size)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (indice in fila) {
                    val c = estado.afinacion.cuerdas[indice]
                    val elegida = indice == estado.indiceCuerda
                    val sonando = elegida && estado.tonando
                    // El boton dice en cual de los dos estados esta: tono sonando
                    // o escuchando. Asi se sabe que hace el proximo toque sin
                    // adivinar. Se oye, no se ve: en el boton no cabe.
                    val sufijo = when {
                        sonando -> ", tono sonando"
                        elegida && estado.escuchando -> ", escuchando"
                        elegida -> ", elegida"
                        else -> ""
                    }
                    val modificador = Modifier
                        .weight(1f)
                        .height(64.dp)
                        .semantics { contentDescription = Rotulos.descripcion(c, sufijo) }
                    if (elegida) {
                        Button(
                            onClick = { onElegirCuerda(indice) },
                            modifier = modificador,
                            contentPadding = RellenoDeBarra
                        ) { RotuloQueCabe(Rotulos.corta(c), desde = 20f) }
                    } else {
                        OutlinedButton(
                            onClick = { onElegirCuerda(indice) },
                            modifier = modificador,
                            contentPadding = RellenoDeBarra
                        ) { RotuloQueCabe(Rotulos.corta(c), desde = 20f) }
                    }
                }
                // Si la fila queda corta (cuatro o cinco cuerdas), los huecos que
                // faltan se rellenan: asi los botones miden lo mismo en las dos
                // filas y no bailan al pasar de una a otra.
                repeat(Rotulos.POR_FILA - fila.size) { Spacer(Modifier.weight(1f)) }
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

        // La casilla de voz de esta pestaña vive aqui, con lo suyo, y no
        // escondida en Mas opciones: Jose, 29 de diciembre, "por que la casilla
        // de voz de Sonidos no esta en la pestaña Sonidos como la de
        // Automatico". Antes estaban las dos en sitios distintos y no habia
        // forma de saber cual mandaba en cada pestaña.
        //
        // El lector la dice una sola vez y con su valor: la fila entera es el
        // interruptor, y lo de dentro queda mudo para el lector, que si no
        // repetiria la frase dos veces (el interruptor y su texto).
        // En la misma tarjeta que las casillas del automatico, para que las dos
        // pestañas se vean igual: antes esta flotaba suelta.
        Card {
            Column(modifier = Modifier.padding(12.dp)) {
                Casilla(
                    texto = "Avisos por voz en sonidos",
                    valor = estado.voz,
                    encendido = "encendidos",
                    apagado = "apagados",
                    alTocar = onAlternarVoz
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PantallaOpciones(
    estado: EstadoUi,
    onElegirAfinacion: (Afinacion) -> Unit,
    onElegirTimbre: (Timbre) -> Unit,
    onCambiarPrecision: () -> Unit,
    onCambiarEscucha: () -> Unit,
    onCambiarSensibilidad: () -> Unit,
    onCambiarFuenteAudio: () -> Unit,
    onCambiarModoTono: () -> Unit,
    onAlternarModo: () -> Unit,
    onCambiarVarianteAviso: () -> Unit,
    onAbrir: (Dialogo) -> Unit,
    onIrA: (Ventana) -> Unit,
    onAlternarPantalla: () -> Unit
) {
    val cuerda = estado.afinacion.cuerdas.getOrNull(estado.indiceCuerda) ?: estado.afinacion.cuerdas[0]
    val f0 = Musica.frecuencia(cuerda.midi)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
        // Dos niveles con nombre, no un numero de 1 a 10: el valor va en la
        // etiqueta y un toque cambia al otro, como el aviso o la sensibilidad.
        // Jose lo pidio asi el 29 de diciembre, como el afinador de codigo
        // abierto que usa: "lo ponemos asi para elegir y listo".
        val siguientePrecision = estado.precision.siguiente()
        Button(
            onClick = { onCambiarPrecision() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = "Precisión: " + estado.precision.nombre +
                        ", " + estado.precision.cents + " cents" +
                        ". Toca para cambiar a " + siguientePrecision.nombre
                }
        ) {
            Text(
                "Precisión: " + estado.precision.nombre + " (" + estado.precision.cents + " cents)",
                fontSize = 20.sp
            )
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
            "Al afinar",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        // Lo que solo vale mientras se afina va aqui, con las demas casillas, y
        // no en la pestaña: la pestaña se queda con lo de todos los dias.
        // Jose, 29 de diciembre.
        Casilla(
            texto = "Mantener la pantalla encendida",
            valor = estado.mantenerPantalla,
            encendido = "encendida",
            apagado = "apagada",
            alTocar = onAlternarPantalla
        )

        Text(
            "Sonidos y avisos",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        // El aviso del modo automatico, en una linea con el valor dentro de la
        // etiqueta: un toque pasa de notas a pitido y de pitido a estrobo, y
        // luego vuelve a notas, igual que Sensibilidad o Fuente de audio. Es un
        // boton, asi el lector de pantalla dice "boton" y no hay que adivinar
        // que se puede tocar.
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
    // Reparto exacto, sin pesos a ojo. Con 384 dp de ancho:
    //   12 de margen + 115 + 115 (las dos pestañas iguales) + 18 (separador)
    //   + 112 ("Mas opciones") + 12 de margen = 384.
    // Antes las tres cajas median 0,8 / 1,1 / 1,3 y Jose lo noto: "los botones
    // cargados hacia la izquierda, como si quedara un espacio a la derecha".
    // Con las pestañas a peso 1 y las opciones a ancho fijo, el reparto es el
    // mismo en cualquier telefono, y cuando llegue la pestaña cromatica las tres
    // se reparten solas.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (p in Pestana.values()) {
            val elegida = estado.pestana == p
            val nombre = if (p == Pestana.SONIDOS) "Sonidos" else "Automático"
            val modificador = Modifier
                .weight(1f)
                .height(68.dp)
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
        // Un separador de 1 dp con 17 de aire: dice que lo de la derecha no es
        // otra pestaña, es otra cosa.
        Spacer(Modifier.width(17.dp))
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(40.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        OutlinedButton(
            onClick = { onIrA(Ventana.OPCIONES) },
            modifier = Modifier
                .width(112.dp)
                .height(68.dp)
                .semantics { contentDescription = "Más opciones" },
            contentPadding = RellenoDeBarra
        ) { RotuloQueCabe("Más opciones") }
    }
}

private val RellenoDeBarra = PaddingValues(horizontal = 4.dp, vertical = 0.dp)

/**
 * Una casilla con su nombre, que el lector dice una sola vez y con su valor.
 *
 * La fila entera es el interruptor y lo de dentro queda mudo para el lector:
 * si no, se oye dos veces, una por el interruptor y otra por el texto de al
 * lado. El nombre va con "encendido" o "apagado" en la misma frase para no
 * tener que tocar la casilla para saber como esta.
 */
@Composable
private fun Casilla(
    texto: String,
    valor: Boolean,
    encendido: String,
    apagado: String,
    alTocar: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(role = Role.Switch) { alTocar() }
            .semantics {
                contentDescription = texto + ", " + if (valor) encendido else apagado
            }
    ) {
        Switch(
            checked = valor,
            onCheckedChange = null,
            modifier = Modifier.clearAndSetSemantics { }
        )
        Text(
            "  " + texto,
            fontSize = 18.sp,
            modifier = Modifier.clearAndSetSemantics { }
        )
    }
}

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
private fun RotuloQueCabe(texto: String, desde: Float = 18f, hasta: Float = 9f) {
    val medidor = rememberTextMeasurer()
    val densidad = LocalDensity.current
    BoxWithConstraints {
        val disponible = maxWidth
        val tamano = remember(texto, disponible, densidad.fontScale, densidad.density, desde, hasta) {
            val tope = with(densidad) { (disponible - 6.dp).toPx() }
            var puntos = desde
            while (puntos > hasta) {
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
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        // Sin region viva, por lo mismo que en la pestana de sonidos: no
        // anuncia, y el estado lo dice la voz de la app.
        Text(
            text = estado.mensaje,
            fontSize = 24.sp,
            modifier = Modifier.semantics { contentDescription = estado.mensaje }
        )
        // Igual que en la pestana de sonidos: el estrobo dibujado y su numero,
        // en una sola parada y una sola frase.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription = Rotulos.indicador(estado.aviso, estado.cents, estado.detalle)
                }
        ) {
            Estrobo(
                cents = estado.cents,
                hayLectura = estado.aviso == Aviso.BAJA || estado.aviso == Aviso.ALTA ||
                    estado.aviso == Aviso.AFINADA || estado.aviso == Aviso.NINGUNO,
                afinada = estado.aviso == Aviso.AFINADA
            )
            if (estado.detalle.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clearAndSetSemantics { }
                ) {
                    Text(
                        text = Rotulos.centsGrande(estado.aviso, estado.cents),
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (estado.aviso == Aviso.AFINADA) Color(0xFF00A03E)
                        else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = Rotulos.soloHz(estado.detalle),
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
            }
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
            // Lo mismo que en la pestana de sonidos: de izquierda a derecha y
            // tres por fila, para que las dos pantallas se manejen igual.
            for (fila in Rotulos.filas(estado.afinacion.cuerdas.size)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (indice in fila) {
                        val c = estado.afinacion.cuerdas[indice]
                        val marcada = indice == estado.cuerdaAuto
                        val modificador = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .semantics {
                                contentDescription = Rotulos.descripcionAuto(c, marcada)
                            }
                        if (marcada) {
                            Button(
                                onClick = { onCorregirAuto(indice) },
                                modifier = modificador,
                                contentPadding = RellenoDeBarra
                            ) { RotuloQueCabe(Rotulos.corta(c), desde = 18f) }
                        } else {
                            OutlinedButton(
                                onClick = { onCorregirAuto(indice) },
                                modifier = modificador,
                                contentPadding = RellenoDeBarra
                            ) { RotuloQueCabe(Rotulos.corta(c), desde = 18f) }
                        }
                    }
                    repeat(Rotulos.POR_FILA - fila.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Dos casillas independientes: con las dos marcadas hay sonido
                // y voz a la vez. Cada una dice en su etiqueta si esta marcada.
                //
                // Los chasquidos del estrobo se fueron el 29 de diciembre: Jose,
                // "el sonido del estroboscopico no aporta nada y hasta calla los
                // sonidos de referencia, asi que hay que quitarlo". El estrobo
                // que se ve se queda: no es lo mismo.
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
                            contentDescription = "Avisos por voz en automatico, " +
                                if (estado.vozAuto) "marcada" else "desmarcada"
                        }
                    )
                    Text("  Avisos por voz en automático", fontSize = 18.sp)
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

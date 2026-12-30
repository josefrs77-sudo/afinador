package com.joseflores.afinador

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.tanh

/**
 * Estrobo: dos bandas de franjas que se arrastran cuando la nota esta fuera y
 * se quedan quietas cuando esta afinada. Es la version en pantalla del disco
 * estroboscopico de un afinador de verdad.
 *
 * Dos decisiones que lo hacen legible:
 * - El arrastre nunca pasa de media franja por cuadro. Pasado ese punto el
 *   patron parece girar al reves (el efecto de la rueda del carro en el cine),
 *   y un afinador que miente en el sentido es peor que uno que no se mueve.
 * - Hay dos bandas: la de arriba se mueve cuatro veces mas rapido y sirve para
 *   el ajuste fino; la de abajo, lenta, se lee cuando el error es grande. Con
 *   una sola banda no se puede tener las dos cosas a la vez.
 *
 * Cuando la lectura es dudosa (sin nota, o inestable) las bandas se quedan
 * quietas y en gris: quietas por duda no es lo mismo que quietas por afinada, y
 * el color lo dice.
 */
@Composable
fun Estrobo(
    cents: Double,
    hayLectura: Boolean,
    afinada: Boolean,
    modifier: Modifier = Modifier
) {
    var faseGruesa by remember { mutableFloatStateOf(0f) }
    var faseFina by remember { mutableFloatStateOf(0f) }
    val centsActual by rememberUpdatedState(cents)
    val lecturaActual by rememberUpdatedState(hayLectura)

    LaunchedEffect(Unit) {
        var anterior = 0L
        while (true) {
            withFrameNanos { ahora ->
                val dt = if (anterior == 0L) 0f else ((ahora - anterior).toDouble() / 1_000_000_000.0).toFloat()
                anterior = ahora
                if (lecturaActual && dt > 0f) {
                    val paso = 0.5f * tanh((centsActual / 20.0).toFloat())
                    faseGruesa = (faseGruesa + paso * dt * 60f).mod(1f)
                    val pasoFino = (paso * 4f).coerceIn(-0.5f, 0.5f)
                    faseFina = (faseFina + pasoFino * dt * 60f).mod(1f)
                }
            }
        }
    }

    val fondo = Color(0xFF101014)
    // Gris de 4 a 1 sobre el fondo, no de 2,3 a 1: las franjas son el elemento
    // principal de la pantalla y con el gris de antes casi no se veian.
    val franja = when {
        !hayLectura -> Color(0xFF6E6E7C)
        afinada -> Color(0xFF00E676)
        else -> Color(0xFFFFD600)
    }

    // El lienzo se recorta a su caja: las franjas empiezan media franja a la
    // izquierda y el bucle llega una franja mas alla del ancho, asi que sin
    // recorte se salian 15 dp por el margen izquierdo hasta el borde de la
    // pantalla. Jose lo vio en la captura del 30 de diciembre. Y el alto es el
    // mismo que el del indicador de la otra pestaña: dos cajas iguales para lo
    // mismo.
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(6.dp))
            .clearAndSetSemantics { }
    ) {
        drawRoundRect(color = fondo, cornerRadius = CornerRadius(16f, 16f))
        val ancho: Float = size.width
        val alto: Float = size.height
        val franjas = 10
        val anchoFranja: Float = ancho / franjas.toFloat()
        fun banda(y: Float, altoBanda: Float, fase: Float) {
            var x: Float = -(anchoFranja * 0.5f) + fase * anchoFranja
            val limite: Float = ancho + anchoFranja
            while (x < limite) {
                drawRect(
                    color = franja,
                    topLeft = Offset(x, y),
                    size = Size(anchoFranja * 0.5f, altoBanda)
                )
                x += anchoFranja
            }
        }
        banda(alto * 0.18f, alto * 0.26f, faseFina)
        banda(alto * 0.56f, alto * 0.26f, faseGruesa)
    }
}

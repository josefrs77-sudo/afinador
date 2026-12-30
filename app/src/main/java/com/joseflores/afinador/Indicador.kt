package com.joseflores.afinador

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Indicador visual del afinador: aguja sobre una escala de cents.
 *
 * Decisiones, para que se lea de un vistazo y no dependa del color:
 * - La zona afinada esta marcada como banda verde en el centro, y la aguja
 *   ademas cambia de color y de lado. Quien no distingue verde de amarillo ve
 *   igual si la aguja esta a la izquierda, a la derecha o en el medio.
 * - Debajo va el numero de cents en grande: el dato exacto, sin depender de
 *   estimar a ojo cuanto le falta.
 * - Los colores son fijos y de contraste alto sobre fondo casi negro, no los del
 *   tema: en el sol o con el telefono bajo, un gris claro sobre blanco no se ve.
 * - Para el lector de pantalla el indicador no existe (clearAndSetSemantics):
 *   el estado ya se anuncia con el texto que cambia, y leer las dos cosas seria
 *   decir lo mismo dos veces.
 */
@Composable
fun IndicadorAfinacion(
    cents: Double,
    aviso: Aviso,
    bandaEntra: Double,
    /** Lo que la app espera cuando todavia no hay lectura: "Mi 2 · 82.4 Hz". */
    objetivo: String = "",
    modifier: Modifier = Modifier
) {
    val fondo = Color(0xFF101014)
    val escala = Color(0xFFE8E8EC)
    val verde = Color(0xFF00E676)
    val amarillo = Color(0xFFFFD600)
    val tenue = Color(0xFF6E6E7C)

    val hayLectura = aviso == Aviso.BAJA || aviso == Aviso.ALTA || aviso == Aviso.AFINADA ||
        aviso == Aviso.NINGUNO
    val afinada = aviso == Aviso.AFINADA
    val colorAguja = if (afinada) verde else amarillo
    val limite = 50.0
    val dentro = cents.coerceIn(-limite, limite)
    // Sin lectura no se deja un guion suelto: se dice que espera la app. Un
    // guion a 30 sp se lee como una rayita y la caja parece rota; Jose lo vio
    // asi en la captura del 30 de diciembre.
    val vacio = aviso == Aviso.SILENCIO || aviso == Aviso.INESTABLE
    val texto = when {
        vacio -> if (objetivo.isEmpty()) "-" else objetivo
        afinada -> "0"
        else -> (cents.roundToInt()).toString()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(6.dp))
            .clearAndSetSemantics { }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val ancho = size.width
            val alto = size.height
            drawRoundRect(color = fondo, cornerRadius = CornerRadius(18f, 18f))
            val margen = ancho * 0.06f
            val centro = ancho / 2f
            val util = centro - margen
            fun x(c: Double): Float = centro + (c / limite).toFloat() * util

            // Banda afinada.
            drawRect(
                color = verde.copy(alpha = if (afinada) 0.55f else 0.28f),
                topLeft = Offset(x(-bandaEntra), alto * 0.10f),
                size = Size(x(bandaEntra) - x(-bandaEntra), alto * 0.62f)
            )
            // Marcas cada 25 cents y el cero.
            for (marca in listOf(-50.0, -25.0, 0.0, 25.0, 50.0)) {
                val mx = x(marca)
                val altoMarca = if (marca == 0.0) alto * 0.34f else alto * 0.22f
                drawLine(
                    color = if (marca == 0.0) escala else tenue,
                    start = Offset(mx, alto * 0.72f - altoMarca),
                    end = Offset(mx, alto * 0.72f),
                    strokeWidth = if (marca == 0.0) 4f else 2f
                )
            }
            // Linea base de la escala.
            drawLine(
                color = tenue,
                start = Offset(margen, alto * 0.72f),
                end = Offset(ancho - margen, alto * 0.72f),
                strokeWidth = 3f
            )
            if (hayLectura) {
                val ax = x(dentro)
                drawLine(
                    color = colorAguja,
                    start = Offset(ax, alto * 0.12f),
                    end = Offset(ax, alto * 0.86f),
                    strokeWidth = if (afinada) 10f else 7f
                )
                drawCircle(color = colorAguja, radius = 12f, center = Offset(ax, alto * 0.12f))
            }
        }
        Text(
            text = texto,
            fontSize = if (vacio) 22.sp else 30.sp,
            fontWeight = FontWeight.Bold,
            color = if (afinada) Color(0xFF00E676) else if (vacio) Color(0xFFB8B8C4) else Color(0xFFFFFFFF),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp)
        )
    }
}

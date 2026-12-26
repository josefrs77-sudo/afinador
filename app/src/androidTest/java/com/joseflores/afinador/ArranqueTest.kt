package com.joseflores.afinador

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Prueba de arranque en un telefono (emulador). No comprueba el sonido: eso
 * necesita oido y un microfono de verdad. Comprueba lo que si se puede
 * comprobar sin nadie delante: que la app abre sin caerse, que los controles
 * estan y que se navega entre la pantalla principal y las opciones.
 */
@RunWith(AndroidJUnit4::class)
class ArranqueTest {

    @get:Rule(order = 0)
    val permiso: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule(order = 1)
    val regla = createAndroidComposeRule<MainActivity>()

    @Test
    fun abreYEstanLosControles() {
        regla.onNodeWithContentDescription("Escuchar el micrófono").assertIsDisplayed()
        regla.onNodeWithText("Afinador").assertExists()
        regla.onNodeWithContentDescription("Cuerda 6, Mi 2, elegida").assertExists()
        regla.onNodeWithContentDescription("Más opciones").assertExists()
    }

    @Test
    fun tocarUnaCuerdaLaPoneASonar() {
        regla.onNodeWithContentDescription("Cuerda 5, La 2").performClick()
        regla.onNodeWithContentDescription("Cuerda 5, La 2, tono sonando").assertExists()
        regla.onNodeWithContentDescription("Parar el tono").assertExists()
        regla.onNodeWithContentDescription("Cuerda 5, La 2, tono sonando").performClick()
        regla.onNodeWithContentDescription("Cuerda 5, La 2, elegida").assertExists()
    }

    @Test
    fun lasOpcionesSeAbrenYSePuedeCambiarDeInstrumento() {
        regla.onNodeWithContentDescription("Más opciones").performClick()
        regla.onNodeWithText("Instrumento y afinación").assertExists()
        regla.onNodeWithContentDescription("Afinación Bajo de 4").performClick()
        regla.onNodeWithContentDescription("Volver al afinador").performClick()
        regla.onNodeWithContentDescription("Cuerda 4, Mi 1, elegida").assertExists()
    }

    @Test
    fun elDiagnosticoSeAbre() {
        regla.onNodeWithContentDescription("Más opciones").performClick()
        regla.onNodeWithContentDescription("Diagnóstico, con botón para copiar").performClick()
        regla.onNodeWithText("Diagnóstico").assertExists()
        regla.onNodeWithContentDescription("Copiar el diagnóstico").assertExists()
    }
}

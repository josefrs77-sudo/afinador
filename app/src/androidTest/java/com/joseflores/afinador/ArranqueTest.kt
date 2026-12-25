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
 * estan y que se puede tocar el diagnostico.
 */
@RunWith(AndroidJUnit4::class)
class ArranqueTest {

    @get:Rule(order = 0)
    val permiso: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule(order = 1)
    val regla = createAndroidComposeRule<MainActivity>()

    @Test
    fun abreYEstanLosControles() {
        regla.onNodeWithContentDescription("Escuchar el microfono").assertIsDisplayed()
        regla.onNodeWithText("Afinador").assertExists()
        regla.onNodeWithText("Guitarra  (elegida)").assertExists()
        regla.onNodeWithContentDescription("Cuerda 6, Mi 2, elegida").assertExists()
        regla.onNodeWithContentDescription("Oir el tono de Mi 2").assertExists()
    }

    @Test
    fun elDiagnosticoSeAbre() {
        regla.onNodeWithContentDescription("Diagnostico, con boton para copiar").performClick()
        regla.onNodeWithText("Diagnostico").assertExists()
        regla.onNodeWithContentDescription("Copiar el diagnostico").assertExists()
    }

    @Test
    fun sePuedeCambiarDeInstrumentoYCuerda() {
        regla.onNodeWithContentDescription("Afinacion Bajo de 4").performClick()
        regla.onNodeWithContentDescription("Cuerda 4, Mi 1, elegida").assertExists()
        regla.onNodeWithContentDescription("Cuerda 3, La 1").performClick()
        regla.onNodeWithContentDescription("Cuerda 3, La 1, elegida").assertExists()
    }
}

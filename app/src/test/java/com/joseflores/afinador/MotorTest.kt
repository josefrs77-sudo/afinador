package com.joseflores.afinador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pruebas del motor con senales inventadas, sin telefono. Cada caso arma una
 * senal que se parece a una cuerda (o a lo que hay en una habitacion cuando no
 * suena nada) y comprueba que el motor diga lo que tiene que decir.
 *
 * Los generadores imitan cosas concretas: armonicos exactos de f0 con el
 * decaimiento de una cuerda pulsada, ruido en el ataque, ruido de fondo y el
 * zumbido de la instalacion electrica, que en Mexico es de 60 Hz.
 */
class MotorTest {

    private val fs = 48000

    private fun seno(f: Double, n: Int, amp: Double = 0.3): FloatArray =
        FloatArray(n) { (amp * sin(2.0 * PI * f * it / fs)).toFloat() }

    private fun armonicos(f: Double, n: Int, ganancias: DoubleArray, amp: Double = 0.25): FloatArray {
        val out = FloatArray(n)
        for (i in 0 until n) {
            var s = 0.0
            for (h in ganancias.indices) {
                val fh = f * (h + 1)
                if (fh < fs * 0.45) s += ganancias[h] * sin(2.0 * PI * fh * i / fs)
            }
            out[i] = (s * amp).toFloat()
        }
        return out
    }

    /** Cuerda pulsada: armonicos de f0, ataque con ruido y decaimiento por armonico. */
    private fun pulsada(f: Double, n: Int, semilla: Int = 5): FloatArray {
        val rnd = java.util.Random(semilla.toLong())
        val out = DoubleArray(n)
        val cuantos = min(24, (9000.0 / f).toInt())
        for (h in 1..cuantos) {
            val amp = 1.0 / h.toDouble().pow(1.25)
            val decaimiento = 0.7 + h * 0.8
            val fase = rnd.nextDouble() * 2 * PI
            for (i in 0 until n) {
                val t = i.toDouble() / fs
                out[i] += amp * exp(-decaimiento * t) * sin(2.0 * PI * h * f * t + fase)
            }
        }
        val ataque = (0.012 * fs).toInt()
        for (i in 0 until ataque) {
            val w = 1.0 - i.toDouble() / ataque
            out[i] += (rnd.nextDouble() * 2 - 1) * 0.5 * w
        }
        var maximo = 0.0
        for (v in out) if (abs(v) > maximo) maximo = abs(v)
        val g = 0.4 / maximo
        return FloatArray(n) { (out[it] * g).toFloat() }
    }

    private fun ruido(n: Int, amp: Double, semilla: Int = 3): FloatArray {
        val rnd = java.util.Random(semilla.toLong())
        return FloatArray(n) { ((rnd.nextDouble() * 2 - 1) * amp).toFloat() }
    }

    private fun sumar(a: FloatArray, b: FloatArray): FloatArray = FloatArray(a.size) { a[it] + b[it] }

    /**
     * Largo de una senal de prueba. Tiene que alcanzar para llenar la ventana,
     * tirar el ataque del pulso y volver a llenarla: la primera lectura sale
     * despues de eso, no antes.
     */
    /**
     * Largo de la senal de prueba: 900 ms, que da para el ataque y para que la
     * estabilidad se asiente sin depender del tamano de la ventana. Antes se
     * calculaba con la ventana, y al acortarla la senal se quedaba sin cola
     * para llegar a "afinada".
     */
    private fun largo(objetivo: Double): Int = (0.9 * fs).toInt()

    /** Alimenta saltos como en la app y devuelve la ultima lectura. */
    private fun medir(senal: FloatArray, objetivo: Double): Analisis {
        val d = Detector(fs, 1)
        val ventana = Musica.ventana(objetivo, fs)
        val salto = Musica.salto(ventana)
        var inicio = 0
        var ultimo = d.analizar(FloatArray(salto), objetivo)
        while (inicio + salto <= senal.size) {
            val hop = FloatArray(salto)
            System.arraycopy(senal, inicio, hop, 0, salto)
            ultimo = d.analizar(hop, objetivo)
            inicio += salto
        }
        return ultimo
    }

    private fun comprobar(nombre: String, senal: FloatArray, objetivo: Double, esperado: EstadoLectura, tolerancia: Double = 5.0) {
        val a = medir(senal, objetivo)
        assertEquals("$nombre: estado", esperado, a.estado)
        if (esperado == EstadoLectura.CERCA) {
            val cents = Musica.cents(a.f0, objetivo)
            assertTrue("$nombre: se fue a " + cents + " cents", abs(cents) <= tolerancia)
        }
    }

    @Test
    fun cuerdasDeGuitarraAfinadas() {
        for (midi in listOf(40, 45, 50, 55, 59, 64)) {
            val f = Musica.frecuencia(midi)
            comprobar("guitarra midi " + midi, pulsada(f, largo(f)), f, EstadoLectura.CERCA)
        }
    }

    @Test
    fun cuerdasDeBajoAfinadas() {
        // E1 (41 Hz) es la cuerda mas grave de un bajo de 4.
        for (midi in listOf(28, 33, 38, 43)) {
            val f = Musica.frecuencia(midi)
            comprobar("bajo midi " + midi, pulsada(f, largo(f)), f, EstadoLectura.CERCA)
        }
    }

    @Test
    fun diceBajaYAlta() {
        val a2 = Musica.frecuencia(45)
        comprobar("A2 12 cents baja", seno(a2 * 2.0.pow(-12.0 / 1200.0), largo(a2)), a2, EstadoLectura.BAJA)
        comprobar("A2 12 cents alta", seno(a2 * 2.0.pow(12.0 / 1200.0), largo(a2)), a2, EstadoLectura.ALTA)
    }

    @Test
    fun laOctavaSeCorrigeEnVezDeAnunciarse() {
        // Una lectura una octava arriba o abajo es la misma cuerda: se pliega a
        // la octava del objetivo y se sigue afinando, en vez de anunciar el
        // error y dejar de dar los cents. Es la correccion que describe
        // TuneLit: se prueban el medio y el doble periodo.
        val a2 = Musica.frecuencia(45)
        // El plegado, en la cuenta: la misma nota una octava arriba o abajo.
        assertEquals(110.0, Octava.contraObjetivo(220.0, 110.0), 0.01)
        assertEquals(110.0, Octava.contraObjetivo(55.0, 110.0), 0.01)
        // Y una lectura que no es la misma nota no se toca.
        assertEquals(82.41, Octava.contraObjetivo(82.41, 110.0), 0.01)
        // Con el motor: una lectura una octava arriba se pliega y sigue afinada.
        comprobar("una octava arriba", seno(a2 * 2, largo(a2)), a2, EstadoLectura.CERCA)
        // Y una lectura lejana de verdad no se disimula: sigue diciendo que
        // esta muy baja.
        comprobar("una cuarta abajo", seno(a2 * 0.75, largo(a2)), a2, EstadoLectura.BAJA)
    }

    @Test
    fun elArmonicoFuerteNoManda() {
        val a2 = Musica.frecuencia(45)
        // El segundo armonico mas fuerte que la fundamental: el caso que hace
        // que un afinador se vaya a la octava o al quinto.
        comprobar("A2 con el 2do armonico fuerte", armonicos(a2, largo(a2), doubleArrayOf(0.5, 1.0, 0.3, 0.2)), a2, EstadoLectura.CERCA)
        // Fundamental casi tapada por el tercer armonico.
        val e2 = Musica.frecuencia(40)
        comprobar("E2 con el 3er armonico fuerte", armonicos(e2, largo(e2), doubleArrayOf(0.4, 0.5, 1.0, 0.4, 0.3)), e2, EstadoLectura.CERCA)
    }

    @Test
    fun aguantaRuidoYZumbido() {
        val a2 = Musica.frecuencia(45)
        val conRuido = sumar(armonicos(a2, largo(a2), DoubleArray(6) { 1.0 / (it + 1) }), ruido(largo(a2), 0.02))
        comprobar("A2 con ruido de fondo", conRuido, a2, EstadoLectura.CERCA)
        // A1 de bajo son 55 Hz y el zumbido de la red en Mexico son 60: estan a
        // 147 cents uno del otro, y el zumbido se cuela en el microfono.
        val a1 = Musica.frecuencia(33)
        val conZumbido = sumar(seno(a1, largo(a1)), seno(60.0, largo(a1), 0.02))
        comprobar("A1 con zumbido de 60 Hz", conZumbido, a1, EstadoLectura.CERCA)
    }

    @Test
    fun elSilencioNoEsUnaNota() {
        val a2 = Musica.frecuencia(45)
        assertEquals(EstadoLectura.SILENCIO, medir(FloatArray(largo(a2)), a2).estado)
        assertEquals(EstadoLectura.SILENCIO, medir(seno(60.0, largo(a2), 0.25), a2).estado)
        assertEquals(EstadoLectura.SILENCIO, medir(ruido(largo(a2), 0.2), a2).estado)
    }

    @Test
    fun laHisteresisNoParpadea() {
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        val afinada = Analisis(EstadoLectura.CERCA, a2, 1.0, 1.0, 0.0, a2, a2, a2, 0.2, 0.2, "ok", 8192, fs)
        val apenas = Analisis(EstadoLectura.CERCA, a2, 2.5, 1.0, 0.0, a2, a2, a2, 0.2, 0.2, "ok", 8192, fs)
        val fuera = Analisis(EstadoLectura.BAJA, a2, -9.0, 1.0, 0.0, a2, a2, a2, 0.2, 0.2, "ok", 8192, fs)
        var t = 0L
        repeat(5) { t += 120; e.actualizar(afinada, t) }
        assertEquals(Aviso.AFINADA, e.actualizar(afinada, t + 120))
        // Dentro de la banda de salida sigue diciendo afinada, aunque ya no este en la de entrada.
        assertEquals(Aviso.AFINADA, e.actualizar(apenas, t + 240))
        // Una lectura sola no mueve nada: manda la mediana de las ultimas nueve.
        assertEquals(Aviso.AFINADA, e.actualizar(fuera, t + 360))
        e.actualizar(fuera, t + 480)
        e.actualizar(fuera, t + 600)
        // La mediana de nueve y la EMA de encima: el estado cambia cuando la
        // EMA se va de la banda de salida, no antes. Se cuenta en vez de
        // fijarlo, para que el numero no se desincronice con las constantes.
        var tFuera = t + 720L
        var avisoFuera = Aviso.AFINADA
        var cuadros = 0
        while (avisoFuera != Aviso.BAJA && cuadros < 30) {
            cuadros++
            tFuera += 120L
            avisoFuera = e.actualizar(fuera, tFuera)
        }
        assertEquals("la cuerda que se va acaba diciendo baja", Aviso.BAJA, avisoFuera)
        assertTrue("y no tarda una eternidad: " + cuadros + " cuadros", cuadros <= 12)
    }

    @Test
    fun elTonoSostenidoSuenaSinCortes() {
        val f = Musica.frecuencia(45)
        val g = GeneradorTono(fs, f, Timbre.ORGANO)
        val bloque = FloatArray(4800)
        var pico = 0.0
        var saltos = 0
        var anterior = 0.0
        repeat(6) {
            g.siguiente(bloque, 0, bloque.size)
            for (v in bloque) {
                if (abs(v) > pico) pico = abs(v).toDouble()
                if (abs(v - anterior) > 0.5) saltos++
                anterior = v.toDouble()
            }
        }
        assertTrue("el tono no debe quedar mudo", pico > 0.05)
        assertTrue("el tono no debe tener saltos", saltos == 0)
    }

    @Test
    fun cadaTimbreTieneSuContenidoDeArmonicos() {
        val f = 220.0
        fun segundoArmonico(t: Timbre): Double {
            val g = GeneradorTono(fs, f, t)
            val bloque = FloatArray(8192)
            // Se salta el ataque para medir el tono ya establecido.
            val ataque = FloatArray(4096)
            g.siguiente(ataque, 0, ataque.size)
            g.siguiente(bloque, 0, bloque.size)
            val mag = Fft.magnitudes(DoubleArray(bloque.size) { bloque[it].toDouble() }, 8192)
            val bin = (2 * f * 8192 / fs).toInt()
            var maximo = 0.0
            for (m in mag) if (m > maximo) maximo = m
            return if (maximo > 0) mag[bin] / maximo else 0.0
        }
        // El seno es solo la fundamental: el segundo armonico tiene que ser casi nada.
        assertTrue("el seno no debe tener segundo armonico", segundoArmonico(Timbre.OSCILADOR_SENO) < 0.02)
        // El diente de sierra tiene todos los armonicos: el segundo cae como 1/2.
        assertTrue("el diente debe tener segundo armonico", segundoArmonico(Timbre.OSCILADOR_DIENTE) > 0.2)
        // La triangular solo tiene impares: el segundo armonico tambien tiene que faltar.
        assertTrue("la triangular no debe tener segundo armonico", segundoArmonico(Timbre.OSCILADOR_TRIANGULAR) < 0.02)
        // El organo lleva tres armonicos suaves: el segundo esta, pero flojo.
        val organo = segundoArmonico(Timbre.ORGANO)
        assertTrue("el organo debe tener algo de segundo armonico", organo > 0.05 && organo < 0.6)
    }

    @Test
    fun todosLosTimbresSuenanYSinSaltos() {
        for (t in Timbre.values()) {
            val g = GeneradorTono(fs, Musica.frecuencia(45), t)
            val bloque = FloatArray(4096)
            var pico = 0.0
            var saltos = 0
            var anterior = 0.0
            repeat(3) {
                g.siguiente(bloque, 0, bloque.size)
                for (v in bloque) {
                    if (abs(v) > pico) pico = abs(v).toDouble()
                    if (abs(v - anterior) > 0.5) saltos++
                    anterior = v.toDouble()
                }
            }
            assertTrue("el timbre " + t.name + " quedo mudo", pico > 0.05)
            assertTrue("el timbre " + t.name + " tiene saltos", saltos == 0)
        }
    }

    @Test
    fun losGravesSeCompensan() {
        // La norma ISO 226 dice que un Mi 2 necesita casi 14 dB mas que un Si 3
        // para sonar igual de fuerte. La app no aplica todo eso (el altavoz no
        // da para tanto), pero si tiene que subir mas cuanto mas grave.
        val mi2 = Compensacion.factor(Musica.frecuencia(40))
        val la2 = Compensacion.factor(Musica.frecuencia(45))
        val re3 = Compensacion.factor(Musica.frecuencia(50))
        val sol3 = Compensacion.factor(Musica.frecuencia(55))
        val si3 = Compensacion.factor(Musica.frecuencia(59))
        // Mi 2 y La 2 tocan el techo de 2x: el altavoz no da para mas. Lo que
        // importa es que ninguno quede por debajo del otro ni del resto.
        assertTrue("Mi 2 compensa tanto como La 2 o mas", mi2 >= la2)
        assertTrue("La 2 mas que Re 3", la2 > re3)
        assertTrue("Re 3 mas que Sol 3", re3 > sol3)
        // Sol 3 esta a +2.4 dB segun la norma: se toca poco, no se deja igual.
        assertTrue("Sol 3 se toca poco", sol3 >= 1.0 && sol3 < 1.4)
        assertTrue("Si 3 es la referencia", abs(si3 - 1.0) < 0.01)
        assertTrue("nada pasa de 2x, para no saturar", mi2 <= 2.0 && la2 <= 2.0)
        assertTrue("Mi 2 deberia pedir cerca de 14 dB", Compensacion.decibelios(Musica.frecuencia(40)) > 12.0)
    }

    @Test
    fun unTonoGraveSuenaMasFuerteQueUnoAgudo() {
        fun pico(midi: Int): Double {
            val g = GeneradorTono(fs, Musica.frecuencia(midi), Timbre.ORGANO)
            val bloque = FloatArray(8192)
            val ataque = FloatArray(4096)
            g.siguiente(ataque, 0, ataque.size)
            g.siguiente(bloque, 0, bloque.size)
            var p = 0.0
            for (v in bloque) if (abs(v) > p) p = abs(v).toDouble()
            return p
        }
        assertTrue("el Mi grave tiene que sonar mas fuerte que el Si medio", pico(40) > pico(59))
        assertTrue("y ninguno puede saturar", pico(40) <= 0.95)
    }

    @Test
    fun elModoAutomaticoReconoceLaCuerda() {
        val g = Afinaciones.guitarra
        // La 2 es la segunda cuerda de la guitarra.
        val la = Musica.cuerdaMasCercana(Musica.frecuencia(45), g)!!
        assertEquals(1, la.indice)
        assertTrue(la.segura)
        assertTrue(abs(la.cents) < 1.0)
        // Mi 4 es la primera.
        val mi4 = Musica.cuerdaMasCercana(Musica.frecuencia(64), g)!!
        assertEquals(5, mi4.indice)
        assertTrue(mi4.segura)
        // Una nota entre cuerdas no es de fiar y hay que decirlo.
        // 130 Hz cae entre La 2 y Re 3, lejos de las dos.
        val rara = Musica.cuerdaMasCercana(130.0, g)!!
        assertTrue("una nota entre cuerdas no puede darse por segura", !rara.segura)
        // Sin nota no hay coincidencia.
        assertTrue(Musica.cuerdaMasCercana(0.0, g) == null)
    }

    @Test
    fun laVozDiceCuantoFalta() {
        // La cadencia: cada 10 arriba, cada 5 en el medio, cada 1 al final.
        assertEquals(40, Voz.nivel(45.0))
        assertEquals(30, Voz.nivel(-32.0))
        assertEquals(20, Voz.nivel(25.0))
        assertEquals(15, Voz.nivel(18.0))
        assertEquals(10, Voz.nivel(11.0))
        assertEquals(5, Voz.nivel(7.0))
        assertEquals("con relajado, 4,6 cents esta dentro de la ventana", 0, Voz.nivel(4.6))
        try {
            Umbral.precision = Precision.ESTRICTO
            assertEquals(4, Voz.nivel(4.6))
        } finally {
            Umbral.precision = Precision.RELAJADO
        }
        assertEquals("dentro de la ventana no hay numero", 0, Voz.nivel(Umbral.AFINADA - 0.1))
        assertTrue(
            "justo fuera de la ventana ya hay numero",
            Voz.nivel(Umbral.AFINADA + 0.1) > 0
        )
        assertEquals("Cuarenta", Voz.palabra(40))
        assertEquals("Quince", Voz.palabra(15))
        assertEquals("Afinada", Voz.palabra(0))
        // Y bajando el error, los escalones van bajando, nunca al reves.
        var anterior = 1000
        var c = 60.0
        while (c > 0.0) {
            val n = Voz.nivel(c)
            assertTrue("el nivel no puede subir al acercarse: " + c + " -> " + n, n <= anterior)
            anterior = n
            c -= 0.25
        }
    }

    @Test
    fun elUmbralDeAfinadoEsUnaSolaConstante() {
        // Si manana se cambia a +-1, tiene que cambiar el estado, la histeresis
        // y la voz a la vez.
        for (midi in listOf(40, 45, 50, 55, 59, 64)) {
            val f = Musica.frecuencia(midi)
            assertEquals(Umbral.AFINADA, Musica.bandaEntra(f), 0.001)
            assertEquals(Umbral.SALIR, Musica.bandaSale(f), 0.001)
        }
        assertTrue("la salida tiene que ser mas ancha que la entrada", Umbral.SALIR > Umbral.AFINADA)
    }

    @Test
    fun laVozYElAvisoSalenDelMismoNumero() {
        // Jose, 28 de diciembre: el pitido decia afinada y la voz decia "baja
        // cinco", y al reves. La causa era que el pitido salia de la mediana de
        // cinco lecturas y la voz de la lectura de ahora. Ahora el numero de la
        // app es la mediana, y la voz sale de ahi: no pueden contradecirse.
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        var t = 0L
        repeat(4) {
            t += 120
            e.actualizar(lectura(6.0, a2), t)
        }
        // La quinta lectura es de +1: la mediana sigue en +6, la de ahora es +1.
        e.actualizar(lectura(1.0, a2), t + 120)
        assertEquals("manda la mediana", 6.0, e.ultimaMediana, 0.001)
        assertEquals(
            "la voz dice el numero de la mediana",
            "Baja cinco",
            Voz.accion(e.ultimaMediana, Voz.nivel(e.ultimaMediana))
        )
        assertEquals(
            "mientras la lectura de ahora no diria ningun numero",
            0,
            Voz.nivel(1.0)
        )
    }

    @Test
    fun laMedianaMueveLaVozMenosQueLaLecturaCruda() {
        // Lo que Jose siente como inestabilidad: una lectura que baila de un lado
        // a otro del cero hace que la voz cambie de palabra en cada cuadro. Con
        // la mediana, la palabra cambia mucho menos.
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        val crudas = listOf(4.0, -4.0, 4.0, -4.0, 4.0, -4.0, 4.0, -4.0, 4.0, -4.0)
        var t = 0L
        var cambiosCrudos = 0
        var cambiosMediana = 0
        var fraseCruda = ""
        var fraseMediana = ""
        for (c in crudas) {
            t += 120
            e.actualizar(lectura(c, a2), t)
            val ahoraCruda = Voz.accion(c, Voz.nivel(c))
            val ahoraMediana = Voz.accion(e.ultimaMediana, Voz.nivel(e.ultimaMediana))
            if (ahoraCruda != fraseCruda) cambiosCrudos++
            if (ahoraMediana != fraseMediana) cambiosMediana++
            fraseCruda = ahoraCruda
            fraseMediana = ahoraMediana
        }
        assertTrue(
            "la lectura cruda cambia de palabra casi en cada cuadro: " + cambiosCrudos,
            cambiosCrudos >= 8
        )
        assertTrue(
            "la mediana cambia menos: " + cambiosMediana + " contra " + cambiosCrudos,
            cambiosMediana < cambiosCrudos
        )
    }

    @Test
    fun elPitidoNoEsperaALaVozDeLaApp() {
        // Jose, 28 de diciembre: "aunque este en cero cents no me marca como
        // afinada". El cambio a afinada llegaba mientras la voz decia el numero
        // de la pulsacion, y la regla vieja callaba el pitido hasta que la app
        // terminara de hablar. El pitido solo tiene que esperar a su propio
        // sonido, para que el microfono no se oiga a si mismo; la voz tiene su
        // propia regla y no necesita gobernar el pitido.
        val ahora = 1_000L
        assertTrue(
            "con la app hablando, el pitido puede sonar",
            Sorderas.puedeSonar(ahora, sonidoPropioHastaMs = 0L)
        )
        assertFalse(
            "pero la voz no se pone encima de si misma",
            Sorderas.puedeAnunciar(ahora, sonidoPropioHastaMs = 0L, vozPropia = true)
        )
        assertFalse(
            "y el pitido sigue esperando a su propio pitido",
            Sorderas.puedeSonar(ahora, sonidoPropioHastaMs = ahora + 100L)
        )
    }

    private fun lectura(cents: Double, objetivo: Double): Analisis {
        val estado = when {
            cents < -Musica.bandaEntra(objetivo) -> EstadoLectura.BAJA
            cents > Musica.bandaEntra(objetivo) -> EstadoLectura.ALTA
            else -> EstadoLectura.CERCA
        }
        return Analisis(estado, objetivo, cents, 1.0, 0.0, objetivo, objetivo, objetivo, 0.2, 0.2, "ok", 8192, 48000)
    }

    @Test
    fun noDeclaraAfinadaAntesDeLosCuatrocientosMilisegundos() {
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        val dentro = lectura(1.0, a2)
        assertEquals("recien entrado, todavia no", Aviso.NINGUNO, e.actualizar(dentro, 1000))
        assertEquals("a los 200 ms, todavia no", Aviso.NINGUNO, e.actualizar(dentro, 1200))
        assertEquals("a los 399 ms, todavia no", Aviso.NINGUNO, e.actualizar(dentro, 1399))
        assertEquals("a los 400 ms, si", Aviso.AFINADA, e.actualizar(dentro, 1400))
    }

    @Test
    fun salirDeLaVentanaReiniciaElContador() {
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        val dentro = lectura(1.0, a2)
        val fuera = lectura(12.0, a2)
        var t = 1000L
        repeat(4) { e.actualizar(dentro, t); t += 50 }
        repeat(5) { e.actualizar(fuera, t); t += 50 }
        var primeraDentro = -1L
        while (primeraDentro < 0 && t < 2000L) {
            if (e.actualizar(dentro, t) == Aviso.NINGUNO) primeraDentro = t
            t += 50
        }
        assertTrue("tiene que volver a la ventana", primeraDentro > 0)
        val confirmado = primeraDentro + Musica.sostenidoMs(a2)
        assertEquals(
            "justo antes de los 300 ms todavia no",
            Aviso.NINGUNO,
            e.actualizar(dentro, confirmado - 1)
        )
        assertEquals("a los 300 ms si", Aviso.AFINADA, e.actualizar(dentro, confirmado))
    }

    @Test
    fun perderLaSenalReiniciaElContador() {
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        val dentro = lectura(1.0, a2)
        val silencio = Analisis(EstadoLectura.SILENCIO, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, "silencio", 8192, 48000)
        e.actualizar(dentro, 1000)
        e.actualizar(dentro, 1100)
        assertEquals(Aviso.SILENCIO, e.actualizar(silencio, 1150))
        assertEquals(Aviso.NINGUNO, e.actualizar(dentro, 1200))
        assertEquals("300 ms despues de volver la nota, todavia no", Aviso.NINGUNO, e.actualizar(dentro, 1500))
        assertEquals("400 ms despues, si", Aviso.AFINADA, e.actualizar(dentro, 1600))
    }

    @Test
    fun lasAfinacionesTienenLasCuerdasQueSeTocan() {
        assertEquals(6, Afinaciones.guitarra.cuerdas.size)
        assertEquals(4, Afinaciones.bajo4.cuerdas.size)
        assertEquals(5, Afinaciones.bajo5.cuerdas.size)
        assertEquals(6, Afinaciones.bajo6.cuerdas.size)
        assertEquals(40, Afinaciones.guitarra.cuerdas[0].midi)
        assertEquals(28, Afinaciones.bajo4.cuerdas[0].midi)
        // La ventana mas chica tiene que contener al menos siete periodos.
        for (a in Afinaciones.todas) {
            for (c in a.cuerdas) {
                val f = Musica.frecuencia(c.midi)
                val v = Musica.ventana(f, fs)
                assertTrue("ventana chica para " + c.cientifica, v.toDouble() / fs * f >= 6.5)
            }
        }
    }

    @Test
    fun losAvisosTienenSonido() {
        assertTrue(Sonidos.avisoSubir().isNotEmpty())
        assertTrue(Sonidos.avisoBajar().isNotEmpty())
        assertTrue(Sonidos.avisoAfinada().isNotEmpty())
        // Bajar y subir tienen que sonar distinto, o de nada sirve el aviso.
        assertTrue(!Sonidos.avisoSubir().contentEquals(Sonidos.avisoBajar()))
    }

    // --- los avisos como earcons

    /** Cuenta notas por la envolvente, no por los cruces de cero. */
    private fun contarNotas(m: FloatArray): Int {
        val bloque = (0.010 * fs).toInt()
        val env = ArrayList<Double>()
        var i = 0
        while (i + bloque <= m.size) {
            var s = 0.0
            for (k in i until i + bloque) s += m[k].toDouble() * m[k]
            env.add(sqrt(s / bloque))
            i += bloque
        }
        val maximo = env.maxOrNull() ?: 0.0
        if (maximo <= 0.0) return 0
        var notas = 0
        var dentro = false
        for (v in env) {
            if (!dentro && v > maximo * 0.15) {
                dentro = true
                notas++
            } else if (dentro && v < maximo * 0.08) {
                dentro = false
            }
        }
        return notas
    }

    /** Cual de las frecuencias candidatas suena mas fuerte en una ventana. */
    private fun masFuerte(m: FloatArray, desde: Int, cuantas: Int, candidatas: DoubleArray): Double {
        var mejor = 0.0
        var mejorAmp = -1.0
        for (f in candidatas) {
            val a = amplitud(m, desde, cuantas, f)
            if (a > mejorAmp) {
                mejorAmp = a
                mejor = f
            }
        }
        return mejor
    }

    @Test
    fun losTresAvisosSeDistinguenPorRitmoYContorno() {
        val subir = Sonidos.avisoSubir()
        val bajar = Sonidos.avisoBajar()
        val afinada = Sonidos.avisoAfinada()
        // Ritmo: uno, uno y dos. Es lo que mas distingue dos avisos.
        assertEquals("subir es un toque", 1, contarNotas(subir))
        assertEquals("bajar es un toque", 1, contarNotas(bajar))
        assertEquals("afinada son dos toques", 2, contarNotas(afinada))

        // Altura: dice donde esta la cuerda, no lo que hay que hacer. Grave
        // cuando esta baja, agudo cuando esta alta. Jose, 29 de diciembre.
        val ventana = (0.060 * fs).toInt()
        val notas = doubleArrayOf(659.26, 783.99, 880.00)
        assertEquals("la cuerda baja suena grave", 659.26, masFuerte(subir, 0, ventana, notas), 1.0)
        assertEquals("la cuerda alta suena aguda", 783.99, masFuerte(bajar, 0, ventana, notas), 1.0)
        assertEquals("afinada va en su nota", 880.00, masFuerte(afinada, 0, ventana, notas), 1.0)
        assertEquals(
            "y el segundo toque de afinada es la misma nota",
            880.00,
            masFuerte(afinada, afinada.size - (0.120 * fs).toInt(), ventana, notas),
            1.0
        )
        assertTrue(
            "el grave es mas grave que el agudo",
            Avisos.SUBIR.first().frecuencia < Avisos.BAJAR.first().frecuencia
        )

        // Duraciones y acentos, tal como los pide la guia.
        for (secuencia in listOf(Avisos.SUBIR, Avisos.BAJAR, Avisos.AFINADA)) {
            for (n in secuencia) {
                assertTrue("una nota de " + n.ms + " ms no se alcanza a notar", n.ms >= 83)
            }
            assertEquals("la primera se acentua", 1.0, secuencia.first().peso, 0.0001)
        }
        assertTrue(
            "el segundo toque de afinada se alarga",
            Avisos.AFINADA.last().ms > Avisos.AFINADA.first().ms
        )

        // Volumen en la misma franja en los tres.
        val referencia = rmsDe(subir, 0, subir.size)
        assertTrue("bajar suena igual de fuerte", abs(rmsDe(bajar, 0, bajar.size) / referencia - 1.0) < 0.15)
        assertTrue("afinada suena igual de fuerte", abs(rmsDe(afinada, 0, afinada.size) / referencia - 1.0) < 0.15)

        // Timbre de instrumento: hay segundo armonico, no es un seno pelado.
        val f = Avisos.SUBIR.first().frecuencia
        val fundamental = amplitud(subir, 0, (0.070 * fs).toInt(), f)
        val segundo = amplitud(subir, 0, (0.070 * fs).toInt(), 2.0 * f)
        assertTrue("el aviso tiene armonicos", segundo > 0.2 * fundamental)

        // Sin chasquido de corte: arranca y termina en cero y no hay saltos.
        for (secuencia in listOf(subir, bajar, afinada)) {
            val pico = secuencia.maxOf { abs(it) }
            assertTrue("arranca en cero", abs(secuencia.first()) < 0.02 * pico)
            assertTrue("termina en cero", abs(secuencia.last()) < 0.02 * pico)
            var salto = 0.0
            for (i in 1 until secuencia.size) {
                salto = max(salto, abs(secuencia[i] - secuencia[i - 1]).toDouble())
            }
            assertTrue("sin escalon de corte", salto < 0.6 * pico)
        }
    }

    @Test
    fun elAtaqueDelPulsoNoDaLecturaNiEstabilidad() {
        // Al pulsar, la cuerda arranca alta y con ruido de dedo. Esos primeros
        // 60 ms no se miden, y el contador de los 300 ms arranca despues.
        val a2 = Musica.frecuencia(45)
        val senal = pulsada(a2, largo(a2))
        val d = Detector(fs, 1)
        val ventana = Musica.ventana(a2, fs)
        val salto = Musica.salto(ventana)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        var inicio = 0
        var t = 0L
        var saltosAtaque = 0
        var lecturasEnAtaque = 0
        var finAtaque = -1L
        var primeraAfinada = -1L
        while (inicio < senal.size) {
            val fin = min(senal.size, inicio + salto)
            val hop = FloatArray(salto)
            System.arraycopy(senal, inicio, hop, 0, fin - inicio)
            val a = d.analizar(hop, a2)
            t += (salto * 1000L) / fs
            if (a.enAtaque) {
                saltosAtaque++
                if (a.estado != EstadoLectura.SILENCIO || a.f0 > 0.0) lecturasEnAtaque++
                e.reiniciar()
                finAtaque = t
            } else if (a.f0 > 0.0) {
                val cents = Musica.cents(a.f0, a2)
                val estado = when {
                    cents < -Musica.bandaEntra(a2) -> EstadoLectura.BAJA
                    cents > Musica.bandaEntra(a2) -> EstadoLectura.ALTA
                    else -> EstadoLectura.CERCA
                }
                val aviso = e.actualizar(a.copy(estado = estado, cents = cents), t)
                if (aviso == Aviso.AFINADA && primeraAfinada < 0) primeraAfinada = t
            }
            inicio += salto
        }
        assertTrue("el ataque tiene que descartarse", saltosAtaque > 0)
        assertEquals("durante el ataque no hay lectura", 0, lecturasEnAtaque)
        assertTrue("despues del ataque tiene que haber lectura", primeraAfinada > 0)
        // Antes se exigian 300 ms seguidos dentro de la banda. Ahora basta con dos
        // lecturas seguidas, asi que "afinada" tiene que llegar en el segundo
        // cuadro util y no antes: ni en el primero, ni cinco cuadros despues.
        val saltoMs = (salto * 1000L) / fs
        assertTrue(
            "afinada no puede llegar en la primera lectura: " + (primeraAfinada - finAtaque) + " ms",
            primeraAfinada - finAtaque >= saltoMs
        )
        assertTrue(
            "y tiene que llegar enseguida, no 300 ms despues: " + (primeraAfinada - finAtaque) + " ms",
            primeraAfinada - finAtaque <= saltoMs * 3
        )
    }

    @Test
    fun laVozDiceLaAccionConElVerboPrimero() {
        // Por debajo del tono hay que subir; por encima, bajar. El verbo va
        // primero para que no se confunda el estado con la orden.
        assertEquals("Sube cinco", Voz.accion(-5.0, 5))
        assertEquals("Baja cinco", Voz.accion(5.0, 5))
        assertEquals("Sube cuarenta", Voz.accion(-45.0, 40))
        assertEquals("Baja treinta", Voz.accion(32.0, 30))
        assertEquals("Sube uno", Voz.accion(-1.0, 1))
        assertEquals("Baja uno", Voz.accion(1.0, 1))
        // Las dos palabras viven en constantes, para poder cambiarlas.
        assertTrue(Voz.accion(-5.0, 5).startsWith(Voz.VERBO_SUBE))
        assertTrue(Voz.accion(5.0, 5).startsWith(Voz.VERBO_BAJA))
    }

    @Test
    fun despuesDeAfinadaSeDicenUnoYCero() {
        // Dentro de la ventana, el numero fino: uno y cero, sin verbo.
        assertEquals(2, Voz.fino(1.9))
        assertEquals(1, Voz.fino(1.4))
        assertEquals(1, Voz.fino(-1.2))
        assertEquals(0, Voz.fino(0.4))
        assertEquals(0, Voz.fino(-0.2))
        assertEquals("Uno", Voz.palabraFina(1))
        assertEquals("Cero", Voz.palabraFina(0))
        // Y la histeresis de salida no se toca: sigue en Umbral.SALIR.
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        var t = 1000L
        repeat(8) { e.actualizar(lectura(0.0, a2), t); t += 50 }
        assertEquals(Aviso.AFINADA, e.actualizar(lectura(0.0, a2), t))
        // Sigue afinando y se acerca al cero: la lectura fina no lo saca del
        // estado, y solo sale cuando se pasa de 3 cents.
        assertEquals(Aviso.AFINADA, e.actualizar(lectura(1.4, a2), t + 50))
        assertEquals(Aviso.AFINADA, e.actualizar(lectura(2.9, a2), t + 100))
        assertEquals("dentro de la banda sigue afinada", Aviso.AFINADA, e.actualizar(lectura(2.9, a2), t + 150))
        // Con relajado, la salida esta en 7: 4,5 y 6,5 todavia no la sacan.
        assertEquals("hasta 7 cents sigue afinada", Aviso.AFINADA, e.actualizar(lectura(4.5, a2), t + 200))
        assertEquals("y 6,5 tampoco", Aviso.AFINADA, e.actualizar(lectura(6.5, a2), t + 250))
    }

    @Test
    fun laPrecisionSonDosNivelesYLaSalidaVaDosCentsArriba() {
        // Jose, 29 de diciembre: dos niveles con nombre en vez de un numero de 1
        // a 10, como el afinador de codigo abierto que usa. La salida de la
        // histeresis se calcula: siempre dos cents arriba de la entrada.
        val a2 = Musica.frecuencia(45)
        try {
            Umbral.precision = Precision.RELAJADO
            assertEquals("relajado entra con cinco", 5.0, Musica.bandaEntra(a2), 0.001)
            assertEquals("y sale con siete", 7.0, Musica.bandaSale(a2), 0.001)
            Umbral.precision = Precision.ESTRICTO
            assertEquals("estricto entra con dos", 2.0, Musica.bandaEntra(a2), 0.001)
            assertEquals("y sale con cuatro", 4.0, Musica.bandaSale(a2), 0.001)
            for (p in Precision.values()) {
                Umbral.precision = p
                assertEquals("la salida va dos arriba de la entrada", p.cents + 2.0, Umbral.SALIR, 0.0001)
                assertEquals("y la entrada es el nivel", p.cents.toDouble(), Umbral.AFINADA, 0.0001)
            }
            // La permanencia ya no son 300 ms: con el vaiven de una cuerda
            // recien pulsada hacia falta mas (Jose, 29 de diciembre).
            assertEquals(400L, Musica.sostenidoMs(a2))
            assertEquals(400L, Umbral.ESTABLE_MS)
            assertEquals(150L, Umbral.ATAQUE_MS)
            assertEquals("de fabrica es relajado", Precision.RELAJADO, Precision.values().first())
            assertEquals(5, Precision.RELAJADO.cents)
            assertEquals(2, Precision.ESTRICTO.cents)
            assertEquals("y el otro nivel es el que sigue", Precision.ESTRICTO, Precision.RELAJADO.siguiente())
            assertEquals("y vuelve", Precision.RELAJADO, Precision.ESTRICTO.siguiente())
        } finally {
            Umbral.precision = Precision.RELAJADO
        }
    }

    @Test
    fun laVozDiceNumerosPequenosSoloConElNivelEstricto() {
        // La voz no cambia de vocabulario: sigue contando los cents que faltan
        // hasta el umbral que haya puesto el musico.
        try {
            Umbral.precision = Precision.RELAJADO
            assertEquals("con relajado, 3,4 cents no es numero", 0, Voz.nivel(3.4))
            assertEquals("ni 4,9", 0, Voz.nivel(4.9))
            assertEquals("y 6,4 si, en escalones de cinco", 5, Voz.nivel(6.4))
            Umbral.precision = Precision.ESTRICTO
            assertEquals(3, Voz.nivel(3.4))
            assertEquals(4, Voz.nivel(4.4))
            assertEquals("dentro de la ventana estricta no hay numero", 0, Voz.nivel(1.9))
            assertEquals("Sube tres", Voz.accion(-3.4, Voz.nivel(-3.4)))
            assertEquals("Baja cuatro", Voz.accion(4.4, Voz.nivel(4.4)))
        } finally {
            Umbral.precision = Precision.RELAJADO
        }
    }

    @Test
    fun conElNivelEstrictoNoDeclaraAfinadaFueraDeDosCents() {
        val a2 = Musica.frecuencia(45)
        try {
            Umbral.precision = Precision.ESTRICTO
            val fuera = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
            var t = 1000L
            var aviso = Aviso.NINGUNO
            repeat(10) { aviso = fuera.actualizar(lectura(2.6, a2), t); t += 50 }
            assertTrue("2,6 cents no es afinada en estricto", aviso != Aviso.AFINADA)
            val dentro = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
            var t2 = 1000L
            var aviso2 = Aviso.NINGUNO
            repeat(10) { aviso2 = dentro.actualizar(lectura(0.4, a2), t2); t2 += 50 }
            assertEquals("dentro de dos cents si", Aviso.AFINADA, aviso2)
        } finally {
            Umbral.precision = Precision.RELAJADO
        }
    }

    @Test
    fun elArmonicoApuntaUnaOctavaArriba() {
        val g = Afinaciones.guitarra
        assertEquals("al aire no cambia nada", 1.0, Escucha.AL_AIR.factor, 0.0001)
        assertEquals("armonico es una octava", 2.0, Escucha.ARMONICO.factor, 0.0001)
        assertEquals(
            "el objetivo del armonico es el doble",
            2.0 * Musica.frecuencia(45),
            Musica.objetivo(45, Escucha.ARMONICO),
            0.001
        )
        // Tocar el armonico de La 2 (220 Hz) tiene que reconocer la cuerda 5.
        val co = Musica.cuerdaMasCercana(Musica.frecuencia(45) * 2.0, g, Escucha.ARMONICO)!!
        assertEquals("es la segunda cuerda de la lista", 1, co.indice)
        assertEquals("afinado", 0.0, co.cents, 0.5)
        assertTrue("en guitarra estandar no hay duda", co.segura)
        assertEquals("los nombres de los dos valores", "Cuerda al aire", Escucha.AL_AIR.nombre)
        assertEquals("Armónico, traste 12", Escucha.ARMONICO.nombre)
        assertEquals(Escucha.ARMONICO, Escucha.AL_AIR.siguiente())
        assertEquals(Escucha.AL_AIR, Escucha.ARMONICO.siguiente())
    }

    @Test
    fun losCentsNoCambianAlSubirUnaOctava() {
        // Los cents son una proporcion: el mismo desajuste mide lo mismo en el
        // fundamental y en el armonico.
        val f = Musica.frecuencia(45)
        for (desvio in listOf(-30.0, -7.5, 0.0, 4.0, 25.0)) {
            val desafinada = f * Math.pow(2.0, desvio / 1200.0)
            val abajo = Musica.cents(desafinada, f)
            val arriba = Musica.cents(desafinada * 2.0, f * 2.0)
            assertEquals("mismo error en las dos octavas", abajo, arriba, 0.0001)
        }
    }

    @Test
    fun enReGraveElArmonicoGraveEsDudoso() {
        // En Re grave el armonico del Re 2 es el Re 3 de la cuarta cuerda: la
        // app no puede saber cual de las dos esta sonando, y no debe adivinar.
        val reGrave = Afinaciones.guitarraReGrave
        val armonicoDelReGrave = Musica.frecuencia(38) * 2.0
        val co = Musica.cuerdaMasCercana(armonicoDelReGrave, reGrave, Escucha.ARMONICO)!!
        assertEquals("cae en la sexta", 0, co.indice)
        assertTrue("y hay que dudar de ella", !co.segura)
        // Al aire no hay duda: ese mismo tono es la cuarta cuerda y punto.
        val alAire = Musica.cuerdaMasCercana(Musica.frecuencia(50), reGrave, Escucha.AL_AIR)!!
        assertEquals(2, alAire.indice)
        assertTrue("al aire no hay ambiguedad", alAire.segura)
    }

    @Test
    fun elAjusteDeEscuchaNoTocaElUmbral() {
        try {
            for (p in Precision.values()) {
                Umbral.precision = p
                for (e in Escucha.values()) {
                    assertEquals(
                        "la banda no depende de la escucha",
                        p.cents.toDouble(),
                        Musica.bandaEntra(Musica.objetivo(45, e)),
                        0.0001
                    )
                    assertEquals("la salida tampoco", p.cents + 2.0, Musica.bandaSale(Musica.objetivo(45, e)), 0.0001)
                }
            }
            Umbral.precision = Precision.RELAJADO
            assertEquals("los 400 ms son los mismos", 400L, Musica.sostenidoMs(Musica.objetivo(45, Escucha.ARMONICO)))
            assertEquals("y el ataque tambien", 150L, Umbral.ATAQUE_MS)
        } finally {
            Umbral.precision = Precision.RELAJADO
        }
    }

    @Test
    fun laSensibilidadMueveElPisoAprendido() {
        // Con el piso de antes (0,0012) esta prueba comprobaba que "Alta" oia
        // una cuerda floja que "Normal" no oia. Con el piso nuevo (0,0003,
        // -70 dBFS) las dos la oyen: ese es justo el cambio que se busca. Lo
        // que queda por comprobar es que "Alta" siga bajando la puerta cuando
        // el cuarto tiene fondo, que era lo que no pasaba.
        assertEquals("los nombres", "Normal", Sensibilidad.NORMAL.nombre)
        assertEquals("Alta", Sensibilidad.ALTA.nombre)
        assertEquals(Sensibilidad.ALTA, Sensibilidad.NORMAL.siguiente())
        assertEquals(Sensibilidad.NORMAL, Sensibilidad.ALTA.siguiente())
        assertTrue("alta pide menos senal", Sensibilidad.ALTA.factor < Sensibilidad.NORMAL.factor)
        assertTrue("y pesa menos el fondo", Sensibilidad.ALTA.escala < Sensibilidad.NORMAL.escala)

        val piso = PisoRuido()
        val minimo = PisoRuido.nivelDb(Umbral.PISO_RMS)
        var t = 0.0
        repeat(40) {
            piso.actualizar(-55.0, false, t)
            t += 0.02
        }
        val normal = piso.puertaDb(minimo, Sensibilidad.NORMAL.escala)!!
        val alta = piso.puertaDb(minimo, Sensibilidad.ALTA.escala)!!
        assertTrue("normal deja la puerta en el fondo mas diez: " + normal, abs(normal - (-45.0)) < 1.0)
        assertTrue("alta la baja varios decibelios: " + alta, alta < normal - 6.0)

        // Y el cambio de fondo: una cuerda floja que antes no se oia, ahora si.
        val a2 = Musica.frecuencia(45)
        val flojo = seno(a2, largo(a2), 0.0012)
        try {
            Umbral.sensibilidad = Sensibilidad.NORMAL
            val normalLectura = medir(flojo, a2)
            assertTrue("normal ya la oye", normalLectura.estado != EstadoLectura.SILENCIO && normalLectura.f0 > 0.0)
            assertTrue("y afinada", abs(Musica.cents(normalLectura.f0, a2)) <= 5.0)
        } finally {
            Umbral.sensibilidad = Sensibilidad.NORMAL
        }
    }

    @Test
    fun noSeAbreMasDeUnaCapturaALaVez() {
        Capturas.reiniciar()
        assertTrue("la primera abre", Capturas.abrir())
        assertFalse("la segunda se rechaza en vez de acumularse", Capturas.abrir())
        assertEquals("queda una sola", 1, Capturas.abiertas())
        Capturas.cerrar()
        assertEquals("al cerrar no queda ninguna", 0, Capturas.abiertas())
        assertTrue("y se puede volver a abrir", Capturas.abrir())
        Capturas.cerrar()
        Capturas.cerrar()
        assertEquals("cerrar de mas no deja el contador negativo", 0, Capturas.abiertas())
    }

    @Test
    fun elVigilanteDaPorTerminadaUnaVozQueNoAvisa() {
        var ahora = 1_000L
        val vigilante = VigilanteDeVoz { ahora }
        assertEquals("un texto corto tiene el minimo", 1500L, VigilanteDeVoz.maximoMs("Hola"))
        assertEquals("un texto largo tiene su plazo", 60L * 40, VigilanteDeVoz.maximoMs("x".repeat(40)))

        vigilante.empezo("x".repeat(40))
        assertTrue("esta hablando", vigilante.hablando())
        ahora += 2_000L
        assertFalse("todavia no vencio", vigilante.vencio())
        assertEquals("y sigue hablando", 2_000L, vigilante.llevoMs())
        ahora += 500L
        assertTrue("ya vencio", vigilante.vencio())
        assertFalse("dejo de hablar", vigilante.hablando())
        assertEquals("se anoto una trabada", 1, vigilante.trabadas)
        assertFalse("no vuelve a vencer", vigilante.vencio())
        assertEquals("y no suma otra", 1, vigilante.trabadas)

        vigilante.empezo("Hola")
        vigilante.termino()
        ahora += 10_000L
        assertFalse("si el motor avisa, no hay trabada", vigilante.vencio())
        assertEquals("la cuenta no sube", 1, vigilante.trabadas)
    }

    // --- tono de referencia y fuente de audio

    private fun generar(f0: Double, modo: ModoTono, timbre: Timbre, muestras: Int): FloatArray {
        val g = GeneradorTono(fs, f0, timbre, modo)
        val out = FloatArray(muestras)
        var p = 0
        while (p < muestras) {
            val n = min(1024, muestras - p)
            g.siguiente(out, p, n)
            p += n
        }
        return out
    }

    private fun rmsDe(m: FloatArray, desde: Int, cuantas: Int): Double {
        var suma = 0.0
        for (i in desde until min(m.size, desde + cuantas)) suma += m[i].toDouble() * m[i]
        return sqrt(suma / cuantas)
    }

    /** Amplitud de una frecuencia en una ventana (Goertzel de andar por casa). */
    private fun amplitud(m: FloatArray, desde: Int, cuantas: Int, f: Double): Double {
        var re = 0.0
        var im = 0.0
        for (i in 0 until cuantas) {
            val t = i.toDouble() / fs
            val v = m[desde + i].toDouble()
            re += v * cos(2.0 * PI * f * t)
            im += v * sin(2.0 * PI * f * t)
        }
        return 2.0 * sqrt(re * re + im * im) / cuantas
    }

    /** Afina un tramo del tono con el mismo motor que usa la app. */
    private fun medirTramo(m: FloatArray, desde: Int, objetivo: Double): Analisis {
        val d = Detector(fs, 1)
        val ventana = Musica.ventana(objetivo, fs)
        val salto = Musica.salto(ventana)
        var p = desde
        var ultimo = d.analizar(FloatArray(salto), objetivo)
        while (p + salto <= m.size) {
            val hop = FloatArray(salto)
            System.arraycopy(m, p, hop, 0, salto)
            ultimo = d.analizar(hop, objetivo)
            p += salto
        }
        return ultimo
    }

    @Test
    fun elTonoPulsadoApuntaALaNotaDesdeElPrimero() {
        val f = 220.0
        val muestras = generar(f, ModoTono.PULSADO, Timbre.CUERDA, (4.6 * fs).toInt())
        // Nada de arranque alto: la nota es la misma al principio, en medio y
        // en el segundo pulso. Un blanco que se mueve no sirve para afinar.
        val alPrincipio = medirTramo(muestras, (0.08 * fs).toInt(), f)
        val enMedio = medirTramo(muestras, (1.4 * fs).toInt(), f)
        val segundo = medirTramo(muestras, (3.9 * fs).toInt(), f)
        assertTrue("el primero tiene que dar la nota", alPrincipio.f0 > 0.0)
        assertEquals("sin arranque alto", 0.0, Musica.cents(alPrincipio.f0, f), 1.0)
        assertEquals("en medio", 0.0, Musica.cents(enMedio.f0, f), 1.0)
        assertEquals("en el segundo pulso", 0.0, Musica.cents(segundo.f0, f), 1.0)
        // Y se calla entre pulso y pulso.
        val silencio = rmsDe(muestras, (2.9 * fs).toInt(), (0.3 * fs).toInt())
        assertTrue("entre pulso y pulso tiene que callarse", silencio < 0.001)
        assertEquals("los nombres", "Pulsado", ModoTono.PULSADO.nombre)
        assertEquals(ModoTono.SOSTENIDO, ModoTono.PULSADO.siguiente())
    }

    @Test
    fun elTonoSostenidoMantieneLaFundamentalYAsientaLasAltas() {
        val f = 220.0
        val muestras = generar(f, ModoTono.SOSTENIDO, Timbre.ORGANO, (2.6 * fs).toInt())
        val ventana = (0.25 * fs).toInt()
        val fundInicio = amplitud(muestras, (0.15 * fs).toInt(), ventana, f)
        val fundFinal = amplitud(muestras, (2.2 * fs).toInt(), ventana, f)
        assertEquals("la fundamental no se mueve", 1.0, fundFinal / fundInicio, 0.05)
        val altaInicio = amplitud(muestras, (0.15 * fs).toInt(), ventana, 2.0 * f)
        val altaFinal = amplitud(muestras, (2.2 * fs).toInt(), ventana, 2.0 * f)
        assertTrue("las parciales altas se asientan", altaFinal < altaInicio * 0.75)
        assertTrue("y el tono no se apaga", rmsDe(muestras, (2.2 * fs).toInt(), ventana) > 0.01)
        assertEquals("el predeterminado es sostenido", "Sostenido", ModoTono.SOSTENIDO.nombre)
        assertEquals(ModoTono.PULSADO, ModoTono.SOSTENIDO.siguiente())
    }

    @Test
    fun laFuenteAlternativaSeSaltaLaSinProcesar() {
        assertEquals("automatico empieza por la sin procesar", Fuente.SIN_PROCESAR, candidatasFuente(false).first())
        assertTrue("alternativa no usa la sin procesar", !candidatasFuente(true).contains(Fuente.SIN_PROCESAR))
        assertEquals("siempre queda el microfono de ultimo", Fuente.MICROFONO, candidatasFuente(true).last())
        assertEquals(Fuente.MICROFONO, candidatasFuente(false).last())
        assertEquals("Automático", FuenteAudio.AUTOMATICO.nombre)
        assertEquals("Alternativa", FuenteAudio.ALTERNATIVA.nombre)
        assertEquals(FuenteAudio.ALTERNATIVA, FuenteAudio.AUTOMATICO.siguiente())
        assertEquals(FuenteAudio.AUTOMATICO, FuenteAudio.ALTERNATIVA.siguiente())
        assertEquals("el predeterminado es automatico", FuenteAudio.AUTOMATICO, FuenteAudio.AUTOMATICO.siguiente().siguiente())
    }

    @Test
    fun laVozSeEnciendeSolaSiHayLector() {
        // Con lector de pantalla, la voz arranca encendida; sin lector, apagada.
        assertTrue("con lector", LectorPantalla.vozInicial(null, true))
        assertTrue("sin lector", !LectorPantalla.vozInicial(null, false))
        // Pero si la persona ya eligio, su eleccion manda sobre la deteccion.
        assertTrue("el la encendio", LectorPantalla.vozInicial(true, false))
        assertTrue("el la apago", !LectorPantalla.vozInicial(false, true))
        // La deteccion: servicios con voz, y el toque por exploracion como apoyo.
        assertTrue("dos servicios con voz", LectorPantalla.hayVozDelSistema(2, false))
        assertTrue("solo toque por exploracion", LectorPantalla.hayVozDelSistema(0, true))
        assertTrue("sin nada", !LectorPantalla.hayVozDelSistema(0, false))
    }

    @Test
    fun conDosCuerdasNoInventaUnaNota() {
        // Dos cuerdas sonando juntas: la lectura es una de las dos, nunca una
        // nota que no esta sonando.
        val a2 = Musica.frecuencia(45)
        val e3 = Musica.frecuencia(52)
        val dos = sumar(pulsada(a2, largo(a2)), pulsada(e3, largo(a2), 7))
        val a = medir(dos, a2)
        // Sin el filtro de pureza, con dos cuerdas la app lee una de las dos,
        // como cualquier afinador cromatico; lo que no puede pasar es que
        // invente una nota que no esta sonando.
        assertTrue("la lectura tiene que ser una de las dos cuerdas", a.f0 > 0.0)
        val cents = Musica.cents(a.f0, a2)
        assertTrue(
            "o la La 2, o su quinta: " + cents + " cents (" + a.motivo + ")",
            abs(cents) <= 5.0 || abs(cents - 700.0) <= 20.0
        )
        // Una sola cuerda, en cambio, se lee sin problema.
        val una = medir(pulsada(a2, largo(a2)), a2)
        assertEquals(EstadoLectura.CERCA, una.estado)
        assertTrue(abs(Musica.cents(una.f0, a2)) <= 5.0)
    }

    @Test
    fun unaNotaLimpiaAmbiguaSiguePreguntandoLaCuerda() {
        // El caso del armonico del Re grave en Re abierto: la nota es limpia,
        // lo que no es unico es el mapa. Ahi no se calla: se pregunta.
        val reGrave = Afinaciones.guitarraReGrave
        val armonico = Musica.frecuencia(38) * 2.0
        val co = Musica.cuerdaMasCercana(armonico, reGrave, Escucha.ARMONICO)!!
        assertTrue("hay que dudar y preguntar", !co.segura)
        // Y esa nota, sonando sola, se lee: no es un caso de silencio.
        val a = medir(seno(armonico, largo(armonico)), armonico)
        assertTrue("la nota sola si se lee", a.estado != EstadoLectura.SILENCIO && a.f0 > 0.0)
        assertEquals("y afinada", 0.0, Musica.cents(a.f0, armonico), 5.0)
    }

    // --- estabilidad de la 0.5.0

    /** Las frecuencias objetivo de una afinacion, como las arma la app. */
    private fun objetivos(a: Afinacion, escucha: Escucha = Escucha.AL_AIR): DoubleArray =
        a.cuerdas.map { Musica.objetivo(it.midi, escucha) }.sorted().toDoubleArray()

    /** Alimenta saltos al detector automatico y devuelve la ultima lectura con nota. */
    private fun medirAuto(senal: FloatArray, cuerdas: DoubleArray): Analisis {
        val d = Detector(fs, 1, rangoAmplio = true, techoAmplio = 600.0, cuerdas = cuerdas)
        val salto = Musica.salto(Musica.ventana(cuerdas.first(), fs))
        var inicio = 0
        var ultimo = d.analizar(FloatArray(salto), cuerdas.first())
        var ultimoConNota: Analisis? = null
        while (inicio + salto <= senal.size) {
            val hop = FloatArray(salto)
            System.arraycopy(senal, inicio, hop, 0, salto)
            ultimo = d.analizar(hop, cuerdas.first())
            if (ultimo.indiceCuerda >= 0) ultimoConNota = ultimo
            inicio += salto
        }
        return ultimoConNota ?: ultimo
    }

    @Test
    fun lasSeisCuerdasSeLeenEnAutomatico() {
        // La prueba que faltaba: en la pestana Automatico cada cuerda tiene que
        // caer en su sitio. Antes todo se comparaba contra la cuerda mas grave
        // y cuatro de las seis se descartaban.
        val g = Afinaciones.guitarra
        val cuerdas = objetivos(g)
        for ((i, c) in g.cuerdas.withIndex()) {
            val f = Musica.objetivo(c.midi, Escucha.AL_AIR)
            val a = medirAuto(pulsada(f, largo(cuerdas.first())), cuerdas)
            assertEquals("la cuerda " + c.nota + " tiene que caer en su indice", i, a.indiceCuerda)
            assertTrue("y afinada: " + a.estado + ", " + a.cents + " cents", abs(a.cents) <= 5.0)
        }
    }

    @Test
    fun enAutomaticoLaOctavaNoCambiaDeCuerda() {
        // La cola de una nota se lee a ratos una octava abajo. Con la cuerda que
        // ya venia sonando mandando, la pantalla no cambia de cuerda.
        val g = Afinaciones.guitarra
        val cuerdas = objetivos(g)
        val mi4 = Musica.objetivo(64, Escucha.AL_AIR)
        val total = 2 * largo(cuerdas.first())
        val mitad = total / 2
        val senal = FloatArray(total)
        val primera = pulsada(mi4, mitad)
        val segunda = seno(mi4 / 2.0, total - mitad)
        System.arraycopy(primera, 0, senal, 0, mitad)
        System.arraycopy(segunda, 0, senal, mitad, total - mitad)
        val a = medirAuto(senal, cuerdas)
        assertEquals("sigue siendo el Mi 4", 5, a.indiceCuerda)
    }

    @Test
    fun elCambioDeNotaNoParpadea() {
        val n = NotaEstable()
        val la2 = Musica.frecuencia(45)
        val re3 = Musica.frecuencia(50)
        assertTrue("todavia no hay nota", n.actualizar(0.0, 1, la2, true) == null)
        assertEquals("a la segunda lectura se sostiene", 1, n.actualizar(0.05, 1, la2, false))
        assertEquals("un cuadro suelto no manda", 1, n.actualizar(0.10, 2, re3, false))
        assertEquals("y el siguiente, tampoco", 1, n.actualizar(0.15, 1, la2, false))
        // Detras de una pulsacion no se espera el tiempo: dos cuadros seguidos
        // bastan. (El requisito de dos cuadros es de la referencia y no se
        // salta: un solo cuadro nunca cambia la cuerda.)
        assertEquals("un cuadro no manda ni con pulsacion", 1, n.actualizar(0.20, 2, re3, true))
        assertEquals("dos si, sin esperar", 2, n.actualizar(0.25, 2, re3, false))
        val m = NotaEstable()
        val la3 = Musica.frecuencia(57)
        m.actualizar(0.0, 1, la2, true)
        assertEquals(1, m.actualizar(0.05, 1, la2, false))
        m.actualizar(0.10, 3, la3, false)
        assertEquals("a los 0.3 s todavia no", 1, m.actualizar(0.40, 3, la3, false))
        assertEquals("a los 0.6 s si", 3, m.actualizar(0.75, 3, la3, false))
        val otra = NotaEstable()
        otra.actualizar(0.0, 1, la2, true)
        assertEquals(1, otra.actualizar(0.05, 1, la2, false))
        otra.actualizar(0.10, 2, re3, false)
        assertEquals("a los 0.3 s ya es la otra", 2, otra.actualizar(0.40, 2, re3, false))
    }

    @Test
    fun laPuertaDeRuidoAprendeElFondoDelCuarto() {
        val piso = PisoRuido()
        val minimo = PisoRuido.nivelDb(Umbral.PISO_RMS)
        assertTrue("al arrancar no se sabe nada", piso.puertaDb(minimo, 1.0) == null)
        var t = 0.0
        repeat(30) {
            piso.actualizar(-55.0, false, t)
            t += 0.02
        }
        val puerta = piso.puertaDb(minimo, 1.0)
        assertTrue("la puerta queda sobre el fondo: " + puerta, puerta != null && abs(puerta - (-45.0)) < 1.0)
        val antes = piso.pisoDb
        repeat(50) {
            piso.actualizar(-20.0, true, t)
            t += 0.02
        }
        assertEquals("el fondo no se come la nota", antes, piso.pisoDb)
        piso.actualizar(-30.0, false, t + 1.0)
        assertTrue("sube despacio", piso.pisoDb!! < -30.0)
    }

    @Test
    fun cuandoNoHaySonidoElDiagnosticoMideLaVentanaIgual() {
        // El renglon del diagnostico decia rms=0,0000 cuando la compuerta no
        // dejaba pasar nada, y parecia que el motor no veia la senal. Lo que
        // pasaba es que esa rama devolvia el cero de relleno sin medir la
        // ventana. Jose lo pregunto el 30 de diciembre con el diagnostico en la
        // mano: "por que el analisis ve rms 0 con entrada distinta de cero".
        val a = medir(ruido(largo(110.0), 0.0004), 110.0)
        assertEquals("no hay sonido suficiente", "no hay sonido suficiente", a.motivo)
        assertFalse("la compuerta cerrada", a.haySonido)
        assertTrue("la entrada si se mide", a.rmsEntrada > 0.0)
        assertTrue("y la ventana tambien, aunque sea ruido", a.rms > 0.0)
    }

    @Test
    fun elAvisoDeSilencioEsperaYNoConfundeRuidoConSenalBaja() {
        val soloRuido = medir(ruido(largo(110.0), 0.0004), 110.0)
        assertEquals("no es señal baja", AvisoDeSilencio.NO_TE_OIGO, AvisoDeSilencio.texto(soloRuido.motivo, soloRuido.haySonido))
        // Un cuarto que primero esta callado y luego se llena de ruido: el fondo
        // se aprende con la parte callada y la parte ruidosa queda por encima de
        // la compuerta. Con ruido parejo todo el rato el fondo se lo come, y eso
        // no es "señal baja", es que no hay nada que medir.
        val n = largo(110.0)
        val cuartoQueSeLlena = ruido(n / 2, 0.0004) + ruido(n - n / 2, 0.05, semilla = 7)
        val muchoRuido = medir(cuartoQueSeLlena, 110.0)
        assertTrue("hay sonido", muchoRuido.haySonido)
        assertEquals("y es señal baja", AvisoDeSilencio.SENAL_BAJA, AvisoDeSilencio.texto(muchoRuido.motivo, muchoRuido.haySonido))
        val aviso = AvisoDeSilencio()
        assertTrue("todavia no", aviso.actualizar(1000L, AvisoDeSilencio.NO_TE_OIGO) == null)
        assertTrue("a los 300 ms tampoco", aviso.actualizar(1300L, AvisoDeSilencio.NO_TE_OIGO) == null)
        assertEquals("a los 400 ms si", AvisoDeSilencio.NO_TE_OIGO, aviso.actualizar(1400L, AvisoDeSilencio.NO_TE_OIGO))
        assertTrue("y no se repite", aviso.actualizar(1700L, AvisoDeSilencio.NO_TE_OIGO) == null)
    }

    @Test
    fun elAtaqueSoloSeDescartaAlPrincipioDeLaNota() {
        // El ataque se descarta cuando se pulsa, y solo entonces: los cuadros
        // del ataque tienen que estar todos antes de la primera lectura. Antes
        // se disparaba cada vez que el nivel subia, y eso cortaba la nota a
        // media cuerda.
        val a2 = Musica.frecuencia(45)
        val senal = pulsada(a2, largo(a2))
        val d = Detector(fs, 1)
        val salto = Musica.salto(Musica.ventana(a2, fs))
        var inicio = 0
        var ataques = 0
        var ataquesDespuesDeLeer = 0
        var yaLeyo = false
        while (inicio < senal.size) {
            val fin = min(senal.size, inicio + salto)
            val hop = FloatArray(salto)
            System.arraycopy(senal, inicio, hop, 0, fin - inicio)
            val a = d.analizar(hop, a2)
            if (a.enAtaque) {
                ataques++
                if (yaLeyo) ataquesDespuesDeLeer++
            } else if (a.f0 > 0.0) {
                yaLeyo = true
            }
            inicio += salto
        }
        assertTrue("la pulsacion tiene su ataque", ataques > 0)
        assertEquals("y no se vuelve a disparar a media nota", 0, ataquesDespuesDeLeer)
    }

    @Test
    fun laFuenteSinProcesarSoloSePideSiElTelefonoLaTiene() {
        // El A55 declara que no la tiene y aun asi se le pedia: el constructor de
        // AudioRecord la acepta y devuelve una entrada con el nivel por los
        // suelos. Con la propiedad en "false" se empieza por la de voz.
        assertEquals(
            listOf(Fuente.VOZ, Fuente.MICROFONO),
            candidatasFuente(alternativa = false, soportaSinProcesar = false)
        )
        assertEquals(
            listOf(Fuente.SIN_PROCESAR, Fuente.VOZ, Fuente.MICROFONO),
            candidatasFuente(alternativa = false, soportaSinProcesar = true)
        )
        assertEquals(
            "si el telefono no lo dice, se mantiene el orden de siempre",
            listOf(Fuente.SIN_PROCESAR, Fuente.VOZ, Fuente.MICROFONO),
            candidatasFuente(alternativa = false, soportaSinProcesar = null)
        )
        assertEquals(
            "la alternativa se salta la sin procesar pase lo que pase",
            listOf(Fuente.VOZ, Fuente.MICROFONO),
            candidatasFuente(alternativa = true, soportaSinProcesar = true)
        )
    }

    @Test
    fun elPitidoPropioNoParaElAnalisisNiElLectorParaLaVoz() {
        // La app ya no se ensordece con su propia voz: antes ponia una espera del
        // largo de la frase, y con el lector hablando cada pocos segundos el
        // analisis se quedaba parado. Eso es lo que se sentia como "los avisos
        // no suenan" y como que la app se queda muda.
        //
        // Y desde el 28 de diciembre la voz tampoco espera al lector (Jose:
        // "la voz es de la app y no espera al lector"). No queda ninguna
        // funcion que la calle: `puedeHablar` se fue con la espera.
        val ahora = 10_000L
        val pitidoSonando = ahora + 200L
        assertFalse(
            "con el pitido propio sonando no se anuncia nada",
            Sorderas.puedeSonar(ahora, pitidoSonando)
        )
        assertTrue(
            "en cuanto el pitido calla, se vuelve a anunciar",
            Sorderas.puedeSonar(pitidoSonando, pitidoSonando)
        )
        assertFalse(
            "un cambio de estado no se anuncia encima de la voz de la app",
            Sorderas.puedeAnunciar(ahora, sonidoPropioHastaMs = 0L, vozPropia = true)
        )
        assertTrue(
            "con la app callada, el cambio si se anuncia",
            Sorderas.puedeAnunciar(ahora, sonidoPropioHastaMs = 0L, vozPropia = false)
        )
        assertFalse(
            "y tampoco suena mientras dura el pitido",
            Sorderas.puedeAnunciar(ahora, pitidoSonando, vozPropia = false)
        )

        assertEquals("el tope del lector es la red de seguridad", 3000L, Sorderas.TOPE_LECTOR_MS)

        assertFalse(
            "el eco de la propia app no arma la ventana del lector",
            Sorderas.armarLector(sonandoOtro = true, appHablando = true)
        )
        assertTrue(
            "el audio de otro, con la app callada, si la arma",
            Sorderas.armarLector(sonandoOtro = true, appHablando = false)
        )
        assertFalse(
            "si no hay audio de otro, no se arma",
            Sorderas.armarLector(sonandoOtro = false, appHablando = false)
        )
    }

    @Test
    fun laVentanaEsLaQuePideCadaNota() {
        // Ocho periodos para la guitarra y diez para el bajo: la ventana baja a
        // la mitad y el primer dato llega antes. Cada ventana tiene que contener
        // al menos los periodos que se le piden a esa nota.
        val esperadas = listOf(
            40 to 8192,   // Mi 2, 82,4 Hz
            45 to 4096,   // La 2
            50 to 4096,   // Re 3
            55 to 2048,   // Sol 3
            59 to 2048,   // Si 3
            64 to 2048,   // Mi 4
            28 to 16384,  // Mi 1 de bajo
            23 to 16384   // Si 0 de bajo
        )
        for ((midi, esperada) in esperadas) {
            val f = Musica.frecuencia(midi)
            assertEquals("ventana de la nota $midi", esperada, Musica.ventana(f))
            val periodos = esperada * f / fs
            assertTrue(
                "la ventana de la nota $midi tiene que abarcar sus periodos",
                periodos >= Musica.periodos(f)
            )
        }
        assertEquals("la guitarra pide ocho", 8.0, Musica.periodos(Musica.frecuencia(40)), 0.001)
        assertEquals("el bajo pide diez", 10.0, Musica.periodos(Musica.frecuencia(28)), 0.001)
        assertEquals("el salto de la ventana nueva", 1024, Musica.salto(8192))
        assertEquals("y el del bajo", 2048, Musica.salto(16384))
    }

    @Test
    fun elRegistroGuardaLosUltimosCambios() {
        // Doce, no mas: Jose lo revisa despues, y una lista sin fin no se lee.
        val registro = RegistroAvisos()
        for (i in 1..15) {
            registro.anotar(Entrada(i.toLong(), "cambio " + i))
        }
        assertEquals("solo caben doce", 12, registro.ultimas().size)
        assertEquals("y son los ultimos", "cambio 15", registro.ultimo()!!.titulo)
        assertEquals("el primero que queda es el cuarto", "cambio 4", registro.ultimas().first().titulo)
        registro.limpiar()
        assertTrue("se puede vaciar", registro.ultimo() == null)
    }

    @Test
    fun elMotivoDelSilencioEsElPrimeroQueCorto() {
        // El orden importa: si cortaron dos cosas, la que explica el silencio es
        // la primera que la app miro.
        assertEquals(
            MotivoSinSonido.SORDERA_APP,
            RegistroAvisos.motivo(sorderaApp = true, cascada = true, cambio = false)
        )
        assertEquals(
            MotivoSinSonido.SORDERA_LECTOR,
            RegistroAvisos.motivo(sorderaLector = true, demasiadoSeguido = true)
        )
        assertEquals(
            MotivoSinSonido.AVISOS_APAGADOS,
            RegistroAvisos.motivo(avisosApagados = true, cambio = false)
        )
        assertEquals(MotivoSinSonido.CASCADA, RegistroAvisos.motivo(cascada = true))
        assertEquals(MotivoSinSonido.ANTICASCADA, RegistroAvisos.motivo(demasiadoSeguido = true))
        assertEquals(MotivoSinSonido.NO_CAMBIO, RegistroAvisos.motivo(cambio = false))
        assertEquals(
            MotivoSinSonido.SIN_SONIDO_PROPIO,
            RegistroAvisos.motivo(tieneSonidoPropio = false)
        )
        assertEquals(MotivoSinSonido.SIN_AUDIOTRACK, RegistroAvisos.motivo(audioTrackOk = false))
        assertTrue("si sono, no hay motivo", RegistroAvisos.motivo() == null)
    }

    @Test
    fun elResumenYLaLineaSeLeenDeCorrido() {
        val hora = 1_000_000L
        val cuando = RegistroAvisos.hora(hora)
        val sinSonido = Entrada(
            hora, "Casi",
            pantalla = "Casi", voz = null, sonido = null,
            motivo = MotivoSinSonido.NO_CAMBIO
        )
        val resumen = RegistroAvisos.resumen(sinSonido)
        assertTrue("dice el aviso", resumen.contains("Casi"))
        assertTrue("dice la hora", resumen.contains(cuando))
        assertTrue("dice que no sono", resumen.contains("Sonó: no"))
        assertTrue("dice el motivo", resumen.contains("no cambió el estado"))

        val linea = RegistroAvisos.linea(sinSonido)
        assertTrue("dice lo que se pinto", linea.contains("pantalla: Casi"))
        assertTrue("dice que no sono y por que", linea.contains("no sonó: no cambió el estado"))

        val sono = Entrada(
            hora, "Baja",
            pantalla = "Esta baja", voz = "Sube cinco", sonido = "subir", motivo = null
        )
        val lineaSonada = RegistroAvisos.linea(sono)
        assertTrue("dice la voz", lineaSonada.contains("voz: Sube cinco"))
        assertTrue("dice que sono y cual", lineaSonada.contains("sonó: subir"))
        assertTrue("sin motivo cuando sono", !lineaSonada.contains("no sonó"))

        val ventana = Entrada(hora, "Ventana del lector armada", nota = "la armó: accesibilidad · duró 850 ms")
        val lineaVentana = RegistroAvisos.linea(ventana)
        assertTrue("dice quien la armo", lineaVentana.contains("accesibilidad"))
        assertTrue("y cuanto duro", lineaVentana.contains("850 ms"))

        val dos = RegistroAvisos.listado(listOf(sinSonido, sono))
        assertEquals("una linea por entrada", 2, dos.split("\n").size)
        assertTrue("el resumen vacio no inventa", RegistroAvisos.resumen(null).contains("ninguno"))
    }

    @Test
    fun laCuerdaQueSeMuereNoCambiaDeDireccion() {
        // Jose, 28 de diciembre: "a veces sube y a veces baja el sonido y no
        // entiendo", con la misma cuerda. Es la deriva de una cuerda que se
        // apaga: el nivel cae y los cents se van solos. La guardia de
        // Umbral.kt:152 decia que el aviso no cambia mientras el nivel venga de
        // mas de 6 dB abajo; el codigo la calculaba y no la usaba. Ahora bloquea
        // el cambio de direccion, y una pulsacion nueva vuelve a mandar.
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        assertEquals(Aviso.BAJA, e.actualizar(lecturaConNivel(-8.0, a2, 0.2), 1000))
        assertEquals(Aviso.BAJA, e.actualizar(lecturaConNivel(-8.0, a2, 0.2), 1100))
        assertFalse("sin caida todavia no hay deriva", e.ultimaDeriva)
        assertEquals(
            "la cuerda se apaga y la lectura se va al otro lado",
            Aviso.BAJA,
            e.actualizar(lecturaConNivel(8.0, a2, 0.05), 1200)
        )
        assertTrue("y queda anotada la deriva", e.ultimaDeriva)
        // Con la EMA de por medio lo que se exige no es que se quede clavado en
        // "baja", sino que no se de la vuelta: la cuerda se esta apagando y sus
        // cents se van solos. Decir "alta" ahi seria perseguir una deriva.
        var t2 = 1300L
        repeat(6) {
            val v = e.actualizar(lecturaConNivel(8.0, a2, 0.05), t2)
            assertTrue("con la cuerda muriendose no se dice alta: " + v, v != Aviso.ALTA)
            t2 += 100L
        }
        assertEquals(
            "con la cuerda otra vez arriba, la lectura manda",
            Aviso.ALTA,
            e.actualizar(lecturaConNivel(8.0, a2, 0.2), 1900)
        )
        assertFalse("y sin caida ya no hay deriva", e.ultimaDeriva)
    }

    private fun lecturaConNivel(
        cents: Double,
        objetivo: Double,
        rmsEntrada: Double,
        pulsacion: Boolean = false
    ): Analisis {
        val estado = when {
            cents < -Musica.bandaEntra(objetivo) -> EstadoLectura.BAJA
            cents > Musica.bandaEntra(objetivo) -> EstadoLectura.ALTA
            else -> EstadoLectura.CERCA
        }
        return Analisis(
            estado, objetivo, cents, 1.0, 0.0, objetivo, objetivo, objetivo,
            0.2, rmsEntrada, "ok", 4096, 48000, pulsacion = pulsacion
        )
    }

    @Test
    fun elRenglonDeLaVentanaSeparaLoQueLaArmoDeLoQueSoloSonaba() {
        // Jose, 28 de diciembre: "es posible que los sonidos de notificacion le
        // esten afectando". El renglon decia "la armo: accesibilidad, multimedia,
        // notificacion" porque ponia ahi TODO lo que sonaba, y parecia que las
        // notificaciones armaban la ventana. Solo la arma el audio de
        // accesibilidad (y el de un asistente); multimedia y notificacion suenan
        // y no callan nada (AudioAjeno.hayVozDeOtro).
        val linea = Sorderas.lineaDeVentana("accesibilidad", "multimedia, notificacion", 3L)
        assertTrue("dice quien la armo", linea.contains("la armó: accesibilidad"))
        assertTrue("y lo demas va aparte", linea.contains("también sonaba: multimedia, notificacion"))
        assertFalse(
            "multimedia no puede aparecer como si armara la ventana",
            linea.contains("la armó: accesibilidad, multimedia")
        )
        assertTrue("con su tope", linea.contains("tope 3 s"))
        assertFalse(
            "sin otro audio no inventa un segundo renglon",
            Sorderas.lineaDeVentana("accesibilidad", "ninguno", 3L).contains("también sonaba")
        )
        assertTrue(
            "si no se sabe que sono, lo dice",
            Sorderas.lineaDeVentana("ninguno", "multimedia", 3L).contains("la armó: no se pudo saber")
        )
    }

    @Test
    fun elAtaqueNoEsLecturaYSostieneLoQueYaHabia() {
        // Al pulsar, la cuerda arranca aguda y se asienta: el detector manda esos
        // cuadros como silencio con la marca de ataque. Antes eso reiniciaba la
        // mediana y el aviso en CADA pulsacion, asi que el primer numero que
        // decia la app era el del ataque, y la mediana arrancaba de cero con lo
        // que ya se estaba moviendo. Twangle sostiene la lectura (PitchSmoother,
        // los cuadros de asentamiento no leen).
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        var t = 1000L
        repeat(9) { e.actualizar(lectura(1.0, a2), t); t += 50 }
        assertEquals(Aviso.AFINADA, e.actualizar(lectura(1.0, a2), t))
        val medianaAntes = e.ultimaMediana
        val suaveAntes = e.ultimaSuavizada
        val ataque = Analisis(
            EstadoLectura.SILENCIO, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.1, 0.2,
            "descartando el ataque", 8192, 48000, enAtaque = true
        )
        assertEquals("durante el ataque sigue diciendo lo mismo", Aviso.AFINADA, e.actualizar(ataque, t + 50))
        assertEquals("y la mediana no se toca", medianaAntes, e.ultimaMediana, 0.0001)
        assertEquals("ni la EMA", suaveAntes, e.ultimaSuavizada, 0.0001)
        // Y el ataque no cuenta como nota perdida: seiscientos milisegundos de
        // ataque seguidos no borran nada.
        var t2 = t + 100L
        repeat(12) { e.actualizar(ataque, t2); t2 += 50L }
        assertEquals("el ataque no borra el aviso", Aviso.AFINADA, e.actualizar(ataque, t2))
        assertEquals("ni la mediana", medianaAntes, e.ultimaMediana, 0.0001)
    }

    @Test
    fun laEmaSuavizaElEscalonYSaltaSoloSiEsOtraNota() {
        // Mediana y despues EMA, como Twangle (alfa 0,3). La mediana quita el
        // pico de un cuadro; la EMA quita el escalon que queda, que es lo que
        // llegaba a la voz. Un salto de mas de 50 cents es otra nota y entra de
        // golpe, sin arrastrarse medio segundo.
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        var t = 1000L
        repeat(Estabilidad.MEDIANA_LECTURAS) { e.actualizar(lectura(0.0, a2), t); t += 50L }
        assertEquals("de entrada la EMA es la lectura", 0.0, e.ultimaSuavizada, 0.0001)
        // La mediana tarda cinco lecturas en moverse; la EMA, detras, da el
        // escalon partido en vez de llegar entero a la voz.
        var t2 = t
        repeat(5) { e.actualizar(lectura(10.0, a2), t2); t2 += 50L }
        assertEquals("con cinco la mediana ya es diez", 10.0, e.ultimaMediana, 0.0001)
        assertEquals("y la EMA solo un 30 % del escalon", 3.0, e.ultimaSuavizada, 0.0001)
        repeat(Estabilidad.MEDIANA_LECTURAS) { e.actualizar(lectura(10.0, a2), t2); t2 += 50L }
        assertTrue(
            "y llega detras, sin saltar: " + e.ultimaSuavizada,
            e.ultimaSuavizada in 9.0..10.0
        )
        // Sesenta cents de golpe es otra nota.
        repeat(Estabilidad.MEDIANA_LECTURAS) { e.actualizar(lectura(70.0, a2), t2); t2 += 50L }
        assertEquals("otra nota entra de golpe", 70.0, e.ultimaSuavizada, 0.5)
    }

    @Test
    fun elPitidoNoEsperaAlLector() {
        // El pitido solo espera a su propio sonido anterior (Sorderas.kt:47).
        // Jose pregunto si pasa por la ventana del lector: no pasa, y por eso no
        // puede quedarse callado por el lector ni por una notificacion. La voz
        // tampoco: desde el 28 de diciembre no consulta la ventana.
        assertTrue("el pitido suena aunque el lector hable", Sorderas.puedeSonar(1000L, sonidoPropioHastaMs = 0L))
        assertFalse("pero si espera a su propio pitido", Sorderas.puedeSonar(1000L, sonidoPropioHastaMs = 1300L))
    }

    @Test
    fun lasSeisCuerdasSiempreSonSeis() {
        // Siempre las seis, aunque no se hayan tocado: asi se distingue "no la
        // toque" de "la toque y no paso nada".
        val s = SeisCuerdas()
        val seis = s.todas(Afinaciones.guitarra, Escucha.AL_AIR)
        assertEquals("son seis", 6, seis.size)
        assertTrue("todas sin tocar", seis.all { it.medidaHz == null })
        assertTrue("y lo dicen", SeisCuerdas.linea(seis[0]).contains("sin tocar"))
        assertEquals("la primera es la sexta cuerda", 6, seis[0].numero)
        assertEquals("Mi 2", seis[0].nota)
        assertEquals("con su frecuencia", 82.41, seis[0].deberiaHz, 0.05)
        assertEquals("y la ultima es la prima", 1, seis[5].numero)
    }

    @Test
    fun unaCuerdaTocadaCuentaLoQuePaso() {
        val s = SeisCuerdas()
        s.actualizar(
            DatoCuerda(
                2, "Si 3", 246.94,
                medidaHz = 245.0, cents = -13.6, estado = "Baja",
                sono = "subir", horaMs = 1_000_000L
            )
        )
        val linea = SeisCuerdas.linea(s.de(2)!!)
        assertTrue("dice cual es", linea.contains("Cuerda 2, Si 3"))
        assertTrue("dice cuanto deberia", linea.contains("debería 246.9 Hz"))
        assertTrue("dice lo medido", linea.contains("medida 245.0 Hz"))
        assertTrue("dice los cents", linea.contains("-14 cents"))
        assertTrue("dice el estado", linea.contains("Baja"))
        assertTrue("dice que sono", linea.contains("sonó subir"))
        assertTrue("y la hora", linea.contains(RegistroAvisos.hora(1_000_000L)))
        assertFalse("sin motivo cuando sono", linea.contains("no sonó"))
        s.reiniciar()
        assertTrue("tras reiniciar no queda nada", s.de(2) == null)
    }

    @Test
    fun laCuerdaQueLaAppCreyoQuedaAnotada() {
        val d = DatoCuerda(
            4, "Re 3", 146.83,
            medidaHz = 196.0, cents = 500.0, estado = "Alta",
            sono = null, motivo = MotivoSinSonido.NO_CAMBIO, horaMs = 1000L, creyo = "Sol 3"
        )
        val linea = SeisCuerdas.linea(d)
        assertTrue("dice cual creyo la app", linea.contains("la app creyó Sol 3"))
        assertTrue("y por que no sono", linea.contains("no sonó: no cambió el estado"))
    }

    @Test
    fun unGolpeQueApenasCruzaLaCompuertaNoCuentaComoPulsacion() {
        // Un portazo cruza la compuerta y salta sobre la envolvente de un cuarto
        // callado: antes eso se anunciaba como si fuera una cuerda, y la app
        // decia "Sube treinta" con el instrumento en la mano. Ahora la pulsacion
        // tiene que quedar Umbral.PULSACION_DB_MINIMO sobre la compuerta.
        val objetivo = Musica.frecuencia(45)
        val d = Detector(fs, 1)
        val ventana = Musica.ventana(objetivo, fs)
        val salto = Musica.salto(ventana)

        // 1) Cuarto callado: se aprende el piso (hacen falta 0,5 s de fondo).
        var ultimo = d.analizar(FloatArray(salto), objetivo)
        repeat(60) { i -> ultimo = d.analizar(ruido(salto, 0.0002, i + 1), objetivo) }
        val compuerta = ultimo.puertaDb
        assertTrue("la compuerta tiene que estar aprendida, y es " + compuerta, compuerta < -40.0)

        // 2) Un golpe 3 dB sobre la compuerta: la cruza, pero no es una cuerda.
        val rmsFlojo = 10.0.pow((compuerta + 3.0) / 20.0)
        val flojo = ruido(salto, rmsFlojo * sqrt(3.0), 91)
        var suma = 0.0
        for (v in flojo) suma += v.toDouble() * v.toDouble()
        val nivelFlojo = PisoRuido.nivelDb(sqrt(suma / flojo.size))
        val a1 = d.analizar(flojo, objetivo)
        assertTrue("el golpe si cruza la compuerta", a1.haySonido)
        assertTrue(
            "el golpe queda a " + (nivelFlojo - compuerta) + " dB, menos de los " +
                Umbral.PULSACION_DB_MINIMO + " que pide una pulsacion",
            nivelFlojo - compuerta < Umbral.PULSACION_DB_MINIMO
        )
        assertFalse("por eso no cuenta como pulsacion, y no se anuncia", a1.pulsacion)

        // 3) Una cuerda pulsada de verdad si cuenta.
        val cuerda = pulsada(objetivo, largo(objetivo))
        val primer = FloatArray(salto)
        System.arraycopy(cuerda, 0, primer, 0, salto)
        val a2 = d.analizar(primer, objetivo)
        assertTrue("una cuerda pulsada si es una pulsacion", a2.pulsacion)
    }

    // --- la ventana del lector y los numeros de la voz (0.9.0)

    @Test
    fun laVentanaDelLectorSeArmaUnaVezPorEpisodio() {
        // Android avisa en cada cambio de la lista de lo que suena, decenas de
        // veces por segundo. Si cada aviso rearmara la ventana, el tope de 3 s no
        // caducaria nunca y la app se quedaria muda: es lo que paso el 28 de
        // diciembre, con 1350 avisos mientras hablaba ella misma.
        val ahora = 20_000L
        val armada = ahora + 3_000L
        assertTrue("el primero abre episodio", Sorderas.nuevoEpisodio(armada = false, ahora, lectorHastaMs = 0L))
        assertFalse(
            "el segundo, con la ventana viva, no la rearma",
            Sorderas.nuevoEpisodio(armada = true, ahora + 100L, armada)
        )
        // Cambio del 28 de diciembre: antes, en cuanto caducaba el tope se armaba
        // otra ventana, y con el lector reportado sin parar la voz no volvia
        // nunca (el diagnostico de Jose traia ocho renglones "Ventana del lector
        // armada" seguidos, uno cada 3 s). Ahora, despues del tope, la voz tiene
        // su turno antes de que se pueda armar otra.
        assertFalse(
            "al caducar el tope todavia no se rearma: la voz tiene su turno",
            Sorderas.nuevoEpisodio(armada = true, armada, armada)
        )
        assertTrue(
            "pasado el descanso, se arma otra vez",
            Sorderas.nuevoEpisodio(armada = true, armada + Sorderas.DESCANSO_LECTOR_MS, armada)
        )
        assertTrue(
            "y si el lector callo, el siguiente episodio se arma en el acto",
            Sorderas.nuevoEpisodio(armada = false, armada + 100L, 0L)
        )
        assertTrue("el descanso deja hablar", Sorderas.DESCANSO_LECTOR_MS >= 1000L)
    }

    @Test
    fun laVozNoDiceNumerosDisparatados() {
        // "Baja 2350" descontrola a quien afina y no es una instruccion: es un
        // numero inventado sobre una cuerda que la app ni identifico. Por encima
        // de medio semitono se dice la accion y nada mas.
        assertEquals("hacia arriba, solo el verbo", "Baja", Voz.accion(2350.0, Voz.nivel(2350.0)))
        assertEquals("hacia abajo, tambien", "Sube", Voz.accion(-1890.0, Voz.nivel(-1890.0)))
        assertEquals(
            "y el escalon se queda quieto, para no repetir la frase",
            Voz.TOPE_NUMERO.toInt(),
            Voz.nivel(2350.0)
        )
        assertEquals(
            "justo en el tope todavia se dice el numero",
            "Baja cincuenta",
            Voz.accion(50.0, Voz.nivel(50.0))
        )
        assertEquals("los escalones de abajo no cambian", "Sube cinco", Voz.accion(-5.0, Voz.nivel(-5.0)))
        assertEquals("ni el de cuarenta", "Baja cuarenta", Voz.accion(41.0, Voz.nivel(41.0)))
    }

    @Test
    fun elAvisoDeCasiYElDeOctavaNoSuenan() {
        // Jose lo pidio el 28 de diciembre: del casi, "creo que no hace falta, lo
        // dejariamos para un aviso por voz tal vez"; de la octava, "no necesito
        // mas sonidos, con solo tres: cuerda arriba, cuerda abajo y afinada".
        // La voz los sigue diciendo; el sonido no.
        assertEquals(
            "quedan tres avisos con sonido",
            3,
            listOf(Avisos.SUBIR, Avisos.BAJAR, Avisos.AFINADA).size
        )
        val todas = (Avisos.SUBIR + Avisos.BAJAR + Avisos.AFINADA).map { it.frecuencia }
        assertFalse("y ninguna es el Re 5 que tenia el casi", todas.contains(587.33))
        assertTrue(
            "los tres siguen generandose",
            Sonidos.avisoSubir().isNotEmpty() && Sonidos.avisoAfinada().isNotEmpty()
        )
    }

    @Test
    fun unaCuerdaRecortadaNoSeVaAOtraCuerda() {
        // La entrada a -9 dBFS de su diagnostico viene recortada a tope. Con el
        // techo de busqueda en la cuerda mas aguda, una lectura por encima de esa
        // cuerda no puede acabar convertida en otra: antes el plegado de octava
        // la llevaba a Sol 3.
        val cuerdas = doubleArrayOf(82.41, 110.0, 146.83, 196.0, 246.94, 329.63)
        val techo = cuerdas.last() * 1.1
        val d = Detector(fs, 1, rangoAmplio = true, techoAmplio = techo, cuerdas = cuerdas)
        val salto = Musica.salto(Musica.ventana(cuerdas.first(), fs))
        val base = pulsada(329.63, largo(329.63))
        val recortada = FloatArray(base.size) { (base[it] * 4.0).coerceIn(-1.0, 1.0).toFloat() }
        var inicio = 0
        var ultimo: Analisis? = null
        d.analizar(FloatArray(salto), cuerdas.first())
        while (inicio + salto <= recortada.size) {
            val hop = FloatArray(salto)
            System.arraycopy(recortada, inicio, hop, 0, salto)
            val a = d.analizar(hop, cuerdas.first())
            if (a.indiceCuerda >= 0) ultimo = a
            inicio += salto
        }
        assertTrue("tiene que haber lectura", ultimo != null)
        assertEquals("y es la primera cuerda, no Sol 3", 5, ultimo!!.indiceCuerda)
    }

    // --- la estabilidad y la voz (0.9.1)

    /** Una lectura buena de una cuerda, para probar la estabilidad sin senal. */
    private fun lecturaCerca(cents: Double, rmsEntrada: Double = 0.1, puertaDb: Double = -60.0): Analisis =
        Analisis(
            EstadoLectura.CERCA, 110.0, cents, 0.95, 0.05, 110.0, 110.0, 110.0,
            0.1, rmsEntrada, "ok", 4096, 48000, haySonido = true, puertaDb = puertaDb
        )

    @Test
    fun laMedianaSobreviveALaPulsacionYSeCorrigeEnCincoLecturas() {
        // Cada pulsacion borraba la mediana, y las primeras lecturas salian
        // crudas: la mediana de una lectura es la lectura, tiembla, y cada
        // salida de la banda ponia el contador de los 300 ms a cero. Ahora se
        // conserva y solo se borra el aviso.
        val est = Estabilidad(3.0, 5.0, 300L)
        var t = 1000L
        repeat(5) {
            est.actualizar(lecturaCerca(10.0), t)
            t += 11L
        }
        est.reiniciarAviso()
        assertEquals(
            "tras la pulsacion, la mediana vieja sigue mandando",
            Aviso.ALTA,
            est.actualizar(lecturaCerca(10.0), t)
        )
        assertEquals("con una nueva, todavia", Aviso.ALTA, est.actualizar(lecturaCerca(2.0), t + 11L))
        // La mediana es de nueve: la vieja sigue mandando hasta que las nuevas
        // son mas de la mitad de la ventana. Se cuenta en vez de fijarlo, para
        // que el numero no se vuelva a desincronizar con la constante.
        var nuevas = 1
        var aviso = Aviso.ALTA
        while (aviso == Aviso.ALTA && nuevas < 12) {
            nuevas++
            aviso = est.actualizar(lecturaCerca(2.0), t + 11L * nuevas)
        }
        assertTrue(
            "la mediana vieja manda mientras las nuevas no pasan de la mitad: " + nuevas,
            nuevas > Estabilidad.MEDIANA_LECTURAS / 2
        )
        assertTrue(
            "y despues ya esta dentro de la banda: " + aviso,
            aviso == Aviso.NINGUNO || aviso == Aviso.AFINADA
        )
    }

    @Test
    fun afinadaConDosLecturasSeguidasDeLaMismaPulsacion() {
        // Sin esperar los 300 ms: con dos lecturas seguidas dentro de la banda y
        // el nivel bien sobre la compuerta, ya se declara. Es lo que hacia que
        // "afinada" llegara tarde o no llegara.
        val est = Estabilidad(3.0, 5.0, 300L)
        val primera = est.actualizar(lecturaCerca(2.0), 1000L, pulsacionNueva = true)
        assertEquals("la primera lectura no declara", Aviso.NINGUNO, primera)
        val segunda = est.actualizar(lecturaCerca(2.0), 1011L)
        assertEquals("la segunda si, en 11 ms", Aviso.AFINADA, segunda)
    }

    @Test
    fun unaCuerdaMuriedoseNoDeclaraAfinadaPorDosLecturas() {
        // La condicion del nivel: pegada a la compuerta los cents se van solos, y
        // ahi no se declara nada por el camino rapido.
        val est = Estabilidad(3.0, 5.0, 300L)
        val floja = lecturaCerca(2.0, rmsEntrada = 0.0005, puertaDb = -60.0)
        est.actualizar(floja, 1000L, pulsacionNueva = true)
        val segunda = est.actualizar(floja, 1011L)
        assertEquals("con el nivel por debajo de la compuerta + 6 dB no se declara", Aviso.NINGUNO, segunda)
        val tercera = est.actualizar(floja, 1022L)
        assertEquals("y sigue sin declararse", Aviso.NINGUNO, tercera)
    }

    @Test
    fun laVozDeUnaPulsacionTieneSuPropioMinimoCorto() {
        assertEquals("600 ms", 600L, Umbral.MINIMO_ENTRE_PULSACIONES_MS)
        assertTrue("y es menos que el minimo de siempre", Umbral.MINIMO_ENTRE_PULSACIONES_MS < 2000L)
    }

    @Test
    fun seMantieneLaUltimaLecturaBuenaConSusTresLimites() {
        // Cuando la lectura se va, no se enseña el disparate: se sigue enseñando
        // la ultima buena de esa misma cuerda. Es lo que hace chromatic-tuner
        // ("hold the last reading") y lo que recomienda Bristow-Johnson.
        val m = Mantener()
        assertTrue("sin nada guardado no hay nada que mantener", m.vigente(1000L, 0) == null)
        m.guardar(cents = 2.0, detalle = "+2 cents, 82.4 Hz", aviso = Aviso.AFINADA, cuerda = 0, ahoraMs = 1000L)
        val v = m.vigente(1100L, 0)
        assertTrue("con una lectura buena guardada, se mantiene", v != null)
        assertEquals("y es la misma", 2.0, v!!.cents, 0.001)
        assertEquals("y el mismo aviso", Aviso.AFINADA, v.aviso)
        assertTrue("pero no para otra cuerda", m.vigente(1100L, 1) == null)
        assertTrue("y caduca a los 1,5 s", m.vigente(2600L, 0) == null)
        m.guardar(cents = 2.0, detalle = "+2 cents", aviso = Aviso.AFINADA, cuerda = 0, ahoraMs = 5000L)
        m.olvidar()
        assertTrue("y se suelta cuando toca", m.vigente(5100L, 0) == null)
    }

    @Test
    fun mantenerNoCreaAvisosNuevos() {
        // No puede colarse un "afinada" falso: mantener solo repite un aviso que
        // ya estaba confirmado, y no lo vuelve a anunciar.
        val m = Mantener()
        m.guardar(cents = 1.0, detalle = "+1 cents", aviso = Aviso.NINGUNO, cuerda = 2, ahoraMs = 1000L)
        assertEquals("devuelve el aviso que ya habia, no otro", Aviso.NINGUNO, m.vigente(1100L, 2)!!.aviso)
        assertEquals("y los cents que ya habia", 1.0, m.vigente(1100L, 2)!!.cents, 0.001)
    }

    @Test
    fun laVarianteDeAvisoVaYVuelve() {
        // El ajuste que Jose aprobo el 28 de diciembre: una linea que dice
        // "Aviso: notas" y al tocar pasa a "Aviso: pitido". Dos valores, y
        // vuelve. Los nombres son los que se oyen en el lector de pantalla.
        assertEquals("de fabrica, notas", "notas", VarianteAviso.NOTAS.nombre)
        assertEquals("el otro valor es pitido", "pitido", VarianteAviso.PITIDO.nombre)
        assertEquals("notas pasa a pitido", VarianteAviso.PITIDO, VarianteAviso.NOTAS.siguiente())
        assertEquals("pitido pasa a estrobo", VarianteAviso.ESTROBO, VarianteAviso.PITIDO.siguiente())
        assertEquals("y estrobo vuelve a notas", VarianteAviso.NOTAS, VarianteAviso.ESTROBO.siguiente())
    }

    @Test
    fun elAvisoDeAfinadaSuenaEnLaNotaDeLaCuerdaSubidaDeOctava() {
        // Jose, 29 de diciembre: "lo que hace Twangle es una nota larga con el
        // sonido de la cuerda que esta afinada". El aviso de afinada suena en la
        // nota de la cuerda, subida de octava hasta que el altavoz la da.
        val miGrave = Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 82.41)!!
        assertEquals("el Mi grave, dos octavas arriba", 329.64, fundamentalDe(miGrave), 3.0)
        val la = Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 110.0)!!
        assertEquals("el La, una octava arriba", 440.0, fundamentalDe(la), 3.0)
        val miAgudo = Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 329.63)!!
        assertEquals("el Mi agudo ya esta en la zona: se queda", 329.63, fundamentalDe(miAgudo), 3.0)
        // Sin saber la cuerda sigue habiendo aviso, en el tono de siempre.
        val sinCuerda = Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 0.0)!!
        assertTrue("sin cuerda, el de siempre", fundamentalDe(sinCuerda) > 800.0)
        // Y las notas de subir y bajar no cambian por saber la cuerda.
        val subir = Avisos.muestras(Aviso.BAJA, VarianteAviso.PITIDO, 48000, 82.41)!!
        assertEquals("subir sigue en su tono", 698.46, fundamentalDe(subir), 6.0)
    }

    @Test
    fun elAvisoDeAfinadaSonDosToquesYNoSeLeeMientrasSuena() {
        // El riesgo de tocar la nota de la cuerda: que el microfono oiga el aviso
        // y la app se crea la cuerda afinada. Mientras la app suena no se lee, y
        // la ventana cubre el aviso entero, los dos toques y la cola.
        val m = Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 82.41)!!
        val ms = m.size * 1000L / 48000
        assertEquals("dos toques de 90 y 160 ms, con 50 de separacion", 300L, ms)
        val inicio = 10_000L
        val hasta = inicio + ms + Umbral.COLA_SORDERA_MS
        assertFalse("mientras suena, no se lee", Sorderas.puedeLeer(inicio + ms - 1L, hasta))
        assertTrue("pasada la cola, si", Sorderas.puedeLeer(hasta, hasta))
        // Dos toques: dos tramos con sonido separados por silencio. Se mira la
        // envolvente en ventanas de 5 ms, no la onda, que cruza el cero a cada
        // periodo.
        val paso = 240
        var tramos = 0
        var dentro = false
        var i = 0
        while (i + paso <= m.size) {
            var suma = 0.0
            for (k in i until i + paso) suma += m[k].toDouble() * m[k]
            val rms = sqrt(suma / paso)
            if (rms > 0.01) {
                if (!dentro) { tramos++; dentro = true }
            } else {
                dentro = false
            }
            i += paso
        }
        assertEquals("son dos toques", 2, tramos)
    }

    /** La fundamental de un sonido, por autocorrelacion, para las pruebas del acorde. */
    private fun fundamentalDe(m: FloatArray, fs: Int = 48000): Double {
        var mejorLag = 0
        var mejor = -1.0
        for (lag in (fs / 2000)..(fs / 100)) {
            var suma = 0.0
            var i = 0
            while (i < m.size - lag) {
                suma += m[i].toDouble() * m[i + lag]
                i++
            }
            if (suma > mejor) { mejor = suma; mejorLag = lag }
        }
        return if (mejorLag > 0) fs.toDouble() / mejorLag else 0.0
    }

    @Test
    fun elPitidoNoSeMueveYLasNotasConservanSuAlturaYNivel() {
        // Jose, 28 de diciembre: "no hace falta nada mas, ponlos como debe de ser;
        // y no modifiques el primer sonido, solamente el de pitidos". El pitido
        // sube un tono y medio para salir de la zona donde el altavoz del
        // telefono casi no da nada; las notas se quedan exactamente como estaban,
        // con su altura y su volumen.
        assertEquals(698.46, Avisos.PITIDO_SUBIR.single().frecuencia, 0.01)
        assertEquals(1046.50, Avisos.PITIDO_BAJAR.single().frecuencia, 0.01)
        assertEquals(880.00, Avisos.PITIDO_AFINADA[0].frecuencia, 0.01)
        assertEquals(880.00, Avisos.PITIDO_AFINADA[1].frecuencia, 0.01)
        assertTrue(
            "la direccion sigue por altura: subir mas grave que bajar",
            Avisos.PITIDO_SUBIR.single().frecuencia < Avisos.PITIDO_BAJAR.single().frecuencia
        )
        assertTrue(
            "y afinada en medio",
            Avisos.PITIDO_SUBIR.single().frecuencia < Avisos.PITIDO_AFINADA[0].frecuencia &&
                Avisos.PITIDO_AFINADA[0].frecuencia < Avisos.PITIDO_BAJAR.single().frecuencia
        )
        // Duraciones de hoy.
        assertEquals(250, Avisos.PITIDO_SUBIR.single().ms)
        assertEquals(250, Avisos.PITIDO_BAJAR.single().ms)
        assertEquals(listOf(90, 160), Avisos.PITIDO_AFINADA.map { it.ms })
        // Y las notas, intactas: alturas, duraciones y nivel.
        assertEquals(listOf(659.26), Avisos.SUBIR.map { it.frecuencia })
        assertEquals(listOf(783.99), Avisos.BAJAR.map { it.frecuencia })
        assertEquals(listOf(880.00, 880.00), Avisos.AFINADA.map { it.frecuencia })
        assertEquals(listOf(250), Avisos.SUBIR.map { it.ms })
        assertEquals(listOf(90, 180), Avisos.AFINADA.map { it.ms })
        assertEquals("el nivel de las notas, 3 dB arriba el 30 de diciembre", 0.15 * Avisos.GANANCIA_AVISOS, Avisos.NIVEL, 0.0001)
        assertEquals("y el del pitido, los mismos 3 dB", 0.14 * Avisos.GANANCIA_AVISOS, Avisos.NIVEL_PITIDO, 0.0001)
    }

    @Test
    fun elPitidoSuenaDistintoDeLasNotas() {
        // La variante tiene que cambiar lo que suena, no solo la etiqueta. La
        // forma es la misma en las dos desde el 29 de diciembre: un toque para
        // subir o bajar y dos para afinada. Lo que cambia es el timbre, la
        // altura y el nivel. Desde el 30 de diciembre las dos variantes duran
        // lo mismo: 250 ms en subir y bajar.
        for (aviso in listOf(Aviso.BAJA, Aviso.ALTA)) {
            val notas = Avisos.muestras(aviso, VarianteAviso.NOTAS)!!
            val pitido = Avisos.muestras(aviso, VarianteAviso.PITIDO)!!
            assertFalse("la variante cambia el sonido de " + aviso, notas.contentEquals(pitido))
            assertEquals(
                "el pitido de " + aviso + " dura lo mismo que su nota",
                notas.size, pitido.size
            )
        }
        // Afinada: los dos son dos toques, y suenan distinto.
        assertFalse(
            "afinada suena distinto en cada variante",
            Avisos.muestras(Aviso.AFINADA, VarianteAviso.NOTAS)!!.contentEquals(
                Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO)
            )
        )
        // El pitido va sin armonicos y a su nivel: se mide lo que suena.
        val pitido = Avisos.muestras(Aviso.BAJA, VarianteAviso.PITIDO)!!
        var suma = 0.0
        var cuentan = 0
        for (v in pitido) {
            if (v != 0f) {
                suma += v.toDouble() * v
                cuentan++
            }
        }
        assertEquals("el pitido queda en su nivel", Avisos.NIVEL_PITIDO, sqrt(suma / cuentan), 0.005)
        // Y los avisos que no suenan siguen sin sonar en las dos variantes.
        for (aviso in listOf(Aviso.NINGUNO, Aviso.SILENCIO, Aviso.INESTABLE)) {
            assertTrue("sin sonido propio en notas: " + aviso, Avisos.muestras(aviso, VarianteAviso.NOTAS) == null)
            assertTrue("sin sonido propio en pitido: " + aviso, Avisos.muestras(aviso, VarianteAviso.PITIDO) == null)
        }
    }

    @Test
    fun elAvisoDeAfinadaSuenaEnLaNotaDeLaCuerdaEnLasDosVariantes() {
        // Jose, 29 de diciembre: "el cambio de la nota de referencia va en LAS
        // DOS variantes, no solo en la de pitidos... en las dos, el aviso de
        // afinada toca la nota de la cuerda dos veces, con la misma logica de
        // octava y armonicos".
        for (v in listOf(VarianteAviso.NOTAS, VarianteAviso.PITIDO)) {
            val miGrave = Avisos.muestras(Aviso.AFINADA, v, 48000, 82.41)!!
            assertEquals("el Mi grave, dos octavas arriba, en " + v, 329.64, fundamentalDe(miGrave), 3.0)
            val la = Avisos.muestras(Aviso.AFINADA, v, 48000, 110.0)!!
            assertEquals("el La, una octava arriba, en " + v, 440.0, fundamentalDe(la), 3.0)
            val miAgudo = Avisos.muestras(Aviso.AFINADA, v, 48000, 329.63)!!
            assertEquals("el Mi agudo se queda donde esta, en " + v, 329.63, fundamentalDe(miAgudo), 3.0)
            assertEquals("dos toques en " + v, 2, contarToques(miGrave))
            // El nivel es el de cada variante, mas lo que sube la afinada de la
            // cuerda (4 dB, ver [Avisos.SUBIDA_AFINADA_DB]).
            val nivel = if (v == VarianteAviso.PITIDO) Avisos.NIVEL_PITIDO else Avisos.NIVEL
            assertEquals("el nivel de " + v, nivel * Avisos.GANANCIA_AFINADA, valorEficaz(miGrave), 0.005)
        }
        // Saber la cuerda no cambia subir ni bajar, en ninguna de las dos.
        for (v in listOf(VarianteAviso.NOTAS, VarianteAviso.PITIDO)) {
            for (aviso in listOf(Aviso.BAJA, Aviso.ALTA)) {
                assertTrue(
                    "saber la cuerda no cambia " + aviso + " en " + v,
                    Avisos.muestras(aviso, v, 48000, 82.41)!!.contentEquals(Avisos.muestras(aviso, v, 48000))
                )
            }
        }
        // Y sin saber la cuerda, las dos siguen con su aviso de siempre.
        assertTrue(
            "notas sin cuerda: las tres de siempre",
            Avisos.muestras(Aviso.AFINADA, VarianteAviso.NOTAS, 48000, 0.0)!!.contentEquals(Avisos.muestras(Avisos.AFINADA))
        )
        assertTrue(
            "pitido sin cuerda: los dos de siempre",
            Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 0.0)!!.contentEquals(Avisos.muestras(Avisos.PITIDO_AFINADA, 48000, Avisos.NIVEL_PITIDO, Avisos.ARMONICOS_PITIDO, Avisos.SEPARACION_PITIDO_MS))
        )
    }

    @Test
    fun lasCuerdasSeRepartenEnFilasDeTresYSeLeenEnOrden() {
        // Jose, 29 de diciembre: las cuerdas de izquierda a derecha, tres por
        // fila. Seis cuerdas son dos filas de tres; el bajo de cinco, tres y
        // dos; el de cuatro, dos y dos.
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4, 5)), Rotulos.filas(6))
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4)), Rotulos.filas(5))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), Rotulos.filas(4))
        assertEquals(listOf(listOf(0, 1, 2)), Rotulos.filas(3))
        assertEquals(listOf(listOf(0, 1)), Rotulos.filas(2))
        assertEquals(listOf(listOf(0)), Rotulos.filas(1))
        assertTrue("sin cuerdas no hay filas", Rotulos.filas(0).isEmpty())
        for (n in 1..12) {
            val filas = Rotulos.filas(n)
            assertEquals("no se pierde ni se repite ninguna con " + n, n, filas.sumOf { it.size })
            assertEquals("y salen en orden con " + n, (0 until n).toList(), filas.flatten())
            for (f in filas) {
                assertTrue("ninguna fila pasa de tres con " + n, f.size <= Rotulos.POR_FILA)
            }
            assertTrue(
                "las filas quedan parejas con " + n,
                filas.maxOf { it.size } - filas.minOf { it.size } <= 1
            )
        }
    }

    @Test
    fun elBotonMuestraLoQueCabeYElLectorDiceLaFraseCompleta() {
        // El boton dice "1 Mi 4"; el lector dice "Cuerda 1, Mi 4, elegida". La
        // palabra "Cuerda" y el estado viven solo en lo que se oye, que es lo que
        // deja sitio para que el nombre quepa con letra grande.
        val miAgudo = Afinaciones.guitarra.cuerdas[5]
        assertEquals(1, miAgudo.numero)
        assertEquals("Mi 4", miAgudo.nota)
        assertEquals("1 Mi 4", Rotulos.corta(miAgudo))
        assertEquals("Cuerda 1, Mi 4", Rotulos.descripcion(miAgudo, ""))
        assertEquals("Cuerda 1, Mi 4, elegida", Rotulos.descripcion(miAgudo, ", elegida"))
        assertEquals("Cuerda 1, Mi 4, tono sonando", Rotulos.descripcion(miAgudo, ", tono sonando"))
        assertEquals("Es la cuerda 1, Mi 4", Rotulos.descripcionAuto(miAgudo, false))
        assertEquals("Es la cuerda 1, Mi 4, elegida", Rotulos.descripcionAuto(miAgudo, true))
        // Y en todas las cuerdas de la guitarra: numero primero, sin la palabra.
        for (c in Afinaciones.guitarra.cuerdas) {
            assertTrue(
                "empieza por el numero: " + c.nota,
                Rotulos.corta(c).startsWith(c.numero.toString() + " ")
            )
            assertFalse("la palabra Cuerda no va en el boton", Rotulos.corta(c).contains("Cuerda"))
            assertTrue(
                "el lector si la dice: " + c.nota,
                Rotulos.descripcion(c, "").startsWith("Cuerda " + c.numero + ", ")
            )
        }
    }

    @Test
    fun elAvisoDeAfinadaLlevaElTimbreDeSuVariante() {
        // La nota y la octava son las mismas en las dos. Lo que cambia es el
        // timbre: las notas con sus cinco armonicos, el pitido con los tres del
        // acorde. Jose eligio el de cinco despues de oirlos.
        var f = 82.41
        while (f < Avisos.PISO_ACORDE_HZ) f *= 2.0
        val toquesNotas = listOf(
            NotaAviso(f, Avisos.AFINADA_CORTA_MS, 1.0), NotaAviso(f, Avisos.AFINADA_LARGA_MS, 0.85)
        )
        val toquesPitido = listOf(
            NotaAviso(f, Avisos.AFINADA_CORTA_MS, 1.0),
            NotaAviso(f, Avisos.AFINADA_LARGA_PITIDO_MS, 0.85)
        )
        assertTrue(
            "las notas, con su timbre de cinco armonicos",
            Avisos.muestras(Aviso.AFINADA, VarianteAviso.NOTAS, 48000, 82.41)!!.contentEquals(
                Avisos.muestras(
                    toquesNotas, 48000, Avisos.NIVEL * Avisos.GANANCIA_AFINADA,
                    Avisos.ARMONICOS, Avisos.SEPARACION_MS
                )
            )
        )
        assertTrue(
            "el pitido, con los tres del acorde",
            Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 82.41)!!.contentEquals(
                Avisos.muestras(
                    toquesPitido, 48000, Avisos.NIVEL_PITIDO * Avisos.GANANCIA_AFINADA,
                    Avisos.ARMONICOS_ACORDE, Avisos.SEPARACION_PITIDO_MS
                )
            )
        )
        assertFalse(
            "y no son el mismo sonido",
            Avisos.muestras(Aviso.AFINADA, VarianteAviso.NOTAS, 48000, 82.41)!!.contentEquals(
                Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 82.41)
            )
        )
        // De cinco parciales no se pasa: mas alla no mejora la altura.
        assertEquals(5, Avisos.ARMONICOS.size)
    }

    @Test
    fun elEstroboSeAprietaAlAcercarseYSeAflojaAlLlegar() {
        // El modelo de Twangle con el tempo estirado a nuestra ventana: 1,0 s
        // lejos y 1,6 s en el borde. Jose lo aprobo el 29 de diciembre.
        assertEquals("en el borde, el mas lento", 1.6, EstroboSonoro.intervaloS(2.0, 2.0), 0.001)
        assertEquals("a 30 cents, el mas rapido", 1.0, EstroboSonoro.intervaloS(30.0, 2.0), 0.001)
        assertEquals("mas alla de 30 ya no cambia", 1.0, EstroboSonoro.intervaloS(200.0, 2.0), 0.001)
        assertEquals("sin lectura, como lejos", 1.0, EstroboSonoro.intervaloS(Double.NaN, 2.0), 0.001)
        // Cuanto mas lejos, mas seguido.
        var antes = 99.0
        for (c in listOf(2.0, 5.0, 10.0, 20.0, 30.0)) {
            val ahora = EstroboSonoro.intervaloS(c, 2.0)
            assertTrue("no crece al alejarse: " + c, ahora <= antes + 0.0001)
            antes = ahora
        }
        // La duracion acompaña: 0,20 s lejos y 0,34 s cerca, en cinco escalones.
        assertEquals("cerca dura 0,34", 0.34, EstroboSonoro.duracionS(2.0, 2.0), 0.001)
        assertEquals("lejos dura 0,20", 0.20, EstroboSonoro.duracionS(30.0, 2.0), 0.001)
        assertEquals("cinco escalones, el de cerca", 4, EstroboSonoro.nivelDe(2.0, 2.0))
        assertEquals("y el de lejos es cero", 0, EstroboSonoro.nivelDe(30.0, 2.0))
        // Lo que importa para nuestro microfono: entre pulso y pulso tiene que
        // quedar tiempo para decidir. Se cuenta con la cola de sordera de la app.
        for (cents in listOf(2.0, 10.0, 30.0)) {
            val escucha = EstroboSonoro.intervaloS(cents, 2.0) -
                EstroboSonoro.duracionS(cents, 2.0) - Umbral.COLA_SORDERA_MS / 1000.0
            assertTrue(
                "queda escucha de sobra a " + cents + " cents: " + escucha,
                escucha >= Umbral.ESTABLE_MS / 1000.0
            )
        }
    }

    @Test
    fun elPulsoGraveEsUnaSextaArribaYElAgudoUnaOctavaMas() {
        // La grave va una sexta mayor por encima de la cuerda, movida de octava
        // hasta caer entre 305 y 610 Hz: fuera de los parciales de la cuerda y
        // donde el altavoz del telefono la da.
        for (c in Afinaciones.guitarra.cuerdas) {
            val f = Musica.frecuencia(c.midi)
            val grave = EstroboSonoro.graveHz(f)
            assertTrue(
                "en la octava del altavoz: " + c.nota,
                grave >= EstroboSonoro.PISO_HZ && grave < 2.0 * EstroboSonoro.PISO_HZ
            )
            val veces = grave / (f * 5.0 / 3.0)
            assertTrue(
                "una sexta mayor movida de octava: " + c.nota,
                listOf(0.5, 1.0, 2.0, 4.0).any { abs(veces - it) < 1e-9 }
            )
            assertEquals("el agudo, una octava arriba: " + c.nota, 2.0 * grave, EstroboSonoro.agudoHz(f), 1e-9)
        }
    }

    @Test
    fun elPulsoDiceElLadoYElAgudoVaMasFlojo() {
        val objetivo = Musica.frecuencia(40)
        val grave = EstroboSonoro.pulso(objetivo, grave = true, cents = 10.0, borde = 2.0)
        val agudo = EstroboSonoro.pulso(objetivo, grave = false, cents = 10.0, borde = 2.0)
        assertEquals("el grave, en su nota", EstroboSonoro.graveHz(objetivo), fundamentalDe(grave), 4.0)
        assertEquals("el agudo, una octava arriba", EstroboSonoro.agudoHz(objetivo), fundamentalDe(agudo), 8.0)
        // El agudo va 3,7 dB mas flojo, medido como valor eficaz.
        assertEquals(
            "3,7 dB mas flojo",
            EstroboSonoro.AGUDO_RELATIVO,
            valorEficaz(agudo) / valorEficaz(grave),
            0.02
        )
        // Y dura lo que dice: entre 0,20 y 0,34 s.
        val ms = grave.size * 1000L / 48000
        assertTrue("dura entre 200 y 340 ms: " + ms, ms in 200..340)
    }

    @Test
    fun elAcordeDeLlegadaSuenaUnaVezYEsMasLargoQueCualquierPulso() {
        val objetivo = Musica.frecuencia(40)
        val acorde = EstroboSonoro.acorde(objetivo)
        assertEquals("medio segundo", 500L, acorde.size * 1000L / 48000)
        assertTrue(
            "mas largo que el pulso mas largo",
            acorde.size > EstroboSonoro.pulso(objetivo, grave = true, cents = 2.0, borde = 2.0).size
        )
        // Va en la nota de la cuerda, no en la del pulso: Jose, 29 de diciembre,
        // "el acorde final va en la nota de la cuerda, no en un tono generico".
        assertEquals("en la nota de la cuerda", EstroboSonoro.notaDeLaCuerdaHz(objetivo), fundamentalDe(acorde), 4.0)
        assertTrue("que no es la nota del pulso", abs(EstroboSonoro.notaDeLaCuerdaHz(objetivo) - EstroboSonoro.graveHz(objetivo)) > 20.0)
        assertEquals("un solo tramo con sonido, no dos", 1, contarToques(acorde))
        // Y coincide con el afinada de las otras dos variantes, en la misma nota.
        assertEquals(
            "la misma nota que el afinada de notas",
            fundamentalDe(Avisos.muestras(Aviso.AFINADA, VarianteAviso.NOTAS, 48000, objetivo)!!),
            fundamentalDe(acorde),
            4.0
        )
    }

    @Test
    fun laVarianteDeEstroboNoTieneAvisosSueltosYSoloSuenaElAcorde() {
        val objetivo = Musica.frecuencia(40)
        assertTrue(
            "subir no suena suelto: lo lleva el pulso",
            Avisos.muestras(Aviso.BAJA, VarianteAviso.ESTROBO, 48000, objetivo) == null
        )
        assertTrue(
            "bajar tampoco",
            Avisos.muestras(Aviso.ALTA, VarianteAviso.ESTROBO, 48000, objetivo) == null
        )
        assertTrue(
            "el afinada es el acorde",
            Avisos.muestras(Aviso.AFINADA, VarianteAviso.ESTROBO, 48000, objetivo)!!
                .contentEquals(EstroboSonoro.acorde(objetivo))
        )
        // Y las tres variantes dan la vuelta con el boton.
        assertEquals(VarianteAviso.PITIDO, VarianteAviso.NOTAS.siguiente())
        assertEquals(VarianteAviso.ESTROBO, VarianteAviso.PITIDO.siguiente())
        assertEquals(VarianteAviso.NOTAS, VarianteAviso.ESTROBO.siguiente())
        assertEquals("estrobo", VarianteAviso.ESTROBO.nombre)
    }

    @Test
    fun elIndicadorDiceElLadoYElNumeroEnUnaSolaFrase() {
        // Lo que la aguja dibuja no lo lee el lector de pantalla: se dice en una
        // sola frase, con el numero sin signo porque el lado ya lo dice la
        // palabra, y con la frecuencia del detalle sin repetir los cents. Jose
        // lo pregunto el 29 de diciembre.
        assertEquals(
            "Indicador a la izquierda, 12 cents baja, 82.4 Hz.",
            Rotulos.indicador(Aviso.BAJA, -12.4, "+12 cents, 82.4 Hz")
        )
        assertEquals(
            "Indicador a la derecha, 8 cents alta.",
            Rotulos.indicador(Aviso.ALTA, 7.6, "")
        )
        assertEquals(
            "Indicador en el centro, afinada, 82.4 Hz.",
            Rotulos.indicador(Aviso.AFINADA, 2.0, "+2 cents, 82.4 Hz")
        )
        assertEquals("Indicador sin lectura.", Rotulos.indicador(Aviso.SILENCIO, 0.0, ""))
        assertEquals("Indicador sin lectura.", Rotulos.indicador(Aviso.INESTABLE, 3.0, ""))
        assertEquals(
            "Indicador casi en el centro, 41 cents.",
            Rotulos.indicador(Aviso.NINGUNO, -41.0, "")
        )
        // Los cents no se dicen dos veces.
        val frase = Rotulos.indicador(Aviso.BAJA, -12.4, "+12 cents, 82.4 Hz")
        assertEquals("una vez los cents", 1, Regex("cents").findAll(frase).count())
    }

    @Test
    fun laVozDeUnCambioDeEstadoNoEsperaDosSegundos() {
        // Jose, 29 de diciembre: "seria mejor que se leyeran en automatico". El
        // minimo entre dos frases de estado es el corto, el mismo que entre
        // avisos sonoros, y no los dos segundos de las frases normales.
        assertEquals("400 ms entre estados", 400L, Umbral.MINIMO_ENTRE_ESTADOS_MS)
        assertTrue(
            "y menos que el de una pulsacion",
            Umbral.MINIMO_ENTRE_ESTADOS_MS < Umbral.MINIMO_ENTRE_PULSACIONES_MS
        )
        assertEquals(
            "y el mismo que el de los avisos sonoros",
            Umbral.ESTABLE_MS,
            Umbral.MINIMO_ENTRE_ESTADOS_MS
        )
    }

    /** Cuantos tramos con sonido tiene una muestra, en ventanas de 5 ms. */
    private fun contarToques(m: FloatArray): Int {
        val paso = 240
        var tramos = 0
        var dentro = false
        var i = 0
        while (i + paso <= m.size) {
            var suma = 0.0
            for (k in i until paso + i) suma += m[k].toDouble() * m[k]
            if (sqrt(suma / paso) > 0.01) {
                if (!dentro) { tramos++; dentro = true }
            } else {
                dentro = false
            }
            i += paso
        }
        return tramos
    }

    /** El valor eficaz de lo que suena, que es como se miden los niveles. */

    // ------------------------------------------------------------------
    // La guardia de deriva no tapa un salto de octava
    // ------------------------------------------------------------------

    @Test
    fun laCuerdaQueSeMuereNoTapaUnaLecturaDosOctavasArriba() {
        // Jose, 30 de diciembre: con la cuerda 6 (Mi 2) elegida, el registro
        // decia "medida 329.9 Hz, +2401 cents, Afinada". La guardia de deriva
        // devolvia el aviso anterior sin mirar a que distancia estaba la
        // lectura, y el cuarto armonico de una cuerda que decae pasaba por
        // "sigue afinada". Le decia que estaba bien estando dos octavas arriba.
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        assertEquals(Aviso.NINGUNO, e.actualizar(lecturaConNivel(0.5, a2, 0.2), 1000))
        assertEquals(Aviso.AFINADA, e.actualizar(lecturaConNivel(0.5, a2, 0.2), 1400))
        // La cuerda decae y el detector se queda en el cuarto armonico. La
        // mediana tarda en moverse, como en la guitarra de verdad.
        var t = 1400L
        var ultimo = Aviso.AFINADA
        for (i in 1..8) {
            t += 40L
            ultimo = e.actualizar(lecturaConNivel(2401.0, a2, 0.05), t)
        }
        assertTrue("la deriva queda anotada", e.ultimaDeriva)
        assertEquals("y la lectura manda: dos octavas arriba no es afinada", Aviso.ALTA, ultimo)
    }

    @Test
    fun laCuerdaQueSeMuereSiTapaUnaDerivaCorta() {
        // Lo que la guardia tiene que seguir haciendo: una cuerda afinada que se
        // apaga y se va unos cents no cambia de direccion.
        val a2 = Musica.frecuencia(45)
        val e = Estabilidad(Musica.bandaEntra(a2), Musica.bandaSale(a2), Musica.sostenidoMs(a2))
        assertEquals(Aviso.NINGUNO, e.actualizar(lecturaConNivel(0.5, a2, 0.2), 1000))
        assertEquals(Aviso.AFINADA, e.actualizar(lecturaConNivel(0.5, a2, 0.2), 1400))
        var t = 1400L
        var ultimo = Aviso.AFINADA
        for (i in 1..14) {
            t += 40L
            ultimo = e.actualizar(lecturaConNivel(-20.0, a2, 0.05), t)
        }
        assertTrue("la deriva queda anotada", e.ultimaDeriva)
        assertEquals("a 20 cents se sigue diciendo afinada", Aviso.AFINADA, ultimo)
    }

    // ------------------------------------------------------------------
    // Candidatas: la lectura se confirma contra los armonicos que hay
    // ------------------------------------------------------------------

    @Test
    fun elEngancheAlQuintoArmonicoNoSeReportaComoNota() {
        // Jose, 30 de diciembre, con la cuerda 6: 137,35 Hz (+884 cents, "alta"),
        // que es 5/3 del periodo del Mi. Pasa cuando la fundamental y los
        // armonicos bajos se hunden y solo quedan el 5º y el 10º. Medido con una
        // senal asi: el detector de antes daba 137,35 en las 21 lecturas de una
        // pulsacion; ahora dice que no es la cuerda y la app se queda con la
        // ultima buena.
        val f = 82.41
        val n = largo(f)
        val m = FloatArray(n)
        for (k in intArrayOf(5, 10)) {
            val amp = if (k == 5) 1.0 else 0.4
            for (i in 0 until n) {
                val t = i.toDouble() / fs
                m[i] = (m[i] + amp * exp(-0.7 * t) * sin(2.0 * PI * k * f * t)).toFloat()
            }
        }
        for (i in 0 until n) m[i] = (m[i] * 0.5).toFloat()
        val a = medir(m, f)
        assertEquals("no se anuncia como nota: " + a.motivo, EstadoLectura.FUERA, a.estado)
        assertTrue("y lo dice: " + a.motivo, a.motivo.contains("enganche"))
        // La misma cuerda con todos sus armonicos se sigue leyendo igual.
        comprobar("el Mi grave completo", pulsada(f, largo(f)), f, EstadoLectura.CERCA)
    }

    @Test
    fun laPuntuacionPrefiereLaCuerdaYNoSuQuintoArmonico() {
        // Con los doce armonicos del Mi, la verdad explica 12 de 12 y el enganche
        // al 5/3 explica muchos menos.
        val freqs = DoubleArray(12) { 82.41 * (it + 1) }
        val amps = DoubleArray(12) { 1.0 / (it + 1) }
        val verdad = Candidatas.puntuar(82.41, freqs, amps)
        val enganche = Candidatas.puntuar(82.41 * 5.0 / 3.0, freqs, amps)
        assertEquals("12 armonicos", 12, verdad.parciales)
        assertTrue(
            "la verdad explica mas: " + verdad.puntos + " contra " + enganche.puntos,
            verdad.puntos > enganche.puntos
        )
        assertTrue("y se confirma", Candidatas.confirmar(82.41, doubleArrayOf(82.41), freqs, amps).confiable)
        // Los multiplos que explica cada una: la verdad, todos; el enganche, los
        // que caen en el 5 y el 10.
        assertEquals("la verdad explica las doce", 12, Candidatas.explica(82.41, freqs, amps))
        assertTrue(
            "el enganche explica menos: " + Candidatas.explica(82.41 * 5 / 3, freqs, amps),
            Candidatas.explica(82.41 * 5 / 3, freqs, amps) < 12
        )
    }

    @Test
    fun elEngancheSeDescartaAunqueLaPuntuacionLoPrefiera() {
        // Solo el 5º y el 10º por encima del ruido: aqui la puntuacion prefiere el
        // enganche, que es lo que salio en la medicion. Lo que lo descarta es que
        // todas sus parciales son armonicos del objetivo y esta lejos de el.
        val freqs = doubleArrayOf(412.05, 824.10)
        val amps = doubleArrayOf(1.0, 0.4)
        val enganche = Candidatas.confirmar(82.41 * 5.0 / 3.0, doubleArrayOf(82.41), freqs, amps)
        assertFalse("no se confirma: " + enganche.motivo, enganche.confiable)
        assertTrue("y dice por que: " + enganche.motivo, enganche.motivo.contains("enganche"))
        // Una nota muy desafinada de verdad, con sus parciales en otro sitio, si
        // se cree: no son multiplos del objetivo.
        val suyas = doubleArrayOf(61.7, 123.4, 185.1)
        val cuartaAbajo = Candidatas.confirmar(61.7, doubleArrayOf(82.41), suyas, doubleArrayOf(1.0, 0.7, 0.4))
        assertTrue("una cuarta abajo se cree: " + cuartaAbajo.motivo, cuartaAbajo.confiable)
    }

    /** Todas las lecturas de una senal, cuadro a cuadro, como en la app. */
    private fun lecturas(senal: FloatArray, objetivo: Double): List<Analisis> {
        val d = Detector(fs, 1)
        val ventana = Musica.ventana(objetivo, fs)
        val salto = Musica.salto(ventana)
        val salida = ArrayList<Analisis>()
        var inicio = 0
        var ultimo = d.analizar(FloatArray(salto), objetivo)
        while (inicio + salto <= senal.size) {
            val hop = FloatArray(salto)
            System.arraycopy(senal, inicio, hop, 0, salto)
            ultimo = d.analizar(hop, objetivo)
            salida.add(ultimo)
            inicio += salto
        }
        return salida
    }

    @Test
    fun unaCuerdaQueSeApagaNoSeVaAUnSubarmonico() {
        // La cola de una cuerda grave es donde se engancha el detector: los
        // graves se mueren primero y quedan el 5º y el 10º. Jose, 30 de
        // diciembre: "el Mi grave se esta poniendo peor". Lo que no puede pasar
        // es que una lectura que se anuncia este lejos de la cuerda.
        val f = 82.41
        val senal = pulsada(f, (2.0 * fs).toInt())
        var leidas = 0
        for (a in lecturas(senal, f)) {
            val conNota = a.estado == EstadoLectura.BAJA || a.estado == EstadoLectura.ALTA || a.estado == EstadoLectura.CERCA
            if (!conNota) continue
            leidas++
            val cents = Musica.cents(a.f0, f)
            assertTrue(
                "una lectura anunciada se fue a " + cents + " cents (" + a.f0 + " Hz)",
                abs(cents) <= 60.0 || abs(abs(cents) - 1200.0) <= 60.0
            )
        }
        assertTrue("y la cuerda si se leyo", leidas > 10)
    }

    @Test
    fun dosCuerdasALaVezNoInventanUnaTercera() {
        // El Mi grave y el Si de la segunda sonando juntos: lo que se anuncie
        // tiene que ser una de las dos, no una frecuencia que no es de ninguna.
        val mi = 82.41
        val si = 246.94
        val a = pulsada(mi, (1.2 * fs).toInt(), semilla = 5)
        val b = pulsada(si, (1.2 * fs).toInt(), semilla = 9)
        val mezcla = FloatArray(a.size) { (0.6f * a[it] + 0.6f * b[it]).toFloat() }
        for (x in lecturas(mezcla, mi)) {
            val conNota = x.estado == EstadoLectura.BAJA || x.estado == EstadoLectura.ALTA || x.estado == EstadoLectura.CERCA
            if (!conNota) continue
            val cMi = abs(Musica.cents(x.f0, mi))
            val cSi = abs(Musica.cents(x.f0, si))
            assertTrue(
                "se anadio " + x.f0 + " Hz, que no es ni el Mi ni el Si",
                cMi <= 60.0 || cSi <= 60.0 || abs(cMi - 1200.0) <= 60.0 || abs(cSi - 1200.0) <= 60.0
            )
        }
    }

    @Test
    fun elBajoGraveSeSigueLeyendo() {
        // El Mi 1 del bajo son 41,2 Hz: es donde el detector diezma y donde la
        // ventana es mas larga. La comprobacion nueva no puede comerselo.
        val f = Musica.frecuencia(28)
        assertEquals("el Mi 1 del bajo", 41.20, f, 0.01)
        comprobar("el Mi 1 del bajo", pulsada(f, largo(f)), f, EstadoLectura.CERCA, 8.0)
    }

    @Test
    fun unaCuerdaMuyDesafinadaSigueSiendoLaCuerda() {
        // La regla 3 descarta un enganche porque sus parciales son todas del
        // objetivo. Una cuerda de verdad muy desafinada tiene sus parciales en
        // otro sitio, asi que se tiene que seguir leyendo, y decir que esta baja.
        val f = 82.41
        for (cents in listOf(-300.0, -500.0, 300.0)) {
            val otra = f * 2.0.pow(cents / 1200.0)
            val a = medir(pulsada(otra, largo(f)), f)
            val esperado = if (cents < 0) EstadoLectura.BAJA else EstadoLectura.ALTA
            assertEquals("a " + cents + " cents: estado (" + a.motivo + ")", esperado, a.estado)
            assertEquals("a " + cents + " cents: la frecuencia", otra, a.f0, otra * 0.01)
        }
    }

    // ------------------------------------------------------------------
    // Pulsaciones: el rebote del pitido no es un toque
    // ------------------------------------------------------------------

    @Test
    fun elReboteDelPitidoNoCuentaComoPulsacion() {
        // El pitido empezo en 1000 y dura hasta 1250 (sonido mas cola).
        val hasta = 1250L
        assertFalse("durante el pitido, no", Pulsaciones.esReal(1000, hasta))
        assertFalse("en la cola, no", Pulsaciones.esReal(1250, hasta))
        assertFalse("justo al acabar, tampoco: es el rebote", Pulsaciones.esReal(1300, hasta))
        assertFalse("con la guarda a medias, tampoco", Pulsaciones.esReal(1499, hasta))
    }

    @Test
    fun elToqueDeVerdadQueVieneDespuesDelPitidoSiCuenta() {
        // Lo que Jose pidio el 28 de diciembre: cada pulsacion tiene su
        // confirmacion. Cortar el bucle no puede quitarsela.
        val hasta = 1250L
        assertTrue("pasada la guarda, cuenta", Pulsaciones.esReal(1500, hasta))
        assertTrue("y mas tarde tambien", Pulsaciones.esReal(4000, hasta))
        assertTrue("sin pitido de por medio, todo cuenta", Pulsaciones.esReal(1000, 0L))
        assertTrue("al arrancar la app, todo cuenta", Pulsaciones.esReal(0, 0L))
    }

    @Test
    fun laGuardaDePulsacionEsMasCortaQueUnaReaccionHumana() {
        // Si la guarda fuese larga se comeria el toque de verdad que llega
        // justo despues de oir el pitido. 250 ms es menos que el tiempo de
        // reaccion de una persona a un sonido.
        assertTrue("la guarda no pasa de un cuarto de segundo", Pulsaciones.GUARDA_MS <= 250L)
    }

    @Test
    fun elPitidoMasAltoSigueSinContarComoPulsacion() {
        // Jose, 30 de diciembre, al aprobar que la afinada suba 4 dB: "quiero la
        // prueba igual para dejar fijado que un pitido mas alto sigue sin contar
        // como pulsacion". La guarda es de tiempo y no de nivel, asi que subir el
        // pitido no puede reabrir el bucle; esto lo deja escrito.
        val pitido = Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO, 48000, 82.41)!!
        // El pitido nuevo suena lo que dice la constante: si alguien lo vuelve a
        // bajar, la prueba se entera.
        assertEquals(
            "el pitido de afinada va en su nivel mas los 4 dB",
            Avisos.NIVEL_PITIDO * Avisos.GANANCIA_AFINADA, valorEficaz(pitido), 0.005
        )
        val duracionMs = pitido.size * 1000L / 48000
        val empieza = 1000L
        // La app se considera sorda desde que empieza el pitido hasta que su
        // cola se apaga en el altavoz.
        val hasta = empieza + duracionMs + Umbral.COLA_SORDERA_MS
        for (t in listOf(empieza, empieza + duracionMs / 2, empieza + duracionMs, hasta - 1)) {
            assertFalse("dentro del pitido nuevo no es un toque: " + t, Pulsaciones.esReal(t, hasta))
        }
        assertFalse("el rebote tampoco", Pulsaciones.esReal(hasta, hasta))
        assertFalse("ni con la guarda a medias", Pulsaciones.esReal(hasta + Pulsaciones.GUARDA_MS - 1, hasta))
        assertTrue("pasada la guarda, el toque de verdad si cuenta", Pulsaciones.esReal(hasta + Pulsaciones.GUARDA_MS, hasta))
    }

    @Test
    fun elPitidoDeSubirYBajarDeDoscientosCincuentaMilisegundosTampocoCuenta() {
        // El pitido de subir y bajar crecio de 120 a 250 ms el 30 de diciembre.
        // La guarda es de tiempo y no de nivel, pero la ventana de sordera sale
        // de lo que dura el sonido: cuanto mas largo el pitido, mas tarde empieza
        // a contar un toque. Esto fija la cuenta con la duracion nueva.
        val pitido = Avisos.muestras(Aviso.BAJA, VarianteAviso.PITIDO)!!
        assertEquals("250 ms de pitido", 250, pitido.size * 1000 / 48000)
        assertEquals("en el nivel nuevo", Avisos.NIVEL_PITIDO, valorEficaz(pitido), 0.005)
        val empieza = 2000L
        val hasta = empieza + pitido.size * 1000L / 48000 + Umbral.COLA_SORDERA_MS
        assertEquals("sordo hasta el final del pitido mas la cola", 2400L, hasta)
        assertFalse("durante el pitido no", Pulsaciones.esReal(empieza + 100, hasta))
        assertFalse("ni en la cola", Pulsaciones.esReal(hasta, hasta))
        assertFalse("ni con la guarda a medias", Pulsaciones.esReal(hasta + Pulsaciones.GUARDA_MS - 1, hasta))
        assertTrue("pasada la guarda, el toque cuenta", Pulsaciones.esReal(hasta + Pulsaciones.GUARDA_MS, hasta))
        // Y el afinada de pitidos, que dura mas (280 ms), tampoco.
        val afinada = Avisos.muestras(Aviso.AFINADA, VarianteAviso.PITIDO)!!
        val hastaAfinada = empieza + afinada.size * 1000L / 48000 + Umbral.COLA_SORDERA_MS
        assertFalse("el afinada, tampoco", Pulsaciones.esReal(hastaAfinada + Pulsaciones.GUARDA_MS - 1, hastaAfinada))
        assertTrue("y pasada su guarda, si", Pulsaciones.esReal(hastaAfinada + Pulsaciones.GUARDA_MS, hastaAfinada))
    }

    @Test
    fun elAvisoDeAfinadaDeLaCuerdaSubeCuatroDecibelios() {
        // Jose, 30 de diciembre: "el afinada de las cuerdas graves 4 dB arriba".
        // Es el unico aviso que suena en la nota de la cuerda, entre 330 y 590
        // Hz, mientras subir y bajar suenan en 659 y 784: a la misma amplitud lo
        // grave se oye menos (ISO 226 pide +4,4 dB en 330 Hz contra 659 a 60
        // fon). La subida va en las dos variantes y en las seis cuerdas.
        assertEquals(4.0, Avisos.SUBIDA_AFINADA_DB, 0.0001)
        val cuerdas = listOf(82.41, 110.0, 146.83, 196.0, 246.94, 329.63)
        for (v in listOf(VarianteAviso.NOTAS, VarianteAviso.PITIDO)) {
            val pitido = v == VarianteAviso.PITIDO
            val base = if (pitido) Avisos.NIVEL_PITIDO else Avisos.NIVEL
            val armonicos = if (pitido) Avisos.ARMONICOS_ACORDE else Avisos.ARMONICOS
            val separacion = if (pitido) Avisos.SEPARACION_PITIDO_MS else Avisos.SEPARACION_MS
            for (hz in cuerdas) {
                var f = hz
                while (f < Avisos.PISO_ACORDE_HZ) f *= 2.0
                val toques = listOf(NotaAviso(f, 90, 1.0), NotaAviso(f, 140, 0.85))
                val sinSubir = Avisos.muestras(toques, 48000, base, armonicos, separacion)
                val subido = Avisos.muestras(Aviso.AFINADA, v, 48000, hz)!!
                assertEquals(
                    "la afinada de " + hz + " Hz en " + v,
                    4.0, 20.0 * log10(valorEficaz(subido) / valorEficaz(sinSubir)), 0.05
                )
            }
        }
        // Y subir y bajar se quedan donde estaban, en las dos variantes.
        for (v in listOf(VarianteAviso.NOTAS, VarianteAviso.PITIDO)) {
            val base = if (v == VarianteAviso.PITIDO) Avisos.NIVEL_PITIDO else Avisos.NIVEL
            for (aviso in listOf(Aviso.BAJA, Aviso.ALTA)) {
                assertEquals(
                    "el nivel de " + aviso + " en " + v + " no se toca",
                    base, valorEficaz(Avisos.muestras(aviso, v, 48000, 82.41)!!), 0.005
                )
            }
        }
    }


    // ------------------------------------------------------------------
    // El numero grande de debajo de la caja
    // ------------------------------------------------------------------

    @Test
    fun elNumeroGrandeLlevaSignoYNoMienteSinLectura() {
        assertEquals("+3", Rotulos.centsGrande(Aviso.ALTA, 3.2))
        assertEquals("-7", Rotulos.centsGrande(Aviso.BAJA, -6.6))
        assertEquals("0", Rotulos.centsGrande(Aviso.AFINADA, 0.4))
        assertEquals("sin lectura no se pone un cero", "", Rotulos.centsGrande(Aviso.SILENCIO, 0.0))
        assertEquals("", Rotulos.centsGrande(Aviso.INESTABLE, 0.0))
    }

    @Test
    fun laFrecuenciaSeSeparaDeLosCents() {
        assertEquals("110.0 Hz", Rotulos.soloHz("+3 cents, 110.0 Hz"))
        assertEquals("82.4 Hz", Rotulos.soloHz("-12 cents, 82.4 Hz"))
        assertEquals("sin detalle no inventa nada", "", Rotulos.soloHz(""))
        // Lo que no trae la forma esperada se deja tal cual: mejor eso que perderlo.
        assertEquals("110.0 Hz", Rotulos.soloHz("110.0 Hz"))
    }

    @Test
    fun laFraseDelLectorSigueLlevandoLaFrecuencia() {
        // El renglon grande es solo visual: el lector tiene que seguir oyendo
        // la frase entera, con la frecuencia.
        val frase = Rotulos.indicador(Aviso.BAJA, -12.0, "-12 cents, 82.4 Hz")
        assertTrue(frase.contains("12 cents baja"))
        assertTrue(frase.contains("82.4 Hz"))
    }

    private fun valorEficaz(m: FloatArray): Double {
        var suma = 0.0
        var cuentan = 0
        for (v in m) {
            if (v != 0f) {
                suma += v.toDouble() * v
                cuentan++
            }
        }
        return if (cuentan == 0) 0.0 else sqrt(suma / cuentan)
    }
}

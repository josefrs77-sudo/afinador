package com.joseflores.afinador

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Lo que la app puede decir de una cuerda en un instante. */
enum class EstadoLectura { SILENCIO, BAJA, ALTA, CERCA, FUERA }

data class Parcial(val frecuencia: Double, val amplitud: Double)

data class Analisis(
    val estado: EstadoLectura,
    val f0: Double,
    val cents: Double,
    val claridad: Double,
    val aperiodicidad: Double,
    val f0Nsdf: Double,
    val f0Yin: Double,
    val f0Twm: Double,
    val rms: Double,
    val rmsEntrada: Double,
    val motivo: String,
    val ventana: Int,
    val fsAnalisis: Int,
    /** La nota acaba de entrar: todavia se esta descartando el ataque. */
    val enAtaque: Boolean = false,
    /** En el modo automatico, la cuerda en la que cae la lectura (-1 en el modo Sonidos). */
    val indiceCuerda: Int = -1,
    /** Que parte de la energia de los parciales cae en armonicos de la nota. Solo para el diagnostico. */
    val pureza: Double = 0.0,
    /** Si el nivel de entrada supera la puerta de ruido del cuarto. */
    val haySonido: Boolean = false,
    /** La puerta de ruido en dBFS que se aplico en este cuadro. */
    val puertaDb: Double = 0.0,
    /** Si este cuadro trae una pulsacion nueva. */
    val pulsacion: Boolean = false
)

/**
 * Motor de deteccion, en flujo: se le entregan las muestras nuevas y el va
 * guardando la ultima ventana ya filtrada. Filtrar en flujo (y no ventana por
 * ventana) importa: un filtro con estado aplicado a ventanas que se solapan
 * arranca cada ventana con un estado que no le corresponde, y su transitorio
 * descoloca la lectura varios cents.
 *
 * El orden: limpieza (zumbido, zona de la cuerda), aplanado del espectro, dos
 * estimaciones independientes (NSDF y YIN), comprobacion de que coincidan y,
 * al final, desajuste bidireccional para decidir cual de las candidatas explica
 * mejor los armonicos. Si no hay acuerdo, no se inventa nada.
 */
class Detector(
    private val fs: Int = 48000,
    private val modoBlanqueo: Int = 1,
    /**
     * Modo automatico: no se sabe que cuerda suena, asi que no se puede acotar
     * el periodo por la nota elegida. Se abre el rango hasta 600 Hz. El precio
     * es que el error de octava es mas probable, y por eso el modo automatico
     * dice siempre que nota cree oir y deja corregirla.
     */
    private val rangoAmplio: Boolean = false,
    /**
     * Hasta donde se busca en el modo automatico. En el modo armonico el techo
     * sube una octava: el armonico de la primera cuerda de la guitarra ya esta
     * en 659 Hz.
     */
    private val techoAmplio: Double = 600.0,
    /**
     * Las frecuencias de las cuerdas de la afinacion, en orden. Con la lista
     * vacia el detector trabaja contra un solo objetivo (modo Sonidos); con la
     * lista puesta (modo Automatico) la lectura se compara con la cuerda en la
     * que cae, probando la mitad y el doble del periodo.
     */
    private val cuerdas: DoubleArray = doubleArrayOf()
) {

    /**
     * Piso de senal para creer que hay una nota. Con sensibilidad Alta baja:
     * una guitarra callada o desenchufada llega mas floja al microfono.
     */
    private val pisoRms: Double get() = Umbral.PISO_RMS * Umbral.sensibilidad.factor
    private val claridadMinima = 0.78
    private val picoRelativo = 0.90
    private val umbralYin = 0.16
    private val acuerdoCents = 10.0

    private var ventana = 0
    private var clave = ""
    private var buffer = DoubleArray(0)
    private var cadena: Cadena? = null
    private var llenado = 0
    private var rmsSuave = 0.0
    private var saltarMuestras = 0
    private var esperandoAtaque = false
    /** Muestras que se descartan tras una pulsacion. */
    private val muestrasAtaque = (Umbral.ATAQUE_MS * fs / 1000L).toInt()
    /** Nivel suavizado de los ultimos 0.3 s, para reconocer una pulsacion. */
    private var envolvente = 0.0
    /** El fondo del cuarto aprendido, en dBFS, o null si todavia no se sabe. */
    fun pisoAprendidoDb(): Double? = piso.pisoDb

    /**
     * Que parte del ultimo salto venia recortada a tope (0 a 1).
     *
     * El microfono recorta cuando la cuerda suena muy fuerte y pegada, y una
     * onda recortada es donde el detector se equivoca de octava. Se mide para el
     * diagnostico; todavia no se rechaza ningun cuadro por esto.
     */
    var recorteUltimo: Double = 0.0
        private set

    /** Reloj del detector en segundos, para el piso de ruido. */
    private var relojS = 0.0
    /** La cuerda que se venia leyendo en el modo automatico (-1 si ninguna). */
    private var ultimaCuerda = -1
    /** El fondo del cuarto aprendido mientras no suena nada. */
    private val piso = PisoRuido()

    var depurar = false

    /**
     * Si en la ultima ventana habia sonido aunque la lectura se descartara.
     *
     * Lo usa el fondo del cuarto: un sonido que se descarta por no ser de fiar
     * sigue siendo un sonido, y no puede aprenderse como ruido de fondo. Sin
     * esto, al descartar un enganche el fondo subia hasta el nivel de la cuerda y
     * la compuerta se cerraba: la app dejaba de oir justo lo que estaba afinando.
     */
    private var sonidoAunqueNoSeLea = false

    /** Se llama al cambiar de cuerda: los filtros y el historial arrancan limpios. */
    fun reiniciar() {
        clave = ""
        buffer = DoubleArray(0)
        cadena = null
        llenado = 0
        rmsSuave = 0.0
        saltarMuestras = 0
        esperandoAtaque = false
        envolvente = 0.0
        relojS = 0.0
        ultimaCuerda = -1
        piso.reiniciar()
    }

    /** Entrega muestras nuevas (un salto) y devuelve la lectura de la ventana completa. */
    fun analizar(nuevas: FloatArray, objetivo: Double): Analisis {
        val ventanaNueva = Musica.ventana(objetivo, fs)
        val claveNueva = objetivo.toString() + "|" + ventanaNueva + "|" + fs
        if (claveNueva != clave) {
            clave = claveNueva
            ventana = ventanaNueva
            buffer = DoubleArray(ventana)
            cadena = Cadena(fs, objetivo, fs)
            llenado = 0
            rmsSuave = 0.0
            saltarMuestras = 0
        }
        val filtro = cadena ?: return vacio("sin filtro")

        val cuantas = min(nuevas.size, ventana)
        if (cuantas > 0) {
            System.arraycopy(buffer, cuantas, buffer, 0, ventana - cuantas)
            for (i in 0 until cuantas) {
                buffer[ventana - cuantas + i] = filtro.procesar(nuevas[nuevas.size - cuantas + i].toDouble())
            }
            llenado += cuantas
        }

        var sumaEntrada = 0.0
        var alTope = 0
        for (v in nuevas) {
            sumaEntrada += v.toDouble() * v.toDouble()
            if (abs(v) >= 0.99f) alTope++
        }
        val rmsEntrada = if (nuevas.isNotEmpty()) sqrt(sumaEntrada / nuevas.size) else 0.0
        // Que parte de este salto viene recortada a tope. El microfono de un
        // telefono recorta cuando la cuerda suena fuerte y pegada, y una onda
        // recortada es justo donde el detector se equivoca de octava. Se mide
        // para el diagnostico: todavia no se usa para rechazar nada.
        recorteUltimo = if (nuevas.isNotEmpty()) alTope.toDouble() / nuevas.size else 0.0
        val dt = if (nuevas.isEmpty()) 0.0 else nuevas.size.toDouble() / fs
        relojS += dt

        // El nivel de entrada contra el fondo del cuarto: si no lo supera, no
        // hay nada que analizar. El piso se aprende mientras no suena nada, asi
        // que el mismo ajuste sirve en un cuarto callado y en uno ruidoso.
        val nivelDb = PisoRuido.nivelDb(rmsEntrada)
        val minimoDb = PisoRuido.nivelDb(pisoRms)
        val puertaDb = piso.puertaDb(minimoDb, Umbral.sensibilidad.escala) ?: minimoDb
        val haySonido = nivelDb > puertaDb

        // Una pulsacion se reconoce por el salto del nivel sobre la envolvente
        // de los ultimos 0.3 s, no por un umbral fijo. Asi el ataque se
        // descarta solo cuando de verdad hubo un pulso: los primeros
        // milisegundos no son la cuerda, son el dedo y el tono que arranca alto
        // porque la cuerda estirada tiene mas tension.
        //
        // Y ademas del salto tiene que quedar PULSACION_DB_MINIMO sobre la
        // compuerta: un golpe que apenas la cruza no es una cuerda pulsada.
        val pulsacion = haySonido &&
            rmsEntrada > Umbral.PULSACION_VECES * envolvente &&
            nivelDb - puertaDb >= Umbral.PULSACION_DB_MINIMO
        val k = if (dt > 0.0) 1.0 - kotlin.math.exp(-dt / Umbral.PULSACION_ENVOLVENTE_S) else 1.0
        envolvente = if (envolvente <= 0.0) rmsEntrada else envolvente + (rmsEntrada - envolvente) * k
        if (pulsacion && !esperandoAtaque) {
            saltarMuestras = muestrasAtaque
            esperandoAtaque = true
            llenado = 0
            buffer = DoubleArray(ventana)
        }
        if (llenado < ventana) return vacio("llenando la ventana", rmsEntrada, ataque = esperandoAtaque, haySonido = haySonido, pulsacion = pulsacion, puertaDb = puertaDb)
        if (saltarMuestras > 0) {
            saltarMuestras -= nuevas.size
            return vacio("descartando el ataque", rmsEntrada, ataque = true, haySonido = haySonido, pulsacion = pulsacion, puertaDb = puertaDb)
        }
        if (!haySonido) {
            piso.actualizar(nivelDb, false, relojS)
            // La ventana se mide igual, aunque no se analice. Antes esta rama
            // devolvia el cero de relleno de [vacio] y el renglon del
            // diagnostico decia "rms=0,0000": parecia que el motor no veia la
            // senal, y lo que pasaba es que la entrada no pasaba la compuerta.
            // Jose lo pregunto el 30 de diciembre con el diagnostico en la mano
            // ("por que el analisis ve rms 0 con entrada distinta de cero").
            var sumaCallada = 0.0
            for (v in buffer) sumaCallada += v * v
            return vacio(
                "no hay sonido suficiente", rmsEntrada, sqrt(sumaCallada / ventana),
                ataque = false, haySonido = false, pulsacion = pulsacion, puertaDb = puertaDb
            )
        }

        var sumaFiltrada = 0.0
        for (v in buffer) sumaFiltrada += v * v
        val rms = sqrt(sumaFiltrada / ventana)
        if (rms < pisoRms || rms < rmsEntrada * 0.02) {
            piso.actualizar(nivelDb, false, relojS)
            return vacio("silencio o solo ruido", rmsEntrada, rms, haySonido = haySonido, pulsacion = pulsacion, puertaDb = puertaDb)
        }

        esperandoAtaque = false
        val a = analizarVentana(objetivo, rms, rmsEntrada)
        val conNota = a.estado == EstadoLectura.BAJA || a.estado == EstadoLectura.ALTA ||
            a.estado == EstadoLectura.CERCA || sonidoAunqueNoSeLea
        piso.actualizar(nivelDb, conNota, relojS)
        return a.copy(haySonido = haySonido, pulsacion = pulsacion, puertaDb = puertaDb)
    }

    private fun vacio(
        motivo: String,
        rmsEntrada: Double = 0.0,
        rms: Double = 0.0,
        ataque: Boolean = false,
        haySonido: Boolean = false,
        pulsacion: Boolean = false,
        puertaDb: Double = 0.0
    ): Analisis =
        Analisis(
            EstadoLectura.SILENCIO, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, rms, rmsEntrada,
            motivo, ventana, fs, ataque, haySonido = haySonido, puertaDb = puertaDb, pulsacion = pulsacion
        )

    private fun analizarVentana(objetivo: Double, rms: Double, rmsEntrada: Double): Analisis {
        sonidoAunqueNoSeLea = false
        val factor = if (objetivo >= 60.0) 1 else 2
        val fsAnalisis = fs / factor
        val diezmado = if (factor > 1) diezmar(buffer, factor) else buffer
        val blanco = limpiarEspectro(diezmado)

        val techo = if (rangoAmplio) techoAmplio else objetivo * 2.05
        val tauMin = max(2, (fsAnalisis / techo).toInt())
        // El limite por abajo: en el modo automatico se busca solo hasta una
        // cuarta bajo la cuerda mas grave de la afinacion, como py-tuner
        // (STRING_BELOW): mas abajo, el submultiplo comun de dos cuerdas que
        // resuenan juntas pasaria por una nota.
        val masGrave = if (cuerdas.isNotEmpty()) cuerdas.first() * 0.75 else objetivo * 0.49
        val tauMax = min(diezmado.size / 2 - 2, (fsAnalisis / masGrave).toInt())
        val correlacion = blanco.size - tauMax - 2
        if (tauMax <= tauMin + 16 || correlacion < 256) {
            return Analisis(EstadoLectura.FUERA, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, rms, rmsEntrada, "ventana insuficiente", ventana, fsAnalisis)
        }

        val r = correlacionFija(blanco, correlacion, tauMax)
        val energia = DoubleArray(blanco.size + 1)
        for (i in blanco.indices) energia[i + 1] = energia[i] + blanco[i] * blanco[i]

        val nsdf = DoubleArray(tauMax + 2)
        val diferencia = DoubleArray(tauMax + 2)
        var tau = 1
        while (tau <= tauMax) {
            val m = (energia[correlacion] - energia[0]) + (energia[tau + correlacion] - energia[tau])
            if (m > 1e-12) {
                nsdf[tau] = 2.0 * r[tau] / m
                diferencia[tau] = max(0.0, m - 2.0 * r[tau])
            }
            tau++
        }

        var maximo = 0.0
        tau = tauMin
        while (tau <= tauMax) {
            if (nsdf[tau] > maximo) maximo = nsdf[tau]
            tau++
        }
        if (depurar) println("  [dep] rms=" + rms + " maxNSDF=" + maximo + " tauMin=" + tauMin + " tauMax=" + tauMax + " corr=" + correlacion)
        if (maximo < 0.40) {
            return Analisis(EstadoLectura.SILENCIO, 0.0, 0.0, maximo, 1.0, 0.0, 0.0, 0.0, rms, rmsEntrada, "no hay nota", ventana, fsAnalisis)
        }
        if (maximo < claridadMinima) {
            return Analisis(EstadoLectura.FUERA, 0.0, 0.0, maximo, 1.0, 0.0, 0.0, 0.0, rms, rmsEntrada, "sin periodo claro", ventana, fsAnalisis)
        }

        var elegido = -1
        tau = tauMin + 1
        while (tau < tauMax) {
            if (nsdf[tau] >= picoRelativo * maximo && nsdf[tau] >= nsdf[tau - 1] && nsdf[tau] >= nsdf[tau + 1]) {
                elegido = tau
                break
            }
            tau++
        }
        if (elegido < 0) {
            var mejor = tauMin
            tau = tauMin
            while (tau <= tauMax) {
                if (nsdf[tau] > nsdf[mejor]) mejor = tau
                tau++
            }
            elegido = mejor
        }

        var tauFino = interpolar(elegido, nsdf)
        var k = 6
        while (k >= 2) {
            val centro = (tauFino * k).roundToInt()
            if (centro + 2 < nsdf.size && centro - 2 > tauMin) {
                val margen = max(2, (centro * 0.02).roundToInt())
                var mejorTau = -1
                var mejorValor = 0.0
                var t = max(tauMin + 1, centro - margen)
                while (t <= min(tauMax - 1, centro + margen)) {
                    if (nsdf[t] >= nsdf[t - 1] && nsdf[t] >= nsdf[t + 1] && nsdf[t] > mejorValor) {
                        mejorValor = nsdf[t]
                        mejorTau = t
                    }
                    t++
                }
                if (mejorTau > 0 && mejorValor >= 0.85 * maximo) {
                    tauFino = interpolar(mejorTau, nsdf) / k
                    break
                }
            }
            k--
        }
        val tauPreciso = refinarPeriodo(blanco, correlacion, tauFino, tauMin, tauMax)
        val f0Nsdf = fsAnalisis / tauPreciso

        val yin = DoubleArray(tauMax + 2)
        var acumulado = 0.0
        tau = 1
        while (tau <= tauMax) {
            acumulado += diferencia[tau]
            yin[tau] = if (acumulado > 1e-12) diferencia[tau] * tau / acumulado else 1.0
            tau++
        }
        var tauYin = -1
        tau = tauMin
        while (tau <= tauMax) {
            if (yin[tau] < umbralYin) {
                var m = tau
                while (m + 1 <= tauMax && yin[m + 1] < yin[m]) m++
                tauYin = m
                break
            }
            tau++
        }
        if (tauYin < 0) {
            var mejor = tauMin
            var valor = Double.MAX_VALUE
            tau = tauMin
            while (tau <= tauMax) {
                if (yin[tau] < valor) {
                    valor = yin[tau]
                    mejor = tau
                }
                tau++
            }
            tauYin = mejor
        }
        val aperiodicidad = if (tauYin in 1..tauMax) yin[tauYin] else 1.0
        val tauYinFino = if (tauYin > 1 && tauYin < tauMax) interpolar(tauYin, yin) else tauYin.toDouble()
        val f0Yin = fsAnalisis / refinarPeriodo(blanco, correlacion, tauYinFino, tauMin, tauMax)

        val parciales = buscarParciales(diezmado, fsAnalisis)
        val candidatas = listOf(f0Nsdf, f0Nsdf / 2.0, f0Nsdf * 2.0, objetivo, objetivo / 2.0, objetivo * 2.0)
        val f0Twm = mejorPorDesajuste(candidatas, parciales, objetivo)

        // La lectura se confirma contra los armonicos que hay de verdad (ver
        // [Candidatas]). Un enganche a una fraccion del periodo explica pocos
        // armonicos y no pasa: entonces no se inventa nada y la app se queda con
        // la ultima lectura buena. Jose, 30 de diciembre: "cuando la evidencia es
        // pobre, no cambiar".
        val frecuenciasParciales = DoubleArray(parciales.size) { parciales[it].frecuencia }
        val amplitudesParciales = DoubleArray(parciales.size) { parciales[it].amplitud }
        val decision = Candidatas.confirmar(
            f0Nsdf,
            if (cuerdas.isNotEmpty()) cuerdas else doubleArrayOf(objetivo),
            frecuenciasParciales,
            amplitudesParciales
        )
        if (!decision.confiable) {
            sonidoAunqueNoSeLea = true
            return Analisis(
                EstadoLectura.FUERA, f0Nsdf, 0.0, maximo, aperiodicidad, f0Nsdf, f0Yin, f0Twm,
                rms, rmsEntrada, decision.motivo, ventana, fsAnalisis,
                pureza = purezaArmonica(f0Nsdf, parciales)
            )
        }


        val centsNsdf = Musica.cents(f0Nsdf, objetivo)
        val centsYin = Musica.cents(f0Yin, objetivo)
        val acuerdo = abs(centsNsdf - centsYin) <= acuerdoCents

        val f0 = f0Nsdf
        // El desajuste bidireccional (f0Twm) ya no cambia la lectura: se sigue
        // calculando y se anota en el diagnostico, pero no manda. Su cuenta no
        // penaliza los lugares de armonico vacios, asi que cualquier
        // submultiplo de la nota explica sus armonicos igual de bien: al Mi 4 le
        // daba por buena la mitad de la mitad (el Mi 2). Quien decide la octava
        // es Octava, que compara con las cuerdas de la afinacion.
        val motivo = "ok"

        if (!acuerdo) {
            return Analisis(EstadoLectura.FUERA, f0, Musica.cents(f0, objetivo), maximo, aperiodicidad, f0Nsdf, f0Yin, f0Twm, rms, rmsEntrada, "los dos metodos no coinciden", ventana, fsAnalisis)
        }

        // La pureza armonica ya no decide: se mide y se guarda para el
        // diagnostico. Con el umbral puesto, una sola cuerda limpia se
        // rechazaba, porque una cuerda real no tiene los parciales en los
        // multiplos exactos de su fundamental y porque el aplanado del espectro
        // hace que un pico de ruido cuente como parcial.
        val pureza = purezaArmonica(f0, parciales)

        // La octava se corrige, no se anuncia: la lectura se compara con la
        // cuerda en la que cae (modo automatico) o se pliega a la octava del
        // objetivo (modo Sonidos). Una lectura que no cae en ninguna cuerda de
        // la afinacion no se inventa: se descarta.
        val f0Final: Double
        val cents: Double
        var indiceCuerda = -1
        if (cuerdas.isNotEmpty()) {
            val encaje = Octava.contraCuerdas(f0, cuerdas, ultimaCuerda)
            if (encaje == null) {
                return Analisis(
                    EstadoLectura.FUERA, f0, 0.0, maximo, aperiodicidad, f0Nsdf, f0Yin, f0Twm, rms, rmsEntrada,
                    "no cae en ninguna cuerda de la afinacion", ventana, fsAnalisis, pureza = pureza
                )
            }
            f0Final = encaje.frecuencia
            indiceCuerda = encaje.indice
            cents = encaje.cents
            ultimaCuerda = indiceCuerda
        } else {
            f0Final = Octava.contraObjetivo(f0, objetivo)
            cents = Musica.cents(f0Final, objetivo)
            ultimaCuerda = -1
        }

        val zumbido = abs(Musica.cents(f0Final, 50.0)) < 45.0 || abs(Musica.cents(f0Final, 60.0)) < 45.0
        val objetivoLejos = abs(Musica.cents(objetivo, 50.0)) > 100.0 && abs(Musica.cents(objetivo, 60.0)) > 100.0
        if (zumbido && objetivoLejos) {
            return Analisis(EstadoLectura.SILENCIO, f0Final, cents, maximo, aperiodicidad, f0Nsdf, f0Yin, f0Twm, rms, rmsEntrada, "zumbido de la red", ventana, fsAnalisis, pureza = pureza, indiceCuerda = indiceCuerda)
        }

        // Clasificacion gruesa: quien decide si esta afinada es Estabilidad,
        // con la ventana de [Umbral]. Esto solo separa "por debajo", "por
        // encima" y "cerca" para el resto del flujo.
        val estado = when {
            cents < -5.0 -> EstadoLectura.BAJA
            cents > 5.0 -> EstadoLectura.ALTA
            else -> EstadoLectura.CERCA
        }
        return Analisis(estado, f0Final, cents, maximo, aperiodicidad, f0Nsdf, f0Yin, f0Twm, rms, rmsEntrada, motivo, ventana, fsAnalisis, pureza = pureza, indiceCuerda = indiceCuerda)
    }

    /**
     * Que parte de la energia de los parciales cae en armonicos enteros de la
     * nota elegida. Una cuerda sola da casi 1; dos cuerdas a la vez, bastante
     * menos, porque la mitad de los parciales no son multiplos de la otra.
     */
    private fun purezaArmonica(f0: Double, parciales: List<Parcial>): Double {
        if (f0 <= 0.0 || parciales.isEmpty()) return 0.0
        var total = 0.0
        var enArmonicos = 0.0
        for (p in parciales) {
            total += p.amplitud
            val n = (p.frecuencia / f0).roundToInt()
            if (n < 1) continue
            if (abs(Musica.cents(p.frecuencia, f0 * n)) <= 35.0) enArmonicos += p.amplitud
        }
        return if (total > 0.0) enArmonicos / total else 0.0
    }

    private fun diezmar(x: DoubleArray, factor: Int): DoubleArray {
        val salida = DoubleArray(x.size / factor)
        for (i in salida.indices) salida[i] = x[i * factor]
        return salida
    }

    /**
     * Aplanado del espectro antes de detectar, para que un pico angosto (la
     * resonancia de la caja, un formante) no mande en la lectura.
     *
     * Modo 0: nada. Modo 1: recorte central, el metodo que Rabiner describe
     * como aplanador del espectro y que no tiene los problemas de dividir entre
     * una envolvente. Modo 2: recorte y ademas division acotada por la
     * envolvente.
     */
    private fun limpiarEspectro(x: DoubleArray): DoubleArray {
        if (modoBlanqueo == 0) return x
        var pico = 0.0
        for (v in x) if (abs(v) > pico) pico = abs(v)
        if (pico <= 0.0) return x
        val umbral = pico * 0.30
        val salida = DoubleArray(x.size) { i ->
            val v = x[i]
            when {
                v > umbral -> v - umbral
                v < -umbral -> v + umbral
                else -> 0.0
            }
        }
        if (modoBlanqueo < 2) return salida

        val n = siguientePotenciaDeDos(salida.size)
        if (n < 64) return salida
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (i in 0 until n) {
            val w = 0.5 - 0.5 * cos(2.0 * PI * i / (n - 1))
            re[i] = salida[i] * w
        }
        Fft.transformar(re, im)
        val mitad = n / 2
        val mag = DoubleArray(mitad)
        var maximo = 0.0
        for (i in 0 until mitad) {
            mag[i] = sqrt(re[i] * re[i] + im[i] * im[i])
            if (mag[i] > maximo) maximo = mag[i]
        }
        if (maximo <= 1e-12) return salida
        for (i in 1 until mitad) {
            val radio = max(2, i / 10)
            var suma = 0.0
            var cuenta = 0
            var j = max(1, i - radio)
            val finBucle = min(mitad - 1, i + radio)
            while (j <= finBucle) {
                suma += mag[j]
                cuenta++
                j++
            }
            val env = suma / cuenta
            if (env <= 0.0) continue
            val factor = (maximo * 0.3 / env).coerceIn(0.5, 2.0)
            re[i] *= factor
            im[i] *= factor
            re[n - i] = re[i]
            im[n - i] = -im[i]
        }
        re[0] = 0.0
        im[0] = 0.0
        Fft.inversa(re, im)
        val resultado = DoubleArray(n)
        for (i in 0 until n) resultado[i] = re[i]
        return resultado
    }

    private fun buscarParciales(x: DoubleArray, fsAnalisis: Int): List<Parcial> {
        val n = siguientePotenciaDeDos(x.size)
        val mag = Fft.magnitudes(x, n)
        var maximo = 0.0
        for (m in mag) if (m > maximo) maximo = m
        if (maximo <= 1e-12) return emptyList()
        val salida = ArrayList<Parcial>()
        val limite = min(mag.size - 2, (5000.0 * n / fsAnalisis).toInt())
        var i = 2
        while (i < limite) {
            if (mag[i] > mag[i - 1] && mag[i] >= mag[i + 1] && mag[i] > maximo * 0.02) {
                val den = mag[i - 1] - 2.0 * mag[i] + mag[i + 1]
                val delta = if (abs(den) < 1e-12) 0.0 else 0.5 * (mag[i - 1] - mag[i + 1]) / den
                val f = (i + delta) * fsAnalisis / n
                if (f > 20.0) salida.add(Parcial(f, mag[i] / maximo))
            }
            i++
        }
        salida.sortBy { it.frecuencia }
        return if (salida.size > 40) ArrayList(salida.subList(0, 40)) else salida
    }

    private fun mejorPorDesajuste(candidatas: List<Double>, parciales: List<Parcial>, objetivo: Double): Double {
        if (parciales.size < 3) return 0.0
        var mejor = 0.0
        var mejorError = Double.MAX_VALUE
        for (c in candidatas) {
            if (c < objetivo * 0.45 || c > objetivo * 2.2) continue
            val e = errorDesajuste(c, parciales)
            if (e < mejorError) {
                mejorError = e
                mejor = c
            }
        }
        return mejor
    }

    private fun errorDesajuste(f: Double, parciales: List<Parcial>): Double {
        if (f <= 0.0) return Double.MAX_VALUE
        val maxArmonicos = min(20, (parciales[parciales.size - 1].frecuencia / f).toInt())
        if (maxArmonicos < 2) return Double.MAX_VALUE
        var errorPredicho = 0.0
        var pesoPredicho = 0.0
        for (h in 1..maxArmonicos) {
            val predicho = h * f
            var distancia = Double.MAX_VALUE
            var amplitud = 0.0
            for (p in parciales) {
                val d = abs(p.frecuencia - predicho)
                if (d < distancia) {
                    distancia = d
                    amplitud = p.amplitud
                }
            }
            if (distancia == Double.MAX_VALUE) continue
            errorPredicho += (distancia / predicho) * amplitud
            pesoPredicho += amplitud
        }
        var errorMedido = 0.0
        var pesoMedido = 0.0
        for (p in parciales) {
            val h = max(1, (p.frecuencia / f).roundToInt())
            val relativo = abs(p.frecuencia - h * f) / p.frecuencia
            errorMedido += relativo * p.amplitud
            pesoMedido += p.amplitud
        }
        if (pesoPredicho <= 0.0 || pesoMedido <= 0.0) return Double.MAX_VALUE
        return errorPredicho / pesoPredicho + errorMedido / pesoMedido
    }

    /**
     * Afina el periodo con retardo fraccionario: busca el minimo de la
     * diferencia normalizada con pasos cada vez mas finos. La parabola sola se
     * queda a varios cents en las cuerdas graves.
     */
    private fun refinarPeriodo(x: DoubleArray, w: Int, tau0: Double, tauMin: Int, tauMax: Int): Double {
        var centro = tau0
        var paso = 0.5
        var mejor = tau0
        for (pasada in 0..1) {
            var mejorError = Double.MAX_VALUE
            mejor = centro
            var t = centro - paso * 8
            val hasta = centro + paso * 8
            while (t <= hasta) {
                if (t > tauMin.toDouble() && t < (tauMax - 1).toDouble()) {
                    val e = errorPeriodico(x, w, t)
                    if (e < mejorError) {
                        mejorError = e
                        mejor = t
                    }
                }
                t += paso
            }
            centro = mejor
            paso /= 25.0
        }
        return mejor
    }

    private fun errorPeriodico(x: DoubleArray, w: Int, tau: Double): Double {
        val entero = tau.toInt()
        val frac = tau - entero
        var suma = 0.0
        var energia = 0.0
        for (j in 0 until w) {
            val a = x[j]
            val b = x[entero + j] * (1.0 - frac) + x[entero + j + 1] * frac
            val d = a - b
            suma += d * d
            energia += a * a + b * b
        }
        return if (energia > 1e-12) suma / energia else 1.0
    }

    /** Correlacion cruzada de los primeros w samples con la senal completa, por FFT. */
    private fun correlacionFija(x: DoubleArray, w: Int, tauMax: Int): DoubleArray {
        val n = siguientePotenciaDeDos(w + tauMax + 1)
        val aRe = DoubleArray(n)
        val aIm = DoubleArray(n)
        val bRe = DoubleArray(n)
        val bIm = DoubleArray(n)
        for (i in 0 until min(w, x.size)) aRe[i] = x[i]
        for (i in 0 until min(x.size, n)) bRe[i] = x[i]
        Fft.transformar(aRe, aIm)
        Fft.transformar(bRe, bIm)
        for (i in 0 until n) {
            val ar = aRe[i]
            val ai = aIm[i]
            val br = bRe[i]
            val bi = bIm[i]
            aRe[i] = ar * br + ai * bi
            aIm[i] = ar * bi - ai * br
        }
        Fft.inversa(aRe, aIm)
        return DoubleArray(tauMax + 1) { aRe[it] }
    }

    private fun siguientePotenciaDeDos(n: Int): Int {
        var v = 1
        while (v < n) v *= 2
        return v
    }

    private fun interpolar(indice: Int, valores: DoubleArray): Double {
        if (indice <= 0 || indice >= valores.size - 1) return indice.toDouble()
        val a = valores[indice - 1]
        val b = valores[indice]
        val c = valores[indice + 1]
        val den = a - 2.0 * b + c
        if (abs(den) < 1e-12) return indice.toDouble()
        return indice + 0.5 * (a - c) / den
    }
}

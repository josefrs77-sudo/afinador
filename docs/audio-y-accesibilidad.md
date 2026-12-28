# Audio y accesibilidad: lo que se averiguó antes de tocar el código

Notas de la revisión de documentación y de proyectos parecidos, y qué cambió en
la app por cada hallazgo. El problema que las motivó: al activar el micrófono la
app empezaba a sonar sola, como un zumbido de laboratorio, y no se callaba.

## 1. Afinadores y audio en Android

### Qué hacen otros afinadores

- **Tuner (com.bobek.tuner, Kr0oked/Tuner)**: afinador cromático de F-Droid, muy
  usado y con buena fama. Buscando en su código no aparece `ToneGenerator`,
  `SoundPool` ni `AudioTrack`: no emite sonido. Muestra la desviación en pantalla
  y nada más. Evita el problema entero no sonando mientras escucha.
  https://github.com/Kr0oked/Tuner
- **Intoniva (Majkey25/Intoniva)**: su documento de arquitectura describe
  exactamente las precauciones que hacen falta
  (https://github.com/Majkey25/Intoniva/blob/main/docs/architecture.md):
  - los tonos de referencia se generan en el momento y salen por **el flujo de
    multimedia**;
  - al cambiar de tono, **bajan el volumen antes de soltar el reproductor
    anterior**, para no cortar la onda en seco;
  - al dejar de sonar el tono, **descartan 300 ms de micrófono** para que la cola
    del sonido no entre en el análisis;
  - el aviso de "afinada" es un sonido corto que sale por sonificación de
    notificación, y **excluyen esa ventana del análisis**, "para que la app no se
    afine contra su propio aviso";
  - las lecturas llegan unas 23 veces por segundo y solo se redibuja la pantalla
    del afinador.
- **py-tuner-android (nivaca)**: afinador con estroboscopio real para guitarra,
  bajo, contrabajo y violín (https://codeberg.org/nivaca/py-tuner-android). Se
  apoya en la lectura, no en avisos sonoros mientras escucha.

### Por qué los avisos no se callaban con el volumen de multimedia en cero

Los avisos estaban en `USAGE_ASSISTANCE_SONIFICATION`, que Android manda al flujo
de sonidos del sistema, no al de multimedia. El control de volumen de multimedia
no toca ese flujo: es el mismo motivo por el que una app puede sonar con el
volumen de música a cero. Android mantiene flujos separados justamente para que
cada uno se controle aparte
(https://stackoverflow.com/questions/22410242/android-play-sound-even-if-media-volume-is-0).

**Cambio**: los avisos pasan a `USAGE_MEDIA`, el mismo flujo que el tono de
referencia. Ahora el control de volumen del teléfono los sube y los baja, y con
el volumen en cero la app queda muda de verdad.

### Cómo se evita que los avisos se encadenen

Tres cosas, todas aprendidas del caso de Intoniva y de la propia experiencia:

1. **Puerta de sordera**: mientras suena un aviso y 250 ms después, la app no
   decide nada. El micrófono va sin procesar (sin cancelación de eco), así que
   todo lo que suena entra al micrófono; sin esta puerta la app se oye a sí misma.
2. **Mínimo entre avisos**: 400 ms. Un cambio de estado que llega antes no suena.
3. **Tope de cascada**: más de 6 avisos en 5 segundos se corta con 3 segundos de
   silencio y queda anotado en el diagnóstico. Es una red de seguridad: si algo
   vuelve a oscilar, la app se calla en vez de encadenarse.

## 2. Accesibilidad en Compose

- **Regiones vivas**: `Modifier.semantics { liveRegion = LiveRegionMode.Polite }`
  anuncia el cambio de un texto. Tiene un fallo conocido
  (https://issuetracker.google.com/issues/225780131) y la solución documentada es
  forzar un `contentDescription` en el mismo bloque de semántica. Así está hecho.
- **Anuncios repetidos**: la guía de técnicas de accesibilidad de CVS Health dice
  que es razonable y aceptable **limitar la frecuencia** de los anuncios
  automáticos, porque si no abruman
  (https://github.com/cvs-health/android-compose-accessibility-techniques/blob/main/doc/interactions/UXChangeAnnouncements.md).
  Por eso el mensaje solo cambia cuando cambia el estado, y la pantalla se
  refresca ocho veces por segundo como mucho.
- **Títulos**: `Modifier.semantics { heading() }` en cada título de sección, para
  que el lector de pantalla salte de título en título. No se pone "Título" dentro
  del `contentDescription`: eso suena parecido pero no funciona
  (https://github.com/cvs-health/android-compose-accessibility-techniques/blob/main/doc/content/HeadingSemantics.md).
  Los títulos van en una columna normal y no en una lista perezosa, porque en las
  listas perezosas la navegación por títulos no siempre funciona.

## 3. Errores clásicos de Compose que hacen sonar cosas sin querer

Revisado y descartado en este código:

- **Efectos que se relanzan en cada recomposición**: no hay ningún
  `LaunchedEffect` en la app.
- **Reproductores creados dentro de un composable**: los reproductores viven en
  `Reproductor` y `TonoSostenido`, fuera de la composición, y se crean al tocar un
  botón, no al dibujar. Crear un reproductor en composición lo recrearía en cada
  redibujado (https://github.com/androidx/media/issues/2270).
- **Estado leído fuera de composición**: el hilo del audio leía el estado de la
  pantalla para decidir si sonaba un aviso. Eso se quitó: ahora compara contra el
  último aviso que emitió él mismo, no contra la pantalla.
- **Cortes en seco**: antes de parar un sonido se baja su volumen, para no
  chasquear.

## 4. Ciclo de vida: que la app se calle al salir y al apagar la pantalla

Dos caminos distintos, porque el sistema no siempre avisa igual:

- **Salir de la app**: `onStop()`. Ahí se corta el tono, el micrófono y la voz.
- **Apagar la pantalla**: no siempre llega `onStop`, así que además se escucha el
  aviso del sistema `ACTION_SCREEN_OFF` con un receptor registrado mientras la
  actividad está visible y desregistrado al salir.
  Fuentes: https://stackoverflow.com/questions/29592504/how-to-distinguish-between-the-screen-going-off-and-the-activity-being-sent-in-b
  y https://stackoverflow.com/questions/36148242/how-to-prevent-call-to-onstop-on-screen-lock

Al recibirlo se calla todo igual que al salir. También se para la voz del sistema
(`TextToSpeech.stop()`), que no se corta sola.

## 5. Volumen de los graves: compensación medida, no a ojo

José dijo que el Mi, el La y el Re se oyen bajos y que el Sol, el Si y el Mi
agudo están bien. Eso es exactamente lo que dice la norma **ISO 226:2003** de
curvas de igual sonoridad: a 60 fon, respecto a un Si 3 (247 Hz) hacen falta

| Nota | Frecuencia | Diferencia de nivel |
| --- | --- | --- |
| Mi 2 | 82.4 Hz | +13.9 dB |
| La 2 | 110 Hz | +9.7 dB |
| Re 3 | 146.8 Hz | +5.9 dB |
| Sol 3 | 196 Hz | +2.4 dB |
| Si 3 | 246.9 Hz | 0 dB (referencia) |
| Mi 4 | 329.6 Hz | -2.6 dB |

La app aplica esa curva con dos topes: no más de **+9 dB** de corrección (el
altavoz de un teléfono no da un Mi grave fuerte sin deformarlo) y no más de
**2× de amplitud** (para no saturar). El resultado: Mi 2 y La 2 quedan al tope,
unos +6 dB; Re 3 +5.9 dB; Sol 3 +2.4 dB; Si 3 y Mi 4 sin cambio. No se sube el
volumen general de la app: se empareja lo que suena más bajo.

## 6. Cuándo se declara "afinada"

Dos números en un solo sitio (`Umbral.kt`): se declara afinada dentro de ±2 cents
y no se quita hasta pasarse de ±3. Cambiar esos dos números cambia a la vez el
estado, la histéresis y lo que dice la voz.

Por qué ±2: el estándar de la industria son ±3 cents; los afinadores de pedal,
±1; los de estrobo, ±0.1. El oído distingue unos 5 cents en una nota sola y 2 o
3 en un unísono por el batido. Y el micrófono de un teléfono se equivoca él solo
alrededor de 1 cent en notas normales y hasta 2 en las graves: exigir cero
exacto no significa nada.

Efecto en la voz: con la ventana en ±2 la cuenta termina en "tres" y de ahí pasa
a "afinada", sin decir "dos" ni "uno". Con la ventana en ±1 sí se oirían. Por eso
la voz no dice números dentro de la ventana: de ahí se encarga el "afinada", que
solo sale cuando el estado lo confirma y no por estar cerca.

## 7. El ataque del pulso: los primeros 60 ms no son la cuerda

Al pulsar una cuerda, la vibración grande la estira, sube la tensión y el tono
arranca alto; después se relaja de forma exponencial hasta el tono de reposo
(Lee, Smith, Abel y Berners, "Pitch glide analysis and synthesis from recorded
tones", DAFx 2009, CCRMA: https://dafx.de/paper-archive/2009/papers/paper_86.pdf).
Es física de la cuerda, no un defecto del micrófono, y es la razón por la que
las agujas de los afinadores se mueven al pulsar. En los primeros milisegundos
también está el ruido del dedo o de la uña.

Los afinadores que funcionan no miden ahí: HeyTuner tira los primeros 60 ms
después del pulso (https://heytuner.com/guides/how-to-tune-by-ear).

En la app: cuando entra una nota nueva (el nivel sube de golpe, o vuelve
después del silencio), se tiran los primeros `Umbral.ATAQUE_MS` = 60 ms y la
ventana se vuelve a llenar con lo que viene después. Mientras tanto no hay
lectura, así que el contador de los 300 ms de "afinada" arranca después del
ataque y no antes.

## 8. La voz dice la acción, no el estado

"Cinco baja" no se entiende: no se sabe si la cuerda está baja o si hay que
bajarla. Por eso la voz dice el verbo primero y después el número: "Sube cinco"
cuando la cuerda está por debajo del tono y hay que subirla, "Baja cinco" cuando
está por encima. Las dos palabras viven en `Voz.VERBO_SUBE` y `Voz.VERBO_BAJA`.

Después de "Afinada", si el músico sigue afinando, la voz dice los números
finos sin verbo ("uno", "cero") para poder llegar al cero si quiere; la app
nunca se lo pide. Esos avisos no tocan la histéresis de salida, que sigue en
`Umbral.SALIR`.

## 9. Afinar por el armónico del traste 12

El micrófono de un teléfono oye mal el fundamental de las cuerdas graves: el
altavoz y el micrófono están hechos para la voz, y por debajo de unos 100 Hz la
respuesta cae y el ruido de la habitación pesa más. Por eso el mi y el la del
bajo se sienten flojos aunque estén bien, y por eso el ajuste "Escucha" ofrece
el armónico del traste 12.

El armónico del traste 12 suena la misma nota una octava arriba, donde el
micrófono sí oye bien. El error en cents es el mismo que el de la cuerda al
aire: subir una octava multiplica la frecuencia por dos, y los cents son una
proporción, no una diferencia. Por eso el ajuste no cambia ni la ventana de
afinado ni la histéresis: solo cambia contra qué frecuencia se compara.

En el modo automático la app reconoce el armónico y dice de qué cuerda es, con
la misma regla que el resto: solo cuando cambia. Hay un caso en el que no puede
saberlo y no lo adivina: en las afinaciones abiertas, el armónico de la cuerda
grave cae justo donde la cuerda de arriba al aire (en Re grave, el armónico del
Re 2 es el Re 3 de la cuarta cuerda). Ahí marca la coincidencia como dudosa, lo
dice, y deja corregir la cuerda.

## 10. La fuente de audio y los efectos del teléfono

Android elige el procesamiento de la entrada según la fuente. Con `MIC` el
sistema puede aplicar control automático de ganancia, cancelación de eco y
supresión de ruido. La ganancia automática es la que más daño hace a un
afinador: sube y baja sola, y una cuerda delgada y callada (el mi agudo) se le
escapa. La documentación de Android pide que `VOICE_RECOGNITION` venga con el
procesamiento apagado y con respuesta plana de 100 Hz a 4 kHz
(https://source.android.google.cn/docs/core/audio/implement-pre-processing).

En la app se piden en este orden: `UNPROCESSED` a 48 kHz, `UNPROCESSED` a
44.1 kHz, `VOICE_RECOGNITION`, y `MIC` como último recurso. Después de abrir la
entrada se apagan a mano la ganancia automática, la cancelación de eco y la
supresión de ruido sobre la sesión de audio, porque no todos los teléfonos
cumplen lo que promete la fuente. El diagnóstico dice qué fuente se usó y qué
efectos se apagaron.

## 11. Señal baja: decirlo en vez de quedarse mudo

Cuando el nivel capturado no alcanza para medir, la app no se queda callada:
dice "Señal baja", que es distinto de "No te oigo". Para quien no ve la
pantalla, esa diferencia es la que separa pensar que la app no sirve de saber
qué hacer. El aviso sale solo cuando cambia de estado, con un mínimo de tres
segundos entre avisos, para que no se vuelva un bucle.

El piso de señal que separa las dos cosas sale de `Umbral.PISO_RMS`, y la
sensibilidad Alta lo baja para una guitarra callada o una eléctrica sin
amplificar. En un cuarto ruidoso conviene la Normal: con la Alta se cuela más
ruido como si fuera cuerda.

## 12. Tono de referencia: sostenido o pulsado

El sostenido es el predeterminado, y no por costumbre. El oído afina por
batidos: cuando el tono de la app y la cuerda suenan a la vez, el batido se oye
y se va cerrando al mover la clavija. El batido necesita que los dos tonos
estén sonando; uno que se apaga cada pocos segundos corta el batido justo
cuando se está oyendo. Y el oído distingue 2 o 3 cents en batido contra unos 5
con una nota sola
(https://blog.strobopro.se/cent-accuracy-why-01-cent-matters/). Davemi ofrece
los dos modos, plucked string y steady tone
(https://www.davemi.com/tools/guitar-tuner).

Para que no suene a oscilador pelado, en sostenido las parciales altas se
asientan: se quedan en el 55 % en 1.2 s, mientras la fundamental no se mueve.
Así suena a cuerda y el batido sigue igual de firme. La prueba comprueba las
dos cosas: la fundamental se mantiene dentro del 5 % y la segunda parcial baja
de verdad.

El pulsado suena 2.5 s, se calla 1.2 s y vuelve. Sale ya en la nota correcta,
sin el arranque alto del pulso real: la frecuencia es constante desde la
primera muestra y solo decae la amplitud. Un tono de referencia que arranca
alto le da al oído un blanco que se mueve, que es exactamente lo que el
afinador tendría que estar corrigiendo.

## 13. Fuente de audio: automático o alternativa

El ajuste Automático prueba primero la fuente sin procesar y después cae a la
de reconocimiento de voz y al micrófono normal. Alternativa se salta la sin
procesar y usa la estándar del sistema: sirve para teléfonos donde esa fuente
está mal implementada (nivel bajísimo, o no abre) y para comparar cuando una
cuerda no se deja leer. No hay una tercera opción de forzarla, porque en un
aparato que no la admite daría error a media afinada.

## 14. Los tres avisos, hechos como earcons

Los avisos no son bips de seno: son earcons, siguiendo las guías del Glasgow
Multimodal Interaction Group
(https://www.dcs.gla.ac.uk/~stephen/earcon_guidelines.shtml).

- Timbre de instrumento con armónicos (fundamental y cuatro parciales que
  caen). Un seno pelado se enmascara con el ruido de la habitación y suena a
  máquina.
- Ninguna nota por debajo de 82.5 ms, que es lo mínimo para alcanzarla a
  notar. Las nuestras van de 90 a 240 ms.
- El ritmo, o sea cuántas notas lleva cada aviso, es lo que más distingue dos
  sonidos: por eso son de 2, 2 y 3 notas, y no dos tonos distintos.
- La primera nota se acentúa y la última se alarga, para que el aviso se
  sienta completo.
- El volumen queda en la misma franja en los tres (se nivelan al mismo valor
  eficaz): el volumen es lo que molesta y no sirve para distinguir.
- Entre avisos seguidos, 0.1 s de silencio (`Avisos.SILENCIO_MS`).

Las tres secuencias viven en constantes en `Avisos.kt` (`SUBIR`, `BAJAR`,
`AFINADA`, y `OCTAVA` para el error de octava), así que cambiar notas,
duraciones o acentos no toca ninguna lógica. El contorno va con la dirección
de la clavija: sube cuando hay que subir, baja cuando hay que bajar, y las
tres notas ascendentes solo salen al final. Esto es independiente de los
chasquidos del modo automático, que se quedan como estaban.

## 15. Callar cuando la lectura no es de fiar

Con dos cuerdas sonando a la vez, o con ruido, la app no opina: no da número y
no inventa cuerda. La prueba está en la proporción de energía que cae en
armónicos enteros de la nota elegida (`Umbral.PUREZA_MINIMA`, 0.70). Una
cuerda sola da casi 1; dos cuerdas, bastante menos, porque los parciales de la
otra no son múltiplos de la primera. Cuando no llega, el detector devuelve
"dos cuerdas o ruido" y el modo automático se queda callado, igual que cuando
no hay nota.

Esto es distinto de la ambigüedad legítima: en Re abierto, el armónico del Re
grave es una nota limpia (pureza alta) pero el mapa de cuerdas no es único, y
ahí la app sí pregunta "¿Es el armónico de Re 2?" en vez de callarse o de
afirmar. Callar cuando hay duda de la señal, preguntar cuando la duda es del
mapa.

## 16. La 0.5.0: estabilidad

José probó la 0.4.0 y la encontró inestable: alternaba "señal baja" y "lectura
inestable", a veces decía que estaba una octava abajo y dejaba de dar cents, y
al deslizar el dedo la voz de su lector de pantalla entraba por el micrófono.
Esta sección deja, arreglo por arreglo, qué se cambió, de dónde sale y cómo lo
resolvieron otros. Nada de umbrales inventados: cuando un número no viene de
una fuente, se dice de dónde sale.

### 16.1 La pestaña Automático compara contra la cuerda que suena

**Qué pasaba.** El detector decidía "una octava arriba / una octava abajo / muy
lejos" comparando la nota oída contra un solo objetivo, y en la pestaña
Automático ese objetivo era siempre la cuerda más grave de la afinación. Medido
con señales sintéticas, así se descartaban cuatro de las seis cuerdas: Re 3,
Sol 3 y Si 3 daban cero lecturas de 28, y el Mi 4 salía como "una octava
arriba".

**Qué se hizo.** En la pestaña Automático el detector recibe la lista de las
cuerdas de la afinación (`Detector.cuerdas`) y la lectura se compara con la
cuerda en la que cae. Además, el desajuste por armónicos dejó de cambiar la
lectura: se sigue calculando para el diagnóstico, pero no manda, porque su
cuenta no penaliza los lugares de armónico vacíos y cualquier submúltiplo de la
nota le parecía igual de bueno (al Mi 4 le daba por buena la mitad de la mitad).

**Fuente.** TuneLit, "How the tuner works": cada candidata se compara con las
cuerdas de la afinación, y se prueban el medio y el doble periodo.
https://tunelit.com/how-the-tuner-works/
py-tuner acota además la búsqueda a las cuerdas: de una cuarta bajo la más
grave a una quinta sobre la más aguda, para que lo que queda fuera no pueda
pasar por una nota (Tuner.kt, `STRING_BELOW` y `STRING_ABOVE`).
https://codeberg.org/nivaca/py-tuner-android

### 16.2 "Inestable" y "octava" ya no se deciden con un cuadro

**Qué pasaba.** En `Estabilidad`, los estados "inestable" y "octava" se
devolvían en el acto, sin pasar por la mediana ni por la confirmación
sostenida. Un solo cuadro con los dos métodos en desacuerdo cambiaba la
pantalla y hablaba.

**Qué se hizo.** La octava se corrige antes de clasificar (16.3), así que ese
estado ya no llega. La lectura que no es de fiar pasa por el mismo criterio que
"afinada": el aviso sale solo si la condición dura `Umbral.ESTABLE_MS`, los
mismos 300 ms.

**Fuente.** Los 300 ms son los de HeyTuner (±2 cents sostenidos 300 ms) y los
de TuneLit (0.3 s dentro de la ventana para dar la cuerda por afinada).
https://heytuner.com/guides/how-the-tuner-works
https://tunelit.com/how-the-tuner-works/
La confirmación en dos cuadros seguidos para aceptar una lectura nueva es de
py-tuner (`Stabilizer.confirm`). https://codeberg.org/nivaca/py-tuner-android

### 16.3 La octava se corrige en vez de anunciarse

**Qué pasaba.** Con la cuerda elegida, una lectura a la mitad de su frecuencia
salía como "estás una octava abajo" y la app dejaba de dar cents, en vez de
corregir y seguir.

**Qué se hizo.** Nuevo `Octava`: en la pestaña Sonidos la lectura se pliega a
la octava de su objetivo cuando de verdad es la misma nota una octava arriba o
abajo (dentro de 60 cents); una lectura lejana se deja como está, para no
disimular que está muy alta o muy baja. En la Automática se prueban la mitad,
la propia y el doble contra las cuerdas, y manda la cuerda que ya venía
sonando.

**Fuente.** TuneLit: "every candidate is compared with the strings of your
tuning, and half and double periods are tested, so a strong overtone is not
mistaken for the note". https://tunelit.com/how-the-tuner-works/
El radio de 60 cents y la continuidad con la nota que ya sonaba son de
py-tuner (`CONTINUITY_DB`, candidatos a menos de 60 cents).
https://codeberg.org/nivaca/py-tuner-android

### 16.4 Sordera mientras habla la app y mientras habla el lector

**Qué pasaba.** La app se ponía sorda mientras sonaban sus avisos y sus
chasquidos, pero no mientras hablaba su propia voz; y la voz del lector de
pantalla entraba al micrófono sin que nada la distinguiera de una cuerda.

**Qué se hizo.** La voz de la app ensordece el micrófono desde que empieza
hasta 150 ms después de terminar (`Umbral.COLA_SORDERA_MS`). Para el audio de
otros, `AudioAjeno` escucha las reproducciones activas del teléfono y se calla
mientras haya una de uso `USAGE_ASSISTANCE_ACCESSIBILITY` o `USAGE_ASSISTANT`,
también con 150 ms de cola.

**Fuente.** Android define `USAGE_ASSISTANCE_ACCESSIBILITY` como el uso "para
accesibilidad, como el de un lector de pantalla", y las reproducciones activas
se consultan con `AudioManager.getActivePlaybackConfigurations()` o se reciben
con `registerAudioPlaybackCallback` (API 26, la mínima de la app).
https://developer.android.com/reference/android/media/AudioAttributes
https://developer.android.com/reference/android/media/AudioManager
Los 150 ms de cola son la decisión de esta app: el altavoz no se calla en el
mismo instante en que el motor de voz avisa que terminó.
Lo honesto: si un lector no marca su audio con ese uso, esto no lo ve. Por eso
el resto del afinador no depende solo de esto, sino también de la persistencia
de 16.2.

**Límite de la API y tope de tiempo.** En Android 36 la única consulta pública
de una reproducción es su uso (`getAudioAttributes()`); si el reproductor sigue
activo o en pausa (`isActive()`, `getPlayerState()`) no es API pública y el
compilador la rechaza. Por eso se mira solo el uso, y para que un lector que
deje su reproductor en la lista no deje la app sorda para siempre, la sordera
por voz ajena tiene un tope: `AudioAjeno.TOPE_MS` (10 s). Pasado ese tope la app
vuelve a medir aunque la lista siga igual.
https://developer.android.com/reference/android/media/AudioPlaybackConfiguration
El tope de 10 s es decisión de esta app: cubre una frase larga del lector y, si
el reproductor se queda pegado en la lista, la app se recupera sola.

### 16.5 "Señal baja" solo si dura, y "no te oigo" cuando no hay nada

**Qué pasaba.** El mensaje "señal baja" salía con solo ruido de cuarto, cuando
el nivel pasaba del 60% del piso. Mandaba a acercar el teléfono sin motivo.

**Qué se hizo.** `AvisoDeSilencio` decide el texto y espera 300 ms antes de
mostrarlo o decirlo. Y la diferencia importa: si el nivel no supera la puerta
de ruido, es "no te oigo"; si hay sonido pero no alcanza para medirlo, es
"señal baja"; si es el zumbido de la luz, se dice eso.

**Fuente.** La puerta de ruido de 16.6 es la que separa un caso del otro; la
persistencia de 300 ms, la misma de 16.2.

### 16.6 Puerta de ruido aprendida

**Qué pasaba.** El piso era un número fijo (0.0012), igual en un cuarto callado
que en uno ruidoso.

**Qué se hizo.** Nuevo `PisoRuido`: mide el fondo del cuarto mientras no suena
nada, y mientras suena una nota el fondo solo baja, nunca sube (si no, una nota
sostenida se volvería el fondo). Un sonido pasa si queda 10 dB sobre ese fondo,
o sobre el piso fijo, el mayor de los dos. Necesita medio segundo de fondo para
cerrar la puerta; antes de eso solo cuenta el piso fijo.

**Fuente.** py-tuner (`noise.py`, clase `NoiseFloor`): piso aprendido, 10 dB de
puerta, 0.5 s de aprendizaje, y el piso que solo baja mientras suena una nota.
https://codeberg.org/nivaca/py-tuner-android
HeyTuner describe la misma idea: "a noise gate that tracks the background level
of the room as it changes". https://heytuner.com/guides/how-the-tuner-works

### 16.7 Ataque: se descarta cuando hay pulsación, no en cada subida

**Qué pasaba.** El ataque se descartaba cada vez que el nivel subía de golpe
(3 veces sobre el nivel suavizado), y el umbral era fijo: 60 ms.

**Qué se hizo.** La pulsación se reconoce como en la referencia: el nivel de
este bloque supera 1.5 veces la envolvente de los últimos 0.3 s
(`Umbral.PULSACION_VECES`, `PULSACION_ENVOLVENTE_S`). Cuando la hay, se
descartan 150 ms y la ventana se vuelve a llenar. Una cuerda que decae ya no
dispara nada.

**Fuente.** La regla de la pulsación es de py-tuner (`Tuner.onset`:
`ONSET_RATIO` 1.5 sobre `ONSET_ENVELOPE_S` 0.3).
https://codeberg.org/nivaca/py-tuner-android
Los 150 ms son de TuneLit ("a fresh pluck rings sharp, so the first 150 ms
after it are skipped"); HeyTuner tira 60. Se toman los 150 porque con la
ventana larga y la mediana no se notan.
https://tunelit.com/how-the-tuner-works/ https://heytuner.com/guides/how-the-tuner-works

### 16.8 Ventana fina de 7 a 16 periodos

**Qué pasaba.** La ventana tenía 7 periodos de la nota más grave (85 ms para el
Mi 2). El error mediano era bueno (menos de medio cent), pero la dispersión
entre lecturas era de varios cents.

**Qué se hizo.** `Musica.PERIODOS_VENTANA` pasa a 16, con tope de 32768
muestras (683 ms). El salto entre lecturas se queda topado en 2048 muestras
(42.7 ms, 23 lecturas por segundo): la ventana larga da precisión, el salto
corto da frescura.

**Fuente.** py-tuner usa 16 periodos por defecto (`Settings.periods = 16.0`) y
un salto de 25 ms (`Tuner.HOP`). https://codeberg.org/nivaca/py-tuner-android
TuneLit pide cuatro periodos como mínimo y da 85 ms para el Mi 2 y 341 ms para
el Si 0 del bajo; con 16 periodos quedamos por encima de ese mínimo y en los
mismos tiempos para las graves. https://tunelit.com/how-the-tuner-works/

### 16.9 Cambio de nota con confirmación y esperas

**Qué pasaba.** La cuerda que la app creía oír se recalculaba en cada cuadro,
así que en la cola de una nota podía saltar a otra cuerda y reiniciar la
confirmación de "afinada" una y otra vez.

**Qué se hizo.** Nuevo `NotaEstable`: la cuerda sostenida no cambia por un
cuadro suelto (hacen falta dos seguidos); una nota nueva tiene que durar 0.3 s,
y 0.6 s si es un pariente armónico de la que sonaba (octava, quinta, duodécima,
doble octava); detrás de una pulsación no se espera el tiempo, solo los dos
cuadros; un cuadro sin lectura borra el cambio que esperaba; y una nota se
suelta tras 0.4 s sin verse.

**Fuente.** py-tuner (`Stabilizer`): `confirm = 2`, `NO_ONSET_S = 0.3`,
`RELATED_S = 0.6`, relaciones 2, 1.5, 3 y 4 con 50 cents de margen,
`PLUCK_GAP_S` y `HOLD = 0.4`.
https://codeberg.org/nivaca/py-tuner-android

### 16.10 Chasquidos a un chasquido por segundo por cent

**Qué pasaba.** Los chasquidos iban a 0.6 por segundo por cent, con piso de
0.5 y tope de 8 por segundo.

**Qué se hizo.** Un chasquido por segundo por cent, que es la escala del
estribo de la referencia, y el tope se queda en 8 por segundo. Por debajo de un
cent no hay chasquidos.

**Fuente.** py-tuner (`Strobe.STRIPES_PER_CENT = 1.0`): un cent de desviación
es una franja por segundo, en cualquier nota.
https://codeberg.org/nivaca/py-tuner-android
El tope de 8 no es de ellos: es de esta app, porque cada chasquido deja sordo
al micrófono 18 ms y ocho por segundo ya son 144 ms de cada segundo.

### 16.11 La pureza deja de decidir

**Qué pasaba.** La 0.5.0 empezó con un filtro de pureza armónica (0.70) que
descartaba la lectura cuando la energía no caía en armónicos enteros.

**Qué se hizo.** Ya no decide: se mide y se anota en el diagnóstico
(`pureza=`). Medido con señales sintéticas, una sola cuerda limpia da 1.00 y
dos cuerdas dan 0.50, así que el número sirve para el diagnóstico; lo que no
hace es rechazar lecturas. Consecuencia honesta: con dos cuerdas sonando a la
vez, la app ahora lee una de las dos, como cualquier afinador cromático, en vez
de callarse. Si se quiere recuperar el silencio, hace falta un criterio nuevo,
no el umbral inventado.

**Fuente.** La decisión de quitarlo es de José; el criterio que lo sustituye
(la claridad y el acuerdo entre los dos métodos) ya estaba en la app desde la
0.1.0, y es el que describe HeyTuner: "shows a reading only when they agree".
https://heytuner.com/guides/how-the-tuner-works

## 17. Lo que dicen los músicos y los técnicos

José pidió mirar también lo práctico, lo que no está en la documentación de
programación, para que el afinador se comporte como alguien que afina de
verdad. Cada punto dice qué es, de dónde sale y qué cambia o no cambia aquí.

### 17.1 Dónde se pulsa cambia el contenido de armónicos

**Qué es.** El punto de la cuerda donde se pulsa decide qué modos se excitan:
pulsar cerca de un nodo apaga ese armónico. Pulsar cerca del puente deja la
fundamental floja y los agudos fuertes; pulsar hacia el centro de la cuerda da
una fundamental más llena.
**De dónde sale.** Carral, "Plucking the String: The Excitation Mechanism of
the Guitar" (Acoustical Society of America), que cita a Campbell y Greated:
"plucking near to an antinode for a particular mode will excite it, but not
other modes which have a node at that point".
https://acoustics.org/pressroom/httpdocs/160th/carral.html
**Qué cambia aquí.** Nada en el código, y conviene decirlo: la app no puede
elegir por dónde pulsa el músico. Sí explica por qué la puerta de ruido y la
ventana larga importan: una fundamental floja es lo normal cuando se pulsa
cerca del puente, y el detector no debe rendirse por eso. Queda para el texto
de ayuda la recomendación de pulsar hacia el centro.

### 17.2 La cuerda nueva se estira y se va de tono

**Qué es.** Una cuerda nueva necesita varias afinadas antes de quedarse: se
asienta en el puente y en la cejuela y cede al estirarse. El consejo de los
fabricantes es afinar, levantar la cuerda con suavidad a lo largo, volver a
afinar, y repetir hasta que aguante.
**De dónde sale.** S.I.T. Strings, "Why won't my new strings stay in tune?":
"it's normal for new strings to need several tuning adjustments before they
settle". https://sitstrings.com/pages/help-center/why-wont-my-new-strings-stay-in-tune
**Qué cambia aquí.** Nada en el código: la app ya sigue la cuerda mientras se
asienta, y la mediana y la persistencia evitan que un cambio lento se lea como
inestabilidad. Lo que sí conviene es que quien afina sepa que una cuerda nueva
bajando de tono no es un fallo del afinador; eso va al texto de ayuda.

### 17.3 Se afina subiendo, no bajando

**Qué es.** La práctica de los técnicos es acercarse a la nota desde abajo. Si
se pasa de tono, se baja por debajo del objetivo y se vuelve a subir. La razón
es la holgura: al bajar, la cuerda se queda con tensión de más en un lado de la
cejuela y del clavijero, y vuelve a desafinarse sola. La fricción en la cejuela
es la causa más común de que una guitarra no se quede afinada.
**De dónde sale.** Sweetwater, "Tuning Stability": "always tune the string UP to
pitch… if you overshoot the target pitch when tuning up, drop the pitch of the
string back below the target pitch so you can tune the string up to pitch".
https://www.sweetwater.com/insync/tuning-stability/
StewMac, "5 Reasons Your Guitar Won't Stay In Tune": la fricción en la cejuela
es la causa de la mayoría de los problemas de estabilidad.
https://www.stewmac.com/video-and-ideas/online-resources/learn-about-string-action-and-setup/5-reasons-your-guitar-wont-stay-in-tune/
**Qué cambia aquí.** Nada en el código, y es una decisión: la app ya dice
"Sube" cuando está baja y "Baja" cuando está alta, y quien afina decide cómo
llega. Cambiar la voz para pedir "baja y vuelve a subir" sería una orden más
larga en cada corrección y no está pedido. Queda anotado como idea para el
texto de ayuda.

### 17.4 Las cuerdas graves del bajo: fundamental débil y armónico del traste 12

**Qué es.** En las cuerdas graves la fundamental llega muy floja al micrófono
de un teléfono, que está hecho para voces y recorta por debajo de unos 100 Hz;
el periodo sigue estando en los armónicos, así que la nota se puede medir
igual, pero es más frágil. Por eso los bajistas afinan las graves con el
armónico del traste 12, que suena una octava arriba y llega fuerte.
**De dónde sale.** TuneLit, "How the tuner works": en su modelo de micrófono de
teléfono la fundamental del Si 0 llega 20.5 dB más floja y la del La 0 22.5 dB;
para las graves recomienda "play the 12th-fret harmonic and switch on the ×2
harmonic mode". https://tunelit.com/how-the-tuner-works/
**Qué cambia aquí.** Ya estaba: el modo "armónico" (Escucha.ARMONICO) es
exactamente eso, y el detector mide la claridad también sobre una copia
pasabajos para que una fundamental débil no la hunda. Lo que cambia en la 0.5.0
es que la ventana de las graves es más larga (16 periodos: 341 ms para el Si 0
del bajo), que es lo que TuneLit pide para esas cuerdas.

### 17.5 Otras prácticas que se revisaron y no cambian nada

- **Mutar las otras cuerdas al afinar.** Es buena práctica, pero la app no
  puede hacerla por el músico; lo que sí hace es no inventar una cuerda cuando
  la lectura no es de fiar (16.2 y 16.9).
- **Afinar es la cuerda al aire; la entonación se ajusta en el traste 12.**
  Son dos cosas distintas y la app solo hace la primera. El modo armónico no es
  entonación: sirve para oír mejor una cuerda grave, no para mover el puente.
- **La temperatura y la humedad mueven la afinación.** Cierto y fuera del
  alcance de la app: no hay nada que medir ahí que cambie una decisión.
- **Afinar con la pastilla magnética tirando de la cuerda.** Afecta a la
  lectura de un afinador de pinza, no al micrófono del teléfono. No aplica.

## 18. La 0.6.0: una sola captura, la voz vigilada, el piso más bajo y "Cómo me oye"

Esta entrega sale de lo que José contó el 28 de diciembre: "la aplicación ya
avisa dice no te oigo pero el problema es que a veces no dice nada de nada", y
"cuando la abrí de primero sí estaba hablando todo pero cuando la quise
utilizar una segunda vez ya casi no habló nada y cada vez fue menos". Son dos
fallos distintos: uno de nivel (el micrófono no oye lo suficiente) y otro de
voz (la app se queda muda o sorda). Aquí va lo que se averiguó y por qué cada
cambio es como es.

### 18.1 Una sola captura de audio a la vez

**Qué es.** `AudioRecord` tiene estado: si el constructor no consigue el
micrófono devuelve la instancia en `STATE_UNINITIALIZED`, y `release()` es lo
que devuelve los recursos nativos. Abrir una captura y no cerrarla deja el
micrófono ocupado para la siguiente: en un teléfono se acumulan y cada vez
entra menos señal.
**De dónde sale.** Documentación de `AudioRecord`: "`release()` Releases the
native AudioRecord resources" y el estado `STATE_UNINITIALIZED` ("indicates
AudioRecord state is not successfully initialized").
https://developer.android.com/reference/android/media/AudioRecord
Afinador abierto que lo comprueba antes de usar nada, chromatic-tuner-android,
`AudioRecorder.kt:94-98`: mira la propiedad del grabador antes de leer.
https://github.com/chrischaps/chromatic-tuner-android
**Qué cambia aquí.** Tres cosas. Un contador estático (`Capturas.kt`) con
máximo una captura abierta: `abrir()` dice que no si ya hay una. `Audio.iniciar()`
cierra antes de abrir y libera en `finally`, y si `startRecording()` falla se
libera igual. Y los tres caminos que abrían una segunda captura (cambiar de
pestaña, volver a pulsar Escuchar, salir de la pantalla) ahora cierran la que
había antes de abrir la siguiente. El diagnóstico muestra el número de
capturas abiertas.

### 18.2 El vigilante de la voz

**Qué es.** La app se queda sorda mientras habla. Si el aviso de "ya terminé"
no llega, la bandera de "hablando" se queda puesta para siempre y la app no
vuelve a oír nada: eso es exactamente "cada vez habló menos".
**De dónde sale.** `UtteranceProgressListener` tiene `onStart`, `onDone`,
`onError` y `onStop`; `speak()` devuelve un código y puede fallar sin llamar a
nada.
https://developer.android.com/reference/android/speech/tts/UtteranceProgressListener
Afinador abierto con el mismo problema resuelto con un tope de tiempo,
GuitarTuner, `ReadingHold.kt:32`: `MaxPauseMillis = 15000`, una lectura no se
mantiene más de 15 s. https://github.com/SysAdminDoc/GuitarTuner
**Qué cambia aquí.** `VigilanteDeVoz.kt`: el máximo de una locución es
`max(1500 ms, 60 ms × caracteres)`, se revisa cada 250 ms, y si se vence se
baja la bandera y se cuenta en `trabadas`. Además se mira el retorno de
`speak()` (si falla, no se espera), se añade `onStop`, y la sordera que sigue a
la voz pasa de `Long.MAX_VALUE` a un tope de ahora + 150 ms.

### 18.3 El piso de ruido y la sensibilidad

**Qué es.** El afinador decide si hay señal comparando el nivel con un piso. Si
el piso está alto, una cuerda floja o un teléfono con el micrófono sordo no
pasa la compuerta y la app dice "no te oigo" aunque haya sonido. El afinador
abierto de referencia usa un mínimo mucho más bajo.
**De dónde sale.** chromatic-tuner-android, `TuningProcessor.kt:339`:
`MIN_RMS = 0.0003` (unos −70 dBFS). En Intoniva el piso aprendido se mueve con
la sensibilidad elegida (`AdaptiveNoiseFloor.kt`, `DetectionSensitivity.kt`).
https://github.com/Majkey25/Intoniva
**Qué cambia aquí.** `Umbral.PISO_RMS` baja de 0,0012 a 0,0003, y
`PisoRuido.puertaDb(minimoDb, escala)` aplica la fórmula de Intoniva: la
compuerta es `minimo + max(0, (piso + 10) − minimo) × escala`, con escala 1,0
en Normal y 0,4 en Alta. Antes la sensibilidad no movía nada.

### 18.4 El diagnóstico "Cómo me oye"

**Qué es.** Un texto que se puede copiar y mandar, con lo que hace falta para
saber por qué la app no oye: fuente de audio, nivel, piso, compuerta, capturas
abiertas, veces que la voz se trabó, las últimas lecturas, y qué dijo la voz
frente a lo que se ve en pantalla. Y un botón que mide las tres fuentes de
micrófono del teléfono, para elegir con un número y no a ciegas.
**De dónde sale.** Las fuentes que se miden son las de la documentación de
`MediaRecorder.AudioSource` (`UNPROCESSED`, `VOICE_RECOGNITION`, `MIC`) y la
comprobación de si el teléfono soporta la primera es
`AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`.
https://developer.android.com/reference/android/media/MediaRecorder.AudioSource
https://developer.android.com/reference/android/media/AudioManager
Para que el texto que se refresca no atosigue al lector de pantalla, Intoniva
`TunerScreen.kt:446-491` refresca cada 600 ms y solo marca como región viva los
avisos que se anuncian. https://github.com/Majkey25/Intoniva
**Qué cambia aquí.** `SondaDeFuentes.kt` mide 2 s por fuente (48 kHz y, si no
da nivel, 44,1 kHz), siempre cerrando. En la pantalla, el diagnóstico se
refresca cada 200 ms y no es región viva: se lee cuando se toca.

### 18.5 La barra de abajo: tres botones y la letra grande

**Qué es.** José pidió "Más opciones" en la barra de abajo, junto a Sonidos y
Automático. Con la letra grande del sistema, tres palabras en una fila no caben
al tamaño normal, y Android pide no cortar el texto al escalar la letra.
**De dónde sale.** Guía de accesibilidad de Android: el texto tiene que poder
crecer y no se debe truncar.
https://developer.android.com/guide/topics/ui/accessibility/apps
Medido con la tipografía de Android (Roboto Medium, la de los botones) a 18 sp:
"Sonidos" 65,3 dp, "Automático" 93,4 dp, "Más opciones" 112,6 dp. Con letra 1,5
pasan a 98,0 / 140,1 / 169,0 dp, y cada botón tiene 81 / 114 / 137 dp de sitio
en un Galaxy A55 (384 dp de ancho). No caben: se cortarían.
**Qué cambia aquí.** La barra reparte el ancho según lo que mide cada palabra
(pesos 0,8 / 1,1 / 1,3) y cada rótulo se mide con `TextMeasurer` y baja de medio
punto en medio punto hasta que entra, con suelo de 9 sp.
https://developer.android.com/reference/kotlin/androidx/compose/ui/text/TextMeasurer
Con letra 1,5 los tres quedan en 13,5 sp (unos 20 px efectivos, más grandes que
los 18 sp de hoy) y con letra 2,0 en 10 sp (los mismos 20 px efectivos): los
tres del mismo tamaño, en una línea y sin cortarse. Con letra normal los tres
siguen a 18 sp y no se encogen. La pestaña elegida va
rellena y la otra solo con borde, así se ve cuál está puesta sin gastar sitio en
"(elegida)"; el lector de pantalla sigue diciendo "elegida". Los dos botones
"Más opciones" que había dentro de las pantallas se quitan: la barra es el
único camino.

## 19. La 0.7.0: por qué no suena, y cómo se averigua

José dijo el 28 de diciembre: "los avisos de guía ya no aparecen, ya no los pude
hacer sonar con ningún lector de pantalla", y "los sonidos tampoco acompañan a
la voz, a veces escuchan a veces no". Esta entrega no adivina la causa: la mide.
Aquí queda lo que se averiguó, con las líneas y las fuentes.

### 19.1 El bucle que dejaba la app muda: la región viva del estado

**Qué es.** El texto de estado de la pantalla estaba marcado como región viva
(`liveRegion = LiveRegionMode.Polite`), así que el lector de pantalla lo leía
solo, sin que hiciera falta deslizar. Al leerlo, el lector suena con uso de
accesibilidad, la app lo oye como "audio de otro", y en la 0.6.0 eso la dejaba
sorda y sin pintar diez segundos. Al volver, el estado cambiaba, el lector lo
volvía a leer, y otra vez diez segundos. Un bucle con su propio eco.
**De dónde sale.** Documentación de `LiveRegionMode`: una región viva hace que
los servicios de accesibilidad anuncien los cambios del contenido sin que el
foco esté en él.
https://developer.android.com/reference/kotlin/androidx/compose/ui/semantics/LiveRegionMode
Y `AudioPlaybackConfiguration` no dice de quién es cada reproducción: solo da
los atributos de audio, el dispositivo y el estado del reproductor, así que la
app no puede distinguir su propio audio del de otro por el paquete.
https://developer.android.com/reference/android/media/AudioPlaybackConfiguration
**Qué cambia aquí.** Nada todavía en las regiones vivas: José quiere datos antes
de decidirlo. Lo que sí cambia es que el bucle ya no puede dejarlo mudo, porque
el lector ya no para el análisis (19.2), y todo queda anotado en el registro
(19.5) para confirmarlo con su teléfono.

### 19.2 Dos sorderas separadas: la app y el lector

**Qué es.** Había una sola espera que lo apagaba todo. Ahora son dos:
`sorderaHastaMs` (la app está sonando: su voz o sus avisos) y `lectorHastaMs`
(otra app habla por el altavoz). La primera sigue cortando el análisis, porque
el micrófono oiría el propio aviso. La segunda solo calla la VOZ del afinador:
la app sigue midiendo y pintando, y los avisos sonoros siguen saliendo.
**De dónde sale.** El mismo apartado anterior: no se puede saber de quién es el
audio, así que la regla tiene que ser de tiempo y de estado propio. El tope de
3 s es la red de seguridad para cuando el aviso de que el lector terminó no
llega (Sorderas.TOPE_LECTOR_MS).
**Qué cambia aquí.** `Sorderas.kt` (regla probada sin Android),
`MainActivity.procesar` y `procesarAuto` miran solo la sordera propia, y la voz
espera al lector con una frase guardada que sale en cuanto calla
(`decirLoPendiente`). No se arma la ventana del lector si el que suena es la
propia app.

### 19.3 La fuente de micrófono, según lo que declara el teléfono

**Qué es.** El Galaxy A55 de José declara que NO tiene la fuente sin procesar
(`PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED = "false"`), y aun así se le pedía:
`AudioRecord` la acepta y devuelve una entrada con el nivel por los suelos.
**De dónde sale.** Documentación de `AudioManager`, propiedad
`PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`: dice si el aparato admite la fuente
sin procesar.
https://developer.android.com/reference/android/media/AudioManager
**Qué cambia aquí.** `candidatasFuente(alternativa, soportaSinProcesar)`: con
"false" se empieza por VOICE_RECOGNITION y sigue MIC; la sin procesar solo se
pide si el teléfono dice que la tiene o no dice nada.

### 19.4 La ventana de análisis, por nota

**Qué es.** Eran dieciséis periodos para todo, y en el Mi 2 de la guitarra eso
son 16384 muestras: 341 ms antes de la primera lectura, más 150 de ataque. Con
ocho periodos la ventana baja a la mitad y el primer dato llega antes; al bajo
se le dan diez para no perder margen en el Si 0.
**De dónde sale.** py-tuner usa 16 por defecto y TuneLit pide cuatro periodos
como mínimo absoluto; con siete el error mediano ya es menor que medio cent.
**Qué cambia aquí.** `Musica.periodos()` y `Musica.ventana()`: Mi 2 en 8192
(171 ms), La 2 y Re 3 en 4096 (85 ms), Sol 3 y arriba en 2048 (43 ms), Mi 1 y
Si 0 del bajo en 16384 (341 ms).

### 19.5 El registro y las seis cuerdas

**Qué es.** José no puede diagnosticar a pulso: "si los avisos aparecen por un
instante cuando yo haga deslizamiento o toque la pantalla para buscarlos puede
que ya no estén". Y no quiere quedarse con la última impresión: "a veces te
quedas con la última impresión, por ejemplo el Re, y no te fijas qué pasa en el
Mi o en el Sol".
**Qué cambia aquí.** Dos secciones nuevas en "Cómo me oye":
- **Las seis cuerdas**: siempre las seis, una por renglón, con lo que debería
  sonar, lo último medido, los cents, el estado, si sonó y cuál, o el motivo por
  el que no sonó, y la hora. Las que no se tocaron dicen "sin tocar". En
  Automático queda anotada la cuerda que la app creyó, si se equivocó.
- **Los últimos cambios**: doce entradas, una por renglón, cada una con lo que
  se pintó en pantalla, lo que dijo la voz, lo que sonó y, si no sonó, el
  motivo de una lista cerrada (no cambió el estado, anticascada de 400 ms,
  corte por cascada de 6 en 5 s, sordera de la app, sordera del lector,
  interruptor de avisos apagado, chasquidos apagados, este aviso no tiene
  sonido propio, el AudioTrack no se pudo crear). El motivo se decide donde se
  decide si suena, y se guarda el primero que cortó.
- La ventana del lector también se anota: qué uso de audio la armó, a qué hora
  y cuánto duró.
Se borra con el botón "Borrar el registro" del propio diálogo.

### 19.6 La guardia de la deriva, solo informativa

**Qué es.** Se escribió una guardia que congelaba el aviso cuando la cuerda se
moría (nivel 6 dB por debajo del que puso el aviso y a menos de 10 dB de la
compuerta). Congelaba de más: en una cuerda que decae, "Casi" y "Afinada" no
llegaban a aparecer nunca.
**Qué cambia aquí.** Se quita el congelamiento. La condición se sigue midiendo
y se anota en el registro como "cuerda que se muere", sin bloquear nada: la
deriva ya la contienen la mediana de cinco y la histéresis de dos umbrales.

## 20. La 0.8.0: la app que no se ensordece, y una confirmación por pulsación

José no instaló la 0.7.0. El 28 de diciembre pidió juntar todo en una sola
entrega: "todavía no instalo la otra, qué tal si me envías esta nueva con los
cambios y nos brincamos a esta para no estar probando en una y en otra cosa".
Aquí va lo que cambió en esta entrega y por qué. Lo de 19.2 sobre la sordera
propia queda corregido por 20.2.

### 20.1 Un solo número en vez de dos modos

**Qué es.** Había dos modos con nombre, Normal y Preciso. Ahora hay un número:
a partir de cuántos cents se considera afinada la cuerda. De fábrica 3,
ajustable de 1 a 10, y la salida siempre dos cents más arriba (entra a N, no se
sale hasta N + 2).
**De dónde sale.** Los afinadores publicados: Intoniva afina a 3 cents,
chromatic-tuner-android a 4, GuitarTuner a 5. Tunable deja elegir la zona verde
en 10, 6 o 2 según el nivel. Nadie considera afinada una nota por encima de 10
cents, y por debajo de 1 se está en el error del propio micrófono del teléfono.
https://tunableapp.com/guide/documentation/tuner/faq/
**Qué cambia aquí.** `Umbral.kt` (un número, con sus dos límites y el margen de
salida), `Ajustes.kt` (clave nueva `afinadoCents` y traducción de lo guardado:
"PRECISO" pasa a 1 y cualquier otro valor viejo a 3), `Pantalla.kt` (sección
"Afinado a partir de", con Menos y Más) y `MainActivity.cambiarAfinadoCents`,
que además dice el valor nuevo en voz alta, como los demás ajustes. Se borra
`Precision.kt`.

### 20.2 La app ya no se ensordece con su propia voz

**Qué es.** La espera que protegía del propio sonido se ponía también al mandar
decir una frase, con el largo calculado de la frase (`VigilanteDeVoz.maximoMs`).
Con el lector de pantalla hablando cada pocos segundos, la app se quedaba
segundos sin analizar, sin pintar y sin sonar. Eso es exactamente lo que se
siente como "los sonidos a veces no suenan" y como que la app se queda muda.
**De dónde sale.** El motor de voz no dice cuánto va a durar una frase: el
tiempo se estima por caracteres. Cualquier estimación de más es tiempo en que la
app está sorda sin necesidad. El único sonido propio cuya duración se conoce de
verdad es el pitido: la devuelve el propio reproductor
(`Sonado.duracionMs`).
**Qué cambia aquí.** La sordera propia pasa a llamarse `sonidoPropioHastaMs` y
dura solo lo que dura el pitido más la cola del altavoz
(`Umbral.COLA_SORDERA_MS`, 150 ms). Ya no corta el análisis: la pantalla sigue
pintando y las lecturas se siguen midiendo. Lo único que espera es el aviso, y
la regla vive en `Sorderas.puedeSonar` y `Sorderas.puedeAnunciar`. La voz ya no
pone ninguna espera (`mandarDecir` y `terminoDeHablar`), y `Sorderas.puedeHablar`
solo mira al lector. El tono de referencia sostenido sigue parando la decisión,
pero por su propio estado (`estado.tonando`), porque ahí es la app la que está
metiendo una nota por el altavoz a propósito.

### 20.3 Aviso en cada pulsación: sonido y voz

**Qué es.** Antes la app solo avisaba cuando cambiaba el estado. Ahora, cada vez
que se pulsa la cuerda, suena el aviso y la voz dice el estado de ahora, aunque
no haya cambiado nada. Una pulsación nueva calla lo que se estaba diciendo.
**De dónde sale.** Lo pidió José: "sonido Y voz cada vez que pulsa la cuerda,
aunque el estado no cambie", para no quedarse sin confirmación mientras la voz
del lector va por otro lado.
**Qué cambia aquí.** En `procesarAuto` y en `procesar`, el aviso sale si
`porPulsacion` o si hubo cambio de estado; la voz de una pulsación va con
`TextToSpeech.QUEUE_FLUSH` (`decirDePulsacion`), sin el mínimo de dos segundos y
sin esperar a que termine la frase anterior. Cuando el estado no cambió, la
frase sale de `fraseDePulsacion`: la acción y el número, o "Afinada".

### 20.4 El relevo de la pulsación

**Qué es.** El detector marca la pulsación en el cuadro del golpe, y ese cuadro
todavía no da lectura: se está descartando el ataque. En la app, ese cuadro
volvía antes de llegar al anuncio, así que la marca se perdía y no había forma
de anunciar por pulsación.
**Qué cambia aquí.** `pulsacionPendiente`: la marca se guarda y la recoge la
primera lectura buena que llega después del ataque. Se borra al empezar a
escuchar y al parar.

### 20.5 Un golpe que apenas cruza la compuerta no es una pulsación

**Qué es.** La pulsación se reconocía por saltar 1,5 veces sobre la envolvente
de los últimos 0,3 s. En un cuarto callado, un portazo o un golpe en la mesa
también salta, y la app lo anunciaba como si fuera una cuerda: "Sube treinta"
con el instrumento en la mano.
**De dónde sale.** Intoniva pide 1,8 veces el nivel anterior para llamarlo
ataque (unos 5,1 dB; `PitchTracker.kt`, `ONSET_RATIO`) y py-tuner 1,5 veces
(unos 3,5 dB). Se toma 6 dB, el mismo margen que ya usa la guardia de deriva
(`Umbral.CAIDA_DB`) contra esa misma compuerta.
**Qué cambia aquí.** `Detector.kt`, la condición de pulsación:
`nivelDb - puertaDb >= Umbral.PULSACION_DB_MINIMO`. Prueba nueva:
`unGolpeQueApenasCruzaLaCompuertaNoCuentaComoPulsacion`, que arma un golpe 3 dB
sobre la compuerta y comprueba que no cuenta, y una cuerda pulsada de verdad,
que sí.

### 20.6 La anticascada cuenta solo cambios de estado

**Qué es.** El mínimo de 400 ms entre avisos y el corte de 6 en 5 s existen para
que la app no se encadene sola cuando la lectura oscila. Una pulsación no puede
hacer cascada: la pide la persona, con la mano.
**Qué cambia aquí.** El mínimo y el contador se aplican solo a los cambios de
estado que no vienen de una pulsación. Además, el corte por cascada ya no deja
la app 3 s sin analizar: solo calla los avisos. El análisis nunca se para.

### 20.7 Lo que no se puede comprobar sin el teléfono

El emulador de los corredores gratuitos de GitHub no arranca (no hay
aceleración por hardware), así que esta entrega no trae prueba de pantalla. Lo
que sí está comprobado sin teléfono: 59 pruebas del motor en verde, y que la
sección nueva de Ajustes usa altura mínima en los botones en vez de altura fija,
para que con la letra grande del teléfono el texto no se corte, dentro de una
columna que ya se desplaza. Lo que solo se sabe con el teléfono de José: si el
aviso de cada pulsación llega a tiempo, si la voz corta bien la frase anterior y
si el golpe de un portazo ya no se anuncia.

## 21. La 0.9.0: la app se estaba tomando por el lector

José probó la 0.8.0 el 28 de diciembre y mandó tres datos que lo explican todo:
"ya no me deja sin voz y sin sonidos", "la aguja, o lo que interpreta la voz, se
mueve de un lado hacia otro" y "de repente me dice baja 1890, baja 2350". Tenía
Jieshuo encendido. El diagnóstico de su teléfono trae la causa.

### 21.1 La ventana del lector se armaba sin parar

**Qué es.** La app se calla la voz mientras el lector de pantalla habla. Para
saberlo escucha el audio del sistema: si aparece una reproducción de
accesibilidad, arma una ventana de 3 s y espera a que el lector calle.

**Qué pasaba.** La ventana se armaba en cada aviso del sistema, no una vez por
episodio. Android avisa en cada cambio de la lista de lo que está sonando, y esa
lista cambia decenas de veces por segundo. Su diagnóstico lo dice con números:
1350 avisos de "audio de otro mientras la app hablaba", y decenas de renglones
"Ventana del lector armada" entre las 12:56:38 y las 12:56:53. Con cada aviso la
ventana volvía a empezar, así que el tope de 3 s no caducaba nunca y la app se
quedaba muda para siempre.

**Y lo que la armaba era la propia app.** Sus pitidos salen con
`USAGE_MEDIA` (Audio.kt:238 y 305): cada pitido es una reproducción de
multimedia que aparece y desaparece, y eso dispara el aviso del sistema. Su voz
sale del motor del sistema, que usa `USAGE_ASSISTANCE_ACCESSIBILITY` por
defecto: la misma marca que el lector. Así que la app se oía a sí misma, se
tomaba por el lector y se callaba.

**Qué cambia aquí.**
- `Sorderas.nuevoEpisodio`: la ventana se arma solo al abrir episodio, o cuando
  ya caducó. Los avisos siguientes no la rearman ni se anotan.
- `vozPropiaHastaMs` (MainActivity.kt): cuánto se calcula que dura la frase que
  se acaba de mandar decir. Solo sirve para clasificar como nuestra una
  reproducción de accesibilidad. No para el análisis ni la pantalla.
- Un renglón por episodio, con cuántos avisos trajo, en vez de uno por aviso. El
  registro tiene doce huecos y se llenaba con esto: por eso el resumen decía
  "Último aviso: todavía ninguno" mientras la tabla de las seis cuerdas sí tenía
  un aviso anotado.

### 21.2 El techo de búsqueda, en la cuerda más aguda

**Qué es.** En el modo automático la app busca el periodo entre una cuarta por
debajo de la cuerda más grave y un techo por arriba. El techo eran 600 Hz fijos
(1300 en armónicos) con la cuerda más aguda en 329,6.

**Por qué importa.** Cualquier pico espurio por encima de la cuerda más aguda
entraba en la búsqueda, y después el plegado de octava lo convertía en otra
cuerda. Su diagnóstico trae 392 Hz en tres cuerdas distintas (La 2, Re 3, Mi 4) y
las tres acabaron en "cree que es Sol 3": 392 es Sol 4, y 196 es Sol 3.

**Qué cambia aquí.** `MainActivity.techoAuto()`: la cuerda más aguda con un 10%
de margen. Son unos 1,65 semitonos: una cuerda más pasada que eso no se ve, y
antes se veía como otra cuerda. Es a propósito.

### 21.3 Recorte y lector, medidos y anotados

**Qué es.** Cada lectura del diagnóstico dice ahora dos cosas más: `recorte`, el
porcentaje de muestras que vienen a tope en ese salto, y `lector`, si la ventana
del lector estaba armada en ese instante. Arriba, el resumen cuenta cuántas
lecturas hubo, cuántas con recorte y cuántas con el lector armado.

**De dónde sale.** Con la entrada a -9 dBFS (rmsEntrada 0,35) el micrófono
recorta, y una onda recortada es donde un detector de periodo se equivoca de
octava. `Detector.recorteUltimo` lo mide en el mismo recorrido que ya calcula el
nivel: no cuesta nada. Todavía no se rechaza ningún cuadro por recorte; primero
se mide, y con sus datos se decide.

**Y una regla que ya vale.** Una lectura tomada con la ventana del lector armada
es la voz del altavoz, no la cuerda: se sigue pintando, pero no se apunta en la
tabla de las seis cuerdas ni cambia la cuerda elegida. Se acabó el "creyó Sol 3"
cuando el que hablaba era el teléfono.

### 21.4 La voz no dice números que no existen

**Qué es.** "Baja 2350" no es una instrucción: es un número inventado sobre una
cuerda que la app ni siquiera ha identificado, y descontrola a quien afina.

**De dónde sale.** Medio semitono, 50 cents: por encima de ahí la lectura está
más cerca de la nota vecina que de la cuerda. Las zonas de afinado publicadas van
de 2 a 10 cents (Tunable 10, 6 o 2 según el nivel; Intoniva 3;
chromatic-tuner-android 4; GuitarTuner 5), así que entre 10 y 50 no hay ninguna
instrucción de afinado que dar.

**Qué cambia aquí.** `Voz.TOPE_NUMERO`: por encima de 50 cents la voz dice
"Sube" o "Baja" a secas. Los escalones de abajo (40, 30, 20, 15, 10, 5, 4, 3, 2,
1) no cambian. Y `Voz.nivel` devuelve el mismo escalón por encima del tope, para
que la voz no repita "Baja" en cada lectura disparatada. En pantalla se sigue
viendo el número completo: el que mira decide si le sirve.

### 21.5 "Casi" ya suena

**Qué es.** "Casi" era el aviso que más salía con una pulsación sola (la cuerda
se muere antes de los 300 ms que piden "Afinada") y el único que no tenía sonido.

**Qué cambia aquí.** Un earcon nuevo de una sola nota, Re 5, 140 ms, con el mismo
timbre que los otros cuatro (`Avisos.CASI`, `Sonidos.avisoCasi`). Una nota y no
dos ni tres: lo que más separa dos avisos es cuántas notas lleva cada uno. Con
1, 2, 2, 3 y 3 quedan cinco ritmos distintos, y la nota no se usa en ningún otro
aviso.

## 22. La 0.9.1, escrita y sin compilar: la estabilidad del "afinado"

José probó la 0.9.0 el 28 de diciembre: "es muy inestable: de repente sube, baja,
y dura para decirme si la cuerda está afinada o no". Y lo notó más con el lector
de pantalla desactivado, así que no era el lector. Esto está escrito y probado en
local; falta su orden para compilarlo.

### 22.1 La mediana ya no se tira en cada pulsación

**Qué es.** `Estabilidad.reiniciar()` borraba el historial de cinco lecturas en
cada ataque, así que las primeras lecturas de cada pulsación salían sin filtrar:
la mediana de una sola lectura es la lectura cruda.

**Qué cambia aquí.** Se parte en dos: `reiniciarAviso()` borra el aviso, el
contador de los 300 ms y el nivel de referencia, y conserva el historial. Se
llama en el ataque. La `reiniciar()` completa se queda para cuando cambia la
cuerda o se acaba la escucha.

**Riesgo medido.** El historial no puede arrastrar lecturas de otra cuerda,
porque al cambiar la cuerda se arma una Estabilidad nueva y vacía. Girando la
clavija sin cambiar de cuerda, la mediana se corrige en tres lecturas: 32 ms en
La 2 y arriba, 64 ms en Mi 2.

### 22.2 "Afinada" con dos lecturas seguidas, no con 300 ms

**Qué es.** El contador de los 300 ms se ponía a cero cada vez que la mediana se
salía de la banda (`Estabilidad.kt`, `desdeCerca = 0`). Con la mediana recién
reiniciada, eso pasaba a cada rato: no es que la cuerda se muriera, es que el
contador volvía a empezar.

**Qué cambia aquí.** Si hay dos lecturas seguidas dentro de la banda y el nivel
está 6 dB sobre la compuerta, se declara afinada sin esperar. Con las cuatro
condiciones: lectura CERCA y no FUERA; nivel 6 dB sobre la compuerta; la mediana
conservada también dentro de la banda; y solo dentro de la misma pulsación.

**Números.** El "afinada" pasa de 461-492 ms después de pulsar a 161-192 ms. Los
300 ms eran alcanzables (14 a 28 lecturas por pulsación en guitarra, 7 en el bajo
grave): lo que fallaba era el reinicio, no el tiempo.

### 22.3 La marca de pulsación llega a la cuerda

`notaEstable.actualizar(...)` recibía `a.pulsacion`, que solo es cierto en el
cuadro del golpe, y ese cuadro vuelve antes de llegar ahí. Ahora recibe el relevo
`pulsacionPendiente`, el mismo que ya usa el anuncio: una pulsación nueva sí
puede cambiar la cuerda de la pantalla.

### 22.4 La voz de una pulsación no espera dos segundos

Antes de esto, la voz tenía un mínimo de 2000 ms entre frases. Con el aviso en
cada pulsación, ese mínimo dejaba sin voz a la mitad de las pulsaciones. Ahora la
voz de una pulsación solo espera `Umbral.MINIMO_ENTRE_PULSACIONES_MS` (600 ms),
lo justo para no cortar una frase a medias y encadenar dos que no se entienden.

### 22.5 Mantener la última lectura buena

**Qué es.** Cuando la lectura de ahora no es de fiar (se va de octava, los dos
métodos no coinciden, no cae en ninguna cuerda), no se enseña ni se anuncia el
disparate: se sigue enseñando la última lectura buena de esa misma cuerda.

**De dónde sale.** Es lo que hace chromatic-tuner-android, que lo llama "hold the
reading through an octave slip" y "hold the last reading"
(`TuningProcessor.kt:113` y `159`), y lo que recomienda Robert Bristow-Johnson en
DSP Stack Exchange 24061: "hold the last good pitch value... until the next good
note is detected". El mismo commit de orthagh/basstrainer lo pide junto al
suavizado, con un "re-lock guard" para que la aguja se vuelva a enganchar cuando
la cuerda cambia de verdad.

**Qué cambia aquí.** `Mantener.kt` (regla probada sin Android) guarda la última
lectura buena con su hora, y la devuelve solo si es de la misma cuerda y no ha
pasado más de 1,5 s. Mientras se mantiene, no se anuncia nada: se pinta la
lectura vieja y se anota en el diagnóstico, con la hora de la que se mantiene.

**Los tres límites, y por qué.** Solo la misma cuerda, porque lo de otra cuerda no
sirve. Caduca a los 1,5 s, el mismo hueco que ya usa la estabilidad, para que no
se quede clavada una lectura vieja. Y no decide nada: no crea avisos ni estados,
solo repite uno que ya estaba confirmado, así que no puede colarse un "afinada"
que no existiera.

**El riesgo que queda.** La pantalla puede seguir diciendo "Afinada" hasta 1,5 s
después de que él haya movido la clavija, mientras no llegue una lectura fiable.
La voz no lo repite; el lector de pantalla sí podría leerlo si él va a mirar.

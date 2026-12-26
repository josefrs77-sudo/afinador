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

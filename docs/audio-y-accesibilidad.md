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

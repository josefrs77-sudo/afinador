# Afinador

Afinador de guitarra y bajo para Android, pensado primero para personas ciegas y
usable también con la vista.

## Dos pestañas

- **Sonidos**: se elige la cuerda y suena el tono de referencia; también afina
  por micrófono contra la cuerda elegida.
- **Automático**: no se elige cuerda, la app la reconoce. Muestra un estrobo (dos
  bandas de franjas que se frenan y se quedan quietas cuando la nota está
  afinada) y, para quien no ve, dos casillas: chasquidos que se frenan al
  acercarse, y voz que dice cuántos cents faltan, cada vez más fino (cuarenta,
  treinta, veinte, quince, diez, cinco, cuatro, tres, dos, uno) y "afinada" al
  llegar. Si la app duda de qué cuerda es, lo dice y se puede corregir con un
  toque.

## Qué hace

- Afina guitarra y bajo por micrófono, con estas afinaciones: guitarra estándar
  (Mi 2 a Mi 4), guitarra en Re grave, guitarra medio tono abajo, DADGAD,
  guitarra en Sol abierto, bajo de 4, bajo de 5, bajo de 6 y bajo de 4 en Re
  grave.
- Avisa con sonidos: dos notas que suben cuando la cuerda está baja, dos que
  bajan cuando está alta, un acorde corto cuando está afinada. Los avisos no
  dependen del lector de pantalla.
- Dice en voz alta el estado de la cuerda si se activa "Avisos por voz".
- Tono de referencia sostenido por cuerda: suena hasta que se para, para afinar
  de oído por batidos. Tres timbres, con órgano suave por defecto.
- Modo "afinar de oído": solo tonos, sin micrófono.
- Diagnóstico copiable: qué frecuencia oyó, con qué claridad, de dónde salió la
  lectura y por qué se descartó cuando se descartó.

## Qué no hace

- No se conecta a internet: la app no pide permiso de red, así que no puede
  mandar nada a ningún lado.
- No cambia la referencia: La 4 en 440 Hz.
- No detecta acordes ni afina instrumentos que no estén en la lista.
- No cambia la referencia de La 4 (440 Hz).

## Cómo está hecho

El motor no se conforma con el pico más fuerte del espectro:

1. Filtros en flujo (no por ventana): dos trampas de 50 y 60 Hz, un pasa altos
   por debajo de la cuerda y un pasa bajos muy arriba.
2. Aplanado del espectro con recorte central antes de medir, para que la
   resonancia de la caja o un formante no manden en la lectura.
3. Dos estimaciones independientes del período (la función de sesgo
   normalizada y el método de YIN). Si no coinciden, la lectura se descarta: no
   se inventa una nota.
4. Desajuste bidireccional de Maher y Beauchamp: se prueban la candidata, sus
   octavas y la propia cuerda, y gana la que explica mejor los armónicos.
5. Se descarta el zumbido de la red cuando el objetivo no está cerca de 50 ni
   60 Hz.
6. Histeresis de dos umbrales y confirmación sostenida antes de decir "afinada".

Las pruebas de `app/src/test` generan señales sintéticas (cuerdas pulsadas con
armónicos, ruido, zumbido de 60 Hz, octavas y silencio) y comprueban que el
motor diga lo que corresponde. En guitarra y bajo de 4 cuerdas el error medido
es menor a un centésimo de semitono.

## Compilar

El repositorio no guarda la llave de firma. El flujo de GitHub Actions
`.github/workflows/compilar-apk.yml` la toma de los secretos del repositorio
(`LLAVE_JKS_B64`, `LLAVE_STORE_PASSWORD`, `LLAVE_KEY_ALIAS`,
`LLAVE_KEY_PASSWORD`) y falla si falta, en vez de publicar un APK que después no
se pueda actualizar encima.

## Respaldo de la llave

La compilación deja un respaldo cifrado de la llave de firma
(`afinador-llave-de-firma.jks.enc`) cifrado con la misma contraseña de la llave,
y comprueba ahí mismo que descifra y coincide byte por byte con el original. Una
sola contraseña por app: la de su llave de firma. El respaldo se guarda fuera del
repositorio, en el teléfono del dueño.

## Licencia

Apache 2.0. Ver `LICENSE` y `NOTICE`.

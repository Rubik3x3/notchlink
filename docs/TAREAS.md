# Tareas chicas

Cada tarea se hace sola y con su propio commit. Leé antes [DEVELOPMENT.md](DEVELOPMENT.md). Cuando termines una, borrala de esta lista en
el mismo commit. `Server.kt` y los tests son los de `android/` salvo que diga otra cosa.

## 1. Responder 400 a un mensaje mal formado en Android

**Objetivo:** un `register` o un `prepare-upload` con JSON roto o incompleto lanza `JSONException`. `serve` solo atrapa
`IOException`, así que el error llega al sistema y cierra la app.

**Archivos:** `android/app/src/main/java/ar/talarico/notchlink/Server.kt`, función `serve`.

**Pasos:**
1. En la línea que llama a `route(req, ip, sender)`, agregá otro `catch` para `JSONException`.
2. Que devuelva `Reply(400, keepAlive = false)`.

`JSONException` ya está importada.

**No tocar:** el `catch` que ya existe ni la comprobación del certificado.

**Verificar:** en `android/`, `./gradlew testDebugUnitTest lintDebug`. Después, instalá y pasá un archivo en cada sentido.

**Resultado esperado:** compila, los tests pasan y las transferencias siguen andando.

## 2. Probar que las traducciones de la Mac estén completas

**Objetivo:** que falte una clave en un idioma haga fallar un test. Android ya lo controla con lint.

**Archivos:** un archivo nuevo, `Tests/NotchLinkTests/TranslationTests.swift`.

**Pasos:**
1. Ubicá `Resources/` a partir de `#filePath`, subiendo tres niveles.
2. Leé cada `Localizable.strings` con `NSDictionary(contentsOf:)`.
3. Compará el conjunto de claves de cada idioma con el de `en.lproj`.
4. Empezá el archivo con dos líneas en inglés que digan para qué existe.

**No tocar:** los archivos de `Resources/`.

**Verificar:** `swift test`. Borrá una clave de un idioma, comprobá que falla y volvé a ponerla.

**Resultado esperado:** todos los tests pasan, con uno más.

## 3. Cerrar en Android una transferencia abandonada entre dos archivos

**Objetivo:** si la Mac desaparece después de terminar un archivo y antes de empezar el siguiente, el teléfono deja la
transferencia abierta. Hoy solo vence un archivo a medias.

**Archivos:** `Server.kt`, funciones `prepare`, `upload` y `expire`.

**Entender antes:** `watch`, en `Sources/LocalSendKit/Server.swift`, resuelve lo mismo del lado de la Mac.

**Pasos:**
1. Agregá a `Session` el momento del último dato recibido, con `SystemClock.elapsedRealtime()`.
2. Actualizalo en `addProgress` y cuando termina un archivo.
3. Al crear la sesión, programá una revisión con `expiry.postDelayed`. Si pasó `RESUME_WINDOW_MS` sin datos, llamá a
   `end(complete = false)` en otro hilo y con `lock` tomado. Si no, volvé a programarla por el tiempo que falta.

**No tocar:** el tiempo de espera ni lo que hace `end`.

**Verificar:** en `android/`, `./gradlew testDebugUnitTest lintDebug`. En equipos reales, mandá varios archivos grandes desde la
Mac y apagale el WiFi. Repetilo varias veces para que alguna caiga entre dos archivos.

**Resultado esperado:** en poco más de un minuto el teléfono avisa que se cortó y acepta otra transferencia.

## 4. Actualizar la captura de la pantalla principal

**Objetivo:** `docs/media/android-home.png` es anterior a la fila para escanear un documento.

**Archivos:** `docs/media/android-home.png`.

**Pasos:**
1. Abrí la app en un emulador, en inglés, con una Mac de nombre genérico y recibiendo un archivo de prueba.
2. Sacá la captura con `adb exec-out screencap -p > docs/media/android-home.png`.

**No tocar:** los README. Usan el mismo nombre de archivo.

**Verificar:** mirá la imagen completa. No tiene que mostrar nombres, redes, direcciones ni notificaciones reales.

**Resultado esperado:** la captura muestra la fila "Scan a document" y mantiene el tamaño de la anterior.

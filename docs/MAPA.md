# Mapa de cambios

Los cambios más comunes, sacados del historial. Los nombres sin carpeta son de `Sources/NotchLink/` si terminan en `.swift` y de
`android/app/src/main/java/ar/talarico/notchlink/` si terminan en `.kt`.

En todos los casos, los tests son estos:

```sh
swift test                                              # Mac, desde la raíz
cd android && ./gradlew testDebugUnitTest lintDebug     # Android, con JAVA_HOME definido
```

- [Agregar una tarjeta al notch](#agregar-una-tarjeta-al-notch)
- [Agregar un comando entre los equipos](#agregar-un-comando-entre-los-equipos)
- [Agregar un campo al protocolo](#agregar-un-campo-al-protocolo)
- [Cambiar cómo se retoma una transferencia](#cambiar-cómo-se-retoma-una-transferencia)
- [Cambiar notificaciones, llamadas o códigos](#cambiar-notificaciones-llamadas-o-códigos)
- [Agregar un atajo de teclado](#agregar-un-atajo-de-teclado)
- [Cambiar o traducir un texto](#cambiar-o-traducir-un-texto)
- [Agregar un permiso en Android](#agregar-un-permiso-en-android)
- [Cambiar cómo sigue activa en segundo plano](#cambiar-cómo-sigue-activa-en-segundo-plano)
- [Cambiar la pantalla o la cámara del teléfono en la Mac](#cambiar-la-pantalla-o-la-cámara-del-teléfono-en-la-mac)
- [Cambiar el control de la Mac desde el teléfono](#cambiar-el-control-de-la-mac-desde-el-teléfono)
- [Cambiar el ícono o la marca](#cambiar-el-ícono-o-la-marca)

## Agregar una tarjeta al notch

**Archivos:** `AppModel.swift` (`Island`, `kind` y `show`), `IslandView.swift`, `PhoneCards.swift` o un archivo propio,
`Resources/*.lproj/Localizable.strings`, `Tests/NotchLinkTests/IslandTests.swift`.

**Entender antes:**
- El notch muestra un solo estado por vez. `show` lo cambia.
- `kind` identifica el tipo de estado. Si dos estados tienen el mismo, el cambio no se anima.
- El tamaño lo da la vista. La ventana es fija y transparente (`IslandPanel.swift`).
- En una Mac sin notch se dibuja uno (`NotchGeometry.drawn`), que muestra la batería o el avance en el medio (`middle` y
  `resting` en `IslandView.swift`). No aparece en pantalla completa.

**Pasos:**
1. Agregá el caso a `Island` y a `kind`.
2. Poné en `show` cuántos segundos queda. Sin eso, no se cierra sola.
3. Dibujala en el `switch` de `IslandView`, con las piezas de `IslandComponents.swift`.
4. Agregá los textos en todos los idiomas.

**Antes de commitear:** `swift test`. Probala con el mouse encima, en una Mac con notch y en un monitor sin notch.

**Riesgo:** MEDIO. Una tarjeta que no se cierra tapa las siguientes.
**Commits de ejemplo:** `e735b00`, `00b48bd`.
**Archivos:** `AppModel.swift` y `PhoneCards.swift`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Agregar un comando entre los equipos

**Archivos, de la Mac al teléfono:** `AppModel.swift` (mirá cómo se manda `scan`), `NotchLinkService.kt` (`command`).
**Archivos, del teléfono a la Mac:** `HomeScreen.kt` (`MacSection`), `RemoteControl.swift` (`run`).
**En los dos casos:** el comentario de `Sources/LocalSendKit/NotchLinkMessages.swift` y la tabla de
[ARQUITECTURA.md](ARQUITECTURA.md).

**Pasos:**
1. Elegí un nombre corto en minúsculas. Es el mismo texto en las dos apps.
2. Agregá primero el lado que lo recibe.
3. Agregá el botón del lado que lo manda, con su texto traducido.
4. Pensá qué ve el usuario si el otro equipo tiene una versión anterior y no lo conoce.

**Antes de commitear:** los tests de los dos lados y una prueba en equipos reales.

**Riesgo:** MEDIO. ALTO si el comando borra algo o muestra datos privados.
**Commits de ejemplo:** `2375932` hace sonar el teléfono, `f7b1493` agrega el escaneo.
**Archivos:** `NotchLinkMessages.swift`, `NotchLinkService.kt` y `RemoteControl.swift`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Agregar un campo al protocolo

**Archivos:** `Sources/LocalSendKit/Models.swift` o `NotchLinkMessages.swift`, `Protocol.kt` o `NotificationForwarder.kt`,
`Tests/LocalSendKitTests/MessageTests.swift`.

**Pasos:**
1. En Swift, agregalo como opcional.
2. En Kotlin, leelo con un valor por defecto y no lo mandes vacío.
3. Sumá un test que lea un mensaje sin ese campo.

**Antes de commitear:** los tests de los dos lados. Si tocaste `DeviceInfo` o `FileInfo`, probá también con LocalSend.

**Riesgo:** ALTO. Un campo obligatorio corta la conexión con las versiones anteriores.
**Archivos:** `Models.swift` y `Protocol.kt`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Cambiar cómo se retoma una transferencia

**Archivos:** `Sources/LocalSendKit/Server.swift` y `Client.swift`, `Server.kt`, `Client.kt`, `PendingSend.kt`,
`NotchLinkState.kt`, `Tests/LocalSendKitTests/ServerTests.swift`.

**Entender antes:**
- La sección "Cuando se corta la conexión" de [ARQUITECTURA.md](ARQUITECTURA.md).
- Una conexión cortada puede parecer viva un rato. Por eso `/resume` se la saca a la anterior.
- LocalSend no conoce `/resume`. Con esas apps, un corte termina la transferencia.

**Pasos:**
1. Escribí el caso en `ServerTests.swift`, que simula el corte sin red.
2. Cambiá los dos lados si cambia el acuerdo entre ellos.
3. Probá apagando el WiFi en la mitad de un archivo grande, en los dos sentidos.
4. Para el envío del teléfono, probá también cerrar la app en la mitad.

**Riesgo:** ALTO. Un error acá pierde archivos o los deja incompletos.
**Commit de ejemplo:** `5a74d97`.
**Archivos:** el `Server` de un lado y el `Client` del otro.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Cambiar notificaciones, llamadas o códigos

**Archivos:** `NotificationForwarder.kt`, `PhoneEventsTest.kt` en `android/app/src/test/`, `NotificationQueue.swift`,
`NotificationHistory.swift`, `PhoneCards.swift`.

**Entender antes:**
- El teléfono decide qué se manda. La Mac decide cómo se muestra.
- `verificationCode` busca el código en el texto. `isIncomingCall` reconoce una llamada.
- Las notificaciones con código no se guardan en el historial.

**Pasos:**
1. Para un código que no se detecta, agregá al test un texto inventado con la misma forma.
2. Cambiá la función y corré los tests.
3. Probá con una notificación real.

**Riesgo:** MEDIO. Son datos privados. No los escribas en el registro ni en un archivo nuevo.
**Archivos:** `NotificationForwarder.kt` y `PhoneEventsTest.kt`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Agregar un atajo de teclado

**Archivos:** `Shortcuts.swift` (`ShortcutAction` e `initial`), `AppModel.swift` (`perform`), `SettingsView.swift`
(`ShortcutRow`), `Resources/*.lproj/Localizable.strings`.

**Pasos:**
1. Agregá el caso a `ShortcutAction`. El compilador marca los otros lugares que faltan.
2. Resolvelo en `perform` y ponele nombre en `ShortcutRow`.
3. Si trae una combinación de fábrica, va en `initial`.

**No cambies** el nombre de un caso que ya existe. Es como queda guardado en la Mac del usuario.

**Riesgo:** BAJO.
**Commit de ejemplo:** `f7b1493`.
**Archivos:** `Shortcuts.swift`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Cambiar o traducir un texto

**Archivos:** en la Mac, `Resources/<idioma>.lproj/Localizable.strings`. En Android,
`android/app/src/main/res/values*/strings.xml`.

**Entender antes:** en la Mac, la clave es el texto en inglés. Si cambia en el código, cambia la clave en todos los idiomas.

**Pasos:**
1. Buscá el texto en inglés con `grep -rn "texto" Resources Sources android/app/src/main/res`.
2. Cambialo en todos los idiomas y conservá los marcadores, como `%@`, `%lld` o `%1$s`.
3. Que sea corto. Casi todo se lee en el notch o en una fila.

**Antes de commitear:** `plutil -lint Resources/*.lproj/*.strings` y el lint de Android.

**Riesgo:** BAJO. Un marcador de menos puede cerrar la app.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Agregar un permiso en Android

**Archivos:** `android/app/src/main/AndroidManifest.xml`, `Setup.kt`, los `strings.xml`, las tablas "What to turn on" y
"Qué activar" de los README.

**Pasos:**
1. Declaralo en el manifiesto.
2. Agregá su estado a `Setup` y a `Setup.refresh`.
3. Sumá la fila donde corresponda, con una frase que diga para qué sirve.
4. La app tiene que seguir andando si el usuario dice que no.
5. Fijate si Google Play lo permite. Si no, sacalo en `android/app/src/play/AndroidManifest.xml` y escondé su fila con
   `Context.declares` (`Setup.kt`). Explicá para qué es en `docs/store/README.md` y en `docs/PRIVACY.md`.

**Riesgo:** MEDIO. Cada fabricante muestra estos ajustes a su manera.
**Archivos:** `Setup.kt`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Cambiar cómo sigue activa en segundo plano

**Archivos:** `KeepAlive.kt`, `BootReceiver.kt`, `NotchLinkService.kt`, `PhoneTools.swift` (`wake`).

**Entender antes:** Android puede cerrar el servicio. `KeepAlive` lo revisa cada 15 minutos y `BootReceiver` lo abre al encender.
La Mac también puede despertarlo con `adb`. Algunos fabricantes agregan su propio permiso de inicio automático (`Autostart`).

**Pasos:**
1. Cambiá una sola cosa.
2. Probá apagar y encender el teléfono, sacar la app de recientes y forzar la detención.
3. Dejalo quieto con la pantalla apagada un rato largo y mandale un archivo.

**Riesgo:** ALTO. Falla distinto en cada marca y versión, y ningún test lo cubre.
**Commits de ejemplo:** `2375932`, `d22dbcd`.
**Archivos:** `KeepAlive.kt` y `NotchLinkService.kt`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Cambiar la pantalla o la cámara del teléfono en la Mac

**Archivos:** `PhoneTools.swift` (`open`), `WirelessAdb.kt`.

**Pasos:**
1. Probá primero la opción nueva de `scrcpy` en la terminal.
2. Agregala en `open`.
3. Probá por USB y por WiFi. El camino para encontrar el teléfono es distinto.

**Riesgo:** MEDIO. Depende de la versión de `scrcpy` instalada.
**Archivos:** `PhoneTools.swift`.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Cambiar el control de la Mac desde el teléfono

**Archivos:** `MacScreenActivity.kt` para los gestos y el teclado, `Vnc.kt` para la conexión y la imagen, `VncTest.kt`.

**Pasos:**
1. Si cambia cómo se lee la imagen, escribí el caso en `VncTest.kt`.
2. Hacé el cambio.
3. Probá con la pantalla de la Mac bloqueada y con dos monitores.

**Riesgo:** MEDIO.
**Archivos:** `Vnc.kt` o `MacScreenActivity.kt`, según el caso.
Si esto ya no funciona así, corregí esta sección antes de seguir.

## Cambiar el ícono o la marca

**Archivos:** los SVG de `docs/brand/`. Los PNG y el ícono de la Mac se generan.

**Pasos:** leé [brand/README.md](brand/README.md), editá el SVG y corré `docs/brand/export.sh`, que necesita `librsvg`. El ícono
de Android está aparte, en `android/app/src/main/res/drawable/`.

**Riesgo:** BAJO.
Si esto ya no funciona así, corregí esta sección antes de seguir.

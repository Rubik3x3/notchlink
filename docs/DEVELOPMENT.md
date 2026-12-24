# Working on the code

Guía para trabajar en el código de NotchLink. Para saber qué hace la app y cómo se instala, leé [README.md](../README.md).
Las reglas para contribuir están en [CONTRIBUTING.md](../CONTRIBUTING.md).

## Qué es

NotchLink conecta un teléfono Android con una Mac y muestra lo que pasa en el notch. Son dos apps que se hablan por la red
local. Pasan archivos con el protocolo LocalSend v2 y le suman mensajes propios, como notificaciones, llamadas y comandos.
No hay servidor en internet.

| Carpeta | Qué hay |
| --- | --- |
| `Sources/LocalSendKit/` | El protocolo del lado de la Mac. Sin interfaz |
| `Sources/NotchLink/` | La app de Mac, en SwiftUI |
| `Resources/` | Textos traducidos, `Info.plist` e ícono |
| `Tests/` | Tests de la Mac |
| `android/app/src/main/java/ar/talarico/notchlink/` | La app de Android, en Kotlin y Compose |
| `android/app/src/test/` | Tests de Android |
| `docs/` | Esta documentación, la marca y las capturas. Índice en `docs/README.md` |

## Comandos

```sh
swift build
swift test
./build-app.sh                 # crea build/NotchLink.app
./build-app.sh install         # además la copia a /Applications

cd android
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest lintDebug
./gradlew installDebug         # con un teléfono conectado
```

Solo una app puede usar el puerto 53317. Cerrá la NotchLink instalada y LocalSend antes de abrir una compilación propia.

## Dónde mirar para cambiar algo

`docs/MAPA.md` tiene los archivos, los pasos y el riesgo de cada caso.

| Quiero cambiar | Mac | Android |
| --- | --- | --- |
| El estado general | `AppModel.swift` | `NotchLinkState.kt`, objeto `NotchLink` |
| Lo que se ve en el notch | `IslandView.swift` y sus tarjetas | No aplica |
| La pantalla principal | No aplica | `HomeScreen.kt` |
| Recibir archivos | `Server.swift` | `Server.kt` |
| Mandar archivos | `Client.swift` | `Client.kt` |
| Los campos de los mensajes | `Models.swift`, `NotchLinkMessages.swift` | `Protocol.kt` |
| Encontrar el otro equipo | `Discovery.swift` | `Discovery.kt` |
| Emparejar | `PairingView.swift` | `PairActivity.kt`, `PairLink.kt` |
| Notificaciones y llamadas | `NotificationQueue.swift`, `PhoneCards.swift` | `NotificationForwarder.kt` |
| Comandos a distancia | `RemoteControl.swift` | `command` en `NotchLinkService.kt` |
| Seguir activa en segundo plano | `PhoneTools.wake` | `KeepAlive.kt`, `BootReceiver.kt` |

## Reglas

- El código, los comentarios y los commits están en inglés. Esta guía y los demás archivos nuevos de `docs/` están en castellano.
- Cada archivo empieza con dos o tres líneas que dicen para qué existe y quién lo usa.
- No se agregan dependencias. Las dos apps usan lo que trae cada plataforma.
- Un campo nuevo en un mensaje es siempre opcional. El otro equipo puede tener una versión anterior o ser LocalSend.
- Si cambia un mensaje, cambian las dos apps en el mismo commit.
- La identidad de un equipo es la huella de su certificado, nunca el nombre ni lo que diga el JSON.
- Todo texto visible va en los archivos de traducción, en todos los idiomas.
- La lógica con casos raros lleva un test sin red y sin dispositivo.

## Qué no tocar

- El puerto 53317, el grupo 224.0.0.167 y las direcciones de LocalSend. Si cambian, la app deja de hablar con LocalSend.
- La comprobación del certificado, en `Client.swift`, `Client.kt` y los dos servidores. Es lo que impide que otro equipo se
  haga pasar por el tuyo.
- El identificador `ar.talarico.notchlink`. Si cambia, los sistemas la tratan como otra app y se pierden los permisos.
- El certificado de la Mac, en Application Support, y la clave del teléfono, en Android Keystore. Borrarlos obliga a emparejar
  otra vez.

## Antes de commitear

1. Correr los tests del lado que cambió. Los dos, si cambió el protocolo.
2. Probar en equipos reales si cambió una transferencia, el emparejamiento, el segundo plano o el notch. Los tests no lo cubren.
3. Todo cambio de código que cambie algo descrito en `docs/` actualiza esa sección en el mismo commit.

El mensaje va en imperativo, corto, y explica el motivo si no es obvio.

## Cuando la documentación no alcanza

- Buscá primero en `docs/MAPA.md`.
- Si el código y la documentación no coinciden, manda el código.
- Hacé una tarea por vez. `docs/TAREAS.md` tiene varias listas para empezar.

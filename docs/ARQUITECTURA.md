# Arquitectura

Cómo se conectan las dos apps. Para saber qué archivo tocar en cada cambio, ver [MAPA.md](MAPA.md).

## Las piezas

```mermaid
flowchart LR
    subgraph Mac
        VIEW["IslandView, el notch"] --> MODEL["AppModel"]
        MODEL --> KIT["LocalSendKit"]
        MODEL --> TOOLS["PhoneTools, con scrcpy y adb"]
    end
    subgraph Android
        HOME["HomeScreen"] --> STATE["NotchLink, en NotchLinkState.kt"]
        SERVICE["NotchLinkService"] --> STATE
        FWD["NotificationForwarder"] --> STATE
    end
    KIT <-->|"HTTPS, puerto 53317"| SERVICE
    STATE -->|"HTTPS"| KIT
```

Las dos apps son servidor y cliente a la vez. Para mandar algo, cada una se conecta al servidor de la otra.

- **`AppModel`** guarda todo el estado de la Mac. `AppModel.Island` dice qué se muestra en el notch.
- **`NotchLink`**, en `NotchLinkState.kt`, guarda el estado del teléfono.
- **`NotchLinkService`** mantiene el servidor del teléfono con la app cerrada. Android obliga a mostrar una notificación fija.

## Cómo se encuentran

Cada equipo se anuncia por multicast, que es un mensaje que reciben todos los de la red, en `224.0.0.167:53317`. El otro responde
con `POST /register`. En modo privado el anuncio no lleva nombre, modelo ni batería.

## Cómo se reconocen

Cada equipo crea su propio certificado la primera vez. La huella SHA-256 de ese certificado es su identidad.

1. La Mac muestra un QR con sus direcciones, su huella y una clave de un solo uso (`PairLink`).
2. El teléfono se conecta, comprueba que la huella sea la del QR y manda la clave a `/pair`.
3. Los dos guardan la huella del otro.

Desde ahí, en modo privado cada servidor solo atiende certificados de confianza. La excepción es `/pair`. Un QR visto por
otra persona deja de servir cuando se cierra.

## Los mensajes

Todo pasa por `/api/localsend/v2/`. Las direcciones de LocalSend son `info`, `register`, `prepare-upload`, `upload` y `cancel`.
Estas son propias:

| Dirección | Para qué | La atiende |
| --- | --- | --- |
| `POST /pair` | Emparejar con la clave del QR | Mac |
| `POST /notchlink` | Notificaciones, llamadas y comandos | Las dos |
| `POST /photo` | La última foto del teléfono | Mac |
| `GET /resume` | Desde qué byte seguir un archivo | Las dos |

Los comandos viajan en `/notchlink`:

| Sentido | Comandos |
| --- | --- |
| Mac a teléfono | `ring`, `stopring`, `scan`, `silence`, `reply`, `dismiss` |
| Teléfono a Mac | `playpause`, `next`, `previous`, `volumeup`, `volumedown`, `mute`, `lock`, `sleep`, `dismissed`, `ringstopped` |

Las dos apps solo obedecen a equipos de confianza, aunque el modo privado esté apagado.

## Una transferencia

1. El que manda pide permiso con `prepare-upload` y la lista de archivos.
2. El que recibe pregunta al usuario o acepta solo, según el ajuste. Devuelve una clave por archivo.
3. Cada archivo va en un `upload`. Si trae SHA-256, se comprueba al final.
4. En Android, un archivo incompleto queda oculto para las demás apps hasta que termina.

## Cuando se corta la conexión

El que manda pregunta en `/resume` cuánto llegó y sigue desde ahí. Los tiempos son distintos en cada lado:

| Quién recibe | Cuánto espera |
| --- | --- |
| Mac | 20 minutos sin recibir ningún dato (`resumeWindow`) |
| Teléfono | 1 minuto con un archivo a medias (`RESUME_WINDOW_MS` en `Server.kt`) |

La Mac espera más porque Android puede cerrar la app en la mitad de un envío. El teléfono guarda lo que estaba mandando en
`PendingSend` y lo retoma cuando el sistema vuelve a abrir el servicio.

## Lo que queda guardado

| Qué | Dónde |
| --- | --- |
| Certificado de la Mac | `NotchLink/` dentro de Application Support |
| Clave del teléfono | Android Keystore. No se puede copiar |
| Historial de notificaciones | `NotchLink/history.json`. Dura 7 días y hasta 200 entradas. Sin códigos de verificación |
| Archivos recibidos en el teléfono | Descargas |

## Lo que usa programas externos

La pantalla y la cámara del teléfono usan `scrcpy` y `adb`, si están instalados. El control de la Mac desde el teléfono usa
Compartir Pantalla de macOS, con un cliente propio en `Vnc.kt`.

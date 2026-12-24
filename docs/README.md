# Documentación

| Si necesitás | Leé |
| --- | --- |
| Entender cómo se hablan las dos apps | [ARQUITECTURA.md](ARQUITECTURA.md) |
| Cambiar algo y saber qué archivos tocar | [MAPA.md](MAPA.md) |
| Una tarea chica lista para hacer | [TAREAS.md](TAREAS.md) |
| Los colores, el logo y los íconos | [brand/README.md](brand/README.md) |
| Volver a grabar los clips del README | [media/recorder/record.sh](media/recorder/record.sh) |
| Instalar, usar o resolver un problema | [README.md](../README.md) o [README.es.md](../README.es.md) |
| Contribuir | [CONTRIBUTING.md](../CONTRIBUTING.md) |

Las reglas para trabajar en el código están en [DEVELOPMENT.md](DEVELOPMENT.md).

## Parte pendiente de commit

Borrá esta sección cuando esos cambios estén commiteados. La documentación describe el código con ellos incluidos:

- El teléfono retoma un envío después de que Android cierra la app (`PendingSend.kt`, `NotchLink.runPendingSend` y
  `ACTION_SEND` en `NotchLinkService.kt`).
- La Mac espera 20 minutos sin recibir datos antes de cerrar una transferencia (`resumeWindow` y `watch` en `Server.swift`).
- Una transferencia cortada pregunta si guardar o borrar lo que llegó (`partial` en `AppModel.Island.done`).
- Los textos nuevos de `Resources/` y dos tests de `ServerTests.swift`.

En [ARQUITECTURA.md](ARQUITECTURA.md) depende de esto la sección "Cuando se corta la conexión". En [MAPA.md](MAPA.md),
"Cambiar cómo se retoma una transferencia".

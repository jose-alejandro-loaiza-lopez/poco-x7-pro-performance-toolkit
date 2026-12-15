# Rodin Control

Aplicación Android **Kotlin + Jetpack Compose** para controlar en runtime las frecuencias de **CPU y GPU**, governors, perfiles editables, `force120`, vigilante de carga y guardia térmica en el **POCO X7 Pro** (`rodin`, MediaTek MT6899 / Dimensity 8400-Ultra, Mali-G720 MC7), con **bootloader bloqueado** y root temporal (KernelSU / Magisk).

> **Aviso:** herramienta para root. Puede subir temperaturas, consumir más batería y afectar la estabilidad si se usa mal. No modifica `boot`, AVB, `dtbo` ni particiones del sistema: todos los cambios de CPU/GPU son en runtime y se pierden al reiniciar. Úsala bajo tu responsabilidad.

---

## Características

- **Dashboard en vivo:** frecuencias y carga por clúster de CPU, frecuencia/utilización/ceiling de GPU, temperaturas (GPU, Big, SoC, batería), estado de `mi_thermald`, batería/cargador, vigilante de carga, guardia térmica y `force120`.
- **CPU:** governor (desde los disponibles del kernel), límites mínimo/máximo por clúster con sliders discretos sobre las frecuencias reales, liberación de QoS de MediaTek (`thermal_message/cpu_limits`), control de `mi_thermald` y watchdog de carga.
- **GPU:** tabla OPP completa leída del kernel, fijado de OPP con la misma secuencia segura de escrituras de los scripts originales (con reintento si el HAL térmico pisa el límite), restauración a stock (754 MHz + `mi_thermald`) y aviso de `ceiling` cuando el thermal HAL limita la GPU.
- **Perfiles editables:** 4 perfiles integrados (Stock, Eco, Rendimiento, Gaming) que puedes editar, duplicar, eliminar (los personalizados), crear desde cero, exportar e importar en JSON y restablecer a fábrica.
- **Protecciones:**
  - **Vigilante de carga:** si `mi_thermald` está detenido, al conectar el cargador aplica stock, reactiva `mi_thermald` y detiene la guardia térmica para recuperar la **carga rápida de ~90 W**.
  - **Guardia térmica:** límite configurable (55–90 °C, 72 °C por defecto); si la temperatura máxima del núcleo lo alcanza, restaura stock automáticamente.
  - **Confirmación de alto riesgo:** aviso antes de detener `mi_thermald` o fijar GPU (desactivable en Ajustes).
  - **Validación y normalización:** rangos, governor, OPP y la invariante *GPU fijada ⇒ `mi_thermald` detenido*.
- **Extras:** `force120` (watchdog de 120 Hz para HyperOS), intervalo de telemetría (1/2/3 s) y restauración completa de fábrica.
- **Bilingüe ES/EN** según el idioma del sistema y **Material 3 Expressive oscuro** con acentos por clúster.
- **Sin permisos especiales:** no pide Internet, almacenamiento ni notificaciones. Todo el control pasa por `su`.

---

## Requisitos

- POCO X7 Pro (`rodin`) con Android 16 (probado en HyperOS; el motor shell espera los nodos de MT6899).
- Root por **KernelSU** o **Magisk** con `su` funcional para la app.
- Para compilar: JDK 17+ (probado con JDK 21), Android SDK con platform 36 y build-tools 36.0.0.

## Instalación

### Desde código

```bash
git clone https://github.com/jose-alejandro-loaiza-lopez/rodin-control.git
cd rodin-control
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

También puedes abrir el proyecto en Android Studio (Ladybug o superior) y ejecutar la configuración `app`, o descargar el **APK release firmado** desde **Releases**.

### Compilar release firmada

Crea `key.properties` en la raíz del proyecto (está en `.gitignore`) con:

```properties
storePassword=...
keyPassword=...
keyAlias=...
storeFile=C:/ruta/a/tu-keystore.jks
```

y ejecuta:

```bash
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Si `key.properties` no existe, `assembleRelease` genera un APK sin firmar y `assembleDebug` sigue funcionando normal.

Al abrir la app por primera vez, KernelSU/Magisk pedirá permiso de superusuario. La app instala su motor shell embebido en `/data/local/tmp/rodin-control/rodin.sh` (solo `/data/local/tmp`, nada en `/system`, `/vendor` ni boot). Si deniegas el acceso, vuelve a concederlo y la app reintentará automáticamente.

---

## Uso rápido

1. **Inicio:** telemetría en vivo, perfil activo, perfiles rápidos y estado de protecciones. El botón de engranaje abre Ajustes; **Restaurar stock** devuelve CPU, GPU y `mi_thermald` a fábrica y detiene vigilantes.
2. **CPU:** elige governor, mueve los sliders por clúster (valores reales del kernel), decide si `mi_thermald` sigue activo y si se libera el QoS de MTK. Aplicar detiene el vigilante anterior y, si lo dejas activado, arranca uno nuevo.
3. **GPU:** elige un OPP de la tabla (1300 MHz = tope real del chip, 1222, 1040 equilibrio, 754 stock). Fijar un OPP detiene `mi_thermald`; si el thermal HAL de MediaTek lo recorta verás el aviso de `ceiling` y puedes volver a stock.
4. **Perfiles:** aplica, edita, duplica, crea o elimina perfiles; exporta/importa JSON; restablece los integrados.
5. **Ajustes:** `force120`, guardia térmica (interruptor + límite), vigilante de carga, confirmación de alto riesgo, intervalo de telemetría y restauración de fábrica.

### Perfiles integrados

| Perfil | CPU | GPU | `mi_thermald` | Vigilante | 120 Hz | Riesgo |
|---|---|---|---|---|---|---|
| **Stock** | `sugov_ext`, rango HW | Stock 754 MHz | Activo | No | No | Bajo |
| **Eco** | `sugov_ext`, topes 1.0 / 1.4 / 1.4 GHz | Stock 754 MHz | Activo | No | No | Bajo |
| **Rendimiento** | `schedutil`, máximos HW, QoS liberado | Stock 754 MHz | Detenido | Sí | No | Alto |
| **Gaming** | `schedutil`, máximos HW, QoS liberado | Fija OPP 10 = 1040 MHz | Detenido | Sí | Sí | Alto |

Los integrados se pueden editar y restaurar después con **Perfiles → Restablecer integrados**. Los valores `0`/Auto en un rango significan “mínimo/máximo de hardware”.

### Watchdog de carga y carga rápida

`mi_thermald` aplica la política térmica de fábrica y también impone la GPU a 754 MHz. Los scripts originales lo detienen para fijar OPPs/rendimiento, pero con `mi_thermald` detenido la carga se vuelve lenta. Por eso el **vigilante de carga** se activa por perfil (Rendimiento/Gaming y nuevos perfiles por defecto) o desde CPU: cada 5 s comprueba batería y nodos `online`; al detectar cargador aplica stock completo, reactiva `mi_thermald`, detiene la guardia térmica y termina. La UI avisa cuando se dispara.

### Guardia térmica

Un demonio root independiente de la app (vive en `/data/local/tmp/rodin-control`, se apaga al reiniciar) lee cada 3 s las zonas térmicas (`gpu*`, `cpu-big*`, `cpu-medium*`, `cpu-little*`, `soc*`) y si el máximo supera el límite configurado aplica stock, detiene el vigilante de carga y registra el disparo. Se reinicia con cada aplicación de perfil/ajuste según el ajuste global de Ajustes.

---

## Arquitectura

Arquitectura limpia, multi-módulo y MVVM con flujo unidireccional (UDF):

```
┌──────────────────────────────────────────────────────────────────────┐
│ app           MainActivity · RodinNavHost (Compose) · AppContainer   │
├──────────────────────────────────────────────────────────────────────┤
│ feature/*     dashboard · cpu · gpu · profiles · settings            │
│               Screens (Compose) + ViewModels (StateFlow/UiState)     │
├──────────────────────────────────────────────────────────────────────┤
│ domain        Use cases (interactors) · interfaces de repositorio    │
│               ProfileValidator · DefaultProfiles (Kotlin puro)       │
├──────────────────────────────────────────────────────────────────────┤
│ data          Implementaciones de repositorio · DTO/mappers JSON     │
│               RootShell (su) · ScriptManager · SnapshotParser        │
│               assets/rodin.sh (motor POSIX embebido)                 │
├──────────────────────────────────────────────────────────────────────┤
│ core          model (Kotlin puro) · common (Result/Dispatcher)       │
│               designsystem (tema M3 Expressive + componentes)        │
└──────────────────────────────────────────────────────────────────────┘
```

**Regla de dependencias:** `feature → domain ← data`; `domain` y `core:model`/`core:common` son Kotlin puro sin Android (testeables en JVM); `data` y `ui` dependen del dominio, nunca al revés. `app` es el único módulo que conoce todas las implementaciones y construye el grafo en `AppContainer`.

### Patrones de diseño aplicados

- **Clean Architecture / separación por capas y módulos Gradle.**
- **MVVM + UDF:** cada pantalla tiene un `ViewModel` con un `data class UiState` inmutable expuesto como `StateFlow` y eventos one-shot por `Channel`.
- **Repository:** `TelemetryRepository`, `DeviceControlRepository`, `ProfileRepository`, `SettingsRepository` abstraen sysfs, root, archivos JSON y scripts.
- **Use Case / Interactor:** `ApplyProfileUseCase`, `ApplyCpuManualUseCase`, `SetGpuOppUseCase`, `UpdateGuardSettingsUseCase`, CRUD de perfiles, etc.
- **Result pattern:** `AppResult<T>` + `AppError`/`ErrorCode` sellados; los errores se traducen a mensajes localizados en UI.
- **Composition Root / manual DI:** `AppContainer` + factories (`viewModelFactory`) sin frameworks de codegen.
- **Adapter / Mapper:** DTOs `@Serializable` (`ProfileDto`, `SettingsDto`) separados del modelo de dominio.
- **Facade:** el repositorio de control expone operaciones de alto nivel sobre el motor shell; el motor concentra las secuencias seguras de escritura (tres escrituras GPU consecutivas, retry con `sleep 6`, `cpu_limits`, etc.).
- **State hoisting** y componentes reutilizables en `core:designsystem`.
- **Observación consciente del ciclo de vida:** `OnLifecycleStart` arranca/pausa el polling root cuando la pantalla queda en segundo plano, evitando procesos `su` innecesarios.

### Módulos

| Módulo | Tipo | Responsabilidad |
|---|---|---|
| `core:model` | Kotlin JVM | Modelos de dominio: snapshots, CPU/GPU, perfiles, ajustes, constantes. |
| `core:common` | Kotlin JVM | `AppResult`, `AppError`, `DispatcherProvider`. |
| `core:designsystem` | Android Lib | Tema oscuro M3 Expressive, paleta, tipografía, tarjetas, sliders, diálogos, banners, `OnLifecycleStart`. |
| `domain` | Kotlin JVM | Interfaces de repositorio, casos de uso, validación/normalización de perfiles y perfiles integrados. |
| `data` | Android Lib | Repositorios, `ProcessRootShell` (`su -c`), `ScriptManager` (instala el motor), parser de snapshot, persistencia JSON, `rodin.sh`. |
| `feature:dashboard` | Android Lib | Telemetría en vivo, perfil activo, perfiles rápidos, restaurar stock, avisos de disparo. |
| `feature:cpu` | Android Lib | Editor y aplicación de CPU (governor, rangos, QoS, `mi_thermald`, vigilante). |
| `feature:gpu` | Android Lib | Tabla OPP, fijado/restauración de GPU, estado y avisos de ceiling. |
| `feature:profiles` | Android Lib | Lista, editor, duplicado, borrado, reset, export/import JSON. |
| `feature:settings` | Android Lib | `force120`, guardia térmica, vigilante, general, dispositivo/seguridad. |
| `app` | Android App | `MainActivity`, navegación Compose, `AppContainer`, tema Android/icono. |

### Motor shell embebido

`data/src/main/assets/rodin.sh` es un script POSIX (`/system/bin/sh`) derivado de `gpu-core`, `cpu-profile.sh`, `force120-daemon` y `game-monitor.sh` de [rodin-gpu-cpu-tools](https://github.com/jose-alejandro-loaiza-lopez/rodin-gpu-cpu-tools). Comandos principales:

| Comando | Función |
|---|---|
| `snapshot` | Emite telemetría `clave=valor` en una sola llamada root (CPU, GPU, temps, batería, vigilantes, `force120`). |
| `opps` | Tabla OPP de GPU (`opp=idx:khz`). |
| `profile-apply` | Aplica un perfil completo de forma atómica (CPU, GPU, `mi_thermald`, `force120`, vigilante, guardia). |
| `cpu-manual` / `gpu-opp` / `gpu-stock` | Aplicaciones manuales desde las pantallas CPU/GPU. |
| `guard-set` / `watch-stop` | Control de guardia térmica y vigilante de carga. |
| `force120 start\|stop` | Watchdog de 120 Hz (settings, `cmd display`, `resetprop`). |
| `restore-all` | Restaura CPU/GPU/`mi_thermald` y detiene vigilantes y `force120`. |
| `__watch` / `__guard` / `__force120` | Demonios internos lanzados con `nohup setsid`, PID/log en `/data/local/tmp/rodin-control/`. |

Detalles de seguridad del motor:

- No escribe en `/system`, `/vendor`, `/product`, boot, DT ni AVB; todo es runtime o `/data/local/tmp`.
- Las escrituras GPU (`cooling=0`, `max_freq`, `fix_target_opp_index`) van seguidas, sin `sleep`, y se reintentan tras `reset_stock` + `sleep 6` si el `PPM Ceiling` no coincide.
- `mi_thermald` se detiene antes de fijar GPU; si se pide GPU fija con `mi_thermald` activo, el perfil se normaliza a detenido.
- Los demonios validan PID + `cmdline` antes de matar procesos y limpian su PID file en `EXIT`/señales.
- CPU: `scaling_min_freq` se baja al mínimo de hardware antes de escribir el nuevo máximo, y los valores se recortan a los límites reales del clúster.

---

## Compilar y probar

```bash
./gradlew test assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug   # opcional
```

Pruebas unitarias incluidas (JVM, sin dispositivo):

- `domain`: `ProfileValidatorTest` (reglas de perfiles integrados, rangos, OPP, invariantes) y `ApplyProfileUseCaseTest` (propagación de guardia térmica, validación previa, fallo root no marca perfil activo).
- `data`: `SnapshotParserTest` (parseo de snapshot, unidades, mismatch de ceiling, cálculo de carga por cluster, roundtrip DTO ↔ dominio).

El workflow `.github/workflows/android.yml` ejecuta pruebas, lint y build debug en cada push/PR y publica el APK debug como artefacto.

## Estructura de almacenamiento local

- `filesDir/profiles.json`: perfiles (integrantes + personalizados) con versión de esquema.
- `filesDir/settings.json`: ajustes de la app (guardia térmica, confirmación, intervalo, último perfil aplicado).
- `/data/local/tmp/rodin-control/rodin.sh`: motor shell instalado por la app.
- `/data/local/tmp/rodin-control/*.pid|*.log|*.last|*.limit|force120.hz`: estado de demonios runtime.

## Notas y limitaciones

- `force120 stop` solo detiene el watchdog; no restaura la tasa de refresco (cámbiala en Ajustes del sistema o reinicia), igual que en el script original.
- El thermal HAL de MediaTek/vendor sigue activo aunque `mi_thermald` esté parado; a alta temperatura puede limitar GPU/CPU (la UI lo muestra como `ceiling` / temperaturas).
- A 1300 MHz de GPU + CPU al máximo el equipo se calienta bastante; usa 1222/1040 o `gpu stock` si necesitas menos calor y mantén la guardia térmica activa.
- El motor está ajustado a `rodin`/MT6899. En otro dispositivo la app avisa de que no es compatible; no lo uses sin revisar rutas, tabla OPP y zonas térmicas.
- Los demonios (vigilante, guardia, `force120`) mueren al reiniciar igual que el root temporal; los archivos de estado en `/data/local/tmp` pueden persistir hasta el siguiente arranque/limpieza.

## Descargo de responsabilidad

Este proyecto no está afiliado a Xiaomi, POCO, MediaTek, Android ni Project Sekai. Úsalo solo en tu dispositivo y entiende los riesgos de ejecutar comandos como root. Los cambios de CPU/GPU/thermal son en runtime y no persistentes; `force120` modifica settings/props de pantalla que pueden persistir.

## Licencia

MIT — ver [LICENSE](LICENSE).

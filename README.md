# Rodin Control

**English:** [Read this README in English](README.en.md) — root performance toolkit for **POCO X7 Pro (`rodin`, MediaTek Dimensity 8400 / Mali-G720)** with runtime CPU/GPU tuning, editable profiles, Auto/60/90/120 Hz refresh forcing, POWERHAL GPU/CPU bypass, thermal guard, charge watchdog and HyperOS battery setup. Runtime-only; compatible with standard root (KernelSU/Magisk) and with temporary root via CVE-2026-43499 or CVE-2026-98260 on a locked bootloader, Android 16/17.

Aplicación Android **Kotlin + Jetpack Compose** para controlar en runtime las frecuencias de **CPU y GPU**, governors, perfiles editables, tasa de refresco forzada (60/90/120 Hz o Auto), bypass de límites POWERHAL de GPU y CPU, vigilante de carga y guardia térmica en el **POCO X7 Pro** (`rodin`, MediaTek MT6899 / Dimensity 8400-Ultra, Mali-G720 MC7). Funciona con root normal (KernelSU / Magisk) y es **compatible con root temporal logrado mediante CVE-2026-43499 o CVE-2026-98260 y bootloader bloqueado**, Android 16/17.

> **Aviso:** herramienta para root. Puede subir temperaturas, consumir más batería y afectar la estabilidad si se usa mal. No modifica `boot`, AVB, `dtbo` ni particiones del sistema: todos los cambios de CPU/GPU son en runtime y se pierden al reiniciar. Úsala bajo tu responsabilidad.

---

## Características

- **Dashboard en vivo:** frecuencias y carga por clúster de CPU, frecuencia/utilización/ceiling de GPU, temperaturas (GPU, Big, SoC, batería), estado de `mi_thermald`, batería/cargador, vigilante de carga, guardia térmica, tasa de refresco y estado de los límites POWERHAL de GPU/CPU.
- **Primer inicio:** ventana de bienvenida con descargo de responsabilidad y aceptación obligatoria antes de entrar a la app. Recomienda desactivar la optimización de batería y ofrece un botón que ajusta tanto Android (`dumpsys deviceidle whitelist +pkg`) como HyperOS/MIUI (PowerKeeper a `noRestrict` mediante su proveedor y autostart `MIUIOP 10008`), sin modificar particiones del sistema.
- **Ajuste HyperOS para juegos (120 fps):** en la bienvenida y en Ajustes, botón opcional para cerrar los juegos abiertos en segundo plano, revocar la autorización de Batería y rendimiento, borrar sus datos, desinstalar Joyose (usuario 0) y reactivar Wild Boost en Game Turbo al finalizar, además de un botón para restaurar la autorización y reinstalar Joyose. Pensado para los juegos de la lista que HyperOS limita a 60 fps (como Clash of Clans); puede aumentar el calor y el consumo, y los datos ya borrados de Batería y rendimiento no se recuperan.
- **CPU:** governor (desde los disponibles del kernel), límites mínimo/máximo por clúster con sliders discretos sobre las frecuencias reales, liberación de QoS de MediaTek (`thermal_message/cpu_limits`), evasión del límite POWERHAL de CPU, control de `mi_thermald` y watchdog de carga. Al volver a la pestaña CPU el editor se sincroniza con los cambios aplicados desde otras pantallas.
- **GPU:** tabla OPP completa leída del kernel, fijado de OPP con la misma secuencia segura de escrituras de los scripts originales (con reintento si el HAL térmico pisa el límite), restauración a stock (754 MHz + `mi_thermald`), evasión del límite POWERHAL de GPU y aviso de `ceiling` cuando el thermal HAL limita la GPU.
- **Perfiles:** 4 perfiles integrados (Stock, Eco, Rendimiento, Gaming). **Stock es el único bloqueado y no editable**; el resto y los personalizados se pueden editar, duplicar, eliminar (los personalizados), crear desde cero, exportar e importar en JSON y restablecer a fábrica.
- **Evadir límite POWERHAL de GPU (todas las apps):** MediaTek/Xiaomi aplica perfiles de energía por app (por ejemplo, Genshin Impact queda limitado por POWERHAL al OPP 21 = 754 MHz aunque fijes 1300 MHz). La opción **“Evitar límite POWERHAL de GPU”** desactiva solo el techo de GPU de POWERHAL (limitador 12) mediante el nodo de depuración del kernel (`switch 12 0 1` en `/proc/gpufreqv2/limit_table`), sin importar qué app o juego lo aplique; se aplica al instante sin demonio. Disponible como interruptor en **Ajustes** y **GPU**, y como campo de perfil (**desactivado por defecto**; úsalo solo si es necesario). Se restaura automáticamente con perfiles stock/GPU stock/restaurar fábrica. Los límites térmicos del kernel/HAL (`THERMAL_AP`, `PEAK_POWER`, etc.) siguen activos.
- **Evadir límite POWERHAL de CPU (todas las apps):** los perfiles por app también recortan la CPU (Genshin Impact a 1500/2600/2600 MHz). La opción **“Evitar límite POWERHAL de CPU”** mantiene `/proc/powerhal_cpu_ctrl/perfserv_freq` en los máximos de hardware con un demonio que solo actúa cuando POWERHAL aplica un tope (no hace nada si ninguna app está limitando la CPU). Disponible en **Ajustes**, **CPU** y como campo de perfil (**desactivado por defecto**; úsalo solo si es necesario). Tus rangos de CPU y los límites térmicos siguen mandando; se restaura con stock/fábrica.
- **Protecciones:**
  - **Vigilante de carga:** si `mi_thermald` está detenido, al conectar el cargador aplica el perfil **Stock**, reactiva `mi_thermald`, detiene la guardia térmica y conserva la tasa de refresco preferida de Ajustes para recuperar la **carga rápida de ~90 W**. El perfil activo cambia a Stock en el dashboard.
  - **Guardia térmica:** límite configurable (55–90 °C, 72 °C por defecto); si la temperatura máxima del núcleo lo alcanza, restaura stock automáticamente.
  - **Confirmación de alto riesgo:** aviso antes de detener `mi_thermald` o fijar GPU (desactivable en Ajustes).
  - **Validación y normalización:** rangos, governor, OPP y la invariante *GPU fijada ⇒ `mi_thermald` detenido*.
- **Extras:** tasa de refresco forzada a **60, 90 o 120 Hz** o **Auto** (modo preferido de Android + ajustes del sistema, sin watchdog), botón para abrir el [repositorio en GitHub](https://github.com/jose-alejandro-loaiza-lopez/poco-x7-pro-performance-toolkit), intervalo de telemetría (1/2/3 s), idioma de la app (Sistema/English/Español) y restauración completa de fábrica.
- **Bilingüe ES/EN** según el idioma del sistema y **Material 3 Expressive oscuro** con acentos por clúster.
- **Sin permisos especiales:** no pide Internet, almacenamiento ni notificaciones, y las copias de seguridad/transferencia de datos están desactivadas. Todo el control pasa por shells root gestionados con LibSU.

---

## Requisitos

- POCO X7 Pro (`rodin`) con Android 16/17 y HyperOS 3/4 (el motor shell espera los nodos de MT6899).
- Root con `su` funcional para la app (gestionado con **KernelSU** o **Magisk**). Compatible tanto con root normal/bootloader desbloqueado como con **root temporal mediante CVE-2026-43499 o CVE-2026-98260 y bootloader bloqueado**.
- Para compilar: JDK 17+ (probado con JDK 21), Android SDK con platform 36 y build-tools 36.0.0.

### Software probado en dispositivo real

Probado en un **POCO X7 Pro global** (`rodin`, modelo `2412DPC0AG`), con **Genshin Impact** instalado para validar la evasión de POWERHAL GPU/CPU:

**Versión actual (Android 17 / HyperOS 4):**
- **Android:** 17 (SDK 37, parche de seguridad `2026-11-01`)
- **HyperOS:** 4.0 (`OS4.0.2.0.XOJMIXM`, build `CP2A.260605.016`)
- **Kernel:** `6.6.118-android15-8-g0908354dac1b-ab16143355-4k` (`#1 SMP PREEMPT Thu Aug 20 09:40:32 UTC 2026 aarch64`)
- **Impresión digital de compilación:** `POCO/rodin_global/rodin:17/CP2A.260605.016/OS4.0.2.0.XOJMIXM:user/release-keys`
- **Estado del dispositivo:** bootloader bloqueado (`ro.boot.flash.locked=1`), verified boot `green`; root temporal mediante **CVE-2026-98260** con **KernelSU** (`me.weishu.kernelsu`, `v3.3.2`).

**Probado anteriormente (Android 16 / HyperOS 3):**
- Android 16 (SDK 36, parche de seguridad `2026-08-01`), HyperOS 3.0 (`OS3.0.302.0.WOJMIXM`, build `BP2A.250605.031.A3`), kernel `6.6.118-android15-8-ge56cf6b09cca-ab15511674-4k`, root temporal mediante CVE-2026-43499 con ReSukiSU (`com.resukisu.resukisu`).
- También funcionó en **HyperOS 3.0.304.0**.

## Instalación

### Desde código

```bash
git clone https://github.com/jose-alejandro-loaiza-lopez/poco-x7-pro-performance-toolkit.git
cd poco-x7-pro-performance-toolkit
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

Al abrir la app por primera vez se muestra la ventana de bienvenida con el descargo de responsabilidad y la sugerencia de desactivar la optimización de batería; al aceptarla se guarda en `settings.json` y no vuelve a mostrarse. KernelSU/Magisk pedirá permiso de superusuario. La app instala su motor shell embebido en `/data/local/tmp/rodin-control/rodin.sh` (directorio exclusivo de root `0700`, script `0700`, reemplazo atómico; solo `/data/local/tmp`, nada en `/system`, `/vendor` ni boot). Si deniegas el acceso, vuelve a concederlo y la app reintentará automáticamente.

---

## Uso rápido

1. **Bienvenida (primer inicio):** descargo de responsabilidad, aceptación obligatoria y botón opcional para desactivar la optimización de batería mediante `su`/shell. Solo se muestra una vez.
2. **Inicio:** telemetría en vivo, perfil activo, perfiles rápidos (sin duplicar Stock) y estado de protecciones. El botón de engranaje abre Ajustes; **Restaurar stock** devuelve CPU, GPU y `mi_thermald` a fábrica, reactiva los límites POWERHAL y detiene vigilantes y tasa forzada.
3. **CPU:** elige governor, mueve los sliders por clúster (valores reales del kernel), decide si `mi_thermald` sigue activo, si se libera el QoS de MTK y si se evade el límite POWERHAL de CPU. Aplicar detiene el vigilante anterior y, si lo dejas activado, arranca uno nuevo. Al entrar de nuevo en la pestaña se cargan los valores reales actuales.
4. **GPU:** elige un OPP de la tabla (1300 MHz = tope real del chip, 1222, 1040 equilibrio, 754 stock). Fijar un OPP detiene `mi_thermald`; si el thermal HAL de MediaTek lo recorta verás el aviso de `ceiling` y puedes volver a stock o evadir POWERHAL.
5. **Perfiles:** aplica, edita, duplica, crea o elimina perfiles; exporta/importa JSON; restablece los integrados. **Stock no se puede modificar**.
6. **Ajustes:** tasa de refresco forzada por defecto (60/90/120 Hz o Auto), límites POWERHAL de GPU y CPU, guardia térmica (interruptor + límite), vigilante de carga, confirmación de alto riesgo, intervalo de telemetría, idioma (Sistema/English/Español), botón al repositorio y restauración de fábrica.

### Perfiles integrados

| Perfil | CPU | GPU | `mi_thermald` | POWERHAL GPU / CPU | Vigilante | Refresco | Riesgo |
|---|---|---|---|---|---|---|---|
| **Stock** (bloqueado) | `sugov_ext`, rango HW | Stock 754 MHz | Activo | Normal / Normal | No | Auto | Bajo |
| **Eco** | `sugov_ext`, topes 1.0 / 1.4 / 1.4 GHz | Stock 754 MHz | Activo | Normal / Normal | No | Auto | Bajo |
| **Rendimiento** | `schedutil`, máximos HW, QoS liberado | Stock 754 MHz | Detenido | Normal / Normal | Sí | Auto | Alto |
| **Gaming** | `schedutil`, máximos HW, QoS liberado | Fija OPP 10 = 1040 MHz | Detenido | Normal / Normal | Sí | 120 Hz | Alto |

**Stock no se puede modificar** (ni editar ni sobrescribir por importación JSON). El resto de integrados se pueden editar y restaurar después con **Perfiles → Restablecer integrados**; también se pueden duplicar para crear variantes. Los valores `0`/Auto en un rango significan “mínimo/máximo de hardware”.

### Watchdog de carga y carga rápida

`mi_thermald` aplica la política térmica de fábrica y también impone la GPU a 754 MHz. Los scripts originales lo detienen para fijar OPPs/rendimiento, pero con `mi_thermald` detenido la carga se vuelve lenta. Por eso el **vigilante de carga** se activa por perfil (Rendimiento/Gaming y nuevos perfiles por defecto) o desde CPU: cada 5 s comprueba batería y nodos `online`; al detectar cargador aplica stock completo, reactiva `mi_thermald`, detiene la guardia térmica y termina. La UI avisa cuando se dispara y sincroniza el perfil activo a **Stock** en el dashboard (también al abrir la app si se disparó en segundo plano). Al restaurar stock conserva la tasa de refresco preferida de Ajustes en lugar de volver a Auto.

### Límite POWERHAL de GPU en juegos

En `rodin`, `/vendor/etc/power_app_cfg.xml` define perfiles de energía por app; el bloque de Genshin Impact incluye `PERF_RES_GPU_FREQ_MAX=21` (OPP 21 = 754 MHz) y topes de CPU. Al pasar el juego a primer plano, `MTK_APPList`/`libPowerHal` escriben un `perf_lock` con `setGPUFreq max:21` (limitador `POWERHAL`, id 12) que gana sobre `fix_target_opp_index`, `devfreq` y `mi_thermald`: por eso `gpu 1300` no surte efecto mientras el juego está activo (el `ceiling=21` ya lo reflejaba). Al salir del juego, POWERHAL vuelve a ceiling 0.

La app expone la opción **“Evitar límite POWERHAL de GPU”** (interruptor en Ajustes y GPU, badge/campo en perfiles; desactivada por defecto, úsala solo si es necesario) que ejecuta en runtime:

```sh
echo "switch 12 0 1" > /proc/gpufreqv2/limit_table   # desactiva ceiling POWERHAL (c_enable=0)
echo "switch 12 1 1" > /proc/gpufreqv2/limit_table   # restaura el limitador de fábrica
```

Es global para todas las apps/juegos (no depende del nombre del juego ni toca `/vendor`), por lo que evita cualquier perfil por app. Al aplicarlo, la línea de `limit_table` pasa de `12 POWERHAL 2 21 40 1 1` a `12 POWERHAL 2 21 40 0 1` y el snapshot muestra `gpu.powerhal=0` (el dashboard lo indica como **Evadido**). **Advertencia:** desactiva todos los techos de GPU de POWERHAL, no solo el de Genshin; los limitadores térmicos del kernel (`THERMAL_AP`, `THERMAL_EB`, `PEAK_POWER`, etc.) y el HAL térmico siguen activos, pero conviene mantener la guardia térmica y vigilar temperaturas si juegas a OPPs altos. Se restaura automáticamente al aplicar un perfil con la opción apagada, al pulsar **Restaurar GPU stock** o **Restaurar stock/fábrica**.

### Límite POWERHAL de CPU en juegos

`power_app_cfg.xml` también limita la CPU con `PERF_RES_CPUFREQ_MAX_CLUSTER_*` (el bloque de Genshin Impact fija 1500/2600/2600 MHz). El driver `powerhal_cpu_ctrl` expone esos límites en `/proc/powerhal_cpu_ctrl/perfserv_freq` con formato de pares `min max` por núcleo; para escribir hay que enviar **un trío por clúster** (`<cpu> <min> <max>` con CPU 0/4/7), porque el driver ignora listas planas silenciosamente. POWERHAL reaplica los topes al abrir el juego y en algunos momentos del juego, por lo que la evasión usa un demonio ligero (`cpu_bypass.pid`) que:

1. Detecta cuándo `perfserv_freq` tiene algún máximo por debajo del máximo de hardware.
2. Recuerda el tope más bajo visto por clúster y el paquete en primer plano (para restaurar el perfil de app si se desactiva con el juego aún delante).
3. Reescribe el máximo de POWERHAL a los máximos de hardware (2100/3000/3250 MHz), sin tocar `scaling_min_freq`/`scaling_max_freq` del perfil ni los límites térmicos.

La opción **“Evitar límite POWERHAL de CPU”** está como interruptor en **Ajustes** y **CPU**, y como campo de perfil (`bypassPowerHalCpuLimit`, desactivado por defecto; úsalo solo si es necesario). El snapshot expone `cpu.powerhal_bypass=1|0`. Al desactivarla, aplicar un perfil con la opción apagada, pulsar **Restaurar stock** o **Restaurar valores de fábrica** se detiene el demonio y se restauran los topes de app de POWERHAL si el mismo juego sigue en primer plano; en caso contrario se dejan los máximos de hardware (estado de fábrica en reposo). **Advertencia:** desactiva los topes de CPU de POWERHAL para todas las apps; los rangos de CPU que elijas y los límites térmicos del kernel/HAL siguen activos.

### Tasa de refresco forzada (60/90/120 Hz o Auto)

El panel de `rodin` se usa a `60`, `90` o `120` Hz (`30 Hz` se retiró porque la pantalla no está pensada para funcionar a esa tasa salvo en AOD). En **Ajustes** se elige la tasa por defecto (`60`, `90`, `120` o `Auto`); al elegirla se aplica en ese momento y se guarda como preferencia del usuario. En Extras de cada perfil se elige `Auto` (usa la preferencia de Ajustes) o una tasa fija que la sobrescribe mientras ese perfil esté activo. El perfil **Stock** y cualquier perfil en **Auto** restauran la tasa configurada en Ajustes; `Auto` en Ajustes deja el refresco automático del sistema. El motor aplica la tasa una sola vez mediante `cmd display set-user-preferred-display-mode <w> <h> <hz>` (con el fps exacto del HAL) y los settings del sistema (`thermal_limit_refresh_rate`, `min_refresh_rate`, `peak_refresh_rate`, `secure user_refresh_rate`, `miui_refresh_rate`); no lanza ningún watchdog, porque DisplayManager mantiene el modo preferido de forma persistente. Antes de forzar por primera vez guarda los valores originales de esos settings y props en `refresh.saved`. Elegir **Auto**, aplicar un perfil sin tasa forzada o restaurar stock elimina el modo preferido, restaura los valores originales y detiene cualquier demonio legado `force120`/`__refresh` que pudiera estar interfiriendo. El cambio de tasa se hace en un solo paso (sin parpadeo entre tasas) y el snapshot lee la tasa real de SurfaceFlinger.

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
│               LibSU RootShell · ScriptManager · SnapshotParser       │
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
| `data` | Android Lib | Repositorios, `LibSuRootShell` ([LibSU](https://github.com/topjohnwu/libsu), lista blanca de comandos y quoting), `ScriptManager` (instala el motor), parser de snapshot, persistencia JSON, `rodin.sh`. |
| `feature:dashboard` | Android Lib | Telemetría en vivo, perfil activo, perfiles rápidos, restaurar stock, avisos de disparo. |
| `feature:cpu` | Android Lib | Editor y aplicación de CPU (governor, rangos, QoS, `mi_thermald`, vigilante). |
| `feature:gpu` | Android Lib | Tabla OPP, fijado/restauración de GPU, estado y avisos de ceiling. |
| `feature:profiles` | Android Lib | Lista, editor, duplicado, borrado, reset, export/import JSON. |
| `feature:settings` | Android Lib | Tasa de refresco forzada (60/90/120 Hz o Auto), límites POWERHAL GPU/CPU, guardia térmica, vigilante, general e idioma, repositorio y dispositivo/seguridad. |
| `app` | Android App | `MainActivity`, navegación Compose, `AppContainer`, tema Android/icono. |

### Motor shell embebido

`data/src/main/assets/rodin.sh` es un script POSIX (`/system/bin/sh`) con el motor embebido. Comandos principales:

| Comando | Función |
|---|---|
| `snapshot` | Emite telemetría `clave=valor` en una sola llamada root (CPU, GPU, temps, batería, vigilantes, tasa de refresco, POWERHAL GPU/CPU). |
| `opps` | Tabla OPP de GPU (`opp=idx:khz`). |
| `profile-apply` | Aplica un perfil completo de forma atómica (CPU, GPU, `mi_thermald`, evasión POWERHAL GPU/CPU, tasa de refresco, vigilante, guardia). |
| `cpu-manual` / `gpu-opp` / `gpu-stock` | Aplicaciones manuales desde las pantallas CPU/GPU (`gpu-stock` restaura también el limitador POWERHAL GPU). |
| `powerhal-bypass <0\|1>` | `1` desactiva el techo de GPU de POWERHAL (`switch 12 0 1`); `0` restaura el limitador de fábrica (`switch 12 1 1`). |
| `powerhal-cpu-bypass <0\|1>` | `1` arranca el demonio que mantiene `perfserv_freq` en máximos de hardware; `0` lo detiene y restaura los topes de app si el mismo juego sigue delante. |
| `refresh-rate <60\|90\|120\|off>` | Aplica la tasa de refresco una sola vez (settings, `cmd display`, `resetprop`) sin watchdog; `off` restaura los valores originales y vuelve a refresco automático. `force120` se mantiene como alias legado. |
| `guard-set` / `watch-stop` | Control de guardia térmica y vigilante de carga. |
| `battery-optimization-ignore <package>` | Añade la app a la lista blanca de Doze de Android (`dumpsys deviceidle whitelist +pkg`), pone su política de PowerKeeper en `noRestrict` («Sin restricciones» en HyperOS/MIUI) y permite el autostart `MIUIOP 10008`. Solo afecta a ajustes runtime del sistema; no modifica particiones. |
| `hyperos-game-tweak <1\|0>` | `1` cierra los juegos de Game Turbo que sigan en ejecución, revoca la autorización de Batería y rendimiento, borra sus datos, desinstala Joyose (usuario 0) y reactiva Wild Boost en Game Turbo; `0` restaura la autorización y reinstala Joyose. No modifica particiones. |
| `restore-all` | Restaura CPU/GPU/`mi_thermald`, reactiva límites POWERHAL y detiene vigilantes y tasa forzada. |
| `__watch` / `__guard` / `__cpubypass` | Demonios internos lanzados con `nohup setsid`, PID/log en `/data/local/tmp/rodin-control/`. El refresco ya no usa demonio. |

Detalles de seguridad del motor:

- No escribe en `/system`, `/vendor`, `/product`, boot, DT ni AVB; todo es runtime o `/data/local/tmp`.
- Las escrituras GPU (`cooling=0`, `max_freq`, `fix_target_opp_index`) van seguidas, sin `sleep`, y se reintentan tras `reset_stock` + `sleep 6` si el `PPM Ceiling` no coincide.
- `mi_thermald` se detiene antes de fijar GPU; si se pide GPU fija con `mi_thermald` activo, el perfil se normaliza a detenido.
- Los demonios validan PID + `cmdline` antes de matar procesos y limpian su PID file en `EXIT`/señales. Los archivos PID deben ser regulares, de root y no ser enlaces simbólicos.
- CPU: `scaling_min_freq` se baja al mínimo de hardware antes de escribir el nuevo máximo, y los valores se recortan a los límites reales del clúster.
- El motor arranca con `umask 077`, valida argumentos numéricos/OPP/gobernador/paquete y no usa `eval`; `/data/local/tmp/rodin-control` es un directorio exclusivo de root (`root:root`, `0700`) y se eliminan enlaces simbólicos antes de usar sus archivos de estado.

### Seguridad de la app

- La app no declara permiso de `INTERNET`, bloquea tráfico en claro (`usesCleartextTraffic=false`) y desactiva copias de seguridad y transferencia entre dispositivos (`allowBackup=false` y reglas de exclusión total).
- El shell root persistente usa [LibSU](https://github.com/topjohnwu/libsu) (`LibSuRootShell`): cada argumento se entrecomilla, solo se permiten comandos del motor en una lista blanca, la salida se limita y cada trabajo tiene timeout. El motor se instala con reemplazo atómico, propiedad `root:root` y permisos `0700` sin escribir en particiones del sistema.
- La importación JSON de perfiles tiene un límite de 256 KiB y 200 perfiles, se valida cada perfil con `ProfileValidator` y **Stock** no se puede sobrescribir.

---

## Compilar y probar

```bash
./gradlew test assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug   # opcional
```

Pruebas unitarias incluidas (JVM, sin dispositivo):

- `domain`: `ProfileValidatorTest` (reglas de perfiles integrados, rangos, OPP, refresco, invariantes), `ApplyProfileUseCaseTest` (propagación de guardia térmica, validación previa, Stock de solo lectura, validación de tasas, fallo root no marca perfil activo) y `SyncChargeWatchUseCaseTest` (el vigilante de carga cambia el perfil activo a Stock, restaura la tasa de refresco preferida y no pisa perfiles aplicados después).
- `data`: `SnapshotParserTest` (parseo de snapshot, unidades, mismatch de ceiling, crecimiento POWERHAL, refresco y compatibilidad legacy, cálculo de carga por cluster, roundtrip DTO ↔ dominio) y `RootShellHardeningTest` (quoting de argumentos, lista blanca de comandos y límite de salida).

El workflow `.github/workflows/android.yml` ejecuta pruebas, lint y build debug en cada push/PR y publica el APK debug como artefacto.

## Estructura de almacenamiento local

- `filesDir/profiles.json`: perfiles (integrados + personalizados) con versión de esquema (v4; importa v1/v2/v3 automáticamente y deja los bypass POWERHAL de los integrados desactivados).
- `filesDir/settings.json`: ajustes de la app (guardia térmica, confirmación, intervalo, último perfil aplicado, tasa de refresco preferida, idioma y aceptación del primer inicio).
- `/data/local/tmp/rodin-control/`: directorio exclusivo de root (`0700`) con `rodin.sh` (`0700`) y estado runtime; `filesDir/*.json` queda fuera de copias de seguridad y transferencia.
- `/data/local/tmp/rodin-control/*.pid|*.log|*.last|*.limit|*.pkg|refresh.*|cpu_bypass.*`: estado de demonios runtime, creado con `umask 077`.

## Notas y limitaciones

- Al elegir **Auto** en Ajustes o restaurar stock con la preferencia en Auto, la tasa de refresco vuelve a modo automático (se limpia el modo preferido y los settings de forzado); si el sistema decide otra tasa dinámica es su comportamiento normal. Si la preferencia es 90 Hz, restaurar stock vuelve a forzar 90 Hz.
- El thermal HAL de MediaTek/vendor sigue activo aunque `mi_thermald` esté parado; a alta temperatura puede limitar GPU/CPU (la UI lo muestra como `ceiling` / temperaturas). La evasión de POWERHAL no desactiva estos límites térmicos.
- La evasión de POWERHAL GPU (`switch 12 0 1`) y CPU (`/proc/powerhal_cpu_ctrl/perfserv_freq`) depende de nodos del kernel de `rodin`; si un kernel futuro no los expone, la opción falla con aviso de dispositivo no compatible y no rompe el resto de ajustes. Es runtime: un reinicio restaura los limitadores.
- A 1300 MHz de GPU + CPU al máximo el equipo se calienta bastante; usa 1222/1040 o `gpu stock` si necesitas menos calor y mantén la guardia térmica activa.
- El motor está ajustado a `rodin`/MT6899. En otro dispositivo la app avisa de que no es compatible; no lo uses sin revisar rutas, tabla OPP y zonas térmicas.
- Los demonios (vigilante, guardia, bypass CPU) mueren al reiniciar igual que el root temporal; el motor detecta el cambio de `boot_id` al ejecutar el primer comando tras un reinicio: borra PID/estado viejos, restaura los settings originales de refresco y deja el snapshot en stock. La app también guarda el `boot_id` en sus ajustes para marcar **Stock** como perfil activo tras un reinicio. El valor persistente `user_preferred_refresh_rate` se mantiene en su valor original mientras se fuerza la tasa, de modo que el modo forzado no sobrevive al reinicio.
- El refresco forzado no usa demonio: el modo preferido de Android se mantiene en memoria hasta elegir Auto o restaurar stock. Si el celular se apaga con el refresco forzado, al encender vuelve al refresco automático; si quedaron settings de refresco persistidos de una sesión anterior, se restauran automáticamente en cuanto la app ejecuta el motor con root.
- Desactivar la optimización de batería es opcional pero recomendado: evita que Android/HyperOS restrinja la app y su gestión root en segundo plano. En HyperOS no basta la lista blanca de Android: PowerKeeper mantiene su propia política por app (`bgControl`), y el botón del primer inicio la cambia a `noRestrict` además de añadir la app a Doze y permitir el autostart (`MIUIOP 10008`). Los cambios de CPU/GPU sí persisten sin la app abierta; esto ayuda a que la telemetría y los procesos gestionados por la app no se corten. El estado «Sin restricciones» de la ventana solo se marca cuando están configurados Android y HyperOS.
- `devfreq: dummy` en GPU es el estado normal de fábrica de `rodin`: el governor `dummy` no escala la GPU por su cuenta; la frecuencia la controla el driver `gpufreqv2` de MediaTek mediante `fix_target_opp_index` y la tabla OPP. El motor escribe `dummy` igual que el `gpu-core` original al volver a stock.

## Descargo de responsabilidad

Este proyecto no está afiliado a Xiaomi, POCO, MediaTek ni Android. Úsalo solo en tu dispositivo y entiende los riesgos de ejecutar comandos como root. Los cambios de CPU/GPU/thermal son en runtime y no persistentes; el forzado de tasa de refresco modifica settings/props de pantalla que pueden persistir hasta restaurar.

## Licencia

MIT — ver [LICENSE](LICENSE).

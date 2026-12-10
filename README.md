# Vitara Launcher

Launcher (pantalla de inicio) para radios Android de carro, hecho para un **Suzuki Vitara de 3 puertas**. El protagonista es un Vitara en 3D; alrededor van la música, la ruta del GPS y una barra de accesos rápidos, todo optimizado para pantallas de 1024×600.

![Vitara Launcher](docs/captura.png)

## Qué hace

- **Vitara en 3D:** visto desde atrás. Antes de un giro del GPS rota 10° para mostrar un poco el costado y parpadea la direccional de ese lado. La carretera avanza con la velocidad, salen estelas de viento, notas musicales cuando hay música y se encienden las luces de freno cuando está detenido.
- **Vista 360:** desliza hacia la derecha desde el inicio para ver el carro completo y girarlo con el dedo, o con los botones Frente, Lado, Atrás y Tres cuartos.
- **Franja de música** abajo, con los botones (⏮ ⏯ ⏭) a la izquierda, del lado del conductor: título, artista, barras de audio y progreso. Cada botón tiene su animación y su clic.
  - **Bluetooth** y cualquier app con sesión multimedia (Spotify, YouTube Music…).
  - **Música local** del radio: canción, estado y progreso reales, y control completo.
  - **Radio FM** del radio: frecuencia en vivo, emisora anterior/siguiente, apagar y encender.
  - Manda la fuente que empezó a sonar más recientemente.
- **Ruta alrededor del carro** (OsmAnd, Google Maps, Waze…): la maniobra arriba a la derecha, el tiempo restante a la izquierda y la distancia total a la derecha. Solo aparece con una ruta activa, y el acceso de Mapas muestra un punto verde.
- **Barra lateral** a la derecha: Radio, Música, Teléfono, Mapas, CarPlay y todas las apps. Mantén presionado un botón para elegir qué app abre.
- **Página de apps** deslizando hacia la izquierda.
- **Modelo 3D propio:** `tools/render_vitara.py` arma el Vitara low-poly por código y genera las 72 vistas (una cada 5°) que usa la app: `python3 tools/render_vitara.py app/src/main/assets/car --assets` (requiere Pillow).
- **Pantalla completa**: la barra del sistema solo aparece con el gesto.
- **Se recupera al despertar** el radio después de apagar el carro (GPS, avisos y música).

## Radio compatible

Probado en un radio genérico Android 12 (CPU A7 4×1,1 GHz, Mali-450, 1024×600) con el firmware XYGala/acloud, que trae estas apps:

| App | Paquete |
|---|---|
| Música local | `com.acloud.stub.localmusic` |
| Radio FM | `com.android.fmradio` |
| Launcher original | `com.xygala.launcherall` |

En otros radios funciona como launcher normal. Los controles de Música local y Radio FM solo aplican a este firmware.

## Instalación

1. Descarga el APK más reciente (`VitaraLauncher-X.Y.apk`) de la sección [Releases](../../releases) y cópialo a una memoria USB.
2. En el radio, abre el archivo con el administrador de archivos e instálalo. Permite instalar apps de origen desconocido si lo pide.
3. Presiona **Inicio** y elige **Vitara Launcher** → **Siempre**.
4. Toca **Activar** (arriba a la derecha) y activa el **acceso a notificaciones** para Vitara Launcher. Sin esto no se ve la música ni la ruta.
5. Permite la **ubicación** para la velocidad.

Para volver al launcher original: Ajustes → Apps → Apps predeterminadas → App de inicio.

## Menús ocultos

- **Diagnóstico de música:** mantén presionada la tarjeta de música. Muestra las últimas señales recibidas y, en **Más…**, herramientas para ver señales de las apps, ajustes del sistema y exportar APKs a una memoria USB.
- **Señales del CAN bus:** mantén presionada la velocidad. Muestra en vivo velocidad, luces y batería si el arnés CAN del radio las envía.

## Compilar

Requiere JDK 17 y el SDK de Android (compileSdk 34).

```bash
./gradlew assembleRelease
```

El APK queda en `app/build/outputs/apk/release/app-release.apk`, firmado con la llave de depuración.

Requisitos del radio: Android 8 o superior, `minSdk 26`, `targetSdk 31`, 32 bits (ARMv7) compatible.

## Versiones

Cada versión se publica en [Releases](../../releases) con su APK. El número de versión está en `app/build.gradle` (`versionName` / `versionCode`).

## Créditos

- Fuente **Rajdhani** de Indian Type Foundry, bajo la licencia SIL Open Font License.
- Suzuki y Vitara son marcas de Suzuki Motor Corporation. Este es un proyecto personal sin relación con Suzuki.

## Licencia

MIT. Ver [LICENSE](LICENSE).

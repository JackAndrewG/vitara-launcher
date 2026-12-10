# Vitara Launcher

Launcher (pantalla de inicio) para radios Android de carro, hecho para un **Suzuki Vitara de 3 puertas**. Muestra un Vitara animado, la música que suena, la ruta del GPS y una barra de accesos rápidos, todo optimizado para pantallas de 1024×600.

![Vitara Launcher](docs/captura.png)

## Qué hace

- **Vitara animado:** las ruedas y la carretera se mueven con la velocidad del GPS, salen estelas de viento al avanzar, notas musicales cuando hay música, se inclina y enciende el direccional antes de un giro, y prende las luces de freno cuando está detenido.
- **Tarjeta de música** con título, artista, barras de audio sobre la barra de progreso y botones grandes (⏮ ⏯ ⏭) con animación y un clic distinto por botón.
  - **Bluetooth** y cualquier app con sesión multimedia (Spotify, YouTube Music…).
  - **Música local** del radio: canción, estado y progreso reales, y control completo.
  - **Radio FM** del radio: frecuencia en vivo, emisora anterior/siguiente, apagar y encender.
  - Manda la fuente que empezó a sonar más recientemente.
- **Tarjeta de ruta** (OsmAnd, Google Maps, Waze…): distancia a la maniobra, flecha del giro, instrucción corta con la calle abreviada (Avenida → Av.), tiempo restante y distancia total.
- **Barra lateral** a la derecha: Radio, Música, Teléfono, Mapas, CarPlay y todas las apps. Mantén presionado un botón para elegir qué app abre.
- **Página de apps** deslizando hacia la izquierda.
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
4. Toca la tarjeta de ruta y activa el **acceso a notificaciones** para Vitara Launcher. Sin esto no se ve la música ni la ruta.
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

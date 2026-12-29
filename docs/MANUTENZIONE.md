# Manutenzione

- **Compilare e provare** (da `android/`):
  `JAVA_HOME=~/Android/jdk-21 ANDROID_HOME=~/Android/Sdk ./gradlew testDebugUnitTest assembleRelease`
- **Versioni**: JDK 21, compileSdk/targetSdk 36, minSdk 26, AGP 9.0.1, Kotlin 2.2.10.
  Dipendenze in `android/app/build.gradle`, incluse parti non Gradle in `componenti.json`.
- **Chiave di firma**: `~/.android-keys/chitarraortix-release.jks`, indicata da
  `android/keystore.properties` (non versionato).
- **Upstream**: non è un fork. basic-pitch è portato in `core/BasicPitch.kt`; le novità si
  riportano a mano, poi `tests/dump_fixture.py` e i test di parità.
- **Punti fragili**: Kotlin e Python devono restare identici; `Store` ricava i nomi dei file
  dal titolo; i colori vengono da `stile-ortix/colori.json` e `ColorsTest` ne misura il contrasto.

# Repository Guidelines

## Project Structure & Module Organization

This is DroneBLE, a single-module Android application for controlling an ESP32 drone over Bluetooth Low Energy (BLE).

- `app/src/main/java/ro/drone/control/MainActivity.java` contains the programmatic UI, custom joystick views, BLE connection handling, telemetry parsing, and demo mode.
- `app/src/main/AndroidManifest.xml` declares Bluetooth permissions and the landscape launcher activity.
- `app/build.gradle` configures the app; root Gradle files configure plugins and repositories.
- `gradle/wrapper/` and `gradlew.bat`/`gradlew` provide the build launcher. Generated outputs live under `app/build/` and `build/`.

There are currently no dedicated tests, resource layouts, or asset directories.

## Build, Test, and Development Commands

Use JDK 17 and Android SDK platform 35. The minimum supported device API is 31; the target API is 34. Run from this directory in PowerShell:

- `.\gradlew.bat :app:assembleDebug` builds the debug APK under `app/build/outputs/apk/debug/`.
- `.\gradlew.bat :app:installDebug` installs it on a connected device or emulator; launch **Drone Control** from the device.
- `.\gradlew.bat :app:lintDebug` runs Android Lint.
- `.\gradlew.bat :app:testDebugUnitTest` runs local unit tests when added.
- `.\gradlew.bat :app:connectedDebugAndroidTest` runs instrumented tests when configured.

On Unix, use `./gradlew`. Check wrapper/plugin compatibility before changing build-tool versions.

## Coding Style & Naming Conventions

Follow the existing Java style: four-space indentation, same-line opening braces, `UpperCamelCase` classes, `lowerCamelCase` methods and fields, and `UPPER_SNAKE_CASE` constants. Keep package names under `ro.drone.control`. Preserve UTF-8 Romanian UI text. No standalone formatter is configured; use Android Studio formatting and Android Lint.

## Testing Guidelines

No test framework or coverage threshold is configured. Add local tests under `app/src/test/java/` and device tests under `app/src/androidTest/java/`, using names such as `TelemetryParserTest`. Configure dependencies before relying on these tasks. Manually verify demo controls, ARM/STOP, permission denial, disconnects, telemetry timeout, and background transitions after control changes. Use a secured drone with propellers removed for hardware checks.

## Commit & Pull Request Guidelines

Git history is unavailable in this checkout, so no established commit convention can be inferred. Use concise imperative subjects, such as `Fix BLE disconnect handling`. Include the change's purpose, linked issues where applicable, validation results, and screenshots for UI changes in pull requests.

## Configuration & Protocol Changes

Keep machine-specific SDK paths in `local.properties`. Exclude local paths, credentials, and generated outputs from commits. Coordinate changes to BLE UUIDs, command formats, telemetry fields, and timeout behavior with the drone firmware.
## AACIT Drone – Android Controller

### Prezentare și tehnologii

Aplicație Android nativă pentru controlul prin BLE al unei mini drone personalizate cu ESP32. Firmware-ul este dezvoltat separat în Arduino IDE. Există și o versiune separată de firmware Wi-Fi pentru control de pe laptop. Aplicația este un prototip timpuriu; interfața și funcționalitatea vor fi îmbunătățite progresiv.

Folosește Java, Android SDK nativ, Android Views și Canvas, Gradle și Android Bluetooth Low Energy API. Nu migra proiectul la Kotlin, Flutter, React Native, Jetpack Compose sau alt framework fără aprobarea explicită a utilizatorului.

Comunică cu utilizatorul în română. Păstrează identificatorii din cod în engleză.

### Hardware fix

Drona utilizează placa de dezvoltare ESP32 originală, MPU6050 (accelerometru și giroscop), patru motoare DC comandate prin MOSFET-uri cu PWM și baterie LiPo de 3,7 V. Stabilizarea folosește PID și filtrare complementară.

| Componentă | Pin |
| --- | --- |
| Motor față-stânga | GPIO19 |
| Motor față-dreapta | GPIO17 |
| Motor spate-stânga | GPIO23 |
| Motor spate-dreapta | GPIO15 |
| MPU6050 SDA | GPIO21 |
| MPU6050 SCL | GPIO22 |

Nu modifica configurația hardware.

### Configurație BLE

Numele dispozitivului: `AACIT_DRONE`.

| Element | UUID |
| --- | --- |
| Serviciu | `b7c9f5a1-6d2e-4f8b-9a13-2c4d5e6f7081` |
| Caracteristică de control | `d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b63` |
| Caracteristică de telemetrie | `d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b64` |

Păstrează aceste UUID-uri și protocolul existent, exceptând solicitările explicite de modificare.

### Protocol de comunicație

Comenzile sunt șiruri ASCII compacte:

- ARM: `A`.
- STOP: `X`.
- Control: `C,pitch,roll,throttleDirection,throttleSpeed`.
- Telemetrie: `armed,throttle,pitch,roll,imuOK`.
- Configurare PID acceptată de firmware numai când drona este dezarmată: `P,R,kp,ki,kd` și `P,P,kp,ki,kd`. Nu este necesară acum o interfață dedicată PID.

Limite:

- Pitch și roll: de la -12 la +12 grade.
- Direcția throttle: `-1`, `0` sau `1`.
- Viteza throttle: 5–100 unități PWM pe secundă.
- Throttle de bază maxim: 220.
- PWM motoare: 0–255.

Aplicația trebuie să transmită starea completă a comenzilor la fiecare 100 ms în timpul controlului activ. Firmware-ul are un timeout de comunicație de 500 ms; păstrează-l.

### Joystick direcțional

Joystickul trebuie să suporte opt direcții și poziția neutră:

| Direcție | pitch | roll |
| --- | --- | --- |
| Înainte | 12 | 0 |
| Înainte-stânga | 12 | -12 |
| Stânga | 0 | -12 |
| Înapoi-stânga | -12 | -12 |
| Înapoi | -12 | 0 |
| Înapoi-dreapta | -12 | 12 |
| Dreapta | 0 | 12 |
| Înainte-dreapta | 12 | 12 |
| Neutru | 0 | 0 |

Joystickul revine automat în poziția neutră la eliberare. Convențiile fizice de direcție vor fi verificate în timpul testelor pe hardware.

### Maneta throttle și multitouch

Maneta trebuie să aibă revenire la centru, nu să reprezinte un slider de throttle absolut:

- Menținerea în sus crește continuu throttle-ul.
- Menținerea în jos reduce continuu throttle-ul.
- Eliberarea readuce maneta la centru.
- În poziția centrală, valoarea curentă a throttle-ului rămâne neschimbată.
- Un slider separat controlează viteza creșterii și scăderii.
- Viteza implicită este de 30 unități PWM pe secundă.

Joystickul direcțional și maneta trebuie să funcționeze simultan prin multitouch.

### Siguranță

- Drona trebuie să fie dezarmată implicit. Activarea motoarelor necesită o comandă ARM explicită.
- STOP are prioritate față de celelalte comenzi și trebuie să dezarmeze drona, să reseteze throttle-ul și comenzile de mișcare.
- Împiedică suprascrierea STOP de către comenzi în așteptare sau învechite.
- Păstrează timeout-ul de comunicație din firmware.
- Neutralizează controalele la pierderea focusului aplicației sau anularea atingerii.
- Tratează deconectările BLE în siguranță. Nu rearma automat după reconectare.
- Nu ocoli verificările de siguranță MPU6050.
- Nu adăuga încă monitorizarea bateriei sau funcționalitate pentru cameră.

### Mod demo offline

Păstrează un mod demo complet funcțional fără ESP32 conectat: interfață, joystick, manetă, slider de viteză, ARM și STOP. Modul demo nu trebuie să transmită niciodată comenzi de motoare unei drone reale.

### Interfață

Interfața existentă este temporară și va fi reproiectată semnificativ. Aplicația este în prezent destinată orientării landscape.

Prioritizează layout-uri adaptabile la dimensiunea ecranului, controale tactile confortabile, operarea simultană a joystickului și manetei, feedback vizual clar, starea conexiunii vizibilă, indicarea clară a throttle-ului și un buton STOP ușor accesibil.

Nu efectua o reproiectare completă înainte ca utilizatorul să furnizeze cerințe concrete de design.

### Stil de cod suplimentar

Scrie Java simplu, explicit și lizibil. Evită abstracțiile excesive, complexitatea inutilă și dependențele nenecesare. Folosește nume descriptive pentru variabile și metode. Nu comprima funcții întregi pe o singură linie; separă logic funcțiile.

Preferă titluri scurte de secțiune în locul comentariilor excesive. Scrie comentarii detaliate numai la cerere explicită. Păstrează funcționalitatea existentă când modifici secțiuni fără legătură cu aceasta.

### Flux de dezvoltare

Înainte de modificări, inspectează codul existent relevant. Modifică numai funcționalitatea legată de cererea curentă. Nu rescrie întreaga aplicație fără solicitare explicită.

După fiecare modificare:

- Verifică erorile de compilare, când modificarea afectează codul sau configurația construirii.
- Verifică compatibilitatea cu firmware-ul ESP32 existent pentru modificările care afectează aplicația.
- Testează funcționalitatea relevantă în emulator, când este posibil.
- Explică pe scurt fișierele și funcțiile modificate.
- Raportează problemele și limitările rămase, inclusiv verificările care nu au fost efectuate.

Pentru modificări exclusiv de documentație, verifică documentul și precizează dacă nu ai rulat compilarea sau aplicația. Nu afirma că BLE fizic sau comportamentul în zbor au fost testate fără teste reale pe hardware.

### Domeniul actualizării inițiale

Pentru această cerere, actualizează numai `AGENTS.md` și analizează proiectul existent. Nu implementa alte schimbări până la următoarea cerere a utilizatorului.

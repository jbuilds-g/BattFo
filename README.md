<div align="center">
  <img src="BattFo_icon.png" alt="BattFo icon" width="128" />
  <h1>BattFo</h1>

[![License: AGPL v3](https://img.shields.io/badge/License-MIT-blue.svg)](https://www.gnu.org/licenses/agpl-3.0.html)
![Version](https://img.shields.io/github/v/release/jbuilds-g/BattFo?logo=github&label=Release&cacheSeconds=3600)
![Platform: Android](https://img.shields.io/badge/Platform-Web%20%7C%20Extension-brightgreen)
![downloads](https://img.shields.io/github/downloads/jbuilds-g/BattFo/total?logo=github&label=Downloads&cacheSeconds=3600)
![Stars](https://img.shields.io/github/stars/jbuilds-g/BattFo)

<p><em>A lightweight, privacy-focused Android battery monitor.</em></p>

BattFo is a modern Android battery monitoring app designed to make battery telemetry easy to understand without the bloat found in typical battery-monitoring and "battery optimizer" apps.

Built with **Material 3 Expressive**, BattFo focuses on real device telemetry, useful history, charging information, and a clean native Android experience.

</div>

## Features

- Real-time battery percentage and charging state
- Charging and discharging telemetry
- Battery current and voltage
- Power consumption and charging power
- Battery temperature
- Estimated charging and remaining runtime
- Charging session information
- Battery history and telemetry graphs
- Battery health and device information where supported
- Adaptive UI based on available device telemetry
- Dynamic Color
- Light and dark themes
- Local-first data storage
- No ads
- No account required
- No unnecessary permissions
- No battery optimizer or RAM-cleaning gimmicks

---

## Requirements

- Android 7.0 (API 24) or newer
- Some battery metrics depend on device hardware and Android/OEM support.

---

## Download

Download the latest release from the **GitHub Releases** page.

Choose the APK matching your device architecture:

- `arm64-v8a` - Most modern Android phones
- `armeabi-v7a` - Older 32-bit ARM devices
- `x86_64` - Compatible x86 devices and emulators
- `universal` - Supports all included architectures

---

## Building

Clone the repository and open the project in Android Studio.

    git clone https://github.com/jbuilds-g/BattFo.git
    cd BattFo

Then build the project with Gradle.

    ./gradlew assembleDebug

On Windows:

    .\gradlew.bat assembleDebug

---

## Tech Stack

- Kotlin
- Jetpack Compose
- Material 3 Expressive
- Android Jetpack
- Room
- Kotlin Coroutines
- Android BatteryManager APIs

---

## Privacy

BattFo is designed to keep battery data on your device.

The app does not require an account or cloud synchronization to provide its core functionality.

---

## Contributing

Contributions, bug reports, and improvements are welcome.

Please open an issue or pull request on GitHub.

---

## License

BattFo is licensed under the **MIT License**.

See [LICENSE](LICENSE) for the full license text.

---

> [!NOTE]
> The core logic and application code were generated with **AI** under my supervision and direction.

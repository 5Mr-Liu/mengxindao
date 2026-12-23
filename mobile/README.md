# Mengxindao for Android

This independent GPL-3.0 build uses [Fold Craft Launcher 1.3.5.4](https://github.com/FCL-Team/FoldCraftLauncher/tree/aecdab46a51c437103f156d77ea2faf3718874f3). It runs Minecraft Java Edition on Android 8 or newer. Choose ARM64 for phones and x86_64 for a compatible emulator. Keep your existing FCL installation.

## Play

1. [Download the APK](https://github.com/5Mr-Liu/mengxindao/releases/tag/v1.2.1-android.1), review FCL's terms, set up its runtimes and add an account supported by your server.
2. On Home, choose **Set up server**. Enter a Java server hostname or IP, optionally followed by a port. Bracket IPv6 addresses. Select **1.20.1** or **1.16.5**, then **Save & join**.
3. The first launch downloads game files, Fabric and the pack dependencies. Later, tap **Join server**. Use **Address & version** to edit the address or switch versions.

Use a licensed game account. These builds have no Microsoft OAuth client ID or CurseForge key. For Microsoft login, use [official FCL](https://github.com/FCL-Team/FoldCraftLauncher/releases) with the [desktop packs](https://github.com/5Mr-Liu/mengxindao/releases/tag/v1.2.1). The custom Home button is exclusive to this build. Mobile microphone support varies by device and remains unverified.

## What changed

The Home panel replaces the announcement slot. Each version gets its own game directory. The package is `io.github.mengxindao.fcl` and shared files use `MengxindaoFCL`. The address is saved in app preferences. FCL and Minecraft can log connection details locally. Review logs before sharing them. The app ships without a server address, account or Minecraft game files. Install updates from this repository.

`prepare.py` checks the upstream commit and the [v1.2.1 pack](../client/) hashes. It applies the Java and resource changes, disables the upstream update prompt and removes upstream signing settings. The 1.16.5 local account adapter uses the game's own offline social service. FCL loads it only for the managed 1.16.5 instance with an explicit local profile. It stays out of the mods folder and authenticated launches.

## Build

Use Python 3.10+, Git, JDK 17 and the Android SDK. Set `JAVA_HOME` and `ANDROID_HOME`. Install platform 35, build tools 35.0.0, NDK 27.0.12077973 and CMake 3.22.1. From the repository root run

```sh
python mobile/prepare.py
cd build/fcl
./gradlew :FCL:assembleRelease -Darch=arm64
```

On Windows run `gradlew.bat :FCL:assembleRelease "-Darch=arm64"`. Use `x86_64` for the emulator. The release source archive already contains the prepared `fcl/` tree. In that tree start with Gradle. Sign the APK in `FCL/build/outputs/apk/release/` using your own Android signing key and `apksigner`. Never use upstream keys. Keep the same private signing key for upgrades. If you have a registered Microsoft application, supply its public client ID via `OAUTH_API_KEY` at build time.

## Check

```sh
javac -encoding UTF-8 -d build/check mobile/src/java/com/tungsten/fcl/mxd/Endpoint.java mobile/tests/EndpointTest.java
java -cp build/check com.tungsten.fcl.mxd.EndpointTest
python mobile/tests/check_apk.py path/to/signed.apk
```

Test with a disposable Android profile and a local Java server. Try an invalid port, save a valid address, restart and use the Home button. Switch versions, then switch back. Verify that each instance installs only once, the server receives the selected version and position confirmation, and unrelated instances keep their own settings.

# BT provisioning build

The installable APK is published as a release asset:

https://github.com/CapnRon/thingino-app/releases/tag/atbm-ble-app-3
→ thingino-app-ble-3.apk

It is the thingino-app (0.6.0) with the Bluetooth setup card in the
provisioning screen, built for the stock ATBM6461 MCU 1.0.6 frame layout.

To build it yourself from this branch (`atbm-ble-provision`):

    echo "sdk.dir=/path/to/android-sdk" > local.properties
    JAVA_HOME=/path/to/jdk-21 ./gradlew assembleDebug

Use JDK 17 or 21: the project's Gradle 8.11 cannot run on JDK 25. The
version comes from the newest `v<number>` tag, so fetch tags (no shallow
clone) or the build falls back to 0.1.0. The APK is
`app/build/outputs/apk/debug/app-debug.apk`.

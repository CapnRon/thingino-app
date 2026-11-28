# ATBM6461 BLE provisioning prototype — debug APK

`thingino-app-ble-debug.apk` (27 MB, debug-signed) is the upstream
`thingino-app` plus the additive BLE provisioning module in
`app/src/main/java/com/thingino/app/provision/atbm/`.

## Install and run

```
adb install -r thingino-app-ble-debug.apk
adb shell am start -n com.thingino.app/.provision.atbm.AtbmProvisionActivity
```

## Camera prerequisites

The MCU must be factory-fresh and in setup mode:

```
AT+FLASH_CONFIG_RESET
AT+REBOOT
AT+BLE_SMT_START        # advertises service 0xFAC1 as "AltoBeam"
```

Then enter SSID/password in the screen and tap **Provision over BLE**.
Verify on the camera with `AT+WIFI_STATUS` (status connect + SSID).

Built with: AGP 8.7.3, Kotlin 2.0.21, JDK 21, SDK 34, build-tools 34.0.0.

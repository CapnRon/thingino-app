# ATBM6461 BLE SmartConfig provisioning (prototype)

Scope: provisioning only. Flashing/recovery lives in the separate
[atbm6461-flasher](https://github.com/CapnRon/atbm6461-flasher) project, and the
reference implementation plus the full investigation are in
[atbm6461-ble](https://github.com/CapnRon/atbm6461-ble).

## Why

Some cameras (Wansview A1 / T23ZN, OS02G10) use an ATBM6461 WiFi/MCU SoC whose
WiFi credentials can be set over BLE. On the 1.0.9u1 firmware the SoC-side
credential message path is incompatible, so BLE (or wired AT) is the reliable
way to provision the MCU.

## Requirements on the camera

* The MCU must be **fresh/unprovisioned** — it ignores provisioning once
  `ble_smart_info.step >= BLE_SMART_CFG_STATUS_BUSY`.
  Reset with `AT+FLASH_CONFIG_RESET` + `AT+REBOOT` (SSID becomes `wifi_atbm`).
* The smart-config application must be running:
  `AT+BLE_SMT_START` prints `ble_smart_cfg_startup!` and advertises as
  **AltoBeam** with service `0xFAC1`.
* Plaintext mode only (`encryptionType == 0`).

## GATT

| item | UUID |
|---|---|
| service | `0000fac1-0000-1000-8000-00805f9b34fb` |
| write | `0000fac2-0000-1000-8000-00805f9b34fb` |
| notify | `0000fac3-0000-1000-8000-00805f9b34fb` |

## Frames (write to fac2)

```
start    [0, seq, 0, 0x11]
ssid     [1, seq, chk, 1, total_len, chunk_idx(1..), 14-byte chunk]
password [0, seq, 0, 2] then
         [1, seq, chk, 2, total_len, chunk_idx(0..), 14-byte chunk]
language [1, seq, chk, 4, len, data]
region   [1, seq, chk, 5, len, data]
end      [1, seq, 0, 0xEE]

chk = (total_len + chunk_idx + sum(chunk14)) & 0xFF
```

Ack: the device notifies `[flag, seq, 0, type, 0x00]` per frame.

## Prototype notes

* `AtbmSmartConfig` — frame builder, verified in `AtbmSmartConfigTest` against
  frames captured from a working provision.
* `AtbmBleProvisioner` — scan (service 0xFAC1), connect, notify on fac3, write
  fac2 frames, ack count, timeouts.
* `AtbmProvisionActivity` — minimal screen (SSID/password/status).
* Not yet wired into the hub UI; launchable via adb for testing.

## Upstream status

`thingino/thingino-app` has no LICENSE file, so this lives on a fork branch
(`atbm-ble-provision`) until the maintainer decides how to accept contributions.

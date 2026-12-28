# LampDesk

Control a Xiaomi Mi Computer Monitor Light Bar **MJGJD01YL** from an Android phone. Toggle power, adjust brightness and shift the light warmer or cooler. The phone is the transmitter. No extra radio board or hub is needed on a compatible setup.

<img src="docs/remote.png" alt="Android remote with power, brightness and color temperature controls" width="275">

This experimental controller targets the original wireless dial model. The 1S (MJGJD02YL) uses different electronics. Power, brightness and color changes have been observed on a physical lamp. Compatibility and missed presses vary by phone, firmware and surroundings. The lamp sends no acknowledgement.

## Requirements

- Android 13 or newer, Bluetooth LE 2M and extended advertising. The Bluetooth version alone does not guarantee support.
- A powered light bar. Keep the phone close to the lamp for setup.
- Optional Mac companion for Apple silicon running macOS 14 or newer.

## Pair the lamp

1. Open LampDesk and allow Nearby devices. Leave the Mac disconnected for phone-only use.
2. Tap the sliders at the top right and select **Pair light bar**.
3. **Pairing replaces the original dial.** To proceed, unplug the lamp, restore power and tap **Send pairing signal** within 20 seconds. Watch for a flash.
4. Tap the dial to toggle power. Turn clockwise for brighter light and counterclockwise for dimmer light. To adjust color temperature, hold until the label appears and turn clockwise for cooler or counterclockwise for warmer light. You can also use the four buttons below the dial.

To restore the original dial, reconnect lamp power and hold the dial down within 20 seconds until the lamp flashes. Removing the app or clearing its storage erases the locally generated remote ID. Installing a signed update in place preserves it.

## Check responsiveness

Open **Settings** using the sliders icon. Tap **Transmission** to switch modes.

| Mode | What the phone requests |
| --- | --- |
| Extended | Earlier starts and a mix of short and longer broadcasts. Available with at least 1,488 bytes of advertising data. |
| Standard | Up to eight short broadcasts at once, as in version 0.5 with Quick response enabled. |
| Single | One short broadcast, useful on phones with limited radio capacity. |

Extended is experimental. It repeats the same command in six records within some broadcasts. The controller decides how to split the records into packets and which frequencies to use. The app keeps a short broadcast running and falls back to short copies if a longer request fails. The light bar may miss any of these signals. Allow time to see the effect before pressing power again.

With the lamp near half brightness, lay the phone face up under its beam. Tap **Compare speeds · 10 changes**. Keep it still and avoid shadows. The test alternates dimmer and brighter commands, interleaving five Extended and five Standard trials. Phones without the larger advertising capacity test the selected mode ten times. You can stop early or close Settings. Missed commands may change the final brightness.

The last completed result stays on the phone. Start with the number of detected changes, then compare the median times if the counts are similar. A small sample can be noisy. Repeat if needed and choose your preferred mode in **Transmission**. The test leaves your selection unchanged.

The phone measures sustained changes in the expected direction. Times include light sensor delay and only cover detected changes. Ambient light, sensor placement and brightness limits can skew the result. **Radio start** measures the phone starting a broadcast. **Peak** counts simultaneous advertising sets reported by Android. Neither indicates receipt by the lamp.

## Optional desktop controls

Open Light Bar on the Mac and click **Start**. In LampDesk settings tap **Connect Mac** and leave the phone app in the foreground. The Mac should show **One subscriber**. Use it in a private setting and confirm that your phone subscribed. The companion accepts one subscriber and has no application-level identity check. Its byte count shows phone traffic, never the state of the lamp.

## Build

The scripts target macOS with the Command Line Tools, JDK 17 and standard system shell tools. The Android build downloads Google build tools and the Android 35 API jar, verifies file hashes, runs Java tests and signs the APK locally. It does not require Android Studio.

```sh
./android/build.sh
./mac/build.sh
```

The outputs are `android/LampDesk.apk` and `mac/Light Bar.app`. Each script works independently. The Mac app uses a local ad hoc signature. Android signing files are created under `~/.local/share/lampdesk/signing/`. Back them up privately to sign updates. An APK signed by a different key cannot update an existing installation.

Run `./android/test.sh` with JDK 17 for the signal, retry and sensor tests. For the interface tests use Node.js, Playwright and Chrome and run `cd android && node test/view.cjs`. These checks run without a lamp. Verify reception separately on your own device.

## How it works

The phone places a remote signal pattern inside Bluetooth LE transmissions. Two data channel frequencies overlap the documented light bar frequencies. The code accounts for transmitted bit order, channel-dependent whitening and several possible header lengths. Android controls channel selection. Each logical command has one sequence number shared by all its copies.

Phone mode uses 2M extended advertising. The optional Mac link carries short commands. The phone sends the lamp signal separately when the devices are bonded. A suitable unbonded 2M connection can also carry the pattern in GATT writes. The app uses local assets and requests no internet, microphone or camera permissions. The ambient light sensor runs only during the optional test.

## References

- [Xiaomi product and dial](https://www.mi.com/global/product/mi-computer-monitor-light-bar/), [specifications](https://www.mi.com/global/product/mi-computer-monitor-light-bar/specs/) and [user manual](https://user-guide2024.cnbj1.mi-fds.com/user-guide2024/Hong%20Kong/N/Mi%20Computer%20Monitor%20Light%20Bar%20User%20Manual.pdf)
- [lamperez's protocol research](https://github.com/lamperez/xiaomi-lightbar-nrf24) and [reference packet](https://github.com/lamperez/xiaomi-lightbar-nrf24/blob/main/tests/test_baseband.py)
- [sverdejot's protocol notes](https://github.com/sverdejot/lightbar-homekit/blob/main/docs/protocol.md)
- [Bluetooth Link Layer](https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Core_v7.0/out/en/low-energy-controller/linklayer-ll--specification.html), [Bluetooth SIG sample data](https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Core-60/out/en/low-energy-controller/sample-data.html) and [Android advertising API](https://developer.android.com/reference/android/bluetooth/le/BluetoothLeAdvertiser)

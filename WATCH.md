# Melpo Control on a Galaxy Watch

The watch app shows routines you pick in the phone app, plus a **tile** (swipe from the watch
face) with up to 3 one-touch buttons. The watch asks **Melpo Control on the phone** to run the
routine; the phone sends to the lights. Keep the phone within Bluetooth range of the watch.

Needs a Galaxy Watch4 or newer (Wear OS). Install `MelpoWatch-<version>-debug.apk` on the watch and
`MelpoControl-<same version>-debug.apk` on the phone. Both must be built from the same commit and
signed with the same key, or the watch can't talk to the phone.

## 1. On the phone

1. Install the matching Melpo Control version.
2. **Routines** tab → **Watch**: tap routines in the order you want them. The first 3 go on the tile.
3. On the **Routines** tab, tap **Allow** if the red battery card shows. Without it the phone may
   refuse to start routines while Melpo Control is closed.

## 2. Turn on developer mode on the watch (once)

1. Watch **Settings → About watch → Software information**. Tap **Software version** 5 times
   until it says developer mode is on.
2. **Settings → Developer options**: turn on **ADB debugging** and **Wireless debugging**.
   The watch and computer must be on the same Wi-Fi.
3. In **Wireless debugging**, tap **Pair new device**. Keep that screen open; it shows an
   address (for example `192.168.1.50:37123`) and a 6-digit code.

## 3. Install from the computer

`adb` comes with Android Studio (in `Android/Sdk/platform-tools`). In a terminal:

```bash
adb pair 192.168.1.50:37123
```

Enter the 6-digit code. Then use the address shown on the **Wireless debugging** screen itself
(the port differs from the pairing one):

```bash
adb connect 192.168.1.50:40000
```

```bash
adb install MelpoWatch-2.9-debug.apk
```

For later versions only `adb connect` and `adb install -r ...` are needed. Turn Wireless debugging
off afterwards to save battery.

## 4. Use it

- Open **Melpo Control** from the watch's apps list and tap a routine.
- Or add the tile: long-press the watch face's tiles (swipe left, then long-press a tile) →
  **+** → **Melpo Control**. Tap a button on the tile to run that routine.
- A check mark means the phone started it. If it says it didn't run, the reason is shown
  (phone out of range, routine deleted, battery saving blocking the phone).

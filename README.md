# Melpo Control

An Android app that controls BRMesh Bluetooth lights (such as the Melpo lights) directly:
per-light and group control, collections, an electrical-arc flicker effect, fades, and
one-tap routines.

## How it talks to the lights

BRMesh lights don't use a normal Bluetooth connection. The phone broadcasts short
Bluetooth advertisements (manufacturer id `0xFFF0`), encrypted with a mesh key that the
BRMesh app generated when you set the lights up. Every light hears every broadcast and acts on
the ones addressed to its id. This app builds the same broadcasts, so it needs:

- **the mesh key** (8 hex characters), and
- **the light ids** (1, 2, 3… in the order the lights were added in BRMesh).

The protocol code (`protocol/Fastcon.kt`) is ported from
[dennispg/esphome-fastcon](https://github.com/dennispg/esphome-fastcon) (MIT License), which builds
on Mooody's reverse engineering of the protocol. Unit tests check it byte-for-byte against the original C++.

## Setup

1. Install the APK (Android 8.0 or newer). Allow the Bluetooth and notification permissions.
2. **Setup tab → Mesh key.** Either:
   - *Listen:* tap **Start listening**, then toggle a light from the BRMesh app on a second
     phone or tablet. The key and the light ids show up, ready to use. (A phone usually can't hear its own
     broadcasts, but the lights relay commands, so it may also work with one phone.)
   - *ADB:* enable USB debugging on the phone running BRMesh, run
     `adb logcat | grep -i jyq_helper`, toggle a light, and copy the 8 characters after `key:`.
3. **Setup tab → Lights.** Add ids 1…N, then use **Identify** on the Lights tab to name them.
4. **Flicker tab → Start.** Try the presets, then adjust the sliders. Changes apply live.

## Flicker settings

| Setting | What it does |
|---|---|
| Calm time | Random steady period between flicker events, per light |
| Flickers per event | How many dark/bright cycles in one burst |
| Flicker step length | Random length of each dark or bright moment |
| Dark level | 0 = fully off during flicker, higher = dips instead of cutting out |
| Arc flash chance / colour | Some bright moments become a full-brightness blue-white flash |
| Blackout chance / length | Some events are a longer dropout that stutters back on |
| Surge | Every light in the BRMesh "All" group flickers together |

The effect runs in a foreground service, so it keeps going with the screen off. Use the
notification to stop it.

## Sequences

A sequence is a timeline, up to a minute long, with one row per light and one column per half second.

- Pick lights at the top to add their rows.
- Tap an empty square to turn that light on for that half second. Drag a block's ends to stretch it,
  or its middle to move it. Tap a block to set its colour and brightness, or to delete it.
- Gaps are off. At the end the sequence either loops or turns its lights off.
- Each half second only the lights that change are sent. A single broadcast can be missed, so
  each change is broadcast for at least 250 ms, sent again halfway through its step, and once
  more at the start of the next step if the light stays the same.

## Schedules

On the **Routines** tab, **+ Add schedule** runs a routine by itself at a time of day: on chosen
days (weekdays, weekends, any mix) or once on a date. The phone or tablet must be on, near the
lights and with Bluetooth on. Let the app run in the background (the **Allow** button) so battery
saving doesn't hold schedules back.

## Galaxy Watch

The `wear` module is a Wear OS app (Galaxy Watch4 and newer) with a tile of one-touch routine
buttons. Pick its routines on the **Routines** tab → **Watch**. The watch asks the phone to run
them. See [WATCH.md](WATCH.md) to install it.

## Backup

**Setup → Backup → Export…** saves everything (mesh key, lights, collections, saved colours,
routines, sequences, Flicker/Fade/sending settings) to one JSON file. On a new install,
**Import…** that file to get it all back. Importing replaces what's there, after asking first.

## Limits

- Android can't broadcast faster than about every 100 ms, so each command goes out for a set
  "send time" (Setup tab, default 150 ms). Several broadcasters run in parallel so different
  lights can change at once. Flicker steps shorter than the send time get merged, but each
  light always ends in its latest state.
- If lights miss commands, raise the send time on the Setup tab.

## Building

```
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest     # also renders screenshots to app/build/screenshots/
```

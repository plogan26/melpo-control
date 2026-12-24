# Changelog

Each version below is the APK that was installed, and the commit it was built from.
(Open a commit on GitHub to see the code exactly as it was for that version.)

| Version | Commit | Changes |
|---|---|---|
| 2.9 | (next commit) | **Galaxy Watch app** (Wear OS) with a one-touch tile; pick its routines on the Routines tab → Watch. The phone runs them. Install steps in WATCH.md. |
| 2.8 | 52b5c6a | **Schedules** on the Routines tab: run a routine at a set time on chosen days (e.g. 6:00 AM weekdays) or once on a date. Included in backups. |
| 2.7 | 7daaf27 | Routines send each light's solid colour or off **3 times**, in separate rounds, so every light gets it. |
| 2.6 | 788343c | **Test: BRMesh groups** on the Setup tab: send a colour to a group number. The listener now shows group ids it hears. |
| 2.5 | 352fbaa | **Backup**: export everything (key, lights, collections, colours, routines, sequences, settings) to a file and import it on a new install. |
| 2.4 | a684474 | Smooth fades whatever the send time: fades update about 10 times a second instead of once per send time. |
| 2.3 | 369428c | Half-second blocks in sequences now reliably turn their lights on: each change is broadcast longer and sent twice within its step. |
| 2.2 | df2bc1b | Sequences use **half-second** steps. Sequences saved in 2.1 are converted and keep their timing. |
| 2.1 | 53b930f | New **Sequences** tab: a per-second timeline of when each light is on, with colour and brightness per block, loop or lights-off at the end. |
| 2.0 | cbc7cfe | Renamed to **Melpo Control**. Fixed choppy fades (old broadcasts kept repeating). Smoother fade-on/off curve. New **Routines** tab. |
| 1.9 | 042d635 | Named light **collections** (e.g. Basement), usable on every tab. |
| 1.8 | 4625841 | **Fade** tab (on/off and colour-to-colour). Saved custom colours. Remove-all buttons. |
| 1.7 | 50db3f8 | Flicker flashes pick from a **list of colours**. |
| 1.6 | bd2a1df | Control all lights or a chosen subset together. |
| 1.5 | ae7f209 | **Colour wheel**. Removed warm/cool white presets (the lights ignore them). |
| 1.4 | 53df9d8 | White channels use 0–127. Listener shows decoded command bytes. |
| 1.3 | 953fc31 | "On" keeps the light's current colour; "Keep current colour" option. |
| 1.2 | b748c15 | Diagnostics line, broadcast errors shown, longer send-time range. |
| 1.1 | cb8658d | **First version that controls the lights**: send connectable advertisements so the payload lands where the lights expect it. |
| 1.0 | 7d573fd | First build (Arc Flicker): protocol, transmitter, flicker effect. Did not work with the lights. |

# Frame timing

`frames.sh` times what GoatTV draws on a device or emulator, from the present times SurfaceFlinger records. It
needs only `adb`, `bash` and `awk`.

```bash
# The opening animation after a cold start (release or test build).
tools/perf/frames.sh -s 192.168.1.20:5555 -p cc.slokker.itv cold

# One key on the running app, e.g. opening the channel list.
tools/perf/frames.sh -p cc.slokker.itv.staging key KEYCODE_DPAD_LEFT

# A fresh load of a playlist (test builds only: it clears the app's data).
tools/perf/frames.sh -p cc.slokker.itv.staging -t 20 load http://127.0.0.1:8766/big.m3u
```

The output is the number of frames, the frame rate and every gap longer than one and a half refreshes, with its
time from the first frame (`66ms@2040` = a 66 ms gap 2.04 s in).

What to expect:

- The opening waits on black for a moment (the screen behind it is being built), then draws every frame.
- The loading screen draws every frame until the playlist is in; then the logo calms down for 0.2 s and the
  player is built in one longer frame.
- Panels over video redraw at the video's frame rate (the glass backdrop follows it), so 25-30 fps there is normal.
- Emulators decode video in software and show more gaps: judge 60 fps on real hardware.

For a measuring build without debug overhead:

```bash
./gradlew :app:assembleStaging -PstagingDebuggable=false
```

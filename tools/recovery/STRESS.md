# Android TV channel-switching stress test

Build the offline probe APKs from the current checkout. Use a fresh output path and a booted disposable `Television_1080p_API_36` emulator.

```powershell
$runDir = Join-Path $env:TEMP ("goat-stress-" + (Get-Date -Format yyyyMMdd-HHmmss))
powershell -NoProfile -ExecutionPolicy Bypass -File tools/recovery/Build.ps1 -Out $runDir
powershell -NoProfile -ExecutionPolicy Bypass -File tools/recovery/Run.ps1 -Out $runDir -Build candidate -Serial emulator-5556 -Cases 'zap,soak' -Cycles 12
```

The rapid-switch scenario invokes the playback controller 50 times, with 30 ms between requests, cancelling the previous tune job as the TV screen does. Automatic pacing may open the first requested channel. Once settled, the final channel must own the only open local source and produce advancing video and PCM output. The probe checks one allocated video MediaCodec and one allocated audio track at that point and zero of each after release.

Each endurance cycle repeats the rapid switch, selects the second AAC track and checks that a new audio output advances, pauses and resumes, then injects a 12-second input outage followed by audio-only input. Success requires a single reopen of the final source and both outputs advancing again. The log records proportional set size at the settled checkpoints. Run `Endurance.ps1` against a directory containing the candidate APK for a multi-hour run with a status file and a per-cycle CSV. The live trace is in `candidate.log`.

The test uses local MPEG-TS fixtures and the offline recovery package. It covers the playback controller and PCM path. Physical remote input, provider connection accounting, HDMI, and multiview are outside this scenario.

## Two-window playback

Run the candidate APK with `Run.ps1 -Cases multiview` to exercise the two playback controllers using separate surfaces. The probe opens and closes the secondary window five times, transfers audio focus, checks that the main feed never reopens, and checks the source, video decoder, and audio output counts after closing each window and releasing the main player. The probe uses the same audio-focus function as the TV screen. It exercises player behavior independently of the Compose layout, remote navigation and provider limits.

For a physical NVIDIA Shield, pass `-Shield -Serial $shieldSerial` with the serial reported by ADB. The runner verifies the Shield model and the offline recovery package before launching. Emulator screen capture is available only on the emulator.

## Scheduled recording with a full connection budget

Run the candidate APK with `Run.ps1 -Cases recordingQuota`. The probe uses the real recording scheduler, ring and file writer with a local fixture. It models a secondary window occupying the last provider connection, then frees the slot and applies the requested channel switch. It checks that recordings write data, a second recording shares the same open feed at the limit, and the feed closes when recording ends. The probe stubs the foreground notification service and supplies the connection budget directly.

## Background recording alarm and foreground service

On a Shield, run `Run.ps1 -Shield -Serial $shieldSerial -Cases alarmFree` and then `-Cases alarmFull` with the candidate APK. The probe moves its activity to the background and holds the periodic scheduler tick until the Android alarm arrives. It checks alarm delivery, foreground service start, and a playable file of at least nine seconds in the free case. The full case checks that the alarm arrives and the window expires at the connection limit without opening a source or starting the service. Both use a local fixture and a simulated account budget.

If the Shield starts asleep, the runner wakes it to launch the debug activity, then returns it to sleep after the alarm is scheduled. In that case the probe also requires the display to be off when the alarm arrives.

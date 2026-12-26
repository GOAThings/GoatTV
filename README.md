# GoatTV

![GoatTV](docs/screenshots/logo.png)

Live TV player for Android TV, Google TV and Apple TV, for phones and tablets, and for Windows and Mac.

GoatTV does not include, sell or link to any channels or playlists. Each person adds their own
Xtream Codes or M3U lists, either on the device or in a GOAT account.

## Screenshots

### TV

| | |
|---|---|
| ![TV guide](docs/screenshots/guide.jpg) | ![Player bar](docs/screenshots/player-hud.jpg) |
| ![Channel guide](docs/screenshots/channel-guide.jpg) | ![Channels watched last](docs/screenshots/last-channels.jpg) |
| ![Search](docs/screenshots/search.jpg) | ![Groups](docs/screenshots/groups.jpg) |
| ![Settings](docs/screenshots/settings.jpg) | ![Welcome](docs/screenshots/welcome.jpg) |

### Up to four channels at once

| Split screen | Picture in picture |
|---|---|
| ![Split screen](docs/screenshots/multiview-split.jpg) | ![Picture in picture](docs/screenshots/multiview-pip.jpg) |

### Beside the picture

The channel moves aside and everything else stands next to it: channels, guide,
recordings and settings. It is one of the four themes: Settings → Appearance → Theme.

![Beside the picture](docs/screenshots/list-beside.jpg)

| The guide of a channel | The settings |
|---|---|
| ![Guide](docs/screenshots/beside-guide.jpg) | ![Settings](docs/screenshots/beside-settings.jpg) |

### Themes

Settings → Appearance → Theme.

| Glass | Shadow | Solid |
|---|---|---|
| ![Glass](docs/screenshots/channels-glass.jpg) | ![Shadow](docs/screenshots/channels-shadow.jpg) | ![Solid](docs/screenshots/channels-solid.jpg) |

![Theme settings](docs/screenshots/themes.jpg)

### Tablet

Six colours, and dark or light with the tablet.

| | |
|---|---|
| ![Dark](docs/screenshots/tablet-dark.jpg) | ![Light](docs/screenshots/tablet-light.jpg) |

### Phone

| | | |
|---|---|---|
| ![Home](docs/screenshots/phone-home.jpg) | ![Guide](docs/screenshots/phone-guide.jpg) | ![Channel](docs/screenshots/phone-channel.jpg) |

### Windows and Mac

| | |
|---|---|
| ![Windows](docs/screenshots/windows-home.jpg) | ![Player on Windows](docs/screenshots/windows-player.jpg) |
| ![Mac](docs/screenshots/mac-home.jpg) | ![Player on the Mac](docs/screenshots/mac-player.jpg) |

Screenshots use a demo playlist with made-up channels. Video and programme pictures: Big Buck Bunny, Sintel, Tears of
Steel and Cosmos Laundromat, © Blender Foundation (CC BY), [studio.blender.org](https://studio.blender.org/films/).

## Install

### Android TV and Google TV

Latest version: https://github.com/GOAThings/GoatTV/releases/latest/download/goattv.apk

On the TV, open the [Downloader](https://www.aftvnews.com/downloader/) app and enter the code **8269333**.

Once installed, the app finds new versions by itself (Settings → Update).

### Android phones and tablets

The same file as for the TV: open the link above on the phone or tablet.

### Apple TV, iPhone, iPad and Mac

On TestFlight: https://testflight.apple.com/join/QJ7WvzeV (tvOS 18, iOS 18 or macOS 14, or newer).

TestFlight tells you when there is a new version.

### Windows

Download `GoatTV-Setup-….exe` from the [latest version](https://github.com/GOAThings/GoatTV/releases/latest) and open it
(Windows 10 or 11, 64 bit; no administrator password). Windows may warn about an unknown publisher the first time: choose
More info, then Run anyway.

Once installed, the app finds new versions by itself.

All the apps share the same GOAT account, playlists, favourites and settings.

## Build

The Apple apps are in [`tvos/`](tvos) (Swift, built with Xcode; see its README) and the Windows app in
[`desktop/`](desktop). The Android app needs Android Studio (for the Android SDK and JDK).

```bash
./gradlew assembleDebug
```

Release builds are signed with a key that is not part of this repository.

## License

GoatTV is free software under the [GNU General Public License v3.0](LICENSE).

The license covers the code only. The names "GOAT" and "GoatTV" and their logos are not licensed:
forks must use their own name and artwork.

Third-party: [Inter](third_party/inter-OFL.txt) (SIL Open Font License 1.1). The Apple apps bundle
FFmpeg (LGPL 2.1) for software decoding: see [third_party/ffmpegbuild-NOTICE.txt](third_party/ffmpegbuild-NOTICE.txt).
So do the Android app ([third_party/ffmpeg-android-NOTICE.txt](third_party/ffmpeg-android-NOTICE.txt)) and the Windows app,
which also brings its own Java ([third_party/windows-NOTICE.txt](third_party/windows-NOTICE.txt)). The AI upscaling uses the FSRCNNX_x2_8-0-4-1 network by igv
([FSRCNN-TensorFlow](https://github.com/igv/FSRCNN-TensorFlow), release 1.1, commit 1aa11ab), LGPL 3.0: see
[third_party/fsrcnnx-LGPL-3.0.txt](third_party/fsrcnnx-LGPL-3.0.txt) and the notice in
`app/src/main/resources/goatcore/FSRCNNX_x2_8-0-4-1.glsl`.

# GoatTV for Apple TV

The GoatTV IPTV player for tvOS. It uses the same GOAT account as GoatTV for Android, so playlists, favourites,
recent channels and settings are shared across every TV.

- `GoatCore/`: playlists (M3U, Xtream), XMLTV guide, account API and settings. Plain Swift that also builds on Linux.
- `GoatTV/`: the tvOS app (SwiftUI). Video playback uses GoatCore, our own engine, in `GoatTV/Player`.
- `iPhone/`: the iPhone and iPad app (`iphone.yml`), with touch screens over the same model and player. On an iPad next to another app
  (a narrow window) it looks like the iPhone; what the iPad does its own way in the wide screens is in `PadPlatform.swift`.
- `Wide/`: the wide screens (menu, home, channels, watching, guide, player controls, the six colours), used by the iPad and the Mac.
- `Mac/`: the Mac app (`macos.yml`): those screens in a window. `Mac/Kit` gives the shared files the UIKit names they use, made with
  AppKit; what the Mac does its own way is in `MacPlatform.swift` and next to it.
- The video the device cannot decode (MPEG-2 and others) goes through FFmpeg ([FFmpegBuild](https://github.com/superuser404notfound/FFmpegBuild), LGPL 2.1)
  in `GoatTV/Player/SoftwareVideo.swift`.

## Building

The Xcode project is generated with [XcodeGen](https://github.com/yonaskolb/XcodeGen):

```sh
xcodegen generate
open GoatTV.xcodeproj
```

The iPhone and Mac projects are made the same way, with `--spec iphone.yml` and `--spec macos.yml`.
`.github/workflows/macos.yml` builds the Mac app, opens it with the demo playlist and keeps pictures of it
(`scripts/mac-pictures.sh`).

GitHub Actions (`.github/workflows/tvos.yml`) builds an unsigned `GoatTV.ipa` whenever `tvos/` changes. Each GoatTV
release ships it next to the Android APK: https://github.com/GOAThings/GoatTV/releases/latest/download/GoatTV.ipa

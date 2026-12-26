# hakuX Cheats (unofficial build)

[hakuX](https://github.com/rfandango/hakuX) v1.3.0 with a RetroArch-style
cheat search, pointer search, memory editor, on-screen overlay, fast-forward
a video recorder that leaves the overlay and menus out, and live streams to Twitch, Kick or any RTMP(S) server.

- `cheats-overlay.patch`: every change, for commit
  `a90f01ee4629977b36a76175cbd781d383056293` (tag v1.3.0).
- `.github/workflows/hakux.yml`: builds the APK. That commit plus the patch
  is the complete source of the build.
- `recorder-test/`: the recorder run in an Android emulator, its videos measured, and its live streams to servers beside it.
- `build-key.jks`: signs the builds, so that a newer one installs over an
  older one. It is public: it shows nothing about who made an APK. Only
  install ones from this repository's own runs.

The app installs beside the official one, as "hakuX Cheats". It is not made
or supported by hakuX's author: don't report its problems there.

hakuX is free software under the GNU General Public License, version 3 or
later, and so are these changes. The overlay's look follows the arrangement
of RetroArch's retropad-fast-forward preset; none of its pictures are used.

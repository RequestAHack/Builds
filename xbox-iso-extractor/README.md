# Xbox ISO Extractor (Android)

Opens an original Xbox disc image (a trimmed XISO, a full disc image, or a game split into parts),
lists its files, and saves all of them, one of them, or just the `.xbe` files in a zip.

No permissions for your storage: Android's own file picker gives the app only what you pick.
Android 8 and up. Xbox 360 images and `.cso`/`.cci` don't work.

`build.sh` builds the APK with the Android SDK's tools alone. `build-key.jks` is a public test key,
kept here so that updates install over each other. It isn't a secret and proves nothing about who built an APK.

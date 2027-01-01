# Quest Pad (unofficial)

An Android app that runs [ZQuest Classic](https://zquestclassic.com)'s web player
(web.zquestclassic.com) with an on-screen retropad and RetroArch-style cheats
over it, and opens your own `.qst` files. It needs internet the first time; the site keeps
itself for offline play after that. The game engine is
the ZQuest Classic team's and is loaded from their site; this app is not made or
supported by them.

For quests that use a mouse, a finger beside the buttons can move it and click (Touch Mouse in the menu).

It records the game to a video and streams it live (Twitch, Kick or any RTMP
server), with your voice over it: only the game, never the controls or menus, and
without the pauses. A stream key stays in the app's private storage on the phone.

The pad, its layout editor, the cheat menus and the recorder are from hakuX Cheats, which is
based on [hakuX](https://github.com/rfandango/hakuX), changed for this app. The
cheat engine (`app/src/main/assets/ext/engine.js`) follows hakuX Cheats' own.
A backup (first screen) is a .zip of the saves, the save states and the added quests.

The online quest list shows the quests of ZQuest Classic's site. Its heading typeface is
Pixelify Sans (SIL Open Font License, `app/src/main/assets/browse/pixelify-OFL.txt`).

Licence: GPL-3.0-or-later (`LICENSE`).

`build-key.jks` signs the builds so that a newer one installs over an older one. It
is public: it shows nothing about who made an APK. Only install ones from this
repository's own runs.

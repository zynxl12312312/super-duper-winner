# Minecraft Phone (Fabric 1.21.11, client-side)

A phone in the lower-left of your screen (your left hand) running a real Chromium browser via **MCEF Modern**.
Open YouTube / TikTok / Google / Spotify / games, log in with your own accounts, with audio.

## Build
`gradle build` (or push to GitHub and let Actions run it). The jar appears in `build/libs/`.
The MCEF Modern version is set in `gradle.properties` (`mcef_version`, currently the 1.21.11 build).

## Install (all three go in `mods/`)
1. minecraftphone jar (this mod)
2. Fabric API
3. MCEF Modern (modrinth.com/mod/mcef-modern, the 1.21.11 build). Remove the old "MCEF" if you have it.
First launch downloads Chromium.

## If something does not work
The mod talks to MCEF Modern by reflection (Chromium.java). After one try in game, open
`config/minecraftphone-api-dump.txt` and send it (plus any crash/log lines). It lists what was not found and the
library's real method names, so it can be fixed in that one file.

## Keys (all rebindable in Controls > Minecraft Phone)
- P: show / hide the phone (audio keeps playing while hidden)
- O: mouse mode (click, scroll, type). ESC leaves it. Bottom bar: Back, Home, Reload, Rotate, Close
- K: edit mode. Drag to move, scroll (or tilt keys) to rotate, bigger / smaller / reset keys or buttons, Esc saves.
- Left / Right arrows (hold): quick tilt
- \\ : portrait / landscape

## Settings (config/minecraftphone.json)
width/height (browser resolution, lower = faster), fps, idleCloseSeconds, hudHeightFraction, hudX, hudY, tilt.


## v1.2: native home screen
The home screen is drawn by Minecraft itself (no browser needed). Tap an app in mouse mode (O) and it opens in your
REAL default browser, where you are already logged in. The "Browser" app opens the old in-phone Chromium view.
Wallpaper: "Image" button (or the Wallpaper app) picks any picture from your computer; "Theme" / B cycles built-in ones.
Your image is saved as config/minecraftphone/wallpaper.png (you can also just drop a file there yourself).

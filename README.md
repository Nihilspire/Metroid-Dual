# Metroid Dual 0.59

*Metroid* (NES, USA) on two screens: the game on the main screen, and a companion page (the Link screen) on the other. The
Link screen draws the map as you explore, shows your energy, missiles, gear and bosses, the ending you're heading for, and,
if you want it, where to go next. Made for dual-screen handhelds first, but it works on a single screen too: there the Link
slides in over the game.

It's one application: the NES emulator core FCEUmm with the Link screen built in.

![Metroid Dual, for Metroid on the NES. A mod by Nihilspire](social-preview.png)

## AI assisted?
- Feel free to skip if you feel strongly about the topic. Initial RAM mapping and code was done with assistance of
  Claude's `Opus 5.5` model, and `Qwen-3-coding` was used for code review. Code is open source so feel free to human it
  up if you want to.

An unofficial fan project for Android. You need your own copy of the game: nothing from the game comes with the app.

## Design Philosophy
The goal of these projects is to take the most common complaints of a game and see if they can be mitigated through more information. Old reviews, internet forums, and videos are researched beforehand to see where extra information can help. We want something that feels less like it's tacked on and more like the actual game's systems expanded.

## What it does
**The Link screen**
- **A map that draws itself (MAP):** the world map, one square per room, fills in as you enter each room, every area in its
  own colour. Power-ups, energy tanks and missile packs are marked, hollow once you have them. Drag the close-up to look
  around.

  <!-- GIF 01 goes here: gifs/01-the-map-draws-itself.gif -->

- **The whole map in one tap:** tap the map for all of Zebes, and tap again to go back.

  <!-- GIF 02 goes here: gifs/02-the-whole-map-in-one-tap.gif -->

- **Where to go next (GUIDE):** under the map, NEXT holds the next goal. It stays hidden until you tap TAP TO SHOW; then it
  gives a hint and draws a dotted line the way to go. Each new goal starts hidden again. Turn GUIDE off for none.

  <!-- GIF 03 goes here: gifs/03-it-knows-where-to-go-next.gif -->

- **Samus at a glance:** energy and tanks, missiles, the eight pieces of gear, energy tanks and missile packs found out of
  all there are, and the play time.

  <!-- GIF 04 goes here: gifs/04-live-energy-and-missiles.gif -->

- **Bosses and the ending:** Kraid, Ridley and Mother Brain, each ALIVE until it falls. The ending you'd get if you won now,
  and how long until it drops to the next one.

  <!-- GIF 05 goes here: gifs/05-bosses-tick-off-as-they-fall.gif -->

- **The escape clock:** after Mother Brain, the time you have left to get out.

  <!-- GIF 06 goes here: gifs/06-the-escape-clock.gif -->

- **Your password at any time (PASSWORD):** the password the game would give you right now, without dying for it. KEEP
  keeps it in a list, and NEW spells the same game another way.

**The game's picture**
- **Native widescreen (3D VIEW > FILL SCREEN):** in the 3D view the rooms go on past the NES screen to the edges of a
  widescreen display, built from your own ROM's map. Enemies, power-ups and door bubbles past the edge are drawn too, so
  nothing pops in where the old screen ended.

  <!-- GIF 07 goes here: gifs/07-native-widescreen.gif -->

- **The 3D view (3D VIEW, experimental, off at first):** the game rebuilt in 3D every frame, with five cameras (TILT,
  DIORAMA, SIDE, LOW, FAR), deeper or flatter blocks, a rock backdrop and a light that follows Samus. R3 turns it on and
  off.

  <!-- GIF 08 goes here: gifs/08-turn-on-the-3d-view.gif -->

- **Borders in each area's style (BORDERS):** in 2D, the 4:3 picture sits between frames made from the area's own tiles.

  <!-- GIF 09 goes here: gifs/09-borders-in-each-areas-style.gif -->

- **Picture options:** PICTURE SHAPE (4:3 as a TV showed it, PIXEL 1:1 or STRETCH), SMOOTH PICTURE, COLORS (a choice of
  NES palettes) and SHOW FPS.

**Playing**
- **One screen (SCREEN LAYOUT: AUTO):** the app looks at the screens it has. With one, the game fills it and the Link
  slides in over it from the gold arrow at the right edge, or with L1. With a second screen, the Link has that one.

  <!-- GIF 10 goes here: gifs/10-one-screen-link-slides-in.gif -->

- **Save states:** four slots, each with a picture and the date, in the pause menu, the launcher and the Link screen. Tap
  SAVE or LOAD, then tap it again to do it. UNDO LOAD takes back a load. Quick save and load, and CONTINUE.

  <!-- GIF 11 goes here: gifs/11-save-states-with-pictures.gif -->

- **Rewind (REWIND):** hold L3 and X to go back in time, up to about 17 minutes.

  <!-- GIF 12 goes here: gifs/12-rewind.gif -->

- **Fast forward:** R1 turns it on and off (three times the speed, no sound).
- **No slowdown (NO SLOWDOWN):** the emulated NES gets extra speed when the screen gets busy, so the original's slowdown is
  gone. On at first.
- **Your buttons:** every button can be changed in CONTROLLER BUTTONS, with combos on L3. A touch pad shows when no
  controller is connected.

**Anywhere**
- **Mission report (END CARD):** at the ending, a card with your time, ending, percentage, tanks, missiles and gear, the
  date and a field to sign with a finger. Signed cards are kept in SIGNED CARDS.

  <!-- GIF 13 goes here: gifs/13-sign-your-mission-report.gif -->

- **RetroAchievements (softcore):** unlocks show as cards over the game. Off until you turn it on.
- **The launcher:** Zebes at night, drawn in code, with music of its own (MENU MUSIC).
- **App tours:** a few cards show you round the launcher and the Link screen the first time. APP TOUR shows them again.

## What you need
- **Android 6.0 or newer**, 64-bit (arm64-v8a).
- **Two screens** for the full layout. Played on the Retroid Pocket Duo, and made for the Microsoft Surface Duo (spanned)
  or a second display. On one screen the Link slides in from the right (see Screens).
- **Your own *Metroid* (USA) ROM:** a `.nes` file with its 16-byte header, 131,088 bytes. The app checks it when you pick
  it (CRC32 `70080810` of everything after the header). Another file is refused, and the ROM you had stays.
- **Nothing else:** no BIOS is needed.

## Install
1. Download `Metroid Dual 0.59.apk` from the Assets of the latest release:
   <https://github.com/Nihilspire/Metroid-Dual/releases/latest>
2. Open it on the device. The first time, Android asks you to allow installs from the app you opened it with (your
   browser or file manager).
3. Start **Metroid Dual**. A short tour comes up first: go through it, or choose **SKIP**.
4. Choose **PICK ROM** and pick your *Metroid* (USA) file. The app keeps its own copy.
5. Choose **START GAME**.

**Updating:** install the new APK over the old one. Your save states and settings stay.

**Uninstalling deletes** your save states, signed cards, settings and the app's copy of your ROM. They can't be exported.

## Screens
SETTINGS > PICTURE > SCREEN LAYOUT. AUTO is the default.

| SCREEN LAYOUT | Main screen | Second screen |
|---|---|---|
| **AUTO** | With one screen, as SINGLE SCREEN. With a second display, or on a spanned Surface Duo, as SECOND SCREEN | The Link screen, if there is one |
| **SINGLE SCREEN** | The game, with the Link sliding in from the right over it: tap the arrow at the edge, press L1, or choose LINK PANEL in the pause menu | Not used |
| **SECOND SCREEN** | The game | The Link screen. With no second screen, LINK PANEL in the pause menu puts it over the game |

**TWO-SCREEN OPTIONS** (under PICTURE, except with SINGLE SCREEN): SPLIT shares one screen between the game and the Link
(SIDE BY SIDE or TOP + BOTTOM, with a HINGE GAP), SWAP SCREENS puts the game on the other screen, LINK SIDE PANEL puts the
Link beside the game, and SECOND DISPLAY (on) sends the Link to a second screen or TV.

**SETTINGS > LINK PANEL > LINK PANEL: OFF** plays the game alone, with no arrow and no second screen.

## Controls
Named as on a Nintendo-style pad: B is the bottom face button, A the right one, Y the left and X the top.

| Button | Does |
|---|---|
| D-pad | D-pad |
| B, A | B, A |
| Y, X | Turbo B, turbo A |
| Select, Start | Select, Start |
| Select + Start, or the pad's home button | Pause menu |
| Back | Shuts the Link panel if it's open, otherwise the pause menu |
| L1 | Slides the Link in and out (one screen) |
| R1 | Fast forward on and off |
| L2, R2 | Quick save, quick load |
| R3 | 3D view on and off |
| L3 held, with L1 / L2 / X / R1 | Save slot 1 / load slot 1 / rewind (held) / fast forward |

**Keyboard:** Z and X for B and A, Right Shift for Select, Enter for Start, Esc for the pause menu, Tab for fast forward, F5
and F7 for quick save and load, F2 for the 3D view, Page Up and Page Down for its depth, F4 for the Link panel.

Every button and combo can be changed in SETTINGS > CONTROLLER BUTTONS: pick one, then press its new button. SWAP OK/BACK
swaps A and B in the menus, and BACK TO DEFAULTS puts everything back. The touch pad (SETTINGS > TOUCH PAD: AUTO, ON or
OFF, and PAD OPACITY) hides while a controller is connected. The Link screen is used by touch.

## The Link screen
Tap a tab at the bottom to switch: **MAP**, **PASSWORD** and **OPTIONS**. On a wide or tall Link screen, the status sits
beside or above the map; on a small one, **STATUS** is a tab too, and PASSWORD reads PASS. During GAME OVER, the password
screen and the title, the Link says which.

**PASSWORD:** the password for where you are now, in the game's letters, and the area you'd start in. If you've beaten
Mother Brain, it warns that Tourian resets. KEEP adds it to the list below (the last eight, with the area and time), and
NEW spells it another way: the game accepts every spelling.

**OPTIONS:**
- **SAVE STATES:** the four slots.
- **MAP:** ALL ROOMS (the whole map, rooms you haven't seen too), GUIDE, MAP ZOOM (CLOSE or WHOLE), ITEMS (EXPLORED, ALL or
  OFF), CLEAR MAP (tap twice).
- **3D VIEW:** 3D, CAMERA, DEPTH, FILL SCREEN, BORDERS, BACKDROP.
- **END CARD** (after an ending, until it's signed), **SIGNED CARDS**, **APP TOUR**, **PAUSE GAME**, and **BACK TO GAME**
  when the Link is over the game.

## Settings
**Launcher:** CONTINUE, START GAME, SAVE STATES, CHANGE ROM, SETTINGS, EXIT. **Pause menu:** RESUME, LINK PANEL (when the
Link isn't showing), SAVE STATES, ACHIEVEMENTS (with RetroAchievements on), SIGNED CARDS (once you've signed one),
SETTINGS, QUIT TO TITLE. A choice that would lose something, such as START GAME over a game in progress, turns red and asks
SURE? first.

SETTINGS has a page for each of these:
- **PICTURE:** SCREEN LAYOUT (AUTO), TWO-SCREEN OPTIONS, 3D VIEW, PICTURE SHAPE (4:3), SMOOTH PICTURE (OFF), COLORS
  (DEFAULT), BORDERS (ON), SHOW FPS (OFF). With PIXEL 1:1, INTEGER SCALE too.
  - **TWO-SCREEN OPTIONS:** SPLIT (AUTO), SWAP SCREENS (OFF), LINK SIDE PANEL (OFF), SECOND DISPLAY (ON).
  - **3D VIEW:** 3D VIEW (OFF), CAMERA (TILT), BLOCK DEPTH (16), FILL SCREEN (ON), BACK WALL (NEAR), BACKDROP (ON), LIGHT
    ON SAMUS (ON), BORDERS (ON).
- **GAMEPLAY:** NO SLOWDOWN (ON), REWIND (ON), GAME SOUND (ON), MENU MUSIC (ON), SKIP LAUNCHER (OFF), and APP TOUR on the
  launcher or RESET GAME in the pause menu.
- **LINK PANEL:** LINK PANEL (ON), TAB SIZE (NORMAL, LARGE or LARGER), GUIDE (ON), MAP ITEMS (EXPLORED), ALL ROOMS (OFF),
  MAP ZOOM (CLOSE).
- **TOUCH PAD:** TOUCH PAD (AUTO), PAD OPACITY (70%).
- **CONTROLLER BUTTONS:** every button, the combos, SWAP OK/BACK, BACK TO DEFAULTS.
- **RETROACHIEVEMENTS:** ON or OFF (OFF at first), LOG IN or LOG OUT, ACHIEVEMENTS.
- **SIGNED CARDS** (on the launcher): your signed mission reports, newest first. DELETE removes one for good.

## Saves
- ***Metroid* saves with passwords,** as on the NES: the game shows one at game over, and the Link's PASSWORD tab shows
  the one for right now at any time.
- **CONTINUE** starts where you left off: the app saves your place when you leave the game.
- **SAVE STATES:** four slots, each with a picture and the date. Tap SAVE or LOAD, then again to do it. The same four are in
  the pause menu, the launcher and the Link screen. UNDO LOAD, beside BACK, takes back the last load.
- **Quick save and load** (L2 and R2) use a save of their own, not one of the four slots. L3 and L1 save to slot 1
  without asking, and L3 and L2 load it.
- Save states are kept in `Android/data/com.jack.metroiddual/files/states`.

## RetroAchievements
SETTINGS > RETROACHIEVEMENTS: turn it ON, then LOG IN with your RetroAchievements.org name and password.
- **Softcore only.** Save states, rewind and fast forward all stay usable; hardcore isn't offered.
- **Your password** is typed into the app's own box and sent once to retroachievements.org. The app keeps only the login
  token it gets back. LOG OUT forgets it.
- **ACHIEVEMENTS** (pause menu and the RETROACHIEVEMENTS page): the whole set with badges, what you have and when you got
  it, and how far along the counted ones are. Progress is saved with each save state.

## What the app touches
- **Your game:** the Link screen only reads the running game's memory. Your ROM is copied into the app when you pick it, and
  only read.
- **Your storage:** save states in the app's own folder, `Android/data/com.jack.metroiddual/files`. Crash reports go there
  too, and next to your ROM if you choose that (see below).
- **Internet:** only for RetroAchievements, and nothing is sent while it's OFF. With it on, retroachievements.org gets your
  user name, the game you play (found by the ROM's fingerprint, not the ROM) and each achievement you unlock. The badges
  are downloaded from it once and kept.

## Not tested
- **What's new since 0.56** was checked on a PC, not yet played on a handheld: the Link sliding in on one screen, SCREEN
  LAYOUT: AUTO, the menus as they are now, the app tours, the mission report's card and SIGNED CARDS, rewind, the combos,
  CONTROLLER BUTTONS and the PASSWORD tab.
- **RetroAchievements** was tested against a stand-in server, not with a real account on a device.
- **The Surface Duo** hasn't run it.

## Known issues
- **The 3D view** is experimental. Past the NES screen the rooms are as your ROM has them, so a block you shot there stays
  whole until it scrolls on. A door or item of a room the game hasn't loaded yet appears only when it loads it.
- **After game over,** the Link says TITLE SCREEN while the game shows its password.
- **RetroAchievements offline:** an unlock earned offline is sent when the connection comes back. If the app is closed
  first, it's lost.

Found a problem? Message me on [Discord](https://discord.com/users/195702334087626752) or put a note on the github, with your
device, its Android version and what you were doing.

**If the app closes by itself:** at the next start, a box says "Metroid Dual closed unexpectedly" and writes a report. Save
next to ROM puts a copy beside your ROM; the newest ten are also in `Android/data/com.jack.metroiddual/files/reports`. Send
that file. It never holds your RetroAchievements login.

## Source and licence
Metroid Dual is free software under the GNU General Public License, version 2 or later (see `LICENSE`). It comes without
any warranty. This repository is its source, and `Metroid Dual 0.59 source.zip` is beside each release's APK. If you do use
parts of it in your project, please credit me as a "playtester".

## Source layout
| Path | |
|---|---|
| `app/` | The Android app (Java, no AndroidX). `assets/menu` is the launcher and pause menu, `assets/link` the Link screen (HTML and JS) |
| `native/` | The libretro frontend for FCEUmm (`nescore.c`), the JNI layer, rewind, crash reports, a desktop test driver (`drive.c`), RetroAchievements (`ra.c`, `rcheevos/`) |
| `tools/` | Build scripts, the room viewer, the icon maker |
| `tests/` | Page, menu, save state and RetroAchievements tests (they need your own ROM) |
| `linux/`, `linkapp/` | The ROCKNIX build and Metroid Link for RetroArch. Not part of this release |

**Building** (no NDK needed):
```
bash tools/setup_toolchain.sh      # bionic headers, stub libs, compiler-rt builtins, clones fceumm
bash tools/build_apk.sh            # -> out/Metroid Dual <ver>.apk
```
Needs clang, lld, llvm, aapt, zipalign, apksigner, dalvik-exchange, openjdk-17 and android.jar (API 33). The signing key
isn't in the repository: without it the build makes a new one, and an APK signed with it can't update an installed copy.

## Credits
- **Emulation:** libretro-fceumm (GPL-2.0, <https://github.com/libretro/libretro-fceumm>), unmodified, commit `ac0d00a7`.
- **RetroAchievements:** rcheevos 12.3.0 (MIT, <https://github.com/RetroAchievements/rcheevos>), in `native/rcheevos`.
  This app isn't affiliated with RetroAchievements.org.
- **RAM map:** addresses from nmikstas/metroid-disassembly, checked against the running game (below).

*Metroid* is a trademark of Nintendo. This project isn't affiliated with or endorsed by Nintendo.

## RAM / ROM used (Metroid USA)
`$1D` GameMode, `$1E` MainRoutine (3 = running, 5 = paused), `$4F/$50` MapPosY/X, `$74` InArea ($10-$14),
`$106/$107` health (BCD; full tanks = hi>>4), `$10A/$10B` escape timer (BCD, $FF = off), `$6877` TankCount,
`$6878` SamusGear (01 bombs, 02 high jump, 04 long beam, 08 screw, 10 maru mari, 20 varia, 40 wave, 80 ice),
`$6879/$687A` missiles/max, `$687B/$687C` Kraid/Ridley statue status, `$687D-$687F` Samus age (ticks every
256 frames, low byte wraps at $D0), `$6886` NumUniqueItems, `$6887-$68FC` unique item history, `$69B3` JustInBailey.
ROM (file offsets incl. header): font `0x1B4D0` (64 tiles), sprite table `0x18010`, world map `0x254E` (32x32),
item table `0x1039` (60 words: type<<10 | x<<5 | y), frame/placement tables `0x461B` / `0x46EF`.

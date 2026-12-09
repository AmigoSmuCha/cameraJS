# cameraJS

A camera for the Unihertz Jelly Star, sibling of photosJS: the same quiet look,
its own theme (clay, parchment, miasma, graphite, retrica), each with its own
filter, and photosJS one tap away.

Download `cameraJS.apk` from the newest release and open it to install. Every
push to `main` builds a new release.

## The viewfinder

Nothing moves between photo and video; only the picture's size changes.

| where | tap | hold |
|---|---|---|
| top left (theme and filter) | the next one (or the list, in settings) | the list: no filter, clay, parchment, miasma, graphite, retrica, y2k |
| top right (a quick setting) | one step of it: torch, timer, watermark, grid, settings, or the last one tweaked | the quick list: torch, timer, watermark, grid, settings; hold one for its values |
| the picture | focus there | |
| bottom left (the asterisk) | front / back camera | photo or video |
| bottom middle | the shutter (photo, or start / stop a video; a timer counts first) | |
| bottom right | the last shot, in photosJS (back returns here) | |

On the picture: drag up or down for exposure, swipe sideways for the next
theme and filter, pinch to zoom. A held list opens as a straight row of pills: slide to
one and let go, or let go where you started and tap one.

Photos are 4:3 under a thin top line (16:9, filling the screen, in settings);
videos fill the screen at 1080p or 720p, 30 frames a second.

## y2k

The last filter, **y2k**, is the 2016 split edit: the picture takes the left
67 %, and the right 33 % shows the same picture squashed to half its width:
in tall pixels, blurred, or clear. The viewfinder shows the split and the
colour live.

Six looks, read off real y2k edits: pastel (a dusty rose fade with a glow),
vintage, washed, dusk, drain (crunchy grain, purple-red) and ether. With
settings › y2k › look on "every shot", each photo gets another look, and the
viewfinder shows the next one as soon as you shoot; the strip and the sticker
set can change every shot too, or stay fixed.

The saved photo can get stickers in twelve places (settings › y2k ›
stickers, 0 to 6), all from the photo's own look, so they sit in its colours.
The app ships no stickers: **settings › y2k › import stickers** takes a zip of
your own (webp, png or jpg). The zip's `stickers.txt` says where each one
belongs, one line each:

    name | look[, look]        looks: pastel, vintage, washed, dusk, drain, ether

A sticker it doesn't name goes by its folder (`stickers/drain/x.webp`), else
to "unsorted". **Settings › y2k › sticker manager** shows them under a header
per look; tap one to put it in or take it out of a look, leave it out, or
delete it. Importing again replaces the images and keeps what you changed by
hand.

## Keys

- **Volume keys**: the shutter (or zoom, or off).
- **The red key**: in the phone's settings, set the key to push-to-talk with
  cameraJS as its app; it is then the shutter while cameraJS is in front. Any
  other key can be taught under settings › which key.

## Filters and the watermark

Each theme brings its filter: clay, parchment, miasma, graphite, and retrica
(the 2016 selfie look, in cornish acid's colours). Choosing one chooses the
other; "no filter" keeps the theme and leaves the picture as the camera sees
it. The same GL code grades the viewfinder, the video and the saved photo, so
the file is what you saw.

The watermark (on by default: date and time in the blocks face, low right, 3 %
of the photo's short side, 80 %) has its own page with a live preview: what it
says (date, time, your words), the face (the photosJS faces, or an old
camera's: seven-segment date-back digits, a digicam's dot matrix), size,
place, opacity, colour (the theme's, or the old stamps' date orange, amber,
yellow, red, lcd green), finish (shadow, glow, flat), and whether it shows in
the viewfinder and goes into videos. For a film camera's date back: segments,
date orange, glow, date '26 11 27.

Selfies are mirrored, live and saved (settings › mirror selfies).

## The back lights

With [Shizuku](https://shizuku.rikka.app) running and cameraJS allowed in it,
the Jelly's back lights shine while the torch is on. Only the shell user may
switch them (`led_belt_always_on_enabled`), which Shizuku lends.

## Where things go

Photos and videos are saved to `DCIM/Camera` with the camera's EXIF kept. The
last shot opens in photosJS's viewer, grown from the thumbnail over the live
camera; back flies it home and you are in the camera again. Without photosJS,
any gallery opens it.

## Building

Plain Java, no Gradle: `build.sh` runs aapt2, javac, d8, zipalign and
apksigner from the Android SDK (`ANDROID_HOME`), and fetches the Shizuku
library from Maven Central.

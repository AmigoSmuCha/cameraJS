# cameraJS

A camera for the Unihertz Jelly Star, sibling of photosJS: the same quiet look,
its own theme (clay, parchment, miasma, graphite), and photosJS one tap away.

Download `cameraJS.apk` from the newest release and open it to install. Every
push to `main` builds a new release.

## The viewfinder

Nothing moves between photo and video; only the picture's size changes.

| where | tap | hold |
|---|---|---|
| top left (the filter) | next filter (or the filter list, in settings) | choose the app theme |
| top right (a quick setting) | one step of it: torch, timer, watermark, grid, settings, or the last one tweaked | the quick list: torch, timer, watermark, grid, settings; hold one for its values |
| the picture | focus there | |
| bottom left (the asterisk) | front / back camera | photo or video |
| bottom middle | the shutter (photo, or start / stop a video; a timer counts first) | |
| bottom right | the last shot, in photosJS (back returns here) | |

On the picture: drag up or down for exposure, swipe sideways for the next
filter, pinch to zoom. A held list opens as a straight row of pills: slide to
one and let go, or let go where you started and tap one.

Photos are 4:3 under a thin top line (16:9, filling the screen, in settings);
videos fill the screen at 1080p or 720p, 30 frames a second.

## Keys

- **Volume keys**: the shutter (or zoom, or off).
- **The red key**: in the phone's settings, set the key to push-to-talk with
  cameraJS as its app; it is then the shutter while cameraJS is in front. Any
  other key can be taught under settings › which key.

## Filters and the watermark

Five filters: none, clay, parchment, miasma, graphite. The same GL code grades
the viewfinder, the video and the saved photo, so the file is what you saw.

The watermark (on by default: date and time in the blocks face, low right, 3 %
of the photo's short side, 80 %) has its own page with a live preview: what it
says (date, time, your words), the face, size, place, opacity, colour, and
whether it shows in the viewfinder and goes into videos.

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

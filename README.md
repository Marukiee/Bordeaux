# Bordeaux

Bordeaux puts a white border around your photos and splits panoramas into an Instagram carousel, **without losing the HDR**.

Ultra HDR photos (like the ones from an Oppo Find X9 Ultra or a Pixel) are an ordinary JPEG plus a gain map that tells an HDR screen how
much brighter each part may be. Most border apps redraw the photo and drop the gain map, so the result is flat SDR. Bordeaux draws the
border on both: the photo and its gain map get the same canvas, and the border gets a gain that keeps it plain white.

## Highlights

- Borders for one photo or a batch of up to 20, each photo with its own HDR, in the ratios Instagram uses (4:5, 3:4, 1:1, 9:16, or the photo's own).
- Panoramas cut into equal slides for a swipeable carousel, with the gain map cut along the same lines.
- Every export is decoded again and checked: gain map present, size and metadata right. The app says HDR ✓ only when that holds.
- No accounts, no ads, no tracking. The only network use is the update check on GitHub Releases.

> Status: early. Borders, formats, batch, carousels and sharing work; upload tips and a test kit come next.

## Screenshots

| Photos | Your photos | Carousel | Settings |
|---|---|---|---|
| ![Photos](docs/screenshots/photos.png) | ![Your photos](docs/screenshots/gallery.png) | ![Carousel](docs/screenshots/carousel.png) | ![Settings](docs/screenshots/settings.png) |

## Install

Android 14 or newer. Download `Bordeaux.apk` from the [latest release](https://github.com/Marukiee/Bordeaux/releases/latest) and open it.
After that, Bordeaux finds and installs its own updates.

## How it works

- The app opens on your photos in their real shape, with tabs for All, Favourites, Camera and Keeper (which one it
  opens on is a setting). Tap a photo to edit it, with the rest of the tab underneath to go through one by one; hold
  to choose several and save them together, in the order chosen. It needs access to your photos (Android asks once;
  "Select photos" works too). Android's Photo Picker and sharing to Bordeaux work as well.
- What you set for a photo is kept. A saved photo gets a tick, until you change something that would change the file.
- Decoding and encoding use Android's own `ImageDecoder`, `Bitmap.setGainmap` and JPEG encoder (Ultra HDR).
- The gain map of the border is set to the value that means "no boost", worked out from the photo's own gain map metadata.
  On an HDR screen plain white can look grey next to bright highlights, so the border can be made to glow, up to as
  bright as the brightest part of the photo. The HDR itself can be turned down per photo, as in Keeper.

## Build

```sh
cd android
./gradlew testDebugUnitTest assembleDebug          # JDK 21, Android SDK 36
./gradlew connectedDebugAndroidTest                # on an emulator or phone (API 34+)
```

A tag `vX.Y.Z` builds a signed APK in GitHub Actions and publishes it as a release.

## License

MIT, see [LICENSE](LICENSE).

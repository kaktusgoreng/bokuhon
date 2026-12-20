# Handoff — Bokuhon

Bokuhon is a fork of Mihon (Tachiyomi) for Android e-readers: a four-grey, square, animation-free
UI tuned for e-paper, with BOOX panel features on top. Upstream code is Apache-2.0; the README
credits Mihon and its contributors.

- Repo: `https://github.com/kaktusgoreng/bokuhon.git`, branch `main`, which is what ships.
- Read `AGENTS.md` next to this file before changing anything: one concern per commit,
  `./gradlew check` green first, comment only a non-obvious why, no speculative abstractions.
- Background that is **not** in this repo, kept beside the project folder: `HANDOFF-eink.md` and
  `EINK-DEVICES.md` (the e-reader vendor matrix behind `DeviceUtil.isEink`). Copy them along when
  moving machines.

## Setting up on a new machine

```sh
git clone https://github.com/kaktusgoreng/bokuhon.git
cd bokuhon

# 1. JDK 17 or newer. Verified on 25 (Android Studio's JBR) and 27 (Homebrew).
java -version

# 2. Android SDK. local.properties is gitignored, so create it:
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
#    (or export ANDROID_HOME; the wrapper reads either)

# 3. Build and verify.
./gradlew :app:assembleRelease   # -> app/build/outputs/apk/release/app-arm64-v8a-release.apk
./gradlew check                  # tests, lint, spotless — required before committing
```

Gradle 9.9.2 comes from the wrapper; nothing else needs installing.

### Signing — copy the debug keystore before installing anywhere

There is no release key: `release` is signed with the **debug** keystore unless a gitignored
`keystore.properties` (storeFile / storePassword / keyAlias / keyPassword) exists. A debug keystore
is per-machine, so a fresh one cannot update an existing install — the device answers
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`, and replacing the app wipes its library.

Copy `~/.android/debug.keystore` from the old machine (cert SHA-256 currently
`01:C3:3C:28:…:A9:1E:A8`) to keep updating the devices already carrying Bokuhon. If the keystore is
lost, the app has to be uninstalled and reinstalled, and its library restored from a backup.

## Versioning

`versionName` tracks Mihon's release with a `_betaN` suffix until the user declares the app ready;
only then does the suffix go. Every shipped build bumps N. `versionCode` is Bokuhon's own counter
and must only increase — Mihon's number is lower, so copying it would make every sideload a
downgrade. Currently **`0.21.3_beta4`, versionCode `44`** (`app/build.gradle.kts:42`).

## Where things stand

- `main` == `origin/main` at `d7aeab99c`, tree clean except three deliberate untracked APKs in the
  repo root (`bokuhon-0.21.3_beta2/3/4.apk`) — local artefacts, not committed.
- The Go 6 runs this build; beta 4 is the last build installed anywhere.
- No tags exist in this repo.

## What this fork changes against upstream

| Area | State |
|---|---|
| UI | Material 3 **removed**. `presentation-core/.../bokuhon/` is the whole layer over Compose Foundation: four tones (paper `#F7F7F7`, mist `#E3E3E3`, ash `#767676`, ink `#141414`), square shapes, no ripples, no motion. See `MATERIAL3-MIGRATION.md`. |
| Navigation | `androidx.navigation3` (`NavDisplay`), not Voyager. |
| Page turns | E-ink devices swap pages instantly; everything else folds a page curl that follows the finger. Both chosen by device, not preference. |
| BOOX sleep screen | A chapter puts its cover on the panel; with the library on screen the screen shows a 4×3 grid of the twelve entries with the most unread chapters, covers only. |
| Extensions tab | Square refresh button in the app bar, pull-to-refresh removed. |
| Backups | Named `bokuhon_…tachibk`; the importer still accepts `app.mihon_…` names. |
| Splash | Released the moment the UI composes; cold start ~160 ms on the emulator. |
| Build | build-logic takes its JVM target from `mihonx.versions.java` (17), so any JDK 17+ runs Gradle. Release builds only the arm64 split with compressed native libs: 22.6 MB. |
| Sideloading | `-PappId=` overrides the application id so a build can sit beside an existing Mihon install. |

## Devices

| Device | Serial | Notes |
|---|---|---|
| BOOX Go 6 Gen II (physical) | `3733d` | The real target. USB drops constantly — if `adb devices` loses it, ask the user to replug; never assume it is present. |
| `Tablet1080` AVD | `emulator-5554` | 1072×1448-ish tablet metrics; the only AVD on this machine. It is **not** e-ink to the app, so it exercises the curl path while the Go 6 exercises the instant path. |
| OnePlus PGEM10 (the user's phone) | `85affdc9` | Daily driver — never drive it without being asked. Carries upstream Mihon as `app.mihon`, so Bokuhon goes beside it as `app.bokuhon`. |

`adb` is not on `PATH`: use `$ANDROID_HOME/platform-tools/adb`.

Build **without** `-PappId` for anything going to the e-readers; `app.mihon` is the id their
libraries already live under.

## Testing on a device

Install the **release** APK, not the debug one: `assembleDebug` produces a separate package
(`app.mihon.dev`) with its own empty library.

```sh
A=$ANDROID_HOME/platform-tools/adb
$A -s 3733d install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
$A -s 3733d shell am start -n app.mihon/eu.kanade.tachiyomi.ui.main.MainActivity
```

If `am start` says the activity does not exist after a reinstall, the package can be left disabled
(`enabled=3`): `adb shell pm enable app.mihon`.

Reader taps (1072×1448, identical on both devices):

```sh
$A -s 3733d shell input tap 280 660      # first manga in the library
$A -s 3733d shell input tap 965 1240     # "Start reading"; first load is slow
$A -s 3733d shell input tap 536 700      # toggles the reader menu (page counter bottom right)
$A -s 3733d shell input tap 913 1318     # settings gear, when the menu is up
```

To check an instant page turn, note the counter, swipe, and read it again — it must move by exactly
one. Screenshots: `$A -s 3733d exec-out screencap -p > tmp/shot.png`.

To exercise the e-ink path on the emulator, temporarily force `DeviceUtil.isEink` true, test, and
**revert it before committing**.

To exercise the BOOX sleep screen off-device, `OnyxScreenSaver` needs a real Onyx receiver; on any
other device the feature is inert (it early-returns unless `DeviceUtil.isOnyx`).

## House style (accumulated from the user)

- E-ink UI: no animations at all, square controls, 1 dp black outlines, four shades of grey,
  selected = white on black, no shadows, no rounded corners, no ripple.
- No pull-to-refresh anywhere; an explicit refresh action that inverts while busy.
- Text sizes and paddings are tuned by eye on the panel — expect to iterate with screenshots.
- Sliders copy the BOOX Neo Reader bar (14 dp run behind, 1 dp hairline ahead, 15×21 dp knob with
  two grip lines), all through `presentation-core/.../bokuhon/Slider.kt`.
- Workflow: terse instructions, verify on the physical device with screenshots, commit and push to
  `main` when done, bump the version only when asked. No branches, no other remotes.

## Pitfalls worth keeping

- **Never move the pager from inside a touch event.** `setCurrentItem` called from
  `onInterceptTouchEvent` let `ViewPager` settle a page of its own, turning two pages per swipe.
  The instant turn is `pager.post { turnPage(...) }` — keep it that way.
- **A right-to-left reader reverses the item list**, so forward is `currentItem - 1` there; adding
  one regardless sent Manga swipes backwards.
- **The app's own files dir is not readable by the BOOX firmware.** The sleep screen image must be
  published to public `Pictures` through MediaStore, and under a fresh timestamped name: a fixed
  name collides with a zero-byte placeholder the firmware owns and the write lands nowhere.
  MediaStore `RELATIVE_PATH` needs Android 10+, so older BOOX panels are silently skipped.
- `CoverCache.getCoverFile(url)` returns a path without checking it exists — anything using it must
  test `isFile`.
- The splash once only cleared through the migration branch, holding launch for five seconds; the
  normal path sets `ready` at first composition.
- Emulator reader tests need a manga reading mode (Comic / Manga); a mis-tap that selects Gapped
  Webtoon makes horizontal swipes look broken.
- Release builds drop `logcat { }` output; for on-device diagnosis use `android.util.Log` and
  remove it before committing.

## Open threads

1. **Version bump** to `0.21.3_beta5` / `45` with the next shipped build.
2. **Release hygiene**: the README still names `beta3`, and no APKs are committed — attaching an
   APK to a GitHub release is the intended route.
3. **Older BOOX on Android 8/9** would need a legacy publish branch in `OnyxScreenSaver` (`/sdcard`
   write instead of MediaStore).
4. **Other Android e-readers** (Kindle, Kobo, PocketBook) have no Onyx receiver; a `DreamService`
   is the only general route and has not been tried.
5. **BOOX front light tint** is unverified on the panel: it waits on the user setting their warmth
   once in BOOX's own light panel so the app can learn it.
6. **Two-page ("centre") page curl** is wired in `PageCurlView` (anchor fraction) but unreachable:
   the paged viewer has no two-page spread, and the HQ renderer's transitions come from the
   `ca.mpreg.webgpuviewer` library, which has no curl.
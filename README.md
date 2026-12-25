# OpenBridge

OpenVitals is offline: it has no internet permission. OpenBridge is a separate app, published by [Hale](https://hale.ngo) like OpenVitals, that reads the data OpenVitals shares and can reach the internet, so it can pass that data on to other services. It also works the other way: it [downloads maps](#maps-for-openvitals) for OpenVitals, and [satellite data](#satellite-data-for-openwatch) for OpenWatch's watches. The first online service is [VertMatch](#vertmatch), off for now: VertMatch has not approved the app yet.

## How it gets data

OpenVitals shares data through a read-only content provider, split into 11 groups: activity, workouts, routes, sleep, heart, vitals, body, nutrition, recovery, cycle and sexual activity.

1. In OpenVitals, turn on Settings, Share with other apps. It starts off.
2. In the bridge, open **Shared data** and tap **Allow** on a group. Android shows its own dialog for each group. Take a permission back in Android's settings for the bridge, which the same screen opens.
3. Tap a group you allowed to see what it gives: the latest values, the workouts and nights by name and length, and for a route only how many points it has. What is read stays on that screen. Nothing uses the groups until a service does, so there is no need to allow any before that.

The bridge reads, when you open a group:

- **daily:** the last 7 days
- **samples:** the last 24 hours
- **sessions:** the last 30 days (workouts, sleep and mindfulness)
- **routes:** the latest 3 workouts of the last 30 days; this also needs the workouts group

Every answer carries a status, which the screen says in words and, under **Technical details**, as OpenVitals gave it. `sharing_off` means the switch in OpenVitals is off. `background_read_missing` means OpenVitals may not read Health Connect while it is closed, so only its own data comes through. `partial` means some reads failed, but the rows that came back are right.

## Maps for OpenVitals

OpenVitals draws routes on offline maps and corrects their altitude with elevation tiles, but cannot download either. The bridge can.

1. In OpenVitals, Settings, Activities, Offline maps, tap **Download with OpenBridge**, or on the bridge's first screen tap **Offline maps**.
2. Pick a region: a continent, then a country or a part of one. A long list has a field to find a region by name, and Back goes up a folder. A region opens in a sheet over the list. The bridge reads the first 60 bytes of the map, where a Mapsforge file keeps its area and the time it was made, to show its exact size, how many one-degree elevation tiles it covers, and whether OpenVitals already has it.
3. Tap **Download**, with **Elevation tiles** on or off. A region of more than 400 tiles gets none: pick a smaller one. A download of three minutes or more says how long it takes, at the 3 MB a second the mirror sends one connection (measured 2026-12-18: 3.9 MB/s to curl, 2.5 to 3.3 MB/s to the bridge, on a line that took 14 MB/s from a nearby server), and a country split into regions, as Spain is, offers them: its whole map stays one tap away.
4. Tap **Send to OpenVitals** on the region's card. OpenVitals asks, then imports the map and the tiles in the background.

How it behaves:

- **Where the files come from:** the Mapsforge maps (`maps/v5/`) and the 3 arc-second elevation tiles (`maps/dem/dem3/`, from viewfinderpanoramas.org) on the [mirror of Hochschule Esslingen](https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/), the one download.mapsforge.org itself names for downloads. Map data © OpenStreetMap contributors, ODbL.
- **What the mirror sees:** which files the phone downloads, and a user agent naming OpenBridge, its version and this repository. Nothing else is sent.
- **The download** runs as a foreground job with a notification, one region at a time. A dropped connection is retried, and each file resumes where it stopped, unless the mirror has a newer one. A cell of open sea has no tile and is skipped.
- **The hand-off:** the bridge starts OpenVitals' import screen (`tech.mmarca.openvitals.action.IMPORT_OFFLINE_MAPS`) with the files as `content://` URIs of its own file provider, and gives OpenVitals a read and a write grant. OpenVitals deletes each file from the bridge once it has its copy, and the bridge then takes the grants back. Saying no in OpenVitals keeps the files here, and takes the grants back at once. **Delete** asks first, and only deletes what the bridge has.
- **What OpenVitals has:** the bridge keeps, for each OpenVitals build, the regions it took with the time their map was made, and the elevation tiles it took. A file counts once OpenVitals has deleted it here, which it does only after importing it. A region OpenVitals has offers **Update** when the mirror's map is newer, and otherwise only **Download again**, for a map removed in OpenVitals, which the bridge cannot see. A tile OpenVitals has is not downloaded again for another region: tiles never change.
- **Updates:** a newer download of the same region replaces the map OpenVitals had.
- **OpenVitals:** the hand-off needs OpenVitals 2.22.3 or later, or a nightly build.


## Satellite data for OpenWatch

A Huawei watch's GPS finds a position in seconds when the phone gives it the satellites' current orbits (broadcast ephemerides) and their predicted orbits for the coming days; Huawei Health downloads both from Huawei. OpenWatch has no internet permission, so it asks the bridge, which makes the current orbits from public data and, if you turn it on, the predicted ones from Huawei's file.

1. On the bridge's first screen, open **Satellite data for watches** and turn on the switch of that name. It starts off.
2. Optionally, below it, turn on **Predicted orbits from Huawei**. It starts off. Without it, a watch's satellite data Update can end in "timed out" once it has the current orbits.
3. In OpenWatch, on the watch's panel, turn on **Satellite data for GPS**. From then on, when the watch asks, OpenWatch asks the bridge, and the watch is sent what the bridge makes.

- **Where the data comes from:** the latest snapshot of the broadcast ephemerides of GPS, GLONASS, Galileo and BeiDou that [BKG](https://igs.bkg.bund.de/) (Germany's federal agency for cartography and geodesy) publishes every 15 minutes from the IGS stations (`root_ftp/NTRIP/BRDC/brdc_last.rnx.Z`), else its merged daily file. About 2 MB a download.
- **What BKG sees:** which file the phone downloads, and a user agent naming OpenBridge, its version and this repository. Nothing else is sent.
- **When:** only when OpenWatch asks, which a watch does as it connects, and at most every 15 minutes: a file made less than 15 minutes ago is given again. Off, the bridge downloads nothing.
- **What the watch gets:** each healthy satellite's ephemeris nearest now as an RTCM 3.3 message (1019 GPS, 1020 GLONASS, 1042 BeiDou, 1046 Galileo), the file a Huawei watch asks for as `HW_AGNSS_RTCM_33`. The conversion is a port of [weinav-forge](https://github.com/oynqr/weinav-forge)'s public-data path (AGPL-3.0).
- **The check:** wrong satellite data has damaged watches, so the file is given only when it passes a check. Each ephemeris is within its age of now (GPS two hours, GLONASS half an hour, BeiDou one and a half, Galileo four) and carries the right week. Each satellite's orbit and clock are held against the ones it broadcast before (50 minutes to four hours older; GLONASS half an hour to two): one more than 100 m off, or with none to hold it against, is left out, and with more than two off the watch gets no file. Then every ephemeris is read back from the finished file and must be within 1 m of the download it was made from, or the file is refused whole. In BKG's files of 10 to 23 December 2026, satellites were within 33 m of their broadcast before, but for three hours in which one geostationary BeiDou satellite had been moved. **How it is checked**, on the satellite data screen, says what was checked.
- **The hand-off:** a content provider (`<package>.satellites`, the call `agnss`, and for the predicted orbits the call `predicted` and the zipped files streamed from `predicted`) that answers OpenWatch's own packages only, so no other app can have the phone download on its behalf.
- **OpenWatch:** the satellite data needs an OpenWatch newer than 0.11.2, or a nightly build.

### Predicted orbits from Huawei

A watch then asks for the satellites' predicted orbits (`HW_PGNSS_PRED`: GPS, GLONASS, Galileo, BeiDou and QZSS for three days, and a file of almanacs and clock data). No public source makes them in the watch's format, so with **Predicted orbits from Huawei** on, the bridge does what Huawei Health does.

- **Where the data comes from:** Huawei's configuration server (`configserver-dre.platform.hicloud.com`) names the current `HiEE.dat`, Huawei's predicted orbits for a week, on its download servers (`*.dbankcdn.com`). Both answer without an account. About 460 KB.
- **What Huawei sees:** your phone's IP address, which file it downloads, and a user agent naming OpenBridge, its version and this repository. No account, no location and nothing about your watch is sent.
- **When:** only when OpenWatch asks, which a watch does as it connects; Huawei's file is used for a day before a newer one is asked for, and a set is made at most once every two hours. Off, the bridge downloads nothing from Huawei and deletes what it kept.
- **The conversion:** a port of the converter in Me7c7's [huac](https://codeberg.org/Me7c7/huac/src/branch/main/devices/huawei/src/gnss) (AGPL-3.0), which turns `HiEE.dat` into the six files Huawei Health sends a watch (`HW_PGNSS_GPS`, `_GLONASS`, `_GALILEO`, `_BDS`, `_QZS`, `_EXTRA`). On Huawei's real files it builds what huac builds, byte for byte, but for a few units of two angles of nearly circular orbits, where C's and Java's trigonometry differ in the last bit; the satellites stay within 10 cm of huac's.
- **The check:** wrong satellite data has damaged watches, so a set is given only when it passes a check: the file is whole (Huawei's SHA-256 signature) and covers the three days ahead; each file's index and blocks line up and every record's time matches its slot; every orbit is one a satellite of its system can fly; each satellite's path joins up from one record to the next (within 100 m); and in the first slot, each satellite is compared with where the broadcast orbits from BKG put it now (at least four each of GPS, GLONASS, Galileo and BeiDou; **How it is checked** counts those with no healthy broadcast orbit to check). On 2026-12-23 Huawei's orbits were within 2.5 m of the broadcast for GPS, 3.6 m for BeiDou, 6.3 m for GLONASS and 42 m for Galileo. One more than 500 m off, as a BeiDou satellite moved since Huawei made its file is, is left out of the whole set; with more than two off, or any other fault, the set is refused, and the watch is told there is none.
## VertMatch

VertMatch is off in every build until VertMatch issues OpenBridge a client id ([Building with VertMatch](#building-with-vertmatch)). What follows is how it works once it is on.

[VertMatch](https://vertmatch.run) is a training service for runners. Through its [partner API](https://vertmatch.run/developers), the bridge can send a workout to your VertMatch training and show your VertMatch training summary.

1. On the bridge's first screen, tap **VertMatch**, then **Connect VertMatch**. Sign-in happens in your browser, at `auth.vertmatch.run`.
2. Allow **workouts**. Allow **workout routes** too if a workout should go with its GPS track.
3. Tap **Send** on a workout of the last 30 days. One that is on VertMatch says **Sent**: tap it to send it again or remove it.

How it behaves:

- **Nothing is sent automatically.** A workout goes only when you tap Send on it.
- **What is sent** is the FIT file OpenVitals itself writes for "Save as FIT": time, sport, duration, distance, calories, heart rate, speed, cadence, and the route when routes are allowed. The bridge asks OpenVitals for the file; it does not build one.
- **Sending again is safe.** The workout's id on VertMatch is `openvitals-` and its Health Connect session id, so VertMatch answers `unchanged`.
- **Deleting a sent workout in OpenVitals deletes it on VertMatch.** OpenVitals tells no app about a delete, so the bridge asks about each sent workout when the VertMatch screen opens, and after a send. Only a clean answer with no rows counts as deleted: sharing off, a missing grant or a failed read changes nothing. **Remove from VertMatch** deletes VertMatch's copy and keeps the workout.
- **A workout you deleted on VertMatch** is not offered again.
- **A workout without a distance** gets a warning first: VertMatch matches a copy it already has from Health Connect by start time and distance, so the workout can show up there twice.
- **What comes back**: your goal race and, with VertMatch Premium, your load, fitness and fatigue for the last seven days.
- **Tokens** are encrypted with a key in the Android Keystore. **Disconnect** deletes them, the key and the list of sent workouts from the phone. Your grant stays on VertMatch until you remove it there.
- **Nothing is logged**: no token, file or id.

### Building with VertMatch

VertMatch issues a client id to an app it approved. It is not a secret, but it names the approved app, so it stays out of the repository. Give it to the build in one of three ways:

```
./gradlew :app:assembleRelease -Popenbridge.vertmatch.clientId=<client id>
echo "openbridge.vertmatch.clientId=<client id>" >> local.properties
export OPENBRIDGE_VERTMATCH_CLIENT_ID=<client id>
```

Without one the app builds without VertMatch: the first screen has no VertMatch card, and its screen, with the sign-in redirect, is turned off in the manifest. `openbridge.vertmatch.refreshTokens=true` asks for a refresh token, once VertMatch agreed them for the app; without it you sign in again when the access token expires.

The sign-in comes back to `<application id>://vertmatch/callback`, so VertMatch registers one redirect for each build: `tech.mmarca.openvitals.bridge://vertmatch/callback` and `tech.mmarca.openvitals.bridge.debug://vertmatch/callback`.

## OpenVitals builds

Each OpenVitals build names its permissions and its provider after its own application id: `tech.mmarca.openvitals`, `.debug` or `.ci`. The bridge asks for all three and reads from whichever is installed; with more than one, it lets you choose. The sharing API is in OpenVitals' nightly builds, and in its releases from 2.18.0. A workout's FIT file comes from the same builds.

Install OpenVitals before the bridge. Android may not offer a permission that another app defined after the bridge was installed; reinstall the bridge if a group never shows a dialog.

## Code

- `openvitals/OpenVitalsApi.kt`: the API's names, copied from `sharing/contract/DataSharingContract.kt` in the [OpenVitals](https://github.com/Hale-MTU/OpenVitals) repository. Keep the two in step.
- `openvitals/OpenVitalsReader.kt`: finds the installed build and reads any table into rows.
- `ui/`: the first screen, which says in one line each how OpenVitals, the maps, the shared data and the satellite data stand (`HomeState`), the pieces every screen uses (`BridgeScaffold`, `Components.kt`), and the theme (OpenVitals' colours and type sizes, light or dark as the phone is).
- `shared/`: the Shared data screen, and the preview of what a group gives (`GroupPreview`).
- `maps/`: the mirror (its listings, a map's header, the elevation tiles of an area, resumable downloads), the download job, the maps waiting on the phone, the hand-off to OpenVitals, and the map screen.
- `satellites/`: the broadcast ephemerides read (RINEX 3 and 4, `.Z` and `.gz`), made into RTCM 3 and checked fresh (`Agnss`, a port of weinav-forge's public-data path), the download and its 15-minute reuse, the provider OpenWatch calls, and the screen with the two switches. `satellites/predicted/`: Huawei's `HiEE.dat` (`HuaweiSeed`), the port of huac's converter (`Pgnss*`, `PredictedOrbits`) and the check against the broadcast orbits (`PredictedOrbitsCheck`, `OrbitPositions`); `PredictedData` downloads, converts, checks and keeps the set.
- `vertmatch/` (in `app`): the VertMatch screen, the connection (sign-in, send, delete, summary) and the encrypted token store.
- `vertmatch/` (the `:vertmatch` module): the partner API client, plain Kotlin/JVM. It began as [OpenVitals pull request 360](https://github.com/Hale-MTU/OpenVitals/pull/360) by Juhani Lehtimäki.

## Build

Same toolchain as the [OpenVitals](https://github.com/Hale-MTU/OpenVitals) repository:

```
export JAVA_HOME=/opt/android-studio/jbr ANDROID_HOME=$HOME/Android/Sdk LC_ALL=en_US.utf8
./gradlew :app:assembleDebug :app:testDebugUnitTest :vertmatch:test
./gradlew verifyCi    # the whole gate: tests, the debug build, lint
```

## Languages

The app's texts are in `app/src/main/res/values/strings.xml`, in English, with a `values-<language>/strings.xml` for each of the 20 languages OpenVitals also offers. A new text goes in all of them in the same commit: lint, part of `verifyCi`, fails on a text a language lacks, on a missing plural form and on a placeholder that does not match. Arabic and Hebrew (`values-iw`) are written from right to left, so an icon that points somewhere needs `autoMirrored`. Use OpenVitals' words for what the two apps share, such as the data groups and the offline maps. Android lists the languages in the app's settings from Android 13 on (`generateLocaleConfig` in `app/build.gradle.kts`).

These stay in English in every language: the satellite checks' notes and refusals, which are measurements for a bug report, and the reasons that come from a server, from Android or from OpenVitals, such as `sharing_off`.

## Releases

Nightly and versioned builds are signed and published to [GitHub releases](https://github.com/Hale-MTU/OpenBridge/releases) by the same pipeline as OpenVitals and OpenWatch: a gate on every pull request and push (`./gradlew verifyCi` locally), a nightly at 01:00 UTC, and a version for each `vX.Y.Z` tag, approved before it becomes the stable release. [docs/releasing.md](docs/releasing.md) has the steps, the version code counter, and the secrets and variables the repository needs.

## License

OpenBridge is licensed under the [`GNU Affero General Public License v3.0 or later`](LICENSE).

## Wiki

The [wiki](https://github.com/Hale-MTU/OpenBridge/wiki) mirrors this repository's Markdown on every push to `main` (`.github/workflows/wiki.yml`, `scripts/sync-wiki.py`, the same script as in OpenVitals, OpenWatch and OpenLink). Edit the files here; the wiki is overwritten.

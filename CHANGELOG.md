# Changelog

What changed in each OpenBridge release, newest first. The full notes of a release are in
`docs/releases/`.

## Unreleased

## 0.4.1 - 2026-12-26

- **A fifth of the size:** the app is about 2 MB instead of 10. The build now takes out the code and
  resources OpenBridge does not use (R8).
- **Privacy policy:** a link at the end of the first screen.
- **Shared data** says what the groups are for: OpenBridge only shows them to you.
- **Store texts in every language OpenBridge speaks**, with a health notice.
- **Google Play:** the release workflow can keep uploads on internal testing until Google has
  approved the app, and `docs/google-play.md` has the setup and the answers for its forms. There is
  no listing yet.

## 0.4.0 - 2026-12-26

- **A first screen that says what to do next:** one card for OpenVitals, then Offline maps, Shared
  data and Satellite data, each with how it stands: a download under way, a map OpenVitals does not
  have yet, when the last satellite file was made, or what went wrong.
- **Shared data has its own screen:** the 11 data groups are in one list, each allowed on its own.
  Tap an allowed group to see its latest values, in words instead of raw rows. "Ask for all groups"
  and "Read everything" are gone: no online service uses the groups yet, so none needs allowing.
- **Satellite data has its own screen:** the same two switches with shorter texts. Who sees your IP
  address stays in view, and what was checked opens with a tap. The first screen still says when
  the last file was made, and why the predicted orbits failed.
- **Maps:** a region opens in a sheet over the list, and has one card from its download until
  OpenVitals has it. Back goes up a folder instead of leaving the maps, a long list can be searched,
  and Delete asks first.
- **VertMatch**, still off until VertMatch approves OpenBridge: the connection comes first, then the
  training summary, then the workouts in short rows with one button each. What is sent can be read
  before connecting, and how a send ended is said at the bottom of the screen.
- **Four more languages:** Arabic, Brazilian Portuguese, Hebrew and Korean, so OpenBridge has every
  language OpenVitals has.
- **TalkBack** says the name of each screen as it opens, and can move from title to title.
- **Fixes:** on a phone in Arabic, OpenBridge could not find BKG's daily file, which it uses when the
  latest satellite data cannot be downloaded: it wrote the day in Arabic digits. The APK and the
  bundle no longer carry the list of dependencies that the Android build tools encrypt for Google,
  which F-Droid refuses.

## 0.3.0 - 2026-12-25

- **Satellite data for OpenWatch:** with "Satellite data for watches" on, when a Huawei watch asks
  OpenWatch for satellite data, OpenBridge downloads the latest public broadcast ephemerides (at
  most once every 15 minutes) and turns them into the file the watch takes, so its GPS finds a
  position sooner. Only OpenWatch can read it. Off by default. Each satellite is checked against
  the orbit and clock it broadcast before: one out of place is left out, and with several out of
  place, or a file that does not match its download, the watch gets no file.
- **Predicted orbits from Huawei:** a second switch under it. A Huawei watch also asks for the
  satellites' predicted orbits for the coming days, and without them its satellite data Update can
  end in "timed out". With it on, OpenBridge downloads the file Huawei Health makes them from, from
  Huawei's servers and without an account, at most once a day, and converts it as Huawei Health
  does. Each set is checked against the current broadcast orbits: a satellite out of place is left
  out, and with several out of place the set is refused. Off by default.
- **Dark mode and the family's colours:** OpenBridge is light or dark as the phone is, in the
  colours of OpenVitals and OpenWatch, and the clock and battery can be read in dark mode. Each
  screen has a top bar with its title and a back arrow, and a switch can be turned by tapping
  anywhere on its row.
- **Languages:** OpenBridge now speaks 16 more languages: Chinese (simplified), Czech, Dutch,
  Estonian, Finnish, French, Galician, German, Greek, Italian, Japanese, Polish, Portuguese,
  Russian, Spanish and Ukrainian. It follows the phone's language, and from Android 13 the phone's
  settings can give it its own. The data groups are now named as in OpenVitals.
- **Fixes:** after "Open OpenVitals sharing settings", OpenBridge's icon opened OpenVitals instead
  of OpenBridge. The sharing settings now open in OpenVitals' own window, and Back returns to
  OpenBridge.

## 0.2.0 - 2026-12-18

- **Maps for OpenVitals:** pick a region, and OpenBridge downloads its Mapsforge map and the
  elevation tiles it covers and hands them to OpenVitals, which has no internet access. Needs
  OpenVitals 2.22.3 or later. A region OpenVitals already has is offered again only when the mirror
  has a newer map, and an elevation tile it has is never downloaded twice. A large map says about
  how long it takes, and a country split into regions offers them, for someone who needs only part
  of it.

## 0.1.0 - 2026-12-17

- **Reading OpenVitals:** the first screen asks for each data group and shows what OpenVitals
  shares.

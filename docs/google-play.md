# Google Play

How OpenBridge gets onto Google Play: what to do once, in which order, and what to answer in each
form of Play Console. How uploads run afterwards is in [Releasing](releasing.md#google-play).

The forms describe a release without VertMatch. When VertMatch is turned on, the answers marked
with **VertMatch** change first.

## In this order

1. **Create the app** in Play Console: name `OpenBridge`, default language English (United States),
   app, free.
2. **Choose the signing key**, before any release reaches open testing or production; after that it
   cannot be changed. See below.
3. **Fill in the store listing and the forms** below.
4. **Upload the first bundle by hand** to internal testing: `OpenBridge-vX.Y.Z.aab` from the GitHub
   release. Play's API cannot make an app's first release.
5. **Give the service account** that uploads OpenVitals and OpenWatch the right to release this app
   (Users and permissions), and check that OpenBridge's workflow can read the
   `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON_BASE64` secret.
6. **Set two repository variables**: `OPENBRIDGE_PLAY_ENABLED=true` and
   `OPENBRIDGE_PLAY_INTERNAL_ONLY=true`. Nightlies and versions then go to internal testing.
7. **Send the app to review** from Play Console, by hand, with a production or open testing release.
8. **Once Google has approved it**, delete `OPENBRIDGE_PLAY_INTERNAL_ONLY`. A version waiting on
   internal testing goes to production with a manual run of the release workflow from its tag, with
   target `production`.

## The signing key

Give Google OpenBridge's own release key, in place of the one Google generates. The app then has one
signature everywhere, and people can move between Google Play, GitHub and F-Droid without
uninstalling. With a key of Google's, Android refuses to install one over the other.

- **Where:** the app signing page of the new app, **Change key**, then the option that exports and
  uploads a key from a Java keystore. It gives a tool, PEPK, that encrypts the key for Google.
- **The key:** `openbridge-release.p12`, alias `openbridge`. It meets Google's rules: RSA, 2048 bits
  or more, valid past October 2033. Should PEPK refuse a PKCS12 file, `keytool -importkeystore`
  copies it into a `.jks`.
- **Check:** the SHA-256 of the app signing certificate in Play Console must be
  `00:F9:86:83:4F:2F:DF:05:0A:90:B5:DB:51:8A:B5:0D:46:5A:39:BF:D9:08:99:FD:B3:5E:08:3F:6A:D2:23:40`.
- **The price:** Google holds a copy of the key and can sign with it. Google also advises a separate
  upload key. The release workflow signs with the release key, so that key is the upload key too.

## Store listing

The texts and pictures are in `fastlane/metadata/android/`, and every production release uploads them
again. For the first listing, copy the English ones by hand.

| Field | Answer |
| --- | --- |
| Category | Tools |
| Email | hello@hale.ngo |
| Website | https://hale.ngo/en/openbridge/ |
| Privacy policy | https://hale.ngo/docs/openbridge/privacy/ |

## App content

| Form | Answer |
| --- | --- |
| Ads | No ads |
| Advertising ID | Not used |
| App access | Everything is available without an account. See the note for the reviewer below. |
| Target audience | 18 and over |
| Content rating | Utility, productivity, communication or other. No to every question. |
| News, government, financial features | None |
| Data safety | See below |
| Health apps | See below |
| Foreground service permissions | See below |

**Note for the reviewer:**

> OpenBridge works together with two other apps by the same publisher. "Offline maps" can be tried on its own: open it, pick Europe, then Andorra, and tap Download. "Shared data" needs OpenVitals (tech.mmarca.openvitals) from Google Play: install it before OpenBridge, finish its first screens, and turn on Settings, Share with other apps. "Satellite data" is used by OpenWatch (tech.mmarca.openwatch) with a Huawei watch, and does nothing without one. No account is needed anywhere.

### Data safety

- **Does the app collect or share any of the required user data types?** No.

Google calls data collected when it leaves the phone. OpenBridge shows health data on the phone only.
Its downloads carry no user data: the servers see an IP address and the name of a file, and
OpenBridge works out no location from it. The privacy policy names each server.

**VertMatch** changes this to yes: health info, fitness info and precise location (workout routes),
shared when the user taps Send.

### Health apps

Tick what the app shows: **Activity and fitness**, **Nutrition and weight management**, **Period
tracking** and **Sleep management**. No medical category, and it is not a medical device. "No health
features" is not an option for an app that reads health data. If the form asks why:

> OpenBridge shows the latest values of the health data that the user allows it to read from OpenVitals, an app by the same publisher on the same phone, so that the user can see what is shared. Each kind of data has its own Android permission, asked for when the user taps Allow. The data is read when the user opens a kind of data, stays on that screen, is not stored and is not sent anywhere. OpenBridge does not use Health Connect.

### Foreground service permissions

One type: **Data sync** (`FOREGROUND_SERVICE_DATA_SYNC`), use case **Network transfer: upload or
download**.

What it is for:

> The user picks a region and taps Download. OpenBridge then downloads that region's map and elevation files, from a few megabytes to a few gigabytes, so that OpenVitals can show maps offline. A notification shows the progress and has a Cancel button. The service starts only with that tap and ends with the download.

What happens if it is deferred or interrupted:

> The user is waiting for the map. If the start is deferred, nothing seems to happen after the tap. If the download is interrupted, the map cannot be used until it has been downloaded in full.

The form wants a link to a video of it: the tap on Download, the progress, the notification, and the
way back to the app. An unlisted YouTube video will do.

Google suggests user-initiated data transfer jobs for this. They need Android 14, and OpenBridge runs
on Android 8 and later. If Google insists, that is the change to make.

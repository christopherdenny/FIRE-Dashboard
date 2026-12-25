# Lidarr Mobile

A native Android client for a self-hosted [Lidarr](https://lidarr.audio) server.

- **Library:** every artist as a cover grid with a progress bar. Filter by name, monitored or missing tracks; sort by name, date added, size or most missing.
- **Artist and album pages:** turn monitoring on or off, change the quality profile, refresh, search, or remove the artist. Albums list every track with its quality or "Missing".
- **Choose a release:** searches all your indexers and lets you pick what to download, with Lidarr's reasons for the ones it would skip.
- **Add:** search for an artist or an album. Adding one album by a new artist monitors only that album.
- **Calendar:** monitored albums due in the next 90 days, and those from the last two weeks.
- **Wanted:** missing albums, searchable one at a time or all at once.
- **Activity:** the download queue (updates every 5 seconds while open) with import problems spelled out, and the history.
- **Settings:** the server's version, health warnings and disk space.

Android 8.0+ (minSdk 26). Kotlin, Jetpack Compose, Material 3, OkHttp, Coil, kotlinx.serialization. It uses Lidarr's v1 API.

## Security notes

- **The API key is a full-control credential.** Lidarr has no read-only or per-device key. If a phone is lost, reset the key in Lidarr under **Settings → General → Security**, then update everything else that uses it.
- The address, API key and Cloudflare secret are encrypted with AES-256-GCM under a non-exportable Android Keystore key, and kept out of backups and phone-to-phone transfer.
- **Plain `http://` is refused unless the address is private:** 10.x, 172.16–31.x, 192.168.x, 100.64–127.x (Tailscale) or a `*.ts.net` name. Anything else must be `https://`.
- API calls never follow redirects, and the credentials are sent only to the server you entered. Search-result artwork loads from public image hosts, without them.

## 1. Create the signing key (one time)

Without it, each build is signed with a throwaway key, so a new build won't install over the old one. In PowerShell, in a folder **outside** the repo:

```powershell
keytool -genkeypair -v -keystore lidarr-release.jks -alias lidarr -keyalg RSA -keysize 4096 -validity 10000
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\lidarr-release.jks")) | Set-Clipboard
```

In the GitHub repo, go to **Settings → Secrets and variables → Actions** and add:

| Secret | Value |
|---|---|
| `LM_KEYSTORE_B64` | the text now on your clipboard |
| `LM_KEYSTORE_PASSWORD` | the keystore password |
| `LM_KEY_ALIAS` | `lidarr` |
| `LM_KEY_PASSWORD` | the key password (the same one, unless you set another) |

Keep the `.jks` file and its password somewhere safe. If the key is lost, later builds can't upgrade the installed app.

## 2. Build

Every push builds the app. Open the run under **Actions → Build APK** and download **lidarr-mobile-apk** from **Artifacts**.

To build locally: `./gradlew testDebugUnitTest assembleRelease`. The tests run the app against a pretend Lidarr and save a picture of each screen to `app/build/screenshots`.

## 3. Connect

1. Copy `app-release.apk` to the phone and open it. Allow "Install unknown apps" when Android asks.
2. Enter the Lidarr address. Include the URL base if you use one, such as `https://media.example.com/lidarr`.
3. Enter the API key from **Settings → General → Security** in Lidarr, then tap **Test and save**. Nothing is saved unless Lidarr answers.

Away from home, use Tailscale (`http://100.x.y.z:8686`), or a Cloudflare tunnel with Access in front of it. For Access, create a service token, add a **Service Auth** policy for it, and enter its ID and secret in the app. Cloudflare cuts requests off after about 100 seconds, so **Choose a release** can fail there if your indexers are slow.

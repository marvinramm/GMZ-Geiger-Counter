# Creating a release

GitHub Actions builds the releases. Firmware and app have their own versions, tags and workflows:

| | Firmware | App |
|---|---|---|
| Workflow | `release-firmware.yml` (*Release firmware*) | `release-app.yml` (*Release app*) |
| Version | `GEIGEROS_VERSION` in `firmware/GeigerOS/src/core/Version.h` | `versionName` in `app/mobile/build.gradle.kts` |
| Tag | `v2.0.0` | `app-v1.0.0` |
| Section in `CHANGELOG.md` | `## [2.0.0] - 2026-12-24` | `## [app 1.0.0] - 2026-12-24` |
| Files | `GeigerOS-2.0.0-GMZ-06.gmz`, `GeigerOS-2.0.0-GMZ-06_full.bin`, `GMZ-06-FactoryTest-2.0.0_full.bin`, `firmware.json`, `SHA256SUMS.txt` | `GMZ-Connect-1.0.0.apk`, `SHA256SUMS.txt` |
| Marked as latest release | yes | **no**, so `/releases/latest` always shows the firmware |

The app finds its updates and those of the firmware by these tags and file names. Don't change them.

## Steps

1. Raise the version.
   - Firmware: `GEIGEROS_VERSION`.
   - App: `versionName`, and also `versionCode`. It must be **higher** than in the previous release, otherwise Android rejects the update.
2. In `CHANGELOG.md`, replace `Unreleased` with the date in the section of this version, or add the section. It becomes the release notes. Write every entry on one line, because GitHub shows line breaks in release notes.
3. Commit and push to `main`.
4. Start the release, either way works:
   - **On GitHub:** *Actions → Release firmware* (or *Release app*) *→ Run workflow* on `main`. The tag is created automatically.
   - **With a tag:**
     ```bash
     git tag v2.0.0 && git push origin v2.0.0            # firmware
     git tag app-v1.0.0 && git push origin app-v1.0.0    # app
     ```

The workflow checks first that the version has the form `1.2.3` and matches the tag, that this release doesn't exist yet, and that the section in `CHANGELOG.md` exists and has a date. If something is wrong, it stops before anything is built or published.

If a release is incomplete because an upload has failed, delete the release and its tag on GitHub and start the workflow again.

If app and firmware change the protocol in a way that isn't compatible, raise `GMZ_PROTOCOL` in `Version.h` and the version in the app, and describe it in [PROTOCOL.md](PROTOCOL.md). Release the app first, then the firmware.

## Firmware

`firmware/tools/build_release.sh` builds GeigerOS and the factory test and makes all files. The versions of the ESP32 core and the libraries are defined there. With arduino-cli and Python 3 it also runs on your own computer (on Windows in Git Bash, with `PYTHON=python`):

```bash
bash firmware/tools/build_release.sh --setup    # once: downloads the ESP32 core and the libraries
bash firmware/tools/build_release.sh            # result in firmware/release/
```

Before a release, install the `.gmz` on a real device once with the app, the web interface and the SD card, and the `_full.bin` once by USB. The build in GitHub Actions can't test this.

## App: signing

Android only installs an update if it is signed with the **same key** as the installed version.

| Build | Key |
|---|---|
| Official releases (workflow *Release app* in this repository) | private key from the repository secrets. The workflow **fails** if a secret is missing or if the APK is signed with another key, so no release is ever signed with the public key |
| Local builds on the maintainer's computer | the same private key, read from `%USERPROFILE%\.gmz\signing.properties` (never committed) |
| Everyone else (forks, CI builds, development) | the public development key `app/signing/gmz-shared.keystore` (password `android`) |

The development key is public on purpose, like Android's debug key: builds signed with it can't replace the official app.

### Creating the private key (once)

This needs [GitHub CLI](https://cli.github.com) (logged in with `gh auth login`) and `keytool` from Java 17 or Android Studio. In the folder of the repository:

```powershell
powershell -ExecutionPolicy Bypass -File tools\create-signing-key.ps1
```

The script

1. creates the key with a random password in `%USERPROFILE%\.gmz`. Only your user account can read this folder,
2. writes `signing.properties` there for local builds,
3. sets the four repository secrets.

The password is not shown. It is only in `signing.properties` and in the secrets. An existing key is never overwritten. If only the secrets have to be set again, start the script with `-SecretsOnly`.

> [!CAUTION]
> Back up the whole folder `.gmz` right away, e.g. in a password manager or on a USB stick. **Without it, no further updates of the installed app are possible.** GitHub never shows secrets again, so the key can't be restored from there.

| Secret | Value |
|---|---|
| `GMZ_KEYSTORE_BASE64` | the file `gmz-release.keystore`, Base64 |
| `GMZ_KEYSTORE_PASSWORD` | password of the keystore |
| `GMZ_KEY_ALIAS` | `gmz` |
| `GMZ_KEY_PASSWORD` | password of the key |

They are under *GitHub → Settings → Secrets and variables → Actions*.

### Local signing

`%USERPROFILE%\.gmz\signing.properties`:

```properties
storeFile=gmz-release.keystore
storePassword=…
keyAlias=gmz
keyPassword=…
```

`storeFile` is relative to that folder. The environment variables `GMZ_KEYSTORE_FILE`, `GMZ_KEYSTORE_PASSWORD`, `GMZ_KEY_ALIAS` and `GMZ_KEY_PASSWORD` take precedence. The workflow uses them.

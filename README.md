# KnoxVault

Privacy-focused Android App Lock built in Kotlin and Jetpack Compose with a Samsung One UI–inspired interface. KnoxVault locks existing installed apps in place—without cloning apps or creating duplicate Work Profile launcher icons.

## Key Features

- **In-Place App Locking**: Protects any user-installed app via a sticky foreground `UsageStatsManager` guardian service (`AppLockMonitorService`) with Room-persisted preferences.
- **Instant Fingerprint + Keystore PIN Gate**: Hardware-backed AES-256-GCM encryption (`AndroidKeyStore` with StrongBox / TEE support) combined with salted PBKDF2-HMAC-SHA256 (120,000 iterations) PIN verification and lockout throttling.
- **Hide Locked Notifications**: Optional `NotificationListenerService` intercepts notifications from locked apps, cancels sensitive previews, and posts privacy-masked notifications that require unlocking before opening the target app.
- **Immediate Re-Locking**: Automatically revokes temporary session unlocks when leaving a protected app or turning off the screen.
- **Optional Device Owner & Samsung Knox Upgrade**: Works out of the box with standard Android permissions and upgrades seamlessly when optional Device Owner / Knox KPE authorization is configured.
- **Samsung One UI Light & Dark Themes**: Native adaptive palette supporting system Light and OLED Dark themes.

## Security & Privacy Architecture

- **100% On-Device Storage**: No analytics, no telemetry SDKs, no remote servers, and no network calls for user data.
- **Zero Cloud Backup Exposure**: `android:allowBackup="false"`, `backup_rules.xml`, and `data_extraction_rules.xml` explicitly exclude `sharedpref`, `database`, `file`, and `root` domains from cloud backups and device transfers.
- **Screen Privacy**: `WindowManager.LayoutParams.FLAG_SECURE` prevents screenshots and recent-apps thumbnail leaks on both `MainActivity` and `AppLockGateActivity`.
- **No Plaintext Credentials**: Plaintext PINs are never persisted or logged; char buffers are cleared immediately after verification.

## APK Distribution Policy

- **Source-Only Repository**: This public GitHub repository tracks source code, resources, Gradle build configuration, tests, and documentation only. APKs, AABs, DEX files, signing keystores, and build outputs are strictly excluded via `.gitignore`.
- **Official Binaries via GitHub Releases**: Compiled **signed release APKs** (never debug APKs) are published exclusively through official **GitHub Releases** alongside their **SHA-256 checksums**.
- **Verify Before Installing**: Always verify the SHA-256 checksum of any downloaded APK against the checksum listed in the corresponding GitHub Release notes:
  ```bash
  sha256sum KnoxVault-vX.Y.Z-release.apk
  ```

## Local Build & Testing

### Prerequisites
- Android Studio (Koala / Ladybug or newer) or JDK 17 + Android SDK 36
- Gradle installed locally (`gradle` or Android Studio Gradle Sync)

### Setup
1. Copy `local.properties.example` to `local.properties` and set `sdk.dir` to your local Android SDK directory.
2. Copy `secrets.properties.example` to `secrets.properties` only if signing a local release build.
3. Run unit & Robolectric tests:
   ```bash
   gradle :app:testDebugUnitTest
   ```
4. Build debug APK locally:
   ```bash
   gradle :app:assembleDebug
   ```

## Developer

- **Parth Shah** — Independent Student Developer
- GitHub: [@ShahParth29](https://github.com/ShahParth29)
- Instagram: [@ps._.2909](https://www.instagram.com/ps._.2909)
- License: [MIT](LICENSE)

# Security Policy

## Supported Versions

Security updates and bug fixes are provided for the latest release branch of KnoxVault.

| Version | Supported          |
| ------- | ------------------ |
| 1.x     | :white_check_mark: |

## Reporting a Vulnerability

If you discover a security vulnerability in KnoxVault (for example: PIN bypass, Keystore handling flaw, Intent/Activity hijack, notification content leak, or permission escalation):

1. **Do not open a public GitHub issue** with exploit details before a fix is available.
2. Report privately via GitHub Security Advisories (**Security -> Advisories -> Report a vulnerability**) on this repository or reach out to the maintainer (**Parth Shah**, [@ShahParth29](https://github.com/ShahParth29)).
3. Include affected component paths, reproduction steps, Android version/device model, and any suggested remediation.

## Security Guarantees & Design Boundaries

- **Key Storage**: Vault secrets and encrypted preferences are wrapped with `AndroidKeyStore` AES-256-GCM; PINs use PBKDF2-HMAC-SHA256 (120,000 iterations, 256-bit random salt) with constant-time `MessageDigest.isEqual`.
- **Component Export Minimalism**: `AppLockGateActivity` and `AppLockMonitorService` have `android:exported="false"`. Only `MainActivity` (launcher), `AppLockNotificationListenerService` (guarded by `BIND_NOTIFICATION_LISTENER_SERVICE`), and `KnoxVaultDeviceAdminReceiver` (guarded by `BIND_DEVICE_ADMIN`) are system-exported.
- **No Cleartext Traffic**: `android:usesCleartextTraffic="false"` is enforced in `AndroidManifest.xml`.
- **Immutable PendingIntents**: All notification intents use `PendingIntent.FLAG_IMMUTABLE`.
- **No Committed Secrets or Keystores**: Signing keys, `.env`, `local.properties`, `secrets.properties`, and APKs are excluded from version control.

## Verifying Official Releases

Signed release APKs are distributed exclusively via **GitHub Releases** accompanied by `.sha256` verification digests. Never install unsigned or debug builds from third-party mirrors.

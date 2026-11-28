# Contributing to KnoxVault

Thank you for helping improve KnoxVault!

## Contribution Guidelines

1. **No Secrets or Binaries**: Never commit APKs, AABs, DEX/JAR/SO build outputs, keystores (`*.jks`, `*.keystore`), `local.properties`, `secrets.properties`, `.env`, or API keys.
2. **Code Style**: Follow standard Kotlin conventions, Material 3 / Jetpack Compose theming (`MaterialTheme.colorScheme`), and MVVM separation.
3. **Security Hygiene**:
   - Do not log PINs, keys, cryptographic payloads, or sensitive user notification content.
   - Mark internal Android components `android:exported="false"` unless strictly required by an OS system contract.
   - Always use `PendingIntent.FLAG_IMMUTABLE` unless explicit mutability is required by an Android system API.
4. **Testing**: Verify all changes compile and pass tests locally before submitting a pull request:
   ```bash
   gradle :app:testDebugUnitTest
   gradle :app:assembleDebug
   ```

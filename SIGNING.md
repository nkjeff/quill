# Release signing setup

The repository intentionally contains no keystore or signing passwords.

Create one long-lived Android release keystore once, keep an offline backup, and add these four repository Actions secrets under Settings → Secrets and variables → Actions:

- SIGNING_KEYSTORE_BASE64: Base64 of the complete JKS/PKCS12 file
- SIGNING_KEYSTORE_PASSWORD
- SIGNING_KEY_ALIAS
- SIGNING_KEY_PASSWORD

Never rotate or regenerate this keystore for updates. If it is lost, existing installed APKs cannot be updated with the same signing identity.

The workflow fails closed if any secret is missing. It verifies every APK's signing certificate SHA-256 against the keystore certificate before uploading artifacts.

The app currently has Java-only code and no native libraries. Such an APK has no ABI-specific native payload; abiFilters cannot truthfully make it "ARM64-only".
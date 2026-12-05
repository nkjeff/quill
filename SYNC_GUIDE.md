# Quill Bluetooth Sync Guide

## Pairing and synchronization

1. Install the same Quill release version on both Android devices. The package variants can communicate with one another, but each variant has its own local notes database and device identity.
2. In Android Settings > Bluetooth, pair the two devices first.
3. Keep Quill open on both devices.
4. On the receiving device, choose **Bluetooth Sync > Wait for another device**. Start waiting and keep the displayed eight-digit code private.
5. On the sending device, choose **Bluetooth Sync > Connect to a paired device**, select the receiving device, and enter the eight-digit code.
6. Both devices exchange their note snapshots. The record with the newer update timestamp wins for each shared note ID. Deletions are synchronized as tombstones.

The eight-digit code is generated for each connection and is not reused. Do not share it with anyone else.

## Security design

- Bluetooth Classic RFCOMM transport; devices must already be paired in Android settings.
- TLS 1.2 with mutual device-certificate authentication.
- Each app installation creates a device identity key in Android Keystore.
- After the first successful code-authenticated connection, the peer's EC public-key SHA-256 fingerprint is pinned locally for that Bluetooth address. A changed key is rejected.
- The one-time code is authenticated with PBKDF2-HMAC-SHA256 and HMAC over fresh nonces and both public-key fingerprints. The code is not sent over the connection.
- TLS provides encryption and transport integrity for note data.

## Data and current limits

- Notes are stored locally in SQLite. There is no cloud account or server.
- Synchronization is user-initiated; it does not run in the background.
- Only already-paired Bluetooth devices are listed; the app does not scan for nearby devices.
- Conflicts use last-updated-timestamp-wins. There is no manual conflict-resolution screen.
- Each app variant has its own database, Android Keystore identity and peer-pin store.
- Reinstalling after uninstalling clears that app's private database, identity key and stored peer pins. Updating the app in place with the same signing certificate preserves them.

## Verification status

The four signed release variants compile and pass the GitHub Actions package-name, version and signing-certificate checks. The current build is version 1.0.23. A real two-device Bluetooth/TLS session has not yet been exercised on physical Android devices; that final compatibility check must be performed on the two target phones.

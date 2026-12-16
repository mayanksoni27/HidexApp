# Hidex Privacy Policy

**Effective date:** December 16, 2026
**App:** Hidex (Android)
**Developer:** [Mayank Soni] (GitHub: [mayanksoni27](https://github.com/mayanksoni27))
**Contact:** hello.mayanksoni@gmail.com

## In short

Hidex is an encrypted vault that works on your phone. It has **no accounts, no ads and no analytics**, and the developer runs **no server** that receives your data. Your photos, videos, documents, notes, contacts and links are stored and encrypted on your device. They are never sent to the developer.

The only times Hidex uses the internet are:

1. When you tap **Check for updates** (one request to GitHub).
2. If you choose to turn on the optional **Google Drive backup**, which sends an encrypted backup file to *your own* Google Drive (see below).

## What Hidex stores, and where

Everything below stays **on your device**, inside the app's private storage:

- Photos, videos and documents you hide, and their thumbnails
- Notes, private contacts and links you save
- Your PIN (stored as a salted hash) and app settings
- Intruder selfies, if you turn that feature on (taken silently with the front camera after wrong PIN attempts)

Files are encrypted with AES-256-GCM. Names, notes, contacts and links are encrypted with a key that is held in the Android Keystore and cannot be exported. The developer cannot see, open or recover any of this.

If you lose your phone, or uninstall Hidex without a backup, this data cannot be recovered.

## Permissions and why they are used

Hidex asks only for permissions that a feature needs. Nothing is collected through them for the developer.

| Permission | Used for |
|---|---|
| Camera | The private camera, and the optional intruder selfie |
| Contacts (read / write) | Importing contacts from your phonebook into the vault, when you choose |
| Phone (call) | Calling a private contact from inside the app, when you tap call |
| Biometric | Fingerprint or face unlock |
| Storage (older Android versions) | Importing files, and exporting them back to your Downloads folder |
| Internet | Checking for updates, and the optional Google Drive backup |

## Internet use

### Checking for updates

When you tap **Check for updates**, Hidex sends one request to the public GitHub API (`api.github.com`) to read the latest release of this project. The request contains no personal data, vault data or device identifier. GitHub, as any website, can see your IP address. Hidex never checks for updates automatically in the background.

### Optional Google Drive backup

This section applies only to versions of Hidex that include Google Drive backup, and only if **you** sign in and turn it on.

- Hidex asks for one Google permission: the `drive.appdata` scope. It lets Hidex store files in a hidden, app-specific folder in your Google Drive. Hidex cannot see, read or change any of your other Drive files.
- Before anything leaves your phone, the backup is encrypted with a password that you choose (AES-256). Google, and anyone who gets the file, can only see an unreadable file.
- The backup goes directly from your phone to your Google Drive. It does not pass through any server of the developer.
- Hidex receives from Google only what it needs to sign you in and upload or download the backup file, such as your account email address shown on the settings screen. This information stays on your device and is not shared with the developer or anyone else.
- You can turn this off, sign out, delete the backups from within Hidex, or revoke Hidex's access at any time in your Google Account settings (myaccount.google.com/permissions).

Hidex's use and transfer of information received from Google APIs adheres to the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the Limited Use requirements. Google user data is used only to provide the backup and restore feature. It is not used for advertising, not sold, and not shared with third parties.

Your use of Google Drive is also covered by Google's own privacy policy.

## Backups you make yourself

You can create an encrypted backup file (`.pvbackup`) and save it anywhere through the system file picker. It is locked with the backup password you choose. **The password is not stored anywhere that the developer can reach. If you forget it, nobody, including the developer, can open the backup.**

Backups do not include the decoy vault, your PIN, or app settings.

## What Hidex does not do

- No accounts or sign-up (the Google Drive backup is optional and uses your own Google account)
- No advertising and no ad networks
- No analytics, tracking or crash-reporting services
- No selling or sharing of personal data, because the developer never receives any
- Screenshots and the recent-apps preview are blocked by default (you can change this in Settings)

## Files you export

When you export or "unhide" a file, Hidex saves a decrypted copy into your phone's **Downloads/Hidex** folder. That copy is no longer protected by Hidex. Other apps on your phone can see it until you delete it.

## Children

Hidex is a general utility app and is not directed at children under 13. The developer does not knowingly collect any information from children.

## Deleting your data

- **On the device:** uninstalling Hidex deletes the vault and everything inside it. Files you exported to Downloads stay until you delete them.
- **On Google Drive:** delete your Hidex backups from within the app, or remove them through your Google Account settings after revoking access.

Because the developer holds no copy of your data, there is nothing on any developer server to delete or export on your behalf.

## Security

Hidex uses well-established encryption (AES-256-GCM, PBKDF2, Android Keystore). No software can promise absolute security, and the strength of your protection also depends on a strong PIN and a strong, unique backup password.

## Changes to this policy

If this policy changes, the new version will be published at this same address with a new effective date. Material changes will also be described in the release notes of the update.

## Contact

Questions or requests about this policy: **[YOUR EMAIL]**

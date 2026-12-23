# Hidex Privacy Policy

**Effective date:** December 23, 2026 · **App:** Hidex for Android (package `com.privacyvault.app`)

**Developer:** Mayank Soni · **Contact:** hello.mayanksoni@gmail.com

This Privacy Policy explains how the Hidex Android app ("Hidex") handles your information. It is published by Mayank Soni, the developer of Hidex.

## 1. Summary

- Your vault is stored on your device. The developer runs no server that receives it.
- Hidex has no Hidex accounts, advertising or analytics.
- The internet is used for update checks and, if you enable it, Google Drive backup.
- The developer cannot open your vault or recover your backup password.

## 2. Information Hidex handles

| Information | Purpose | Where it is kept |
| --- | --- | --- |
| Photos, videos, documents and other files, with thumbnails | Hiding, viewing and editing | Encrypted in app storage |
| File names, notes, contacts and links, including UPI IDs you save | Organising your vault | Encrypted fields in the app database |
| File type, size, dates and favourite status | Sorting and filtering | App’s private database, without field encryption |
| PINs and security answer | Unlocking and recovery | Salted PBKDF2 hashes in encrypted preferences |
| Security question and settings | App functions | Encrypted preferences |
| Intruder photos (optional) | Recording wrong PIN attempts with the front camera, without a preview | Encrypted in app storage |

All of this stays on your device unless you back it up, export it or share it. An optional decoy vault, opened by a second PIN, is also stored on the device.

## 3. Permissions

| Permission | How it is used |
| --- | --- |
| Camera | Private camera and intruder photos |
| Contacts (read) | Importing contacts you select |
| Contacts (write) | Removing an imported contact from your phonebook, only if you confirm |
| Phone calls | Calling a saved contact when you choose to |
| Biometrics | Fingerprint or face unlock. Hidex never receives your biometric data |
| Storage (older Android versions) | Importing and exporting files |
| Internet | Update checks and Google Drive backup |

You can withdraw permissions in Android settings. Related features may then stop working.

## 4. Importing, viewing and exporting

- Original files are removed from your gallery or storage only if you choose this. Removal may not succeed for every file, so check the original location.
- To play a video, Hidex creates a temporary decrypted copy in its private cache. It is cleared when the vault locks or the app next starts.
- Exporting saves a decrypted copy to Downloads/Hidex. Other apps may be able to access it.
- Opening a link, email, SMS, call or UPI payment passes the relevant details to the app you use. Copied text goes to the device clipboard.

## 5. Internet services

### Update checks

When you check for updates, Hidex sends a request to GitHub’s public API. It includes no vault data. GitHub receives your IP address and standard request details, including the app name.

### Google Drive backup (optional)

- Hidex requests only the `drive.appdata` scope, a hidden folder for this app. It cannot read your other Drive files.
- Backups are encrypted on your device before they are uploaded directly to your Google Drive.
- Google Play services handles sign-in. Hidex receives an access token to upload, list, download and remove its backups.
- The 5 newest backups are kept. Older ones are removed after a new upload.

Hidex’s use and transfer of information received from Google APIs adheres to the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the Limited Use requirements.

## 6. Backups

- Backups include files, notes, contacts and links from your main vault.
- They exclude Bin items, the decoy vault, intruder photos, PINs and settings.
- They are encrypted with AES-256-GCM, using a key derived from your backup password. Without that password they cannot be opened.
- You can save them to a folder you choose, share them or upload them to Google Drive. A cloud-synced folder or receiving app follows its own privacy policy.
- Android’s automatic cloud backup and device transfer are excluded for Hidex app data.

## 7. Sharing and disclosure

The developer does not collect, sell or rent your vault data, or use it for advertising. Information leaves your device only through the actions and services described above. Google and GitHub handle information under their own privacy policies.

## 8. Retention and deletion

| Data | How long it is kept, and how to delete it |
| --- | --- |
| Files, notes and contacts in the Bin | 30 days, then removed when the vault is next unlocked. You can delete them sooner |
| Links | Removed as soon as you delete them |
| Intruder photos | Until you delete them |
| All on-device vault data | Until you delete it, clear app data or uninstall |
| Exported files and saved backups | Until you delete them |
| Google Drive backups | Delete Hidex’s hidden app data under Manage apps in Google Drive settings |

Turning off Drive backup or uninstalling Hidex does not delete Drive backups. You can revoke access in [Google Account permissions](https://myaccount.google.com/permissions).

## 9. Security

Vault files and protected text fields use AES-256-GCM, with keys managed through Android Keystore. Screenshots are blocked by default. No system is completely secure. Use a strong PIN and a unique backup password, and keep a backup.

## 10. Your choices and rights

You can view, change, export and delete your vault data in the app. You may also have rights under the data protection law where you live. Because the developer holds no copy of your vault, requests can only cover information you have sent to the developer, such as emails.

## 11. Children

Hidex is a general utility app and is not directed at children. The developer does not knowingly collect children’s personal data.

## 12. Changes to this policy

This policy is updated when the app’s data practices change, with a new effective date. Significant changes will also be noted in release notes.

## 13. Contact

For privacy questions, requests or complaints, email Mayank Soni at hello.mayanksoni@gmail.com. Emails are used to respond to you, and you can ask for them to be deleted.

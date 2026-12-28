# 🔐 Hidex
 
**A private, encrypted vault for Android.** Keep photos, videos, documents, contacts and notes behind a PIN, your fingerprint or face, or a working calculator, and browse with the built-in private browser. No ads, no Hidex accounts, no analytics.
 
[![Download](https://shieldcn.dev/badge/DOWNLOAD-LATEST%20APK-green.svg?logo=android)](https://github.com/mayanksoni27/HidexApp/releases/latest/download/app-release.apk)
[![Website](https://shieldcn.dev/badge/OPEN-WEBSITE-purple.svg?logo=false)](https://mayanksoni27.github.io/HidexApp/)
[![Privacy Policy](https://shieldcn.dev/badge/PRIVACY-POLICY-blue.svg?logo=false)](https://mayanksoni27.github.io/HidexApp/privacy.html)
 
## 📲 Installation
 
Requires Android 8.0 or later. Google Drive backup and the QR scanner need Google Play services.
 
1. Download `app-release.apk` from the [latest release](https://github.com/mayanksoni27/HidexApp/releases/latest).
2. Open it and allow **Install unknown apps** if Android asks.
3. Set your PIN and security question.
 
## 📸 Screenshots
 
| Lock screen | Dashboard | Settings | App icons |
|:--:|:--:|:--:|:--:|
| <img src="screenshots/lock.png" width="200" alt="Lock screen"> | <img src="screenshots/dashboard.png" width="200" alt="Dashboard"> | <img src="screenshots/setting.png" width="200" alt="Settings"> | <img src="screenshots/icon_picker.png" width="200" alt="App icon picker"> |
 
## ✨ Features
 
### Lock and disguise
- 4–6 digit PIN with security question recovery, plus fingerprint or face unlock
- Calculator disguise: a scientific calculator where your PIN followed by `=` opens the vault
- 8 app icon options, including a hidden icon opened by dialling `*#*#7777#*#*`
- Decoy vault with a second PIN
- Intruder selfie after 3 wrong PIN attempts
- Auto-lock, shake to lock and screenshot blocking
 
### Photos and videos
- Import from the gallery, with optional removal of originals, or capture with the private camera
- Grid and list views, search, filters, sorting, favourites and bulk actions
- Photo viewer and editor: crop, rotate, flip, adjustments and filters
- Video player with speed, zoom, loop and gesture controls
 
### Documents, contacts and notes
- Store any file type and export it back to Downloads
- Private contacts with call, SMS and email actions
- Encrypted notes with colours, pinning, checklists and search
 
### Private browser
- Tabs, bookmarks, history, home page shortcuts, find in page and desktop site mode
- Brave Search, Google or DuckDuckGo, with optional search suggestions, voice search and QR scanner
- HTTPS only, pop-ups blocked, camera, microphone and location blocked for websites
- Basic ad and tracker blocking, Safe Browsing, third-party cookie control and clearing of browsing data
- Themes, accent colours and wallpapers, including your own photo
- Download files and videos into encrypted storage, with a separate PIN or biometric lock for chosen items (YouTube downloads are not supported)
- Not available inside the decoy vault
 
### Bin
Deleted files, notes and contacts can be restored for 30 days.
 
## ☁ Backup and restore
 
A single password-encrypted backup holds your files, notes, contacts and links.
 
- Save it to a folder, share it as a file, or upload it to your own Google Drive
- Backups are verified before they are saved
- Restoring the same backup twice does not create duplicates
- Browser downloads and browser data, the decoy vault, Bin items, intruder photos, PINs and settings are **not** included
 
## 🛡 Security
 
| Data | Protection |
|---|---|
| Files, photos and videos | AES-256-GCM (AndroidX `EncryptedFile`) |
| Names, notes, contacts and links | AES-256-GCM with an Android Keystore key |
| PINs and security answer | Salted PBKDF2-HMAC-SHA256 in encrypted preferences |
| Browser downloads | Encrypted like other vault files; the download PIN is stored as a salted PBKDF2-HMAC-SHA256 hash |
| Backups | AES-256-GCM, key derived from your password with PBKDF2 (150,000 rounds) |
 
The internet is used for update checks (GitHub), optional Google Drive backup and the private browser (the websites you visit, your search engine and their icons). See the [Privacy Policy](https://mayanksoni27.github.io/HidexApp/privacy.html).
 
> ⚠️ Your vault lives on your device. If you lose the phone or uninstall the app without a backup, the data cannot be recovered. Some phones block the dialler code, so test it before hiding the icon.
 
## 🔄 Updating
 
Go to **Settings → App updates**, or download the newest release. Updates signed with the same key install over the existing app and keep your data. Back up before updating.
 
## 🛠 Building from source
 
**Android Studio:** open the project with JDK 17 and run, or use `./gradlew assembleDebug`.
 
**GitHub Actions:** a push to `main` runs the *Build APK* workflow. Publishing a release attaches the APK.
 
For signed releases, add these repository secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Keep the keystore safe, and raise `versionCode` and `versionName` for every release.
 
## 🧱 Tech stack
 
Kotlin, Jetpack Compose (Material 3), MVVM, Room, AndroidX Security Crypto, Biometric, Media3 and CameraX. Min SDK 26, target SDK 34.
 
## 📬 Contact
 
Report bugs through [GitHub Issues](https://github.com/mayanksoni27/HidexApp/issues) or email hello.mayanksoni@gmail.com.
 

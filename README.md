<p align="center"><img src="docs/assets/xqr-hero.svg" alt="XQR — Private messages. Shared securely." width="1200"></p>

<p align="center">
  <a href="https://github.com/hazem-hamsho/XQR/releases/latest"><strong>DOWNLOAD FOR ANDROID</strong></a>
  &nbsp; · &nbsp; <a href="#how-it-works">HOW IT WORKS</a>
  &nbsp; · &nbsp; <a href="#build">BUILD FROM SOURCE</a>
  &nbsp; · &nbsp; <a href="README.md">English</a> / <a href="README.ar.md">العربية</a>
</p>

<p align="center"><strong>ML-KEM-768</strong> &nbsp; / &nbsp; <strong>ANDROID 8+</strong> &nbsp; / &nbsp; <strong>OFFLINE FIRST</strong></p>

---

XQR turns text and links into encrypted QR codes that your organization can share and open offline. Choose an organization, set a password, and create a QR. Members scan it with XQR, enter the password, and read the message on their own device.

No server. No account registration. No cloud dependency for creating or opening messages.

## Post-quantum at the core

XQR uses **ML-KEM-768 / ML-KEM-1024**, a post-quantum key encapsulation mechanism standardized in [NIST FIPS 203](https://csrc.nist.gov/pubs/fips/203/final). Choose either parameter set in Settings. Each new message combines ML-KEM with **AES-256-GCM** authenticated encryption and **Argon2id** password derivation.

| Layer | Technology |
| :--- | :--- |
| Post-quantum key encapsulation | ML-KEM-768 |
| Authenticated message encryption | AES-256-GCM |
| Password key derivation | Argon2id |
| Processing | Local, on the Android device |

The result is a portable encrypted message that can travel as an image or a printed QR, with decryption performed inside XQR.

## Built for organizations

- **One institution, multiple members.** Join once using an invitation card and its password. Members can then open the same organization’s messages with each QR’s password.
- **Multiple organizations.** Keep memberships on one phone and choose the organization when creating a message. XQR identifies the matching membership when opening it.
- **Text and links together.** One field accepts a message, a URL, or both. Recognized links can be opened after decryption.
- **Scan or import.** Read a QR with the camera or select its image. The camera can offer lighting assistance in a dark environment.
- **Save, share and print.** Export QR images, prepare label sizes, or use Android printing and PDF workflows.
- **Optional app lock.** Protect access with supported phone biometrics or the phone’s screen-lock credential.
- **Copy and paste.** Copy messages and passwords. Copied values are marked as sensitive for Android’s clipboard preview.
- **Arabic and English.** The app follows the phone’s system language automatically.

## How it works

<img src="docs/assets/xqr-flow.svg" alt="Illustrated XQR workflow: create, share and open encrypted messages" width="1200">

1. **Set up your organization.** Create one, or scan an invitation card to join.
2. **Create a message.** Choose the organization, enter your content, and set a QR password.
3. **Share the QR.** Send the image or print it. Give authorized recipients its password separately.
4. **Open with XQR.** Members scan or import the QR, enter its password, and read it offline.

## Message validity

Set an optional duration in hours, days or months from Settings, or customize it for an individual message. XQR checks the protected expiry when opening a message and while displaying it, using the phone clock.

## Support, one shake away

Shake the phone while using XQR to open the report form. Write a description and share a ZIP containing **Report.txt** and **Diagnostics.txt** through Android’s share sheet.

Automatic diagnostics use a bounded local event log. They exclude QR contents, passwords, organization keys, clipboard values and screenshots. Nothing is sent automatically.

## Build

**JDK 17 · Android SDK 36 · Android SDK Build Tools 35.0.0**

Open the project in Android Studio, or use the included Gradle wrapper:

```bash
./gradlew :core:test :app:lintRelease :app:assembleRelease
```

On Windows:

```powershell
.\gradlew.bat :core:test :app:lintRelease :app:assembleRelease
```

Run the core tests independently of the Android SDK:

```bash
./gradlew -PcoreOnly :core:test
```

The Release build produces `app/build/outputs/apk/release/app-release-unsigned.apk`. Sign it with your own Android signing key for distribution, or download the signed APK from [Releases](https://github.com/hazem-hamsho/XQR/releases).

## Stack

Kotlin · Jetpack Compose · CameraX · AndroidX Biometric · Bouncy Castle · ZXing · Java 17

## License

[MIT](LICENSE) · Copyright © 2026 **Hazem Hamsho**.

Third-party libraries and bundled fonts retain their respective licenses. Font notices are included in the application assets.

---

<p align="center"><img src="docs/assets/xqr-logo.svg" alt="XQR" width="110"><br><sub>YOUR MESSAGE. YOUR PEOPLE. YOUR DEVICE.</sub></p>

# Bouncer

A self-hosted Android parental-control MDM. Bouncer installs as the **device owner** on a child's phone
(set up with a QR code during Android's first-run setup) and is controlled from one or more parent phones.

| App | Runs on | What it does |
| --- | --- | --- |
| **Bouncer** (`agent`) | The child's phone | Enforces the rules. Has a PIN-protected control panel, and lets the child ask for apps. |
| **Bouncer Manager** (`manager`) | Parent phones | Controls every phone you manage. Several parents/phones can manage the same device. |

Both apps show the same control panel (the `ui` module), so anything you can do on her phone you can do
from yours. Changes sync through your own free Firebase project in a second or two.

## What it controls

- **App allowlist.** Only allowed apps can open; everything else is paused by Android. Apps she installs
  from the Play Store are paused and sent to you as a request; approve or deny from either app. Play Store
  auto-updates of allowed apps keep working. Denied installs can be uninstalled automatically.
- **Asking for apps.** In the Play Store she can tap *Share → Ask a parent*, or paste a link in Bouncer.
- **Settings, by category.** Each setting area is its own switch (Wi‑Fi, mobile data, VPN, Private DNS,
  hotspot, Bluetooth, NFC, USB, location, accounts, brightness, volume, date/time, language, factory reset,
  safe mode, developer options, other users, Secure Folder/app clones, camera, screenshots, calls, SMS…).
  For example: allow Bluetooth pairing but lock network settings.
- **Apps inside apps.** Blocks floating windows/overlays; the Bouncer home screen mode stops apps opening other apps.
  Paused browsers can't be opened as in-app browser tabs either.
- **Notification shade.** Lock it entirely, or use the Bouncer home screen to keep notifications and hide
  quick settings.
- **Dynamic UI.** The phone reports which controls it supports (by Android version), and both apps
  only show those.
- **Remote actions:** lock, restart, sync, update Bouncer, stop managing.
- **Removed apps stay removed.** Built-in apps you remove are removed again if a system update brings them back.
- **Copy a setup.** Copy everything configured on one phone, except its name, to another phone you manage
  (*More → Copy setup to another phone*, in Bouncer Manager).

## Repository layout

```
core/      Policy model, control catalog, Firestore access (shared)
ui/        Material 3 Expressive control panel (shared)
agent/     Device-owner app for the child's phone
manager/   Parent app
firebase/  Firestore security rules + emulator tests
docs/      Setup guide
```

## Building

Requires JDK 21 and the Android SDK (compileSdk 37.2).

1. Put the Firebase config files in `agent/google-services.json` and `manager/google-services.json`
   (not committed).
2. Point `BOUNCER_KEYSTORE_PROPS` at a `keystore.properties` file (`storeFile`, `storePassword`, `keyAlias`,
   `keyPassword`), or put it in the repo root (ignored by git).
3. `./gradlew assembleRelease`

The enrollment QR code checks the agent's signing certificate (`bouncer.agentSignatureChecksum` in
`gradle.properties`). **Every agent release must be signed with the same key**, or enrolled phones can't
be updated.

See [docs/SETUP.md](docs/SETUP.md) for the full setup walkthrough.

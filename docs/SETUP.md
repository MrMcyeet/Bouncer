# Setting up Bouncer

## 1. Firebase (one time)

1. Open <https://console.firebase.google.com> and create a project (Analytics off).
2. **Build → Authentication → Get started.** Enable **Google** (parents sign in with it) and **Anonymous**
   (the child's phone signs in with it). Then add the signing certificate's SHA-1 and SHA-256 fingerprints to
   the manager app under Project settings, before downloading its `google-services.json`.
3. **Build → Firestore Database → Create database.** Pick a location near you, start in **production mode**.
4. **Firestore → Rules.** Replace everything with the contents of [`firebase/firestore.rules`](../firebase/firestore.rules)
   and click **Publish**.
5. **Project settings → Your apps → Add app → Android**, twice:
   - `io.github.mrmcyeet.bouncer.agent` → save its `google-services.json` as `agent/google-services.json`
   - `io.github.mrmcyeet.bouncer.manager` → save as `manager/google-services.json`
6. Build a release and commit `bouncer-agent.apk` and `bouncer-manager.apk` to the `dist` branch. The setup
   QR code downloads the agent from there (`bouncer.agentDownloadUrl` in `gradle.properties`).

The free Spark plan is plenty: Bouncer uses Firestore and Authentication only.

## 2. Your phone(s)

1. Download [bouncer-manager.apk](https://raw.githubusercontent.com/MrMcyeet/Bouncer/dist/bouncer-manager.apk) and install it (allow installs from your browser/files app when asked).
2. Open **Bouncer Manager**. Google's sign-in opens by itself; pick your account.
3. On a second parent phone, sign in with the same Google account, or use a different one and get invited
   (see step 4).

## 3. Her phone

> Setting up erases the phone. Back up anything she needs first.

1. In Bouncer Manager, tap **+ → Set up a new phone**. Optionally enter your Wi‑Fi. Tap **Make setup QR code**.
2. On her phone: **Settings → General management → Reset → Factory data reset**.
3. When it restarts on the **Welcome** screen, tap the same blank spot **6 times**. A QR scanner opens.
4. Scan the code on your phone. Accept the prompts; Bouncer downloads and installs itself.
5. Finish setup and **sign in to her Google account** (do this before locking "Add or remove accounts").

The phone appears in Bouncer Manager within a minute, already linked to your account.

## 4. More parents or phones

- From any manager: **More → Add another parent or phone**. A code and QR
  code appear for 30 minutes.
- On the other phone: Bouncer Manager → **+ → Link a managed phone** → scan or type the code.

## Day to day

- **Requests** show on the Overview tab with a badge. Approve or deny.
- **Apps** tab: every app on her phone with Block / Allow buttons. Pending apps sort to the top.
  Tap an app to **uninstall** it silently. **Install an app on this phone** takes a direct https link to an
  APK and installs it silently (Play Store apps can't be pushed this way; allow them and she installs them).
  Results show under More → Recent actions.
  **Blocked screens** on an app's page closes one part of an app, such as YouTube's settings page, while the rest
  keeps working. It needs Bouncer switched on under Settings → Accessibility on her phone.
- **Settings** tab: switch a category on to let her change it; everything off is locked.
- **Find phone** (Overview): shows when and where the phone last checked in, opens the spot in your maps
  app, and can make the phone ring at full volume, flash its flashlight and vibrate for 2 minutes. The phone
  records its location at each check-in (about every 15 minutes) when location is switched on.
- **Add a Wi‑Fi network** (More): saves a network on her phone without showing her the password.
- **Web filter** (top of Settings): **Forced DNS** locks the phone to a filtering DNS service (presets for
  AdGuard, Cloudflare for Families and CleanBrowsing, or any Private DNS host). **Always-on VPN** keeps a VPN
  or filter app such as AdGuard connected, optionally blocking all internet when it isn't. Both lock the
  matching settings automatically. Use one or the other unless you know the VPN app works with Private DNS.
- **More**: reset protection, parents, restart, update Bouncer, stop managing.

## Notifications without quick settings

Settings → System & security → **Quick settings & normal home screen**. Switch it off and Bouncer becomes her
home screen: notifications still work, quick settings are hidden, only allowed apps appear, and allowed apps
can't open apps you haven't allowed (Android's lock task mode). Keep the Notification shade switch on when
you use it. If an allowed app can't open something it needs (a sign-in page, a file picker), allow that app too
or switch the mode back on.

## Things to know

- **Reset protection** (More → If the phone is wiped) is on by default. After a wipe from the recovery menu the
  phone can only be set up by a parent who is linked to it and signed in to Bouncer Manager with Google. Switch
  it off before you hand the phone on to someone else.
- **Bouncer's Accessibility switch** on her phone powers blocked screens, blocked addresses inside a page and the
  browsing log. If it is switched off, the apps those rules cover are paused until it is back on.
- **In-app web views** (a browser built into another app) can't be blocked by any MDM. Paused browsers can't
  be opened from other apps, though.
- **Emergency calls** always work; the phone app, Settings and the home screen can never be paused.
- **Updating Bouncer** on her phone: commit a new build signed with the same key (and a higher `bouncer.versionCode`) to the `dist` branch, then use
  **More → Update Bouncer on her phone**.
- **Removing Bouncer** is only possible through **More → Stop managing this phone** (or a factory reset,
  which itself is blocked by default).

# Setting up Bouncer

## 1. Firebase (one time)

1. Open <https://console.firebase.google.com> and create a project (Analytics off).
2. **Build → Authentication → Get started.** Enable **Email/Password** and **Anonymous**.
   For the **Sign in with Google** button, also enable **Google**, and add the signing certificate's SHA-1 and
   SHA-256 fingerprints to the manager app under Project settings (do this before downloading its
   `google-services.json`).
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
2. Open **Bouncer Manager** and sign in with Google (or use email and password).
3. On a second parent phone, sign in with the same account, or create a separate account and get invited
   (see step 5).

## 3. Her phone

> Setting up erases the phone. Back up anything she needs first.

1. In Bouncer Manager, tap **+ → Set up a new phone**. Optionally enter your Wi‑Fi. Tap **Make setup QR code**.
2. On her phone: **Settings → General management → Reset → Factory data reset**.
3. When it restarts on the **Welcome** screen, tap the same blank spot **6 times**. A QR scanner opens.
4. Scan the code on your phone. Accept the prompts; Bouncer downloads and installs itself.
5. Finish setup and **sign in to her Google account** (do this before locking "Add or remove accounts").
6. Open **Bouncer → Parent controls** and choose a parent PIN (6+ digits). You can also set or change it
   from Bouncer Manager → the phone → **More**.

The phone appears in Bouncer Manager within a minute, already linked to your account.

## 4. Samsung Knox (optional, Samsung only)

> Samsung only gives Knox license keys to registered businesses. Bouncer works without one: the notification
> shade can still be locked (Settings → System & security → Notification shade), and the Bouncer home screen
> blocks quick settings and split screen. Skip this section if you don't have a business.

1. Sign in to the Knox Developer Portal with a Samsung account.
2. **License keys → Get a license key**, choose **Knox Platform for Enterprise**.
3. In Bouncer Manager → the phone → **More → Samsung Knox → License key**, paste it.

The phone activates the key itself. The **Settings → Samsung Knox** section then becomes available.

## 5. More parents or phones

- From any manager, or from her phone's control panel: **More → Add another parent or phone**. A code and QR
  code appear for 30 minutes.
- On the other phone: Bouncer Manager → **+ → Link a managed phone** → scan or type the code.

## Day to day

- **Requests** show on the Overview tab with a badge. Approve or deny.
- **Apps** tab: every app on her phone with Block / Allow buttons. Pending apps sort to the top.
- **Settings** tab: switch a category on to let her change it; everything off is locked.
- **More**: PIN, fingerprint, Knox, parents, restart, update Bouncer, stop managing.

## Notifications without quick settings

Settings → System & security → **Quick settings & normal home screen**. Switch it off and Bouncer becomes her
home screen: notifications still work, quick settings are hidden, only allowed apps appear, and allowed apps
can't open apps you haven't allowed (Android's lock task mode). Keep the notification shade switches on when
you use it. If an allowed app can't open something it needs (a sign-in page, a file picker), allow that app too
or switch the mode back on.

## Things to know

- **Fingerprint unlock** on her phone accepts any enrolled finger, including hers. Leave it off unless only
  your finger is enrolled.
- **In-app web views** (a browser built into another app) can't be blocked by any MDM. Paused browsers can't
  be opened from other apps, though.
- **Emergency calls** always work; the phone app, Settings and the home screen can never be paused.
- **Updating Bouncer** on her phone: commit a new build signed with the same key (and a higher `bouncer.versionCode`) to the `dist` branch, then use
  **More → Update Bouncer on her phone**.
- **Removing Bouncer** is only possible through **More → Stop managing this phone** (or a factory reset,
  which itself is blocked by default).

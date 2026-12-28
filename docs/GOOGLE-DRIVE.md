# Switching on "Sign in with Google" for your own build

People who install Capful do nothing of this: they only press "Sign in with Google". But Google has to know the app, and the
key it was signed with, before it lets anybody in. If you build Capful yourself, your key is another one, so do this once. It
is free and takes about ten minutes.

1. Open https://console.cloud.google.com, sign in, and make a **New project**.
2. In the search box type **Google Drive API**, open it, press **Enable**.
3. Menu, **Google Auth Platform**, **Get started**: a name, your e-mail twice, audience **External**.
4. **Clients**, **Create client**, type **Android**. The package name is `app.hishab`, or `app.hishab.test` for a debug build.
   `./gradlew signingReport` shows your SHA-1.
5. **Audience**: under "Test users", add the accounts that may sign in. This is enough for yourself, with a new sign-in every
   seven days.
6. To let everybody in for good: **Branding** wants a public home page, a public privacy page, and their domain under
   "Authorised domains". Until then "Publish app" stays grey. Leave the logo out, because with one Google reviews the app first.
   Then **Audience**, **Publish app**, **Confirm**.

Nothing has to be copied into the app. It can take from a few minutes to a few hours until Google knows it.

An app from the Play Store is signed by Google with another key. It needs one more client, with the SHA-1 that the Play Console
shows under "App signing".

The app asks for `drive.file` (only the files it made itself) and the e-mail address (to show which account it is). Both are in
Google's group that needs no review.

## When it doesn't work

- **"(8)", or "Google didn't accept this phone's account"**: the Google account on the phone itself has to be signed in again.
  Open the Play Store or Gmail, it asks for it.
- **"isn't switched on for this version yet"** (code 10): the package name or SHA-1 is wrong, or Google hasn't noticed yet.

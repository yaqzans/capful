<img src="docs/icon.svg" width="88" alt="Capful icon: three stacks of bottle caps">

# Capful

A calm money app for Android. You type or say what happened, like telling a friend, and it is written down.

> Yesterday I spent 12 on lunch and 30 on a shirt, then lent Sam 20.

That is three things, on the right day, in the right place, and Sam still owes you 20.

- Understands ordinary sentences: spending, income, loans, splitting a bill, moving money
- Works in any currency, and counts in bottle caps until you choose one
- Everything stays on your phone. No ads, no account with us, no server
- Optional backup to your own Google Drive, and a new phone carries on where the old one stopped

The understanding runs on the phone, with rules and word lists. No online AI is involved.

It is still being made, and there is no download yet. [Home page](https://yaqzans.github.io/capful/) ·
[Privacy](https://yaqzans.github.io/capful/privacy.html)

## Building it

You need JDK 21 and the Android SDK.

```
./gradlew :core:test                # the part that understands sentences, plain Kotlin
./gradlew :app:testDebugUnitTest    # the app, with pictures of every screen in app/build/screens
./gradlew :app:assembleDebug        # a version to install
```

"Sign in with Google" only works in a build whose signing key Google knows. For your own build, follow
[docs/GOOGLE-DRIVE.md](docs/GOOGLE-DRIVE.md) with your own project.

`core/` understands and calculates, `app/` is what you see. The package is still called `hishab`, its first name.

## Licence

[MIT](LICENSE). The word lists and the font come from others: [who made what](tools/CREDITS.md), with their licences in
[licenses](licenses).

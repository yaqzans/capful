<p align="center"><a href="https://yaqzans.github.io/capful/"><img src="docs/icon.svg" width="104" alt="Capful icon: three stacks of bottle caps"></a></p>

<h1 align="center">Capful</h1>

<p align="center">A money app for Android. Tell it what you spent, the way you would tell a friend.</p>

<p align="center"><a href="https://github.com/yaqzans/capful/releases/latest/download/Capful.apk"><b>Download for Android (11 MB)</b></a><br>
Android 8 or newer. Free, no ads, no account.<br>
<a href="https://yaqzans.github.io/capful/">See the website and try a sentence in your browser</a></p>

<p align="center">
<img src="docs/shots/home.webp" width="200" alt="The first page: a line of the month with a handle to drag">
<img src="docs/shots/money.webp" width="200" alt="Every place you keep money as a block, as big as what is in it">
<img src="docs/shots/wheel.webp" width="200" alt="A wheel with one month of spending">
<img src="docs/shots/entry.webp" width="200" alt="The number pad with sections above it">
</p>

<p align="center"><sub>The money in the pictures is made up, and counted in bottle caps. You pick your own currency.</sub></p>

## How it works

You type or say something like this:

> Yesterday lunch 12 and a shirt 30, lent Sam 20, and got paid 900 into the bank.

That becomes four things, on the right day and in the right place, and Sam owes you 20. It copes with hurried spelling too:

| You type | It writes down |
|---|---|
| `meds 12` | Medicine, 12, under Health |
| `3 tshrts 9 ea` | T-shirts, 27 |
| `dinner 80 split with Maya` | 40 for you, and Maya owes you 40 |
| `burger 9 that Sam will pay for` | Nothing spent. Sam owes you 9 |
| `sam pd me bk 20` | Sam paid back 20 |
| `move all pizza to eating out` | Every pizza you ever wrote down changes its section |

You can also ask: *who owes me, when did I last pay rent, am I spending more than last month?*

Don't feel like typing? The number pad does the same with a few taps, and the button always says what it is about to do.

## What else is in it

- **A line you can drag.** Back to any day to see what you had, ahead to see what will be left after the bills.
- **Places as blocks.** Cash, bank, savings, a wallet, gold in a drawer. Hold one and drop it on another to move money.
- **A wheel** of where the month went. It spins, it ticks, and it stops somewhere.
- **A plan in three questions.** Say how much to save each month, how much to spend at most, or both, and it says whether they fit. From the first day it tells you what today is good for: a cheap day makes the next ones roomier.
- **At this pace.** What will be left on the last day of the month if you go on like this, learned from your own days.
- **Limits, only if you want them.** The most for any section, also your own. One that is over can take from one with room.
- **Saving for something.** "Save 1200 for a laptop by June" works out how much a month. On payday it offers to put that aside.
- **Before you buy it.** "Can I afford shoes for 80?" looks at your bills and your plan.
- **Free trials.** "Netflix trial ends Friday", and it tells you the day before.
- **Money held for others.** A trip fund or a company's cash, apart from your own. It can move to another one or to your own account.
- **People.** Who owes whom, paid back bit by bit, with a reminder and a message ready to send.
- **Your own sections.** "Toner 12 under skincare" opens Skincare by itself, and serum and sunscreen follow. It knows what belongs in over a hundred kinds of sections, and a dictionary in the app helps with the rest.
- **Everything by typing.** "Open my budget", "gym is 30 a month", "cancel Netflix", "limit food to 300", "dark mode". And "undo".
- **A weekly report** on the day you like, and your week starts when you say it does.
- **Eight looks,** one for the day and one for the evening.
- **Backup** to your own Google Drive if you want it. A new phone carries on where the old one stopped.
- **From the notification.** Type into it, or touch the microphone: a small sheet listens, writes it down and goes away again.
- Monthly bills that write themselves down, bank messages turned into entries, a widget, a spreadsheet export.

## Install

1. [Download Capful.apk](https://github.com/yaqzans/capful/releases/latest/download/Capful.apk) on your phone and open it.
2. Android warns about apps from outside the Play Store. Allow it once.
3. Pick your currency, tick where you keep money, and say your first sentence.

## Privacy

There is no server and nothing to sign up for. What you write down stays on the phone. If you switch the backup on, a copy
goes to your own Google Drive, and the app can only see the files it made there. Speaking uses the speech service of your
phone, which may be online. [The whole story](https://yaqzans.github.io/capful/privacy.html)

Understanding sentences happens on the phone as well: rules, word lists and a small network of a few hundred kilobytes that
was trained for this and nothing else.

## Build from source

You need JDK 21 and the Android SDK.

```
./gradlew :core:test                # the part that understands sentences, plain Kotlin
./gradlew :app:testDebugUnitTest    # the app, with pictures of every screen in app/build/screens
./gradlew :app:assembleDebug        # a version to install
```

`core/` understands and calculates, `app/` is what you see. The package is still called `hishab`, its first name. "Sign in
with Google" only works in a build whose signing key Google knows, so for your own build follow
[docs/GOOGLE-DRIVE.md](docs/GOOGLE-DRIVE.md) with your own project.

## Licence

[MIT](LICENSE). The word lists and the font come from others: [who made what](tools/CREDITS.md), with their licences in
[licenses](licenses).

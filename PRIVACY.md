# Prosona privacy policy

Last updated: 23 December 2026

This policy covers **Prosona: EPUB & TTS Reader** for Android (`app.prosona`). It also covers versions up to 1.5.3, when
the app was called Dinle (`app.dinle`).

## In short

Prosona collects nothing and sends nothing. It does not ask Android for the `INTERNET` permission, so it cannot open a
network connection. There are no accounts, no ads, no analytics, no crash reports and no tracking code. Everything you
do in the app stays on your phone unless you send it somewhere yourself.

## What Prosona stores, and where

All of this is kept in the app's private storage on your phone, where other apps cannot read it:

- the books you add (EPUB and PDF), with their covers and extracted text
- your place in each book, shelves, bookmarks, quotes and notes
- reading and listening times, the daily goal and streaks
- pronunciation rules and the voices given to characters
- fonts and voice packs you add
- your settings

The developer has no copy and no way to see any of it. Prosona also switches off Android's own cloud backup for its data
(`allowBackup="false"`).

## Files

Prosona asks for no storage permission. It opens a book, font, voice pack or backup only when you pick it in
Android's file picker, and it writes a backup or an export only to the place you choose there.

## When something leaves the app

This happens only when you start it, or when Android shows what is playing:

- **Voice download page.** The button opens a GitHub page in your browser. The browser makes the connection, and GitHub's
  privacy policy applies to it.
- **Sharing quotes.** Prosona passes the text to the app you pick in Android's share sheet.
- **Backups and exports.** They are ordinary files, not encrypted. After you save one, whoever can open that place can
  read it, including a cloud service if you save it there.
- **Playback controls.** While a book plays, Android shows its title, author, chapter and cover in the notification, on the lock
  screen and on connected devices such as a Bluetooth car display.

## Permissions

Prosona declares four Android permissions. All of them are for playing audio.

| Permission | What it is for |
|---|---|
| `FOREGROUND_SERVICE` | Keeps reading aloud while you use another app or the screen is off |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Tells Android 14 and later that this service plays media |
| `WAKE_LOCK` | Keeps the processor awake while a voice is being prepared or played, and is released on pause |
| `POST_NOTIFICATIONS` | Shows the playback controls. Android 13 and later asks you first, and you can say no |

The installed app also lists `app.prosona.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. Google's AndroidX library adds it to
keep the app's internal messages private. It gives access to nothing.

`INTERNET` and `ACCESS_NETWORK_STATE` are not in the app. You can confirm this with the command in the
[README](README.md#installation--verification).

## Deleting your data

Remove a book, quote or voice pack inside the app, or uninstall Prosona to delete everything it stored. Backups and
exports you saved elsewhere stay until you delete them.

## Where you get the app

GitHub and Google Play handle the download and have their own privacy policies. If you install from Google Play, Google
may collect data about the installation and, depending on your phone's settings, share crash statistics with the
developer. That comes from Google Play and Android, not from code in Prosona.

## Children

Prosona collects no data from anyone, of any age.

## Changes

Changes to this policy are published in this file. Its
[history](https://github.com/order-afk/Prosona/commits/main/PRIVACY.md) shows every version.

## Contact

Ask a question or report a problem at
[github.com/order-afk/Prosona/issues](https://github.com/order-afk/Prosona/issues). Issues are public, so leave out
personal details.

Prosona is free software under GPL-3.0-or-later, and its
[source code](https://github.com/order-afk/Prosona) is open for anyone to check these statements.

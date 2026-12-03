# Play Console: listing and declarations

What to enter in the Play Console for SOScore, ready to paste. Character limits are Play's.

## Store listing

**App name** (30 characters at most): `SOScore`

**Short description** (80 at most, this is 76):

> Write and edit sheet music in MusicXML, with TalkBack, keyboard or a stylus.

**Full description** (4000 at most):

> SOScore is a music notation editor for tablets and phones. Open a score, or start one, and edit it right on the
> engraved page: add notes, rests and chords, change their pitch and length, add ties, dynamics, tempo marks, clefs,
> key and time signatures, and undo and redo as you go.
>
> Built to be used by everyone:
> • TalkBack reads every note, rest and sign in words ("F sharp 4, dotted quarter note, beat 2, measure 3"), and
>   offers each one's edits as actions.
> • Everything works from a hardware keyboard alone, with shortcuts for every edit.
> • Switch Access and other assistive technology can reach and edit every symbol.
> • Works with the system font size and display size, in light and dark mode.
>
> For tablets first:
> • A full engraved page, with a palette and an inspector beside it.
> • Write with a stylus: hover to see where a note will go, and tap to place it.
> • Pinch to zoom, or fit the page or a line.
>
> And on phones, the same editor in a compact layout, with the score in one long line.
>
> Your files, your way:
> • Opens MusicXML (.musicxml, .xml) and compressed MusicXML (.mxl), from your files or from other apps.
> • Saves MusicXML, and exports compressed MusicXML, wherever you choose.
> • Recent scores in the Library, and unsaved changes kept if the app closes.
>
> SOScore collects no data and has no internet access. It's free software, under the GNU GPL version 3, with its
> source on GitHub.

**App category:** Music & Audio. **Tags:** music notation, sheet music (pick the closest Play offers).

**Contact details:** an email address you want public (required). Website: https://github.com/Nokondi/soscore

**Privacy policy URL:** https://github.com/Nokondi/soscore/blob/main/docs/privacy.md (the repository must be public
for this to open).

**Graphics:**
- App icon: [docs/play/icon-512.png](play/icon-512.png), 512 × 512, 32-bit PNG, rendered from `art/logo.svg`.
- Feature graphic: 1024 × 500 PNG or JPEG. *To make.*
- Screenshots, in [docs/play/](play/), taken on the emulator from the 50-page test score (a real piece would be
  better for a public listing):
  - Phone (2 needed): `phone-1-add.png`, `phone-2-edit.png`, 1080 × 2160 (Play allows at most 2:1).
  - 7-inch tablet: `tablet-7in-1-edit.png`, 1920 × 1200.
  - 10-inch tablet: `tablet-10in-1-edit.png`, `tablet-10in-2-add.png`, 2560 × 1600.

## App content (Policy → App content)

| Declaration | Answer |
|---|---|
| Privacy policy | The URL above. |
| Ads | No, the app doesn't contain ads. |
| App access | All functionality is available without special access (no sign-in). |
| Content rating | Questionnaire, category "Reference, News, or Educational" or "All other app types": no to every content question (violence, sexuality, language, controlled substances, gambling, user interaction, sharing location, purchases). Expect a rating of Everyone / PEGI 3. |
| Target audience | 13 and over. (Choosing under 13 brings in the Families policy's extra requirements; possible later.) |
| News app | No. |
| Data safety | Does your app collect or share any of the required user data types? **No.** (No data leaves the device. Android's own backup isn't the app collecting data.) |
| Government app | No. |
| Financial features | None. |
| Health | None. |

## Internal testing

1. In Play Console, **Create app**: name SOScore, app (not game), free, and accept the declarations.
2. **Testing → Internal testing → Testers:** make an email list of the testers and save. Copy the opt-in link.
3. **Create new release.** Accept Play App Signing (Google keeps the app signing key; your upload key signs what
   you upload). Upload `app/build/outputs/bundle/release/app-release.aab` (see the README, "Releasing"). Release name:
   `0.1.0 (1)`. Release notes, for example: "First internal beta."
4. **Save, review and roll out.** Testers open the opt-in link, accept, then install from Play.

Each later upload needs a higher `versionCode` (in `app/build.gradle.kts`).

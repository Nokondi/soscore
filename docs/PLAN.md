# soscore: Implementation Plan

An Android app for creating and editing music scores, built for tablets first, that reads and writes MusicXML.

## 1. Baseline requirements

| # | Requirement | What it means in practice |
|---|---|---|
| R1 | Save and open MusicXML locally | Open `.musicxml`, `.xml` (MusicXML), and compressed `.mxl`. Save as `.musicxml`, with `.mxl` as an export option. Files live in user-chosen locations via the Storage Access Framework, plus an in-app library of recent files. |
| R2 | Clean UI for adding and editing elements on a sheet-music page | The score is shown as an engraved page. Users select, insert, change, and delete notation elements directly on it, with undo and redo. |
| R3 | Tablet-first, phone second | Landscape tablet layout is the main target, with stylus and hardware keyboard support. Phones get the same features in a compact layout. |
| R4 | Accessible at every step | Everything works with TalkBack, with a hardware keyboard alone, and with Switch Access and other assistive technology. This applies to every phase, not just the end. See §4 Accessibility and [CLAUDE.md](../CLAUDE.md). |

## 2. Key technical decisions

| Area | Decision | Why |
|---|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3 | Current Android standard. Adaptive layouts via window size classes. |
| Min / target SDK | minSdk 26 (Android 8), target the latest stable SDK | Covers almost all active tablets and keeps APIs modern. |
| Architecture | MVVM + unidirectional data flow (ViewModel → `StateFlow<UiState>`) | Predictable state, easy to test. |
| Score model | Our own immutable Kotlin domain model, separate from MusicXML | The editor shouldn't depend on the XML structure. MusicXML is just one import/export format. |
| Notation rendering | Our own layout engine, drawing to a Compose `Canvas` with the **Bravura** SMuFL font (SIL OFL) | An editor needs hit-testing, selection highlights, a live input cursor, and drag previews. Display-only renderers make those hard. |
| Rendering fallback | Evaluate **Verovio** (C++, LGPL, via JNI) in the Phase 0 spike | If writing our own layout engine proves too slow, Verovio can render while we keep the editing model. |
| XML parsing | `XmlPullParser` to read, `XmlSerializer` to write (both built into Android). `java.util.zip` for `.mxl` | No extra dependencies in the app. `:core:musicxml` stays plain JVM by compiling against the XmlPull API and testing with kxml2, the parser Android itself uses. Streaming handles large scores: the reader holds one measure at a time. |
| Persistence | SAF (`ACTION_OPEN_DOCUMENT` / `ACTION_CREATE_DOCUMENT`) with persisted URI permissions. Room for the recent-files list. Autosave drafts to app-internal storage | Works with local storage, SD cards, and cloud providers without broad storage permissions. |
| Undo / redo | Command pattern. Each edit is a pure function from one `Score` to the next, kept on a bounded history stack | Falls naturally out of the immutable model. |
| DI | Hilt (or manual DI while the app is small) | Standard choice. Can be decided in Phase 0. |
| Testing | JUnit for core modules, Roborazzi screenshot tests for rendering, Compose UI tests for the editor | Rendering regressions show up visually, so screenshot tests matter here. |

### Module layout

```
:app                    – Activity, navigation, DI wiring
:core:model             – pure Kotlin: Score, Part, Measure, Note, Rest, Clef, KeySig, TimeSig, Pitch, Duration…
:core:musicxml          – MusicXML 4.0 reader/writer (+ .mxl zip handling); depends only on :core:model
:core:layout            – turns a Score into positioned glyphs (systems, measures, beams, stems, spacing)
:core:render            – Compose Canvas drawing of layout output, hit-testing, SMuFL font metadata
:core:editing           – edit commands, selection model, input cursor, undo/redo
:feature:library        – home screen: recent files, new score, open file
:feature:editor         – score editor screen, palettes, toolbars, inspectors
```

`:core:model`, `:core:musicxml`, `:core:layout`, and `:core:editing` should be plain Kotlin/JVM modules, so most tests run fast without an emulator.

## 3. MVP notation scope

**In scope for v1:**
- Score metadata: title, subtitle, composer, lyricist, copyright
- Parts: single-staff instruments, and piano grand staff (2 staves in one part)
- Clefs: treble, bass, alto, tenor, with mid-score clef changes. Following standard engraving, a change is drawn smaller, just before the barline of the measure it changes. A change at the start of a line is shown both ways: a smaller warning clef at the end of the line before, then the full-size clef that starts every line. Both are one element, read once, at the first one
- Key signatures (all major/minor) and time signatures (common, cut, any simple or compound meter), including changes
- Notes and rests: whole through 32nd, single and double dots, chords
- Accidentals: sharp, flat, natural, double sharp, double flat (courtesy accidentals optional)
- Ties. Slurs if time allows
- Automatic beaming based on the time signature
- Barlines: regular, double, final, repeat start/end
- Measures: insert, append, delete. Measure-duration validation, with underfull/overfull warnings
- Basic dynamics (pp–ff) and text directions. Tempo marking

**Deferred (planned, not v1):** multiple voices per staff, tuplets, lyrics, articulations, grace notes, ornaments, multi-measure rests, page layout overrides, playback/MIDI, part extraction, PDF export, transposition.

**Unsupported MusicXML content:** when a file contains elements we don't model yet, we keep the score readable, show a non-blocking notice ("Some elements in this file aren't supported yet and may be lost on save"), and log what was dropped. Later, opaque passthrough of unknown elements can improve round-trip fidelity.

## 4. UI / UX design

### Tablet landscape (primary)

```
┌───────────────────────────────────────────────────────────────────────┐
│ ◀ Title of Score              ↶ ↷   Mode: [ Add | Edit ]  ⋯   Save    │  top bar
├──────┬──────────────────────────────────────────────────┬─────────────┤
│ 𝅝 𝅗𝅥 ♩│                                                  │ Inspector   │
│ ♪ 𝅘𝅥𝅯 𝅘𝅥𝅰│          engraved page (pinch-zoom, pan,          │ (selected   │
│ ·  𝄽 │           continuous or page view)               │  element    │
│ ♯ ♭ ♮│                                                  │  properties)│
│ ⁀ 𝄐  │                                                  │ collapsible │
│ clef │                                                  │             │
│ key  │                                                  │             │
│ time │                                                  │             │
└──────┴──────────────────────────────────────────────────┴─────────────┘
```

- **Left palette:** durations, rests, dots, accidentals, ties, plus pop-out panels for clefs, keys, time signatures, and barlines. Large touch targets (≥48dp). Icons drawn with Bravura so they match the score.
- **Page canvas:** shows a real page (Letter/A4 proportions) with systems and margins. Pinch to zoom, two-finger pan, double-tap to fit the page width.
- **Inspector (right):** properties of the current selection (pitch, duration, accidental, stem direction, and so on). Collapses to give the page more room.

### Editing modes: Add and Edit
The user switches between two modes with a toggle in the top bar (`Ctrl+E` on a hardware keyboard). The current mode is always visible, and the canvas cursor/ghost styling differs per mode so it's never ambiguous.

**Add mode** places new symbols where the user taps:
- Pick a symbol in the palette (a note duration, rest, clef, key or time signature, barline, dynamic), then tap the page to place it. For notes, vertical position sets the pitch.
- A ghost symbol follows the finger or stylus and snaps to staff lines/spaces and rhythmic positions, so the user sees where it will land before lifting.
- Tapping on top of an existing note at a different pitch adds that pitch to it as a chord.
- **Without touch:** an input cursor marks where the next symbol goes. `←/→` move it between rhythmic positions, `↑/↓` move it by staff step, and the status line announces its pitch and measure ("F 5, beat 3, measure 8"). The pitch is the one the note would sound, taking the key signature and earlier accidentals in the measure into account: in D major the F line is "F sharp 5", not "F 5". The same moves are accessibility actions on the score ("Move cursor up", "Next position"), so TalkBack and Switch Access users can place symbols at empty positions, not only on existing ones.
- Placing a symbol that makes a measure too long moves the extra notes into the next measure (see Phase 3).

**Edit mode** moves and changes symbols that are already on the page:
- Tap to select a symbol. Drag across the page to select a range. Long-press opens a context menu (delete, copy, cut, paste, change duration).
- **Drag vertically** to move a note up or down the scale. It moves by staff step and follows the key signature. Accidentals are changed through the palette or inspector.
- **Drag horizontally** to swap a symbol with its neighbor. Dragging past the next symbol swaps their order. Durations stay with the symbols, and the measures are rebalanced if a swap crosses a barline.
- **Replace a symbol:** select it, then tap a different symbol in the palette to swap it in place. Swapping keeps the symbol's position (and pitch, for notes). Allowed replacements:
  - note ↔ note of another duration, note ↔ rest, rest ↔ rest
  - clef ↔ clef, key signature ↔ key signature, time signature ↔ time signature, barline ↔ barline, dynamic ↔ dynamic
  - accidental: added, changed, or removed on the selected note

  Palette items that can't replace the current selection are greyed out. When a replacement makes a measure longer, the extra notes move into the next measure. When it makes a measure shorter, the leftover time is filled with rests. With a range selected, the replacement applies to every compatible symbol in it (e.g. turning a run of quarter notes into eighths).

Both modes:
- Undo/redo for every edit, with at least 100 levels.
- Copy, cut, and paste of measure ranges.

### Input methods
1. **Touch:** as described for each mode above.
2. **Stylus:** same as touch, plus hover preview for pens that support it (S Pen, USI). Palm rejection comes from treating stylus input as primary when one is present.
3. **Hardware keyboard:** `Ctrl+E` toggles the mode. `←/→` move the selection to the previous/next symbol, `Home/End` to the first/last, `Esc` clears it. `Ctrl+=`/`Ctrl+-` zoom, `Ctrl+0` fits the page width. In Add mode, `←/→` move the cursor, `↑/↓` move it a step (`Ctrl` an octave), `Alt+↑/↓` to the staff above or below, `Home/End` to the staff's ends; `A`–`G` enter pitches, `Shift`+`A`–`G` add a pitch to the chord just entered, `R` enters a rest, `Enter` places a note at the cursor, `1`–`7` pick durations (`2` a thirty-second to `7` a whole, as in MuseScore and Sibelius; `1`, their sixty-fourth, isn't available), `.` adds or removes a dot, `Delete` or `Backspace` turns the selected note into a rest (or takes a note out of its chord), `A`–`G` turn a selected rest into that note or change a selected note to it (Edit mode), `↑/↓` move the selected note by step, `Ctrl+↑/↓` by octave, `Alt+←/→` swap with the neighbor (Edit mode), `+`/`-` sharpen/flatten, `T` adds a tie, `Ctrl+Shift+C/K/T/B/D/X/M` open the clef, key, time, barline, dynamics, text and tempo panels, `Shift+←/→` and `Shift+↑/↓` select and extend a range, `Ctrl+A` selects everything, `Insert` inserts measures, `Ctrl+B` adds one at the end, `Ctrl+Delete` deletes the selected measures, `X` turns the stem up, down or back to automatic, `Ctrl+I` shows or hides the inspector, `Shift+F10` or the menu key open the selection's menu, `Ctrl+C/X/V` copy, cut and paste, `Ctrl+Z/Y` undo/redo, `Ctrl+N` starts a new score, `Ctrl+O` opens a file, `Ctrl+S` saves, `Ctrl+/` lists every shortcut. Common on tablets with keyboard covers.

### Accessibility
The score is drawn on a canvas, which assistive technology can't see by itself, so the editor adds that information explicitly:
- **Screen readers:** each symbol on screen is exposed as an accessibility node with a spoken description ("F sharp 4, dotted quarter note, measure 3"; "treble clef, measure 1"; "key signature, 2 sharps"), its selected state, and a click action. TalkBack users can explore by touch or swipe symbol by symbol in reading order.
- **Reading order with several staves:** line by line, then staff by staff from the top, then left to right, so one part's music stays together. Each staff's run starts with a label over its part name ("Piano, upper staff, measures 1 to 4"), marked as a heading so TalkBack users can jump from staff to staff. The keyboard arrows follow the same order. Measures are numbered as printed: a pickup is measure 0.
- **Keyboard:** the score is a focusable control with a visible focus ring. Arrow keys move through symbols in reading order and the view scrolls to keep the selection on screen. Every editing action has a shortcut (see Input methods).
- **No gesture-only actions:** zoom has buttons and shortcuts, as well as pinch. In Phase 3, dragging a note up/down or sideways also has keys and accessibility actions ("Move up a step", "Swap with next"), and the palette replaces symbols without dragging.
- **Announcements:** the status line is a live region, so selection changes and the results of edits are read out.
- **Not color alone:** a selected symbol is highlighted with a tinted box as well as a color change.
- **Descriptions in one place:** `core/layout/.../Descriptions.kt` produces all spoken text, so the screen, TalkBack and tests agree. They move to string resources when the app is localized.
- **Pronunciation:** speech engines read the note "A 4" as "uh 4". Accessibility labels go through `Descriptions.spoken()`, which adds an invisible zero-width space after the note name A so it's read as the letter. TalkBack ignored speech tags (`TtsSpan`) in testing, and a comma showed up in braille, so neither is used. The screen and braille show plain "A 4".

**Deferred:**
- **Add mode placed nothing until Phase 3.** Phase 0's tap-only preview was removed because keyboard and screen-reader users couldn't reach it. Phase 3 brought the input cursor first (step 3), with keys and accessibility actions that reach empty positions, then placing by touch and stylus (step 4).

**Not yet verified:**
- **Braille display.** Going by liblouis's English (UEB) tables, which TalkBack uses, the zero-width space after "A" is either dropped or shown as one blank cell, so braille shows "A 4", possibly with an extra blank. Check on a real braille display that "A 4" looks like the other notes. The project owner is getting a display to test with. If an extra blank cell appears, look for another way to fix the pronunciation.

### Phone layout (secondary)
- Portrait: the palette becomes a bottom toolbar with an expandable sheet. The inspector becomes a bottom sheet.
- Continuous horizontal scroll view instead of page view by default.
- Same feature set, just denser. Driven by Compose `WindowSizeClass` (Compact / Medium / Expanded).

### Library (home) screen
- Recent files grid with thumbnails rendered from the first system, plus New Score and Open File.
- New Score wizard: title, composer, instruments, key, time signature, tempo, number of measures.
- Accepts `ACTION_VIEW` / `ACTION_SEND` intents for MusicXML MIME types (`application/vnd.recordare.musicxml+xml`, `application/vnd.recordare.musicxml`), so files open from Files, email, Drive, and other apps.

## 5. Phased delivery

### Phase 0 — Foundations & rendering spike (≈2 weeks)
- Project skeleton: Gradle version catalog, modules above, CI (GitHub Actions: build, lint, unit tests), ktlint/detekt.
- **Spike:** render a hard-coded single-staff measure with Bravura on a Compose Canvas, with zoom/pan and tap hit-testing. Compare against a Verovio JNI prototype on effort, performance, and interactivity, then make the rendering decision.
- Accessibility foundations: symbols exposed to TalkBack, keyboard navigation and zoom, live status line.
- **Exit criteria:** the rendering approach is decided, the skeleton builds in CI, and the viewer works with TalkBack and keyboard alone.

### Phase 1 — Core model + MusicXML I/O (≈3 weeks)
- Domain model for the MVP scope (§3).
- MusicXML 4.0 `score-partwise` reader and writer, plus `.mxl` container support. Convert `score-timewise` on import.
- Round-trip test corpus: the LilyPond MusicXML test suite (MIT licence, maintained by the W3C Music Notation Community Group), committed under `core/musicxml/src/test/resources/corpus/`. Each test checks that parse → write → parse produces an equivalent model, as plain MusicXML and as `.mxl`. MakeMusic's official sample files have no licence that allows redistribution, so they aren't committed: put them in the git-ignored `core/musicxml/corpus-local/` to include them in local runs. `build/reports/musicxml-corpus.txt` lists what each file loses on import, to review for in-scope losses.
- **Exit criteria:** in-scope sample files round-trip without losing information, and exported files open cleanly in MuseScore and Finale/Dorico.
- **Status: met.** All 185 test-suite files round-trip, as plain MusicXML and as `.mxl`. The sample exports (`./gradlew :core:musicxml:exportSamples`, with a checklist) display correctly in MuseScore 4 and Dorico 6.
- **Known gaps, for later phases:**
  - Beams: closed in Phase 2. Automatic beaming is drawn and written as `<beam>`, so the file and the screen agree. Beaming in an imported file is replaced by the automatic beaming.
  - The first page's text is written twice: in the header, which soscore reads, and as positioned `<credit>` elements with the page size in `<defaults>`, which other apps lay out from. Without credits, MuseScore 4 shows only the subtitle as the title and Dorico only the title. Credits need positions, because MuseScore piles unpositioned ones in one place. The page size and positions come from `PageFormat` and `TitleBlock` in `:core:model`, which the layout uses too. Copyright is also written as one `<rights>` with a line per notice, because MuseScore 4 keeps only the last of several.
  - A tempo mark with text but no metronome mark ("Allegro" alone) is saved as plain text, because MusicXML only marks text as a tempo when it gives a speed. It looks the same, but it won't set the speed once playback exists.

### Phase 2 — Layout & read-only viewer (≈4 weeks)
Steps, in order:
1. Every part and both staves of a grand staff, aligned across staves, with part names, braces and joined barlines. **Done.**
2. What the model holds but isn't drawn: barline types and repeats, dynamics, text and tempo marks, lyricist and copyright. Move the page geometry `TitlePage.kt` copies into one shared place. **Done.** The page and title block live in `PageFormat` and `TitleBlock` in `:core:model`. Left for later:
   - A key change at the start of a line isn't announced by a courtesy key signature at the end of the line before, as a clef change is.
   - Directions keep clear of the notes in their own measure only, and text widths are estimated, as the layout has no fonts to measure with.
3. Ties. **Done.** A tie bows away from the stem (in a chord, upper notes' ties up and lower ones down), is split in two across a line break, and is spoken with its notes ("tied to the next note"). A note tied over a barline shows no accidental, on screen and in MusicXML export, and the next note of that pitch shows it again. Left for later: directions aren't kept clear of ties, and a tie between notes very close together is so short it looks like a caret.
4. Automatic beaming, drawn and written to MusicXML. **Done.** The rules are in `Beaming` in `:core:model`, shared by the layout and the writer. Notes of an eighth or shorter are beamed within each beat group (quarters in simple time, halves in 2/2, dotted quarters in compound time, 3+2 and 2+2+3 in 5/8 and 7/8, half measures of plain eighths in 4/4); rests and longer notes break beams. Left for later: beams over rests, beams across the middle of 4/4 for sixteenths, and user-set beaming (Phase 3 or later).
5. Viewer: open a `.musicxml` or `.mxl` file and see its pages, with import warnings readable by TalkBack. **Done.** Open (Ctrl+O) uses the system file picker and offers every file type, since providers label `.musicxml` and `.mxl` files as plain binary. Reading and layout run off the main thread; the status line says what was opened. Content left out shows as a notice above the score with a details dialog; a file that can't be opened gets a dialog with a plain reason. Left for Phase 4: reopening the file after the app is closed by the system, recent files, and opening files from other apps.
6. Screenshot tests of the corpus files. **Done.** `CorpusScreenshotTest` in `:core:render` draws every page of the 185 test-suite files with Robolectric and compares them with reference images in `core/render/src/test/screenshots/` (about 3 MB), as part of `./gradlew test`. Reviewing all of them found three layout bugs, now fixed:
   - Staves and lines of music were a fixed distance apart, so notes far above or below the staff ran into the next one. Each is now placed by its outline (a skyline): the usual gap, or more where things would meet.
   - Text that ran on into the next measure could overlap text there. Directions are now kept clear of each other along the whole line.
   - A line of music taller than the page (20 parts) ran off the bottom. Such scores are now drawn with a smaller staff, down to 1 mm, as large orchestral scores are; the page then measures more staff spaces.

   Left for later: text running into the next measure isn't kept clear of that measure's notes; a brace on a grand staff spread wider than usual grows to the left; and MusicXML export always writes the standard staff size, not a reduced one. What the test suite shows that soscore leaves out (other voices, tuplets, grace notes, lyrics, chord symbols, articulations) is listed in Phase 1's import report, not drawn.
7. Incremental re-layout and the 50-page, 60fps performance check. **Done.**
   - **Incremental layout.** A `ScoreLayouter` remembers its last layout. Laying out the next version of the score plans again only the measures whose content, clef, key, time or tied-in notes changed (unchanged measures are the same objects, as the model is immutable), and draws again only the lines whose measures, or the measures either side of them, changed. Line breaking and pagination are redone each time, as they're cheap. `IncrementalLayoutTest` checks that edits (pitches, ties across a line break, clef and key changes, inserting and deleting measures, renaming a part) give exactly what a fresh layout gives, and how little each redoes. On the 50-page test score (`LongScore`, 590 measures), a full layout takes about 140 ms on a desktop JVM and an edit to one note about 3 ms.
   - **Scrolling.** The 50-page score scrolls at 60fps. On a Samsung Galaxy Tab S7 (Android 13): median frame 15 ms, 90th percentile 18 ms, 99th 25 ms, 4% of frames janky. On the tablet emulator: median 17 ms, 90th percentile 18 ms. The Tab S7's screen can run at 120Hz, which this doesn't reach. Two fixes got it there from a median of 81 ms. Each symbol's accessibility node used to be placed separately on every frame; now each page's nodes sit in one node that moves. And the nodes exist only while an accessibility service is on, which is when they're used; they appear as soon as one starts. `tools/measure_scrolling.sh` repeats the measurement on any device. Since Phase 3 step 1 records each line's drawing once, scrolling replays it: on the Tab S7, in a release build, the median frame is 9–10 ms (90th percentile 11–12 ms), under 1% of frames janky, and recording the drawing takes 0.5 ms a frame instead of 4.
   - Left for later: with TalkBack on, scrolling a dense score by dragging runs at about 20fps (median frame 48 ms on the emulator), because Compose re-checks the position of every symbol's node each frame. TalkBack's own scrolling and moving between symbols are unaffected. A Macrobenchmark test for frame timing is still to do: it needs a way to open the test score without the file picker, such as opening files from other apps (Phase 4).

Scope:
- Horizontal spacing (duration-proportional), system breaking, page breaking.
- Stems, beams, accidentals, ledger lines, ties, key/time/clef rendering, multi-staff alignment, grand-staff braces.
- Automatic beaming, drawn and written to MusicXML as `<beam>` (see Phase 1's known gaps).
- Draw what the Phase 1 model holds but Phase 0 layout ignores: the second staff of a grand staff, barline types and repeats, dynamics, text and tempo marks, and the copyright notice at the foot of the first page. Each gets a spoken description ("forte, beat 1, measure 4"; "repeat sign, end of measure 8"), a place in the reading order, and a hit target.
- Viewer screen: open file → see engraved pages, zoom and pan.
- Incremental re-layout: only re-lay out the systems an edit affects, so editing stays smooth.
- **Exit criteria:** test-corpus files look correct in screenshot tests, a 50-page score scrolls at 60fps on a mid-range tablet, and every element in the corpus files has a spoken description.

### Phase 3 — Editor (≈5 weeks)
Steps, in order. Each step's edits work from the keyboard, as accessibility actions, and (from step 4) by touch, and each announces its result in the status line:
1. **Edits and undo.** **Done.**
   - **`:core:editing`**, a plain-JVM module that depends on `:core:layout`, for `ElementRef`, the reading order and `Descriptions`. (The plan was to move `ElementRef` into `:core:model`, but editing needs more than that from the layout.) An `Edit` is a pure function from a score and selection to a new score and selection, or a refusal with a reason in words. `EditSession` keeps 100 edits to undo and redo, each with the selection before and after it. An edit copies only the measures it changes, so the layout reuses its work for the rest, and the history shares everything else.
   - **Edits to the selected notes**, which change no lengths: `↑/↓` move them a step, taking the key signature's sharp or flat for the new note; `Ctrl+↑/↓` move them an octave, keeping the accidental; `+`/`-` sharpen and flatten, up to double sharp and double flat; `T` adds a tie to the next note of the same pitch, or removes it. A selected chord changes as a whole, and a selected note of a chord alone. Notes tied together change together, across barlines. Edits that can't be made say why ("Nothing to tie to: the next note isn't G 4"; "B 9 is as high as notes go"; "There's already a note there in this chord").
   - **Undo and redo** with `Ctrl+Z` and `Ctrl+Y` (or `Ctrl+Shift+Z`), and top-bar buttons named with the edit they'd undo ("Undo move up a step"). Every edit, undo and redo says in the status line what it did and what's selected now ("Moved up a step. E 5, quarter note, measure 1").
   - **Accessibility actions:** in Edit mode, each note's node offers the edits as custom actions ("Move up a step", "Sharpen", "Add tie"), which select the note and make the edit. `ScoreViewAccessibilityTest` checks that the node offers them and that they run; it's the first test to use the Compose UI test library, with Robolectric.
   - **Shortcuts:** `Ctrl+/`, and a Shortcuts button, list every keyboard shortcut in groups, each read as one item ("Control Z: Undo").
   - **Speed:** edits, undo, redo and selection changes run in order on one background thread, and the page and status line update together when an edit is laid out, so drawing and scrolling never wait for it. Laying out the 50-page score after an edit took a median of 24 ms on the emulator, more than a frame, when it ran on the main thread. Pagination now reuses lines that land where they were, which halved its share. On the tablet emulator, an edit now reaches the screen in a median of 42 ms, and frames while editing are at most 32 ms (90th percentile 32 ms, against 65 ms before). On the Tab S7, in a release build, an edit reaches the screen in a median of 22–27 ms (90th percentile 31–32 ms): about 10 ms to make it and describe the result, and 12 ms to lay it out. The frame that shows an edit took a median of 20 ms. Two changes trimmed the main thread's part of it: the top bar now recomposes only when what it shows changes, not on every selection and status change; and each line of music's drawing is recorded once and replayed, and recorded again only when that line changes, its selection changes, or the zoom does. The layout keeps unchanged lines and pages as the same objects (`PagePart`, `PageLayout`), which is how the renderer tells. On the main thread, an edit's frame went from a median of 9.9 to 9.2 ms and a selection move's from 17.9 to 14.3 ms; recording the drawing, from 3.4 to 2.0 ms and from 6.0 to 3.4 ms. Whole frames still take a median of 19 ms for an edit and 28 ms for a selection move, as the GPU and CPU run at low clock speeds for single frames after idling: the same drawing takes the GPU 8 ms then, against 3.5 ms while scrolling. Nothing moves at the time, so the late frame shows only as latency, under 50 ms from key to screen. Drawing less would shorten it further, for example by keeping unchanged lines as textures; not done, because of the memory it takes when zoomed in. A debug build is about three times slower (median 66 ms to the screen), so measure release builds. The 10 ms for the edit probably goes mostly on describing the whole new score for the status line, when only the edited measures changed; not yet measured separately.
   - Moved to step 2: IDs for new elements, as no edit in this step makes any.
   - A note whose accidental isn't the key's loses it when moved by a step, and doesn't come back to it: in F major, B moved up and down again is B flat. This is what "follows the key signature" means, but it may surprise; worth checking with users.
2. **Measure lengths and rebalancing.** **Done.**
   - **IDs:** every element an edit adds takes its ID from one `IdSource`, which `EditSession` passes to each edit: random in the app, so IDs never clash with an opened file's, and counting in tests.
   - **Rebalancing** (`Rebalance.kt`): one staff's music from a measure on is poured back into its measures. A note that crosses a barline is split into notes tied over it, and one whose length isn't a single duration is written as tied notes. Silence is written as rests that show the beat groups (`Lengths.rests`, from `Beaming.beatGroup`): within a beat, rests fill to the next division of it, then the beat; a rest spans beats only from a point it divides evenly (a half rest on beat 1 or 3 of 4/4, never 2), dotted rests are whole beats of compound time, and uneven groups (7/8 as 2+2+3) each get their own rests. Silence filling a whole measure is written as a measure rest; rests already there are kept as they are. Measures keep their lengths: a pickup stays a pickup, and an imported measure that's too short or too long stays so. Each staff, including each of a grand staff, is rebalanced on its own, and measures that come out the same stay the same objects.
   - **A longer note or rest first takes the time of the rests straight after it**, across barlines too, so making a quarter note a half where a rest follows doesn't move anything else. Only when there aren't enough rests do the later notes on the staff move along, through to the end; the rests at the very end of the staff give way before measures are added, and added measures get measure rests in every other staff and part, and take over a final barline. This refines the plan's "the extra notes move into the next measure": moving every later note of one staff out of line with the others, for a change a rest could absorb, would be the surprise. **A shorter note or rest** leaves rests after it, and never pulls the later notes back.
   - **Edits**, in Edit mode, on the selected notes and rests: `2`–`7` make them a thirty-second to a whole, as in MuseScore and Sibelius (their `1`, a sixty-fourth, says there are none yet); `.` adds or removes a dot; `Delete` or `Backspace` turns a note into a rest of the same length, removing any tie into it, or takes a selected note of a chord out of the chord (many tablet keyboards have no Delete key); `A`–`G` turn a selected rest into that note, or change a selected note to it, in the octave nearest the note before, with the key signature's sharp or flat. A measure rest becomes a note as long as the measure.
   - **What changed is said**: "Changed to a half note. Tied over the barline", "Changed to a half note. Later notes on this staff moved along by a quarter. 1 measure added at the end", then what's selected. A ripple is the one change a screen-reader user couldn't otherwise notice, so it's always said.
   - **Accessibility actions** on each note: "Make longer", "Make shorter" (doubling and halving, keeping a dot), "Add dot" or "Remove dot", and "Turn into rest" or "Remove from chord", after the pitch and tie actions; on each rest, the length actions and "Turn into a note" (at the note before's pitch, or the middle line). Number keys have no accessibility action, so longer and shorter step through the lengths instead.
   - **Speed** on the Tab S7, release build, 50-page score: an edit that changes only its own measure, or up to the rests it takes, takes a median of about 11 ms, and its layout about 21 ms. One that moves every later note of a staff along takes about 63 ms, and 150 ms to lay out the rest of the staff again, as every measure after it changes. It runs off the main thread, so drawing and scrolling don't wait.
   - Not checked by hand: the new actions in TalkBack's actions menu. `LengthEditsTest` checks which actions each note and rest offers, and `ScoreViewAccessibilityTest` that a node's actions run.
3. **Input cursor and keyboard note entry (Add mode).** **Done.**
   - **The cursor** (`InputCursor`, in `:core:editing`) is at a staff, a time and a staff position. It's never inside a note: it's at a note's start, anywhere in a rest, or at the end of the staff. `←/→` move it by the length being entered within rests, and over a note to its end, across barlines; `↑/↓` by a staff position, `Ctrl+↑/↓` by an octave; `Alt+↑/↓` to the same moment on the staff above or below (the plan had no key for changing staff; `Alt+←/→` stays for swapping notes); `Home/End` to the start and end of the staff. Every move says where it is, with what entering there would do: "B flat 6, beat 1, measure 2, on G 4, dotted eighth note", "in a half rest", "end of the staff, after measure 590". The pitch takes the key signature and earlier accidentals in the measure. Moving to another staff says which first ("Piano, lower staff."). Add mode starts at the selected note or rest, if there is one, or where the cursor was last; tapping a symbol in Add mode moves the cursor to it.
   - **Drawn** as an outlined notehead at its pitch, with ledger lines off the staff, and a line through the staff, in deep orange (5.2:1 on white). The selection is a filled box, so the two differ in shape, not just color. The view scrolls to keep it in sight, and zooming keeps it in place. The layout now gives each measure's tick positions (`MeasureSlot.positions`, `ScoreLayout.pointAt`), the same ones that place dynamics, so the cursor sits where a note entered there would.
   - **Entering** (`Entry`): `A`–`G` enter that note at the cursor, in the octave nearest the note before (or the cursor's pitch, if there's none before), with the sharp or flat a note written there without an accidental would have; `Enter` enters a note at the cursor's pitch; `R` a rest; `Shift`+`A`–`G` add that note above the top note of the chord just entered (the note ending at the cursor). Entered on a rest, a note takes the rest's time, and the time of the rests after it if it's longer; entered on a note, or where there are no rests to take, it goes in and the music after it moves along, as in step 2, with measures added at the end. The cursor then moves on past it, and it's selected, so `+`, `-` and `T` sharpen, flatten and tie it. `2`–`7` choose the length entered and `.` dots it, shown in the top bar ("Dotted sixteenth notes"). Undo puts the cursor back where it was: it's part of each undo step.
   - **In order, however fast you type:** cursor moves and entries run in turn on the editing thread, each from where the one before left the cursor.
   - **Assistive technology:** the cursor is a node of its own, first in the score's reading order and at least 48dp each way, read as "Input cursor: F sharp 5, beat 3, measure 8, on a quarter rest". Activating it places a note at its pitch; its actions are "Next position", "Previous position", "Move cursor up", "Move cursor down", "Staff below", "Staff above", "Place note here", "Place rest here", "Add this pitch to the chord before", "Longer notes" and "Shorter notes", so TalkBack and Switch Access users can enter music without a keyboard. It's composed after the pages' nodes: Compose leaves out the parts of a node that later nodes cover, and each page's node covers the page, which first made the cursor node vanish.
   - **Checked:** a keyboard walkthrough on the Tab S7 (moves, staff changes, notes, chords, rests, lengths, undo); the cursor node in the emulator's semantics tree with TalkBack on, through moves and entries; `EntryTest` and `ScoreViewAccessibilityTest` (the cursor node's name, actions and click).
   - **Not done:** entering by touch and stylus (step 4); `Backspace` in Add mode to take back the note just entered (`Ctrl+Z` does it); not checked by hand: TalkBack's actions menu on the cursor.
4. **Palette, and Add mode by touch and stylus.** **Done.**
   - **The palette** (`Palette.kt`): the six lengths, a dot, notes or rests, sharp, flat, natural, and tie, as buttons 52dp square, drawn with Bravura but named in words. The lengths are a radio group ("Quarter note", selected), and the dot, rests and tie are switches, so screen readers and Switch Access hear their state. Selected buttons are filled and outlined, so they don't differ by color alone; the one with keyboard focus has a bold outline; greyed-out buttons are disabled for assistive technology too. Down the left of the score two to a row, so it fits a tablet without scrolling; across the bottom in windows narrower than 600dp.
   - **What it does depends on the mode.** In Add mode it shows and sets what's entered: the length, its dot, and notes or rests ("Rests" switches what tapping places). In Edit mode it shows the selected note or rest and changes it: its length, dot, note or rest, as the keys do; with nothing selected, those buttons are greyed out. In both modes, sharp, flat and natural set the selected note's accidental (in Add mode, the note just entered), and tie ties it or removes the tie. They're greyed out without a note selected.
   - **Placing by touch:** in Add mode, a finger on the page shows a ghost (a filled, see-through notehead with ledger lines, or a block for a rest) where the symbol would go, snapped to the nearest staff position and to the positions the cursor can stop at (`Snapping`, in `:core:editing`, tested on the JVM). Lifting the finger places it, with the same rules as the keyboard: on a rest it takes the rest's time, at the end of the staff it adds measures. Lifting on an existing note at another pitch adds that pitch to it as a chord. Scrolling in Add mode takes two fingers, as the plan's page canvas describes; a second finger cancels a placement. Edit mode keeps one-finger scrolling until its own drag gestures arrive (step 5). Double-tapping to fit the width is Edit mode only, as the first tap of Add mode places.
   - **Stylus:** a pen's hover moves the ghost on pens that report hovering, and while a pen is in use (and for 1.5 seconds after), touches that aren't the pen place nothing: palm rejection.
   - **Tapping with a screen reader is unchanged:** a TalkBack double-tap on a symbol is an accessibility click, not a touch on the page, so in Add mode it moves the cursor there, as before; placing at empty positions is the cursor's job.
   - **Checked:** on the tablet emulator, with TalkBack off for touch: a tap on a staff enters a note, holding a finger shows the ghost and lifting places it, lifting on a note adds a chord note, the Rests switch places rests, and in Edit mode the half, sharp and tie buttons change the selected note. With TalkBack on: the palette's names, roles, checked states and greyed-out buttons in the semantics tree; a keyboard walkthrough tabbing through the palette and switching the dot on with Enter. `SnappingTest` and `PaletteStateTest`.
   - **Not checked yet:** on the Tab S7 (it was locked); with a pen (hover and palm rejection can't be driven from adb); two-finger scrolling in Add mode by hand (adb sends one finger). Worth checking on the tablet with the S Pen.
5. **Edit mode by touch: drag, swap and replace.** **Done.**
   - **Dragging** (`Drags`): in Edit mode, a drag that starts on a note or rest moves it; one that starts on the paper still scrolls. Up or down moves a note by steps in the key, as one edit ("Moved up 3 steps"); sideways, past a staff space and a half, swaps it with its neighbour, once per drag. While the finger is down, the ghost shows where it would go. A second finger cancels it.
   - **Swapping** (`MoveEdits.swapNext`, `swapPrevious`): a note or rest swaps places with its neighbour on the staff, each keeping its length. Across a barline, both measures are rebalanced, so a note that no longer fits is tied over. Ties into, out of and between the two are removed, as they'd join different notes. `Alt+←/→` and the "Swap with previous" and "Swap with next" accessibility actions do the same.
   - **The context menu** (`Menus`): a long press on a note or rest selects it and opens its menu by it: Turn into rest (or Remove from chord), Cut, Copy, Paste, Make longer, Make shorter, Add or Remove dot, Swap with previous and next. Items that can't be used are there but disabled, so the menu is the same shape every time. `Shift+F10` or the menu key open it on the selection, and a screen reader's long click (TalkBack's double-tap and hold) on a symbol's node; it's a standard dropdown, so TalkBack announces it as a menu, the arrows move through it and `Escape` closes it.
   - **Copy and paste** of one note or rest, from the menu or with `Ctrl+C`, `Ctrl+X` and `Ctrl+V`: paste puts a copy in place of the selected note or rest, with new IDs and no ties; longer, it takes the time of the rests after it, or the music moves along; shorter, it leaves rests. Cut copies, then turns a note into a rest. Copying measure ranges comes in step 7.
   - **The palette** already replaced the selection in Edit mode (step 4). Disabled palette buttons now say why to TalkBack: "unavailable: select a note first".
   - **Checked:** on the Tab S7: dragging a note up and sideways, the long-press menu and Copy, `Ctrl+V`, `Shift+F10` and `Escape`, `Alt+→`, and undoing each. On the emulator with TalkBack on, every symbol's node is long-clickable. `MoveEditsTest`. Found on the way: the palette showed one button to a row on the Tab S7, as two 56dp buttons rounded to more pixels than the column had; it has a little room to spare now.
   - **A long press while a finger is still** opens the menu, so a drag has to start moving within half a second, as in other Android apps. (Tests that inject slow touches from adb trip over this; a person's drag doesn't.)
6. **Clefs, keys, time signatures, barlines, dynamics, text and tempo.** **Done.**
   - **The palette's sign buttons** (Clef, Key signature, Time signature, Barline, Dynamics, Text, Tempo) each pop out a panel, a standard menu: TalkBack announces it, the arrows move through it, `Escape` closes it. `Ctrl+Shift+C`, `K`, `T`, `B`, `D`, `X` and `M` open them from the keyboard. Each item has a spoken name in words ("6 over 8", "D major or B minor: 2 sharps", "Allegro, quarter note equals 130"). The time, text and tempo panels end with "Other…", a dialog with labelled fields that says under the field, and to TalkBack, what's wrong with what's typed. When a panel or dialog closes, the keys go back to the score, so typing notes goes on.
   - **Where signs go** (`MarkEdits`): in Add mode at the input cursor; in Edit mode at the selected note, rest or sign, and a selected dynamic, text or tempo mark is replaced. Clefs, keys and time signatures go at the start of the measure; a barline at its end, or, from a cursor at the start of a measure, at the end of the one before; a start repeat at its start; dynamics, text and tempo at the moment itself, replacing one of the same kind there. With nothing selected in Edit mode, the buttons are disabled and say why.
   - **Clef and key changes** keep the notes' pitches: the layout redraws their positions and accidentals. A key change applies to every part; a clef change to its staff. Choosing the sign already in force before removes the change, and a later change to the same sign goes.
   - **A time signature change** (`withTime`) applies to every part and rebars the music up to the next time signature: notes that cross the new barlines are tied over them, and dynamics, text and tempo move with the music, clef and key changes and repeats to the start of the measure they fall in. Empty measures after the music stay. Removing a time change rebars back, which takes back the measures it added.
   - **Delete** removes a selected clef, key or time change, barline, repeat or mark, and "Remove" is its accessibility action; the first measure's clef, key and time can be changed but not removed.
   - **Checked:** on the Tab S7 from the keyboard: `Ctrl+Shift+D` and forte (it replaced the mf at that spot), `Ctrl+Shift+T` and 3/4 across a two-part score with a repeat, then undo; `Ctrl+Shift+X` and text, then typing a note; the disabled buttons and shortcut in Edit mode with nothing selected. `MarkEditsTest`, `SignsTest`, and key names in `AccessibilityTest`.
   - **Not yet:** clef changes can only go at the start of a measure (the model has no mid-measure clefs); signs can't be dragged; TalkBack's reading of the panels wasn't listened to by hand (the semantics tree was checked).
7. **Measures and ranges.** **Done.**
   - **A range** (`ElementRef.RangeRef`, `Ranges`) is whole measures on a run of staves. It's selected first, then every note and rest in it, so the palette, keys and actions change every one in it ("turn a run of quarters into eighths"); those already that way are left alone. It's drawn as a tinted, outlined box on each line it reaches, and described as "measures 3 to 5, Piano, upper staff to Flute" or "all staves".
   - **Selecting one:** `Shift+←/→` extend by measures and `Shift+↑/↓` by staves (the first press selects the symbol's own measure), and `Ctrl+A` selects everything. By touch, a long press on the paper away from any symbol, then a drag, selects the measures and staves it crosses (a plain drag still scrolls); a mouse drags at once. A symbol's menu has "Select this measure" and "Select from there to here" (from what was selected before), so screen-reader and switch users can make ranges too. The selected range has its own accessibility node, read first: a long click opens its menu, and its actions change everything in it or extend it by a measure or staff.
   - **Measures** (`MeasureEdits`): `Insert` inserts as many empty measures as are selected before them (in Add mode, one before the cursor's measure); `Ctrl+B` adds one at the end, taking over a final barline; `Ctrl+Delete` deletes the selected measures from every part, passing on any clef, key or time change in them and untying notes into them. A new first measure takes over the clef, key and time. Measures can't go before a pickup, and a score keeps at least one measure. The range's and symbols' menus have the same.
   - **Clipboard** (`Clipboard`): `Ctrl+C`, `Ctrl+X` and `Ctrl+V`, or the range's menu, copy, cut and paste a range: its music and its dynamics, text and tempo marks, staff by staff. Paste goes at the selected measure, on its staff and those below, replacing what's there and filling as many measures as the music needs in their time signatures (measures are added at the end if it runs past it). Pasted copies get new IDs; a tie out of the last copied note is left behind. Cut, and `Delete` on a range, clear it to rests.
   - **Warnings** (`MeasureCheck`): measures too short or too long for their time signature, as imported files can have, are outlined with red dashes (not color alone: the range's outline is solid), and a notice above the score says how many, as a live region. "Show measures" lists them ("Measure 14, Flute, is too long by a quarter."), each with a Select button named for its measure. Edits never make such measures. The sample score had three (whole rests in 3/4); they're measure rests now.
   - **Checked:** on the emulator, from the keyboard: a range by `Shift+→/↓`, `4` making it eighths, undo, `Ctrl+C` and `Ctrl+V` of two 4/4 measures into 3/4 ones (rebarred, a measure added), `Insert`, `Ctrl+Delete`, `Ctrl+B`; the warnings notice, list and Select; a long-press drag across two measures and three staves; with TalkBack on, the range's node, long-clickable. `MeasureEditsTest`. Found on the way: the score view drew over the notice above it (it now clips), and the app crashed at start after passing a view model's inner class to a composable in another file (the checks didn't catch it; plain callbacks now).
   - **Not yet:** ranges are whole measures, not part of one; dragging a range to scroll the view along as it reaches the edge; the tablet was locked, so this step was checked on the emulator only.
8. **Inspector.** **Done.**
   - **The panel** down the right of the score (`InspectorPanel`) says what's selected, in words, then its properties as standard controls: drop-down lists ("Octave, 4, drop-down list"), switches and radio buttons, each at least 48dp tall, labelled, grouped under headings TalkBack can jump between, and outlined boldly while it has keyboard focus. Every change is an edit, so it's undone like any other and the status line says what was done.
   - **What it shows** (`Inspector.of`, `Inspection`): for a note, its letter, accidental and octave (a letter takes the key's sharp or flat; notes tied to it follow), length, dot, tie and stem, and "Remove from chord" for a note of a chord; for a chord, its pitches, length, dot, tie and stem; for a rest, its length and "Turn into a note"; for a range, how many notes and rests, one length for all ("Mixed" when they differ), the stems, and "Clear to rests"; for a clef, key, time signature, barline or dynamic, the same list as its palette panel; for text and tempo marks, text fields; and "Remove" for any sign that can go.
   - **Stems** (`StemDirection`, `Inspector.stem`): a note's stem can be set up or down, or left automatic; a beamed group takes the first set direction in it, and a note split over a barline keeps it. `X` cycles automatic, up, down. Not saved to MusicXML yet: whether to keep an imported file's own stem directions (which would fix every imported stem) is decided with saving, in Phase 4.
   - **Shown or hidden** with "Show inspector" or "Hide inspector" in the top bar, its own Hide button, or `Ctrl+I`; the status line says which. It starts shown in wide windows and hidden in narrow ones; the phone layout (a bottom sheet) is Phase 4.
   - **Checked:** on the Tab S7: selecting a note shows its properties; choosing octave 4 from the list ("Changed to D 4"); `X` ("Stem up"); `Ctrl+I` hiding and showing it. `InspectorTest`.
9. **Exit check.** Write a 16-bar piano piece from scratch, and edit an imported file, with touch alone, keyboard alone, a stylus, TalkBack, and Switch Access. Compose UI tests for the editor flows, screenshot tests for each kind of edit, and the time an edit takes on the 50-page score. **Automated parts done; TalkBack and Switch Access runs to do by hand.**
   - **New score** (`NewScores.piano`): "New" in the top bar or `Ctrl+N` starts a piano grand staff, treble and bass, C major, 4/4, 16 empty measures, asking first if the score shown has edits (they can't be saved yet). The New Score wizard, with instruments, key and time, is Phase 4.
   - **Compose UI tests** (`EditorFlowTest`, Robolectric, a 1280 by 800dp screen): a new score; notes entered from the keyboard in Add mode; the palette changing a length, and undo from the top bar; the inspector changing an octave; the menu from `Shift+F10`; a range by `Shift+→` made eighths; measures added, inserted and deleted from the keys. Each waits for the status line, as a screen reader would hear it.
   - **Screenshot tests** (`EditScreenshotTest`): 20 edits to a piece entered from scratch, each drawn and compared with its reference: longer (ties over), shorter (leaves rests), dot, step, sharp, to rest, chord, swap, stem, clef, key, time (rebars), barlines and repeats, dynamic, text and tempo, a range made eighths, insert, delete, paste, clear. Found on the way and fixed: shortening a tied note left a tie into a rest (`untiedWhereBroken`), and a range's length change cut measure rests into pieces (they're left alone now).
   - **Time an edit takes**, on the 590-measure score, release build, on the Tab S7: moving a note a step, median 28 ms from the key to the new state (p90 36 ms, at most 60 ms; the edit 13 ms, layout 13 ms, the measure check 1 ms), and the frame that shows it about 25 ms; a length change that moves the music along to the end, median 146 ms, at most 205 ms (layout 117 ms), a little faster than before step 5 (about 210 ms). On the emulator: 13 ms and 95 ms. `adb shell setprop log.tag.soscore-timing DEBUG` logs each edit's parts (`EditTiming`).
   - **By hand, done:** keyboard alone: a new score, then a 16-bar melody and a bass line typed in Add mode (`Ctrl+N`, `Ctrl+E`, letters, `Alt+↓`, `Home`, `7`), 16 full measures and no warnings. Found on the way: `Alt+↓` kept the cursor's position from the staff above, so the bass started two octaves low; moving to another staff now puts the cursor on its middle line. Touch alone and stylus (adb's stylus input): New, Add, zoom, and notes and a chord placed by tapping, on the emulator. Editing an imported file: the 50-page score, by keyboard.
   - **To do by hand, on the Tab S7:** the same 16 bars and an edit to an imported file with TalkBack (explore by touch, the cursor node's actions, a symbol's menu by double-tap and hold, the palette, sign panels and inspector), with Switch Access (the same through its menus), with a real S Pen (hover ghost, palm on the screen), and by touch alone at full speed. Then mark this step and Phase 3 done.

Saving is Phase 4: until then, edits to an opened file can't be saved.

Scope:
- Selection model, input cursor (keys and accessibility actions, see Add mode), Add and Edit modes with the mode toggle.
- Add-mode placement with snapping ghost preview. Edit-mode vertical drag (pitch), horizontal drag (swap with neighbor), and replace-from-palette.
- Edit commands: insert/delete/change note and rest, chord add, accidental, dot, tie, clef/key/time change, measure insert/delete. Undo/redo.
- Palette, inspector, keyboard shortcuts, and accessibility actions for every edit (so TalkBack and Switch Access users can move pitch, swap and replace symbols without dragging).
- Automatic measure rebalancing: when an edit makes a measure too long, the extra notes move into the next measure. A note that crosses the barline is split into tied notes. The shift ripples through later measures as needed, and new measures are added at the end of the score if it runs out.
- **Exit criteria:** a user can create a 16-bar piano piece from scratch and edit an imported file using touch alone, keyboard alone, stylus, and TalkBack.

### Phase 4 — Files, library & polish (≈3 weeks)
- SAF open/save/save-as, persisted permissions, recent files (Room), autosave and crash recovery, "unsaved changes" prompts.
- New Score wizard, intent filters for opening files from other apps.
- Phone layout pass, dark mode (paper stays white, chrome goes dark).
- Full accessibility audit: Accessibility Scanner, TalkBack, Switch Access, keyboard-only, largest font and display size.
- **Exit criteria:** all four baseline requirements met. Internal beta on the Play Console internal track.

**Total: ~17 weeks for one experienced Android developer.** Phases 1 and 2 can overlap if two people are working.

## 6. Testing strategy
- **Unit (JVM):** model invariants (measure durations, pitch math), edit commands, undo/redo, and MusicXML parsing of each supported element.
- **Round-trip:** the corpus tests from Phase 1, run in CI.
- **Screenshot (Roborazzi):** a golden image per corpus file and per edit scenario, to catch layout regressions.
- **UI (Compose test):** editor flows (place note, change duration, undo, save/open).
- **Accessibility:** unit tests for spoken descriptions and navigation order; Compose semantics tests for each screen; a keyboard-only and a TalkBack walkthrough for every UI change.
- **Interop (manual, each release):** open our exported files in MuseScore 4 and one commercial app, and open their exports in ours.
- **Devices:** a reference tablet (e.g. Samsung Galaxy Tab S-series with S Pen), a Pixel Tablet, one budget tablet, one phone. Resizable emulators for the rest.

## 7. Risks & mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Building a layout engine is the largest and least predictable piece of work | Schedule | Phase 0 spike with a Verovio fallback. Keep layout rules simple in v1, without collision avoidance for every case. |
| MusicXML is large and inconsistent across exporting apps | Lost data on round-trip | Clearly defined subset, unsupported-content warnings, and a broad test corpus from several exporters. |
| Performance on large scores | Laggy editing | Incremental layout, caching glyph paths, and profiling with Macrobenchmark from Phase 2. |
| SAF quirks with cloud providers (e.g. no rewrite support) | Save failures | Write to a temporary file and then copy. Fall back to Save As on failure. Test with Drive and OneDrive. |
| A canvas-drawn score is invisible to assistive technology | Unusable with TalkBack or Switch Access | Expose every symbol as an accessibility node from the layout's hit targets, with descriptions from one shared place, and test them from Phase 0 on. |
| Touch precision when placing notes | Frustrating UX | Ghost-note preview, snapping to lines/spaces, zoom-aware hit slop, and drag-to-adjust before committing. |

## 8. Open questions for the team
1. **Which instruments and ensembles matter most first?** Piano and solo instruments vs. choir (which pulls lyrics and multiple voices into v1) vs. band.
2. **Playback:** is audio playback needed soon? It affects whether we design MIDI/sound-font support into the model now.
3. **Cloud sync / sharing:** local-only for now as specified, but should the file layer be built to plug in sync later?
4. **Licensing / distribution:** is this open source? Verovio (LGPL) and Bravura (OFL) are both fine either way, but this affects the choice.
5. **Handwriting recognition** for stylus input: is it a goal for later? If so, the input layer should be designed to accommodate it.
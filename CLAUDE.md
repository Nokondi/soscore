# soscore: project rules

Android music notation editor (Kotlin, Jetpack Compose), tablet-first. The plan is in [docs/PLAN.md](docs/PLAN.md).
Build, test and lint commands are in [README.md](README.md). Run `spotlessCheck detekt test lint` before calling work done.

## Accessibility is a requirement at every step

Every change must leave the app as accessible as possible. A feature isn't done until it works with:

- **Screen readers (TalkBack).** Every interactive element has a clear name, role and state. Score symbols have
  spoken descriptions in words ("F sharp 4, dotted quarter note, measure 3"), never symbols like `#` or `♯`.
- **Keyboard alone.** Every action is reachable from a hardware keyboard, focus is always visible, there are no
  focus traps, and shortcuts are listed in the plan and the app.
- **Switch Access and other assistive technology.** Use standard Compose semantics (click actions, custom
  accessibility actions) rather than raw gesture handling, so any AT that drives accessibility actions works.

Concretely:

- **No gesture-only actions.** Pinch, drag and long-press always have an alternative: a button, a key, or an
  accessibility action.
- **Announce changes** that a screen-reader user wouldn't otherwise notice (live regions, or an announcement).
- **Don't rely on color alone** to show state. Text contrast is at least 4.5:1, and other UI at least 3:1.
- **Touch targets** are at least 48dp. Layouts respect the system font scale and display size.
- **Spoken descriptions** come from one place (`core/layout/.../Descriptions.kt`) so the screen, TalkBack and
  tests agree. Pass any description that becomes an accessibility label or announcement through
  `Descriptions.spoken()`, so the note "A 4" is read as the letter, not as "uh 4".

Verify each change:

- Unit-test descriptions and keyboard navigation order.
- For UI changes, check the semantics tree (`adb shell uiautomator dump`) and do a keyboard-only walkthrough on
  the emulator.
- If something can't be made accessible yet, say so explicitly in the summary and add it to the plan.
  Don't leave it silently.

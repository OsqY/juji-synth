# Synth Song Presets

## Objective

Expand the built-in synth library so a new or existing project has code-defined
sounds for a complete electronic-song palette without requiring a device run.

## Scope

- Canonical Kotlin factory preset catalog.
- Drum, keys, and pluck coverage alongside the existing leads, pads, bass, and FX.
- Missing-preset seeding for existing databases.
- Preset-browser fallback reuse of the canonical catalog.

Out of scope: native DSP changes, samples, and phone/emulator sound audition.

## Acceptance criteria

- AC-F1: The canonical catalog contains at least 50 uniquely named factory presets.
- AC-F2: Categories cover Leads, Pads, Bass, Drums, Keys, Plucks, and FX.
- AC-F3: Drums include kicks, snares, clap, closed/open hi-hats, shaker, rimshot, tom, and crash.
- AC-F4: The browser fallback is the same canonical catalog.
- AC-F5: Startup inserts missing factory names without replacing or duplicating existing names.
- AC-Q1: Unit tests prove catalog count, uniqueness, category/drum coverage, JSON decodability, and missing-name selection.
- AC-C1: Unit tests, Kotlin compilation, lint, and debug assembly pass; connected-device testing is intentionally skipped.


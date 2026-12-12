# Juji DAW — How the App Works (Architecture Guide)

_Snapshot of the current codebase. Companion documents: [`DESIGN.md`](../DESIGN.md) (Timeline interaction contract), [`timeline-hardening-plan.md`](timeline-hardening-plan.md), [`plans/timeline-hardening-pending.md`](plans/timeline-hardening-pending.md), [`jiant-groovebox-guide.md`](jiant-groovebox-guide.md)._

## 1. What it is

Juji DAW is an Android music workstation: a Jetpack Compose UI on top of a C++20 real-time audio engine (Oboe).
You build songs by arranging **pads, patterns and audio clips on a Timeline**, playing and sequencing **built-in
instruments** and nine emulated **M-VAVE FM-1 firmware "boxes"**, mixing everything on a 16-track mixer, and
controlling it all from the touch screen or a USB MIDI controller.

### Workspaces (top-level navigation)

Defined in [`StudioShellState.kt`](../app/src/main/java/com/jujidaw/ui/main/StudioShellState.kt) and hosted by
[`MainScreen.kt`](../app/src/main/java/com/jujidaw/ui/main/MainScreen.kt).

| Workspace | Purpose |
| --- | --- |
| **Arrange** | The Timeline (`ui/timeline/`): arrange clips of pads, patterns and audio on tracks. |
| **Create** | Sound making, with four sub-modes: **Perform** (pads / keys), **Shape** (subtractive synth + Felucca engine editing), **Sequence** (step/pattern sequencer), **Boxes** (FM-1 firmware boxes). |
| **Mix** | 16-channel mixer: faders, pan, mute/solo/arm, 2 send buses, master, insert FX. |

A persistent **transport bar** (play / stop / record, `001.1.1` position readout, BPM 30–300) sits above the workspaces.
**Project**, **Settings** and **Help** are utility destinations. All UI is built from the "Soot" design system
(`ui/theme/`, `ui/components/`: dials, faders, segmented controls, containers, tooltips).

## 2. System overview

```mermaid
flowchart TB
    UI["Compose UI (ui/*)"] --> VM["ViewModels + session stores (project/*)"]
    MIDI["USB MIDI (midi/*)"] --> VM
    VM --> SE["SynthEngine (JNI)"]
    VM --> FB["Fm1NativeBridge (JNI)"]
    VM --> FN["FeluccaNative (JNI)"]
    SE --> AE["C++ AudioEngine"]
    FB --> AE
    FN --> AE
    AE --> INST["Synth / Sampler / Felucca bank"]
    AE --> FM1["9 FM-1 firmware hosts"]
    AE --> MIX["16-track mixer, 2 buses, master"]
    MIX --> OBOE["Oboe output stream"]
    TL["Timeline / Transport (engine/*)"] --> VM
    TL --> AE
    VM --> PERSIST["Project files, Room, DataStore"]
```

Package map (`app/src/main/java/com/jujidaw/`): `audio/` (engine control + per-module backends), `engine/`
(transport, scheduler, live recorder), `midi/`, `model/` (clips, patterns, MIDI targets), `project/` (stores,
persistence, registry), `data/` (Room, DataStore), `ui/` (screens). Native code lives in `app/src/main/cpp/`.

## 3. Native audio engine

* **Stream lifecycle** — `AudioEngineManager` (Kotlin object) starts/stops the Oboe stream, follows sample-rate
  changes, watches audio-device callbacks and restarts the stream when the route changes (e.g. Bluetooth connects).
  `SynthEngine` exposes the JNI surface (`nativeStart`, `nativeNoteOn`, `nativeSetParam`, …).
* **Bluetooth protection** — when a Bluetooth A2DP/BLE output is active the engine applies a conservative soft ceiling
  (≈ 0.86, about −1.3 dBFS, `kBtHeadroom` in `AudioEngine.cpp`) to avoid codec saturation.
* **`AudioEngine`** (`AudioEngine.h/.cpp`) owns the mixer graph: 16 `MixerChannel`s (fader, pan, mute/solo, inserts),
  2 send `Bus`es, a `MasterBus`, a lock-free mixer command queue, an `EventQueue` of scheduled note events, `Transport`,
  `AudioClipPlayer`s for timeline audio clips, an `AudioRecorder`, a SoundTouch-based `TimeStretchWorker`, offline
  WAV render (master or per-track stems) and "Perform FX" (tape stop, bit-crush, filter sweep).
* **Built-in instruments** — `SynthInstrument` (subtractive polyphonic synth with LFOs, modulation matrix, effects and a
  per-pad synth pool for the 32 sampler pads), `SamplerInstrument` (32-pad, two-bank sampler), and `FeluccaSynthHost`
  (six MIT-licensed Felucca engines compiled as three static banks at 44.1 / 48 / 96 kHz).
* **Sound-module registry** — up to `MAX_SOUND_MODULES = 16` `SoundModuleHost`s are registered (Felucca + the FM-1
  boxes, ten today). Each timeline track is routed to the host that `handlesTrack()`.
* Audio-thread rule: render, MIDI dispatch and mixing never allocate, lock, log or call JNI.

## 4. M-VAVE FM-1 firmware boxes

The FM-1 is a hardware groovebox; community firmwares are open source C. Juji DAW runs **unmodified upstream firmware**
inside the app, each as an isolated static library behind one generic host.

### Pieces

* `third_party/<mod>/` — vendored upstream sources (never edited) with `VENDORED.md` (origin, commit, license) and the
  upstream license files.
* `cpp/<mod>/<mod>_bridge.c` — the Juji bridge: includes the upstream sources into one translation unit against a
  simulated HAL, prefixes every global symbol (`<mod>_internal_*`) and exports only `<mod>_juji_*` functions
  (`-fvisibility=hidden`). `check_<mod>_symbols.sh` fails the build if anything else is exported, which is what lets
  all nine cores link into one library without collisions.
* `fm1/Fm1CoreOps.h` — C ABI table every bridge fills in (boot, render, MIDI, panel buttons/keys/encoders, screen, LEDs,
  telemetry, binary state, presets).
* `fm1/Fm1ModuleHost` — one parameterized C++ host for all boxes. Producer-thread calls (UI, JNI) go into lock-free rings;
  the audio thread drains them each block, renders through a `RateAdapter` (firmware native rate → device rate, mixed to
  mono at −6 dB), publishes telemetry (LEDs, BPM, playing, voices) and a triple-buffered 240×240 RGB565 screen frame,
  services binary state save/load, and optionally captures audio for **resample** (record up to 60 s of the box to a WAV
  that can be dropped on a pad or the Timeline). External MIDI-clock sync is generated from the DAW transport.
* Kotlin side — `audio/fm1/Fm1NativeBridge` (JNI facade keyed by `moduleId`), `Fm1DeviceConfig` (labels, encoders, panel
  buttons, capabilities) and one `<Mod>ModuleBackend` per box implementing `SoundModuleBackend` (notes, CC, program change,
  channel snapshot/restore, binary state, presets). Backends are registered in `JujiDawApp.onCreate()` through
  `TrackInstrumentRegistry`.

### Inventory (all 44.1 kHz native)

| Box | `moduleId` | Channels | What it is | Upstream license |
| --- | --- | --- | --- | --- |
| JIANT | `jiant` | 6 | 6-track FM, analog, Drum-X & vocal groovebox | GPL-3.0-only |
| FiMba-1 | `fimba` | 1 | Modal kalimba & granular cloud | GPL-3.0-only |
| X0X | `x0x` | 5 | 909 + 808 drums, dual 303 bass, break slicer | GPL-3.0-only |
| Hortator | `hortator` | 8 | 8-track drum & ACID groovebox | GPL-3.0-only |
| sloopDX | `dxsloop` | 4 | Triple 6-op DX7 FM synth + 16-sound FM drums | GPL-3.0-only |
| AMB-1 | `amb` | 1 | Generative ambient machine | MPL-2.0 |
| FMini-1 | `fmini` | 1 | Minimoog-style 12-voice synth with ARP/SEQ/FX | GPL-3.0-only |
| CoralFlower | `coralflower` | 4 | Chord & botanical FM-1 instrument | GPL-3.0-only |
| ZP-12 | `zp12` | 1 (kit) | 12-bit sampling drum machine: 32 pads, 8 output channels, sequencer, loops, FX sends | GPL-3.0-only |

ZP-12 specifics: MIDI notes 36–67 play pads A1–D8, Program Change 0–15 selects a loop, and Quick CCs edit the pad last hit
(CC 74 cutoff, 71 resonance, 72 decay, 17 tune, 16 drive, 7 level, 10 pan, 93/94/91 chorus/delay/reverb send).

### Boxes UI

`ui/fm1/BoxesScreen.kt` shows a compact summary row with a box dropdown and a channel/mode strip (one chip per channel,
Groovebox / Quick CCs / MIDI tabs). `Fm1GrooveboxView.kt` renders the firmware: the 240×240 screen as the hero, flanked by
**SYNC / RESAMPLE / FULL / PIN** pads; below it an **ENCODERS | PANEL** deck (SELECT / ALGO / PRESET plus four performance
knobs; the panel buttons), and a collapsible 27-key strip. **FULL** hides everything except the screen and panel for
performance. Encoders follow incoming MIDI so the on-screen knobs always mirror what the hardware controller sends.

## 5. Timeline and sequencing

* The **Timeline** (`ui/timeline/`) is a viewport-virtualized arrangement editor. All editing state uses **musical ticks**
  (clips store `startTick`, `durationTicks`, `trackIndex`); pixels exist only for drawing and pointer input.
  `TimelineEditingMath` holds the pure tick↔pixel transforms, snapping, hit-testing and resize math,
  `TimelineGestureState` arbitrates gestures (pinch → delete → resize → clip body → ruler scrub → background), and
  `TimelineEditCommands` / `TimelineEditHistory` make every complete gesture exactly one undo/redo transaction. See
  [`DESIGN.md`](../DESIGN.md) for the contract.
* `TimelineViewModel` owns clip state, autosave hooks, transport coordination and history.
* The **Sequencer** (`ui/sequencer/`) edits step patterns and automation lanes (`AutomationLaneOverlay`); patterns can be
  exploded onto the Timeline. `LivePatternRecorder` captures live-played notes.
* `engine/TransportController` is the app-level transport (play/stop/record, BPM, position, sample-rate conversion);
  `SynthEngineScheduler` converts arrangement events to scheduled native events. FM-1 boxes can follow the transport as
  an external clock.

## 6. MIDI

* `MidiController` discovers USB MIDI devices through Android's `MidiManager`, opens every input port and feeds a
  per-port byte-stream framer (running status, split packets) producing typed messages (note, CC, program change, pitch
  bend, aftertouch, MMC, SysEx buttons, system transport, song select).
* `MidiRouter` resolves each message against stored mappings (`MidiMapping` → `MidiTarget`): synth params, mixer
  channel/send/bus controls, Felucca params, insert-FX params, Perform FX, module CCs, and FM-1 **encoder** and
  **button** targets. Continuous controls are scoped by channel so two knobs on different channels never collide.
* **Banked mappings** — mappings live in banks: `global` (mixer/transport), `subtractive`, `felucca` and one bank per
  firmware box (`moduleId`). The active bank follows the focused box or the active track's sound source, so changing
  engine swaps the controller layout. Banks persist in `MidiMappingStore` (DataStore) across sessions.
* **MIDI Learn** — a reactive learn target is armed from the UI (knobs, encoders, panel buttons, quick CCs); the first
  matching message is captured, replacing conflicting mappings in the same bank. Buttons support hold vs. pulse mode.

## 7. State, persistence and export

* **Registry & stores** — `TrackInstrumentRegistry` maps each track to its sound source (`Subtractive`, `Felucca`,
  `FirmwareModule(moduleId)`) and module backend; `ActiveTrackStore`, `PadSessionStore`, `PadFeluccaSessionStore`,
  `FeluccaTrackSessionStore` and `MixerSessionStore` hold live session state that projects snapshot and restore.
* **Projects** — `ProjectRepository` saves/loads project folders (project JSON via `ProjectModels` /
  `ProjectMigrations`, imported audio clips and pad samples, per-module firmware state under
  `modules/<moduleId>/state.bin`, written atomically), validates audio on load, renames/deletes projects, and exports the
  master mix or per-track stems as WAV. `ProjectAutosave` builds a project from the engine and applies one back.
* **Other storage** — Room (`PresetDatabase`, factory presets seeded on first run), DataStore (settings, MIDI banks).
* **Firmware state** — each FM-1 box serializes to a compact binary blob via `stateSave` / `stateLoad` on the audio thread
  (validated: magic, version, sizes, CRC) so a reopened project resumes the box exactly.

## 8. Build, tests and verification

* Gradle (Kotlin, Compose) + CMake/NDK. Native code is one shared library, `jujisynth`; each firmware core is its own
  static library linked into it.
* **Linux host tests** (`app/src/test/cpp`): configure with
  `cmake -S app/src/test/cpp -B build/cpp-host-test`, then build and run `ctest` — 26 tests: Felucca bank, DSP, a
  sound-module host test per FM-1 box (all nine cores linked together) and a symbol-hygiene test per core. An optional
  `-DFELUCCA_SANITIZE=ON` build adds ASan/UBSan.
* **Kotlin/Android**: JUnit tests in `app/src/test`, Compose and device tests in `app/src/androidTest` (Timeline harness,
  Boxes fullscreen + MIDI, mixer, sequencer, …).
* **Required gates** per change (see [`AGENTS.md`](../AGENTS.md)): `./gradlew testDebugUnitTest`,
  `compileDebugKotlin`, `lintDebug`, `assembleDebug`, plus `connectedDebugAndroidTest` when a device is connected, then
  an independent review before committing.

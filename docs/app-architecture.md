# Juji DAW — How the App Works (Architecture Guide)

_Snapshot of the current codebase (`feat/ui-soot-refactor`). Companion documents: [`DESIGN.md`](../DESIGN.md) (Timeline interaction contract), [`timeline-hardening-plan.md`](timeline-hardening-plan.md), [`plans/timeline-hardening-pending.md`](plans/timeline-hardening-pending.md), [`jiant-groovebox-guide.md`](jiant-groovebox-guide.md), [`upgrades/`](upgrades/)._

## 1. What it is

Juji DAW is an Android music workstation: a Jetpack Compose UI on top of a C++20 real-time stereo audio engine (Oboe).
You build songs by arranging **pads, patterns and audio clips on a Timeline**, playing and sequencing **built-in
instruments** and **13** emulated **M-VAVE FM-1 firmware "boxes"**, mixing everything on a 16-track stereo mixer, and
controlling it all from the touch screen or a USB MIDI controller (with native Android AMidi input).

### Workspaces (top-level navigation)

Defined in [`StudioShellState.kt`](../app/src/main/java/com/jujidaw/ui/main/StudioShellState.kt) and hosted by
[`MainScreen.kt`](../app/src/main/java/com/jujidaw/ui/main/MainScreen.kt).

| Workspace | Purpose |
| --- | --- |
| **Arrange** | The Timeline (`ui/timeline/`): viewport-virtualized clip arrangement with self-documenting track headers and automation lanes. |
| **Create** | Sound making, with four sub-modes: **Perform** (32 pads with group colors & draw-phase hit-flashes), **Shape** (subtractive synth + Felucca + compact single-strip FM-1 toolbar), **Sequence** (step/pattern sequencer), **Boxes** (FM-1 firmware rack with MPC 4×4 pad grid / 27-key strip & Rack Picker). |
| **Mix** | High-density 16-channel stereo mixer: faders, pan, `M / S / R` toggles, 2 send buses, master, insert FX, `AUTO` write toggle, and live dual-bar L/R peak meters. |

A persistent **transport bar** (play / stop / record, `001.1.1` position readout, BPM 30–300, global Undo/Redo cluster) sits above the workspaces.
**Project**, **Settings** and **Help** are utility destinations. All UI is built from the "Soot" design system (`ui/theme/`, `ui/components/`).

## 2. System overview

```mermaid
flowchart TB
    UI["Compose UI (ui/*)"] --> VM["ViewModels + StudioSessionStore (project/*)"]
    AMIDI["Native AMidi Reader (C++)"] --> AE["C++ AudioEngine (Stereo)"]
    MIDI["USB MIDI Manager (midi/*)"] --> AMIDI
    MIDI --> VM
    VM --> SE["SynthEngine (JNI)"]
    VM --> FB["Fm1NativeBridge (JNI)"]
    VM --> FN["FeluccaNative (JNI)"]
    SE --> AE
    FB --> AE
    FN --> AE
    AE --> INST["Synth / Sampler / Felucca bank"]
    AE --> FM1["13 FM-1 hosts (lazy dlopen libfm1_*.so)"]
    AE --> MIX["16-track stereo mixer, 2 buses, master"]
    MIX --> OBOE["Oboe output stream"]
    TL["Timeline / TransportController"] --> AE
    VM --> PERSIST["Project files, Room, DataStore"]
```

## 3. Native audio engine

* **Stream lifecycle** — `AudioEngineManager` manages the Oboe stream, sample-rate changes, and route changes (e.g., Bluetooth).
* **Bluetooth protection** — conservative stereo soft ceiling (`kBtHeadroom`, ≈ −1.3 dBFS) prevents A2DP/BLE codec saturation.
* **`AudioEngine`** (`AudioEngine.h/.cpp`) owns the true stereo mixer graph: 16 stereo `MixerChannel`s with lock-free L/R peak accumulators (bulk 34-float JNI poll), 2 stereo send `Bus`es, stereo `MasterBus`, authoritative `Transport` and tick-to-sample event scheduler, `ArrangementSchedule` (triple-buffered snapshot), live automation playback, `AudioClipPlayer`s, `AudioRecorder`, SoundTouch `TimeStretchWorker`, deterministic `renderOfflineToWav()` sharing `renderBlock()`, and stereo Perform FX (tape stop, bit-crush, filter sweep).
* **Built-in instruments** — `SynthInstrument`, `SamplerInstrument` (32 pads, two banks), and `FeluccaSynthHost` (6 MIT engines across 44.1 / 48 / 96 kHz banks).
* **Audio-thread rule** — zero heap allocations, locks, logging, JNI, or `dlopen` during `renderBlock()` / `processToTracksStereo()` (enforced by `RealtimeSafetyTest`).

## 4. M-VAVE FM-1 firmware boxes (13 cores)

Each unmodified upstream firmware is vendored under `app/src/main/cpp/third_party/<mod>/` with `VENDORED.md` and license files, wrapped in `cpp/<mod>/<mod>_bridge.c` (`<mod>_internal_*` prefixing, exporting only `<mod>_juji_*`), and verified by `check_<mod>_symbols.sh`.

* **Dynamic on-demand loading & lazy lifecycle** — `Fm1ModuleHost` stays `UNINITIALIZED` until first needed, dynamically loading `libfm1_*.so` via `dlopen`/`dlsym` off the audio thread (keeping `libjujisynth.so` at ~1.82 MB). Idle unrouted/unfocused boxes transition to `SLEEPING` while preserving in-memory state.
* **True stereo & multi-bus sub-routing** — Stereo `RateAdapter` preserves full L/R width; multi-bus cores (ZP-12, JIANT, Hortator, LOOM-8) can route individual outputs to separate mixer tracks from a single running instance via `MultiBusRateAdapter`.
* **Off-thread binary state & sample handoff** — `stateSave` / `stateLoad` use a lock-free two-phase atomic handoff with `"FM1S"` header and CRC validation off-thread; SCREW-1 user sample loading uses off-thread `prepareUserSample` + O(1) audio-thread `commitUserSample` pointer swap.
* **Resample-to-Pad / Timeline** — Stopping `RESAMPLE` (or hitting the 60 s cap) opens a Soot-styled **Resample Ready** sheet with audition, trim, 1-tap Pad assignment, and Timeline drop, all undoable through `StudioSessionStore`.

### Inventory (all 44.1 kHz native)

| Box | `moduleId` | Channels | Category | What it is |
| --- | --- | --- | --- | --- |
| JIANT | `jiant` | 6 | GROOVE | 6-track FM, analog, Drum-X & vocal groovebox |
| FiMba-1 | `fimba` | 1 | AMBIENT | Modal kalimba & granular cloud |
| X0X | `x0x` | 5 | DRUMS | 909 + 808 drums, dual 303 bass, break slicer |
| Hortator | `hortator` | 8 | GROOVE | 8-track drum & ACID groovebox |
| sloopDX | `dxsloop` | 4 | SYNTH | Triple 6-op DX7 FM synth + 16-sound FM drums |
| AMB-1 | `amb` | 1 | AMBIENT | Generative ambient machine |
| FMini-1 | `fmini` | 1 | SYNTH | Minimoog-style 12-voice synth with ARP/SEQ/FX |
| CoralFlower | `coralflower` | 4 | SYNTH | Chord & botanical FM-1 instrument |
| ZP-12 | `zp12` | 1 (kit / 8-bus) | DRUMS | 12-bit sampling drum machine (defaults to white-key `PADS` + `LOOPS`) |
| TastyWaves | `tastywaves` | 1 | SYNTH | Community FM-1 synthesizer core |
| Tessera | `tessera` | 4 | AMBIENT | Community FM-1 generative/sequencer core |
| LOOM-8 | `loom` | 8 | GROOVE | 8-track FM-1 groovebox with 8-bus stem routing (`libfm1_loom.so`) |
| SCREW-1 | `screw` | 1 | GROOVE | Chopped & Screwed sampler/deck with streaming WAV user slots (`libfm1_screw.so`, ~96 KB) |

### Boxes UI

`ui/fm1/BoxesScreen.kt` offers a compact control strip with prev/next steppers, the **Firmware Rack Picker** (`Fm1FirmwarePickerDialog` with category filters, 2-column cards, live badges, 1-tap `+ T{n}` attach, pinned USB MIDI footer), channel chips, and **Groovebox / Quick CCs / MIDI** tabs (landscape side rail on wide screens). `Fm1GrooveboxView.kt` pairs the double-buffered 240×240 screen with **SYNC / RESAMPLE / FULL / PIN** pads, **ENCODERS | PANEL** deck, and a collapsible toggleable **27-key keyboard / MPC 4×4 pad grid**.

## 5. Timeline, sequencing & automation

* **Timeline** (`ui/timeline/`) — viewport-virtualized, tick-based arrangement editor (`TimelineEditingMath`, `TimelineGestureState`, `StudioEditHistory`).
* **Authoritative C++ Transport** — `TransportController` acts as a thin command facade + observer over C++ `AudioEngine` so live playback and `renderOfflineToWav()` share the exact same scheduler.
* **Live Automation Recording** — `AutomationRecorder` captures touch and USB MIDI changes during playback/recording with tick/delta thinning, punch-overwrite, loop-wrap splitting, and single-command undo.

## 6. MIDI

* **Native AMidi fast path** — Kotlin `MidiManager` opens USB devices and hands them to C++ (`AMidiDevice_fromJava` / `AMidiOutputPort_receive`), feeding a dedicated lock-free SPSC ring into `AudioEngine`.
* **Banked mappings & Learn** — `MidiRouter` maintains `global`, `subtractive`, `felucca`, and per-`moduleId` banks persisted in DataStore, synced to C++ via triple-buffered snapshots. Throttled telemetry mirrors hardware encoders on-screen and powers MIDI Learn.

## 7. State & persistence

* **`StudioSessionDocument` + `StudioSessionStore`** — single immutable source of truth with unified document-level undo/redo (`StudioEditHistory`) and gesture coalescing. Legacy stores delegate cleanly.
* **`ProjectRepository` & `ProjectAutosave`** — atomic project JSON, audio clips, pad samples, and per-box `modules/<moduleId>/state.bin` (`"FM1S"` + CRC).
* **Room & DataStore** — factory presets (`PresetDatabase`), settings, and MIDI mapping banks.

## 8. Build, tests and verification

* **Native architecture** — `libjujisynth.so` (~1.82 MB) loads per-firmware `libfm1_*.so` shared libraries dynamically on demand.
* **Linux host suite** (`app/src/test/cpp`): **41 `ctest` cases** (Felucca banks, DSP, all 13 FM-1 host & symbol-hygiene tests, `midi_stream_parser`, `transport_scheduler`, `Fm1MultiBusTest`, `automation_playback`, `realtime_safety`, `golden_master_render`, `stereo_metering`). Verified with both `-DFELUCCA_SANITIZE=ON` and `OFF`.
* **Kotlin/Android**: JUnit unit tests in `app/src/test`, Compose/device tests in `app/src/androidTest`.
* **Required gates** (see [`AGENTS.md`](../AGENTS.md)): `./gradlew testDebugUnitTest compileDebugKotlin lintDebug assembleDebug` (+ `connectedDebugAndroidTest` when ADB has a device), independent adversarial review, and explicit-path conventional commits.

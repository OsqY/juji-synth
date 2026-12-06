# Impact Analysis

- `FactoryPresetSeeder.kt`: canonical preset data and missing-name selection.
- `PresetDatabase.kt`: read existing names before insertion.
- `JujiDawApp.kt`: reconcile factory presets on every startup.
- `PresetBrowser.kt`: reuse canonical fallback and allow category tabs to scroll.
- `FactoryPresetSeederTest.kt`: deterministic catalog contract.

No database schema, JNI, native DSP, project serialization, or user-owned dirty files are changed. The main residual risk is subjective sound quality until later device audition.


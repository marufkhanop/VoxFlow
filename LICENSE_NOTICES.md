# Open-Source License Notices — VoxFlow

## TinyASR Core Engine (`dkaraush/tinyasr` via `ampl0/tinyasr`)
- Engine static library: `app/src/main/cpp/prebuilt/arm64-v8a/libtinyasr.a`
- Upstream source & header: `third_party/tinyasr/` (commit `e034289132667fa8e87dd8d474a4dc59d447b2dc`)
- Reference Android integration: https://github.com/ampl0/tinyasr
- Upstream engine: https://github.com/dkaraush/tinyasr
- **License: GNU General Public License v3.0 or later (GPL-3.0-or-later)** — full text in `third_party/tinyasr/LICENSE`.
- **Distribution notice:** Because `libtinyasr.a` is statically linked into `libtinyasr_jni.so`, redistributing APKs built from this project requires complying with GPL-3.0-or-later for the combined work (including providing corresponding source code and license text).

## Silero VAD (`silero_vad.onnx`)
- License: **MIT License** (imported at runtime by the user; not bundled in the APK).

## AndroidX, Kotlin, Jetpack Compose, Room
- Licensed under **Apache License 2.0**.

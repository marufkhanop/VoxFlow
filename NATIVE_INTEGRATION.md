# VoxFlow Native TinyASR Integration

VoxFlow now integrates and builds the **real ARM64 TinyASR engine** (`libtinyasr_jni.so`) directly via Gradle + CMake, following [`ampl0/tinyasr`](https://github.com/ampl0/tinyasr) and [`dkaraush/tinyasr`](https://github.com/dkaraush/tinyasr).

## Architecture
- `app/src/main/cpp/prebuilt/arm64-v8a/libtinyasr.a`: real compiled ARM64 static library from upstream `dkaraush/tinyasr` (all 18 C API symbols verified via `llvm-nm`).
- `third_party/tinyasr/`: pinned upstream Rust source, `include/tinyasr.h`, and GPL-3.0 `LICENSE`.
- `app/src/main/cpp/tinyasr_jni.c`: native C JNI bridge targeting `com.example.core.speech.TinyAsrNativeBridge` (no `JNI_OnLoad`, no Telegram class dependencies, big-core CPU affinity pinning, thread-local `tinyasr_load` error reporting).
- `app/src/main/cpp/CMakeLists.txt`: compiles `libtinyasr_jni.so` with `-Wl,-z,max-page-size=16384` (Android 15/16 16 KB page alignment), `--gc-sections`, and `--exclude-libs,ALL`.
- `scripts/build-engine.sh`: reproduces `libtinyasr.a` from the pinned upstream commit (`e034289132667fa8e87dd8d474a4dc59d447b2dc`) when Rust/`rustup` are installed.

## App Build Configuration
- `ndkVersion = "27.0.12077973"`
- `cmake` version `3.22.1`
- `abiFilters += listOf("arm64-v8a")`
- `androidResources.noCompress += listOf("tzf", "bin", "onnx")`
- `packaging.jniLibs.useLegacyPackaging = true`

## Runtime Requirements
1. Run on an **ARM64 (`arm64-v8a`) Android device**.
2. In **Models**, import both:
   - An uncompressed or gzipped TinyASR `.tzf` / `.tzf.gz` language pack (TZF1–TZF6)
   - **`silero_vad.onnx`** (required alongside `.tzf` by `tinyasr_load`)
3. Activate both — VoxFlow loads them into `libtinyasr_jni.so` on its dedicated engine thread and runs full-context beam inference (`tinyasr_file_new` / `tinyasr_file_next`, beam width 4).

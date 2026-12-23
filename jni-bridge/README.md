# Mod-side JNI bridge for AeroVM

`../native` is the independent **AeroVM** pure-C11 project. It intentionally exports
**no JNI symbols**, and the mod does not modify it. This directory is the mod-owned
adapter that exports the legacy `com.ocriscv.*` JNI ABI (275 methods) on top of
AeroVM:

- `src/ocriscv_jni_bridge.c` includes AeroVM's `src/aerovm_core.c` read-only in its
  translation unit (to access AeroVM's internal VM/CPU state layout) and layers the
  CPU, platform, and media JNI entry points on top.
- `src/ocriscv_jni_cpu.h`, `src/ocriscv_jni_platform.h` — the existing CPU/platform
  JNI wrappers ported to AeroVM's `aerovm_*` API.
- `src/ocriscv_jni_media.h` — H.264 (`NativeVideoBridge`) and Opus
  (`NativeAudioBridge`) JNI wrappers around AeroVM's public codec API.
- `src/ocriscv_fdt_compat.c` — preserves the mod's pre-rebrand FDT model/compatible
  strings and phandle layout so guest firmware and existing Java fallback stay
  bit-compatible.
- `src/ocriscv_slice_compat.h` — mod-side copy of AeroVM's `run_hart_slice_core_raw()`
  with the 1-instruction JIT partial-tail gate restored (`budget > 0` instead of
  `budget > 1`), matching the legacy JNI zero-fallback contract.
- The JNI CSR shadow (`jni_csrs` / active flag, removed from AeroVM) is maintained
  per hart in the bridge and packed/applied at every JNI slice and MMIO boundary.

## Build

AeroVM objects are built **out of tree** under `jni-bridge/build/<arch>/aerovm/`;
no file under `../native` is modified.

```bash
make linux JAVA_HOME_LINUX=/path/to/jdk            # host Linux arch
make linux-x86_64 JAVA_HOME_LINUX=/path/to/jdk
make linux-aarch64 JAVA_HOME_LINUX=/path/to/jdk    # cross via aarch64-linux-gnu-gcc
make windows JAVA_HOME_LINUX=/path/to/jdk          # cross via x86_64-w64-mingw32-gcc
make verify JAVA_HOME_LINUX=/path/to/jdk           # count 275 Java_* exports
```

`JAVA_HOME_LINUX` must point at a JDK containing `include/jni.h`. Outputs replace
the bundled binaries under `../src/main/resources/assets/ocriscv/natives/`.

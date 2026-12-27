#!/usr/bin/env python3
"""Run Rust unit tests and cross-compile libreader_ir.so for Android arm64-v8a."""

import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RUST_DIR = ROOT / "rust"
JNI_LIBS_ARM64 = ROOT / "feature" / "reader" / "src" / "main" / "jniLibs" / "arm64-v8a"
NDK_ROOT = Path("/opt/homebrew/share/android-commandlinetools/ndk/27.2.12479018")
TOOLCHAIN_BIN = NDK_ROOT / "toolchains" / "llvm" / "prebuilt" / "darwin-x86_64" / "bin"


def run(cmd, cwd=RUST_DIR, env=None):
    print(f"+ {' '.join(cmd)}", flush=True)
    subprocess.run(cmd, cwd=cwd, env=env, check=True)


def main():
    env = os.environ.copy()
    cargo_bin = str(Path.home() / ".cargo" / "bin")
    env["PATH"] = f"{cargo_bin}:{TOOLCHAIN_BIN}:{env.get('PATH', '')}"

    # 1. Host unit tests for reader-ir and reader-parser
    run(["cargo", "test", "-p", "reader-ir", "-p", "reader-parser"], env=env)

    # 2. Cross-compile reader-jni for aarch64-linux-android (API 26 = minSdk)
    linker = TOOLCHAIN_BIN / "aarch64-linux-android26-clang"
    ar = TOOLCHAIN_BIN / "llvm-ar"
    if not linker.exists():
        # Try darwin-arm64 fallback if NDK ships arm64 prebuilt
        alt_bin = NDK_ROOT / "toolchains" / "llvm" / "prebuilt" / "darwin-arm64" / "bin"
        if (alt_bin / "aarch64-linux-android26-clang").exists():
            linker = alt_bin / "aarch64-linux-android26-clang"
            ar = alt_bin / "llvm-ar"
        else:
            raise FileNotFoundError(f"NDK clang linker not found at {linker}")

    env["CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"] = str(linker)
    env["CARGO_TARGET_AARCH64_LINUX_ANDROID_AR"] = str(ar)
    env["CC_aarch64_linux_android"] = str(linker)
    env["AR_aarch64_linux_android"] = str(ar)
    env["RUSTFLAGS"] = "-C link-arg=-Wl,-z,max-page-size=16384"

    run(
        [
            "cargo",
            "build",
            "-p",
            "reader-jni",
            "--release",
            "--target",
            "aarch64-linux-android",
        ],
        env=env,
    )

    built_so = RUST_DIR / "target" / "aarch64-linux-android" / "release" / "libreader_ir.so"
    if not built_so.exists():
        raise FileNotFoundError(f"Expected .so not found at {built_so}")

    JNI_LIBS_ARM64.mkdir(parents=True, exist_ok=True)
    dest = JNI_LIBS_ARM64 / "libreader_ir.so"
    shutil.copy2(built_so, dest)
    size_kb = dest.stat().st_size / 1024.0
    print(f"Copied {dest} ({size_kb:.1f} KB)", flush=True)


if __name__ == "__main__":
    main()

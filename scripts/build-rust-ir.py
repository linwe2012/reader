#!/usr/bin/env python3
"""Run Rust unit tests (across feature sets), verify crates.io packaging, and cross-compile libreader_ir.so."""

import os
import platform
import shutil
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RUST_DIR = ROOT / "rust"
JNI_LIBS_ARM64 = ROOT / "feature" / "reader" / "src" / "main" / "jniLibs" / "arm64-v8a"
def resolve_ndk_root() -> Path:
    env_ndk = os.environ.get("ANDROID_NDK_HOME", "").strip()
    if env_ndk and Path(env_ndk).is_dir():
        return Path(env_ndk)
    default_ndk = Path("/opt/homebrew/share/android-commandlinetools/ndk/27.2.12479018")
    if default_ndk.is_dir():
        return default_ndk
    ndk_parent = Path("/opt/homebrew/share/android-commandlinetools/ndk")
    if ndk_parent.is_dir():
        candidates = sorted((p for p in ndk_parent.iterdir() if p.is_dir()), reverse=True)
        if candidates:
            return candidates[0]
    return default_ndk


NDK_ROOT = resolve_ndk_root()
TOOLCHAIN_BIN = NDK_ROOT / "toolchains" / "llvm" / "prebuilt" / "darwin-x86_64" / "bin"


def run(cmd, cwd=RUST_DIR, env=None):
    print(f"+ {' '.join(cmd)}", flush=True)
    subprocess.run(cmd, cwd=cwd, env=env, check=True)


def main():
    env = os.environ.copy()
    cargo_bin = str(Path.home() / ".cargo" / "bin")
    env["PATH"] = f"{cargo_bin}:{TOOLCHAIN_BIN}:{env.get('PATH', '')}"

    is_ci = env.get("CI", "").lower() == "true"
    target_dir_env = env.get("CARGO_TARGET_DIR", "").strip()
    if target_dir_env:
        target_dir = Path(os.path.expanduser(target_dir_env))
    elif platform.system() == "Darwin" and not is_ci:
        target_dir = Path.home() / "Library" / "Caches" / "reader" / "cargo-target"
        env["CARGO_TARGET_DIR"] = str(target_dir)
    else:
        target_dir = RUST_DIR / "target"

    # 1. Host unit & integration tests across workspace and feature configurations
    run(["cargo", "test", "--workspace"], env=env)
    run(["cargo", "test", "-p", "reader-ir", "--no-default-features", "--lib"], env=env)
    run(["cargo", "test", "-p", "reader-ir", "--all-features", "--lib"], env=env)

    # 2. Verify crates.io package build (dry-run packaging check)
    run(["cargo", "package", "-p", "reader-ir", "--allow-dirty"], env=env)

    # 3. Cross-compile reader-jni for aarch64-linux-android (API 26 = minSdk)
    linker = TOOLCHAIN_BIN / "aarch64-linux-android26-clang"
    ar = TOOLCHAIN_BIN / "llvm-ar"
    if not linker.exists():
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

    built_so = target_dir / "aarch64-linux-android" / "release" / "libreader_ir.so"
    if not built_so.exists():
        raise FileNotFoundError(f"Expected .so not found at {built_so}")

    JNI_LIBS_ARM64.mkdir(parents=True, exist_ok=True)
    dest = JNI_LIBS_ARM64 / "libreader_ir.so"
    shutil.copy2(built_so, dest)
    size_kb = dest.stat().st_size / 1024.0
    print(f"Copied {dest} ({size_kb:.1f} KB)", flush=True)


if __name__ == "__main__":
    main()

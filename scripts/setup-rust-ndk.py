#!/usr/bin/env python3
import os
import subprocess
import sys

env = os.environ.copy()
env["PATH"] = os.path.expanduser("~/.cargo/bin") + ":/opt/homebrew/bin:" + env.get("PATH", "")
sdk_root = "/opt/homebrew/share/android-commandlinetools"
env["ANDROID_HOME"] = sdk_root
env["ANDROID_SDK_ROOT"] = sdk_root

print("=== Installing Rust aarch64-linux-android target ===")
r1 = subprocess.run(["rustup", "target", "add", "aarch64-linux-android"], env=env)
if r1.returncode != 0:
    sys.exit(r1.returncode)

ndk_dir = os.path.join(sdk_root, "ndk")
if os.path.isdir(ndk_dir) and os.listdir(ndk_dir):
    print("NDK already installed:", os.listdir(ndk_dir))
else:
    print("=== Installing Android NDK 27.2.12479018 via sdkmanager ===")
    sdkmanager = os.path.join(sdk_root, "cmdline-tools", "latest", "bin", "sdkmanager")
    r2 = subprocess.run(
        [sdkmanager, f"--sdk_root={sdk_root}", "ndk;27.2.12479018"],
        input="y\ny\ny\n",
        text=True,
        env=env,
    )
    if r2.returncode != 0:
        sys.exit(r2.returncode)

print("=== Done ===")
print("NDK versions:", os.listdir(ndk_dir) if os.path.isdir(ndk_dir) else "none")

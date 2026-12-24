"""Builds ngram-core for Android into TMessagesProj/jniLibs. Usage: python Tools/ngram/rust.py   (from the repository root)

Needs Rust with the Android targets and the NDK (ANDROID_NDK_HOME, or the newest one inside ANDROID_HOME).
Regular builds use the committed libraries, so Rust is needed only after a change in ngram-core.
"""
import glob
import os
import shutil
import subprocess
import sys

TARGETS = {
    "arm64-v8a": ("aarch64-linux-android", "aarch64-linux-android24-clang"),
    "armeabi-v7a": ("armv7-linux-androideabi", "armv7a-linux-androideabi24-clang"),
    "x86_64": ("x86_64-linux-android", "x86_64-linux-android24-clang"),
    "x86": ("i686-linux-android", "i686-linux-android24-clang"),
}

ndk = os.environ.get("ANDROID_NDK_HOME") or sorted(glob.glob(os.path.join(os.environ["ANDROID_HOME"], "ndk", "*")), key=lambda p: [int(x) for x in os.path.basename(p).split(".")])[-1]
clang = glob.glob(os.path.join(ndk, "toolchains", "llvm", "prebuilt", "*", "bin"))[0]
cargo = os.environ.get("CARGO_HOME") or os.path.join(os.path.expanduser("~"), ".cargo")
home = os.path.expanduser("~")

env = dict(os.environ)
# 16 KB pages for new devices; no paths of the build machine inside the library
flags = ["-Clink-arg=-Wl,-z,max-page-size=16384", f"--remap-path-prefix={os.path.abspath('.')}=ngram", f"--remap-path-prefix={cargo}=cargo", f"--remap-path-prefix={home}=home"]
env["CARGO_ENCODED_RUSTFLAGS"] = "\x1f".join(flags)
command = ["cargo", "build", "--release"]
for triple, linker in TARGETS.values():
    env[f"CARGO_TARGET_{triple.upper().replace('-', '_')}_LINKER"] = os.path.join(clang, linker + (".cmd" if os.name == "nt" else ""))
    command += ["--target", triple]
# one call for all targets lets cargo compile them side by side
subprocess.run(command, cwd="ngram-core", env=env, check=True)
for abi, (triple, _) in TARGETS.items():
    out = f"TMessagesProj/jniLibs/{abi}"
    os.makedirs(out, exist_ok=True)
    shutil.copy(f"ngram-core/target/{triple}/release/libngram_core.so", out)
    print(abi, os.path.getsize(f"{out}/libngram_core.so") // 1024, "KB", file=sys.stderr)

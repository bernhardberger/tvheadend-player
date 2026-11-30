#!/usr/bin/env python3
"""Offline FFmpeg video rebuild; writes candidates under build/, never updates pins."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile

ROOT = Path(__file__).resolve().parent
SHARED_SOURCE = ROOT.parent / "decoder-ffmpeg"
TARGETS = {
    "arm64-v8a": "aarch64-linux-android",
    "armeabi-v7a": "armv7a-linux-androideabi",
    "x86": "i686-linux-android",
    "x86_64": "x86_64-linux-android",
}


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, default=Path("/opt/android-sdk/ndk/26.1.10909125"))
    parser.add_argument("--reproduce-arm64", action="store_true",
                        help="rebuild only arm64-v8a in fresh scratch and compare to build/native")
    args = parser.parse_args()
    provenance = json.loads((ROOT / "provenance.json").read_text())
    shared = json.loads((SHARED_SOURCE / "provenance.json").read_text())
    source = SHARED_SOURCE / shared["sourceArchive"]
    if (source.name != provenance["sourceArchive"]
            or sha256(source) != shared["sourceArchiveSha256"]
            or shared["sourceArchiveSha256"] != provenance["sourceArchiveSha256"]):
        raise SystemExit("Corresponding-source SHA-256 or archive name mismatch")
    ndk = args.ndk.resolve()
    if f"Pkg.Revision = {provenance['ndk']}" not in (ndk / "source.properties").read_text().splitlines():
        raise SystemExit(f"Rebuild requires the recorded NDK {provenance['ndk']}")
    compiler_dir = ndk / f"toolchains/llvm/prebuilt/{provenance['host']}/bin"
    env = {key: os.environ[key] for key in ("HOME",) if key in os.environ}
    env.update(PATH=f"{compiler_dir}:/usr/bin:/bin", LC_ALL="C", TZ="UTC", SOURCE_DATE_EPOCH="0")
    compiler_version = subprocess.check_output(
        ["clang", "--version"], env=env, text=True,
    ).splitlines()[0]
    if compiler_version != provenance["compiler"]:
        raise SystemExit(f"Unexpected compiler: {compiler_version}")

    native = ROOT / "build/native"
    work = ROOT / "build/native-reproduce-arm64" if args.reproduce_arm64 else native
    if work.exists():
        raise SystemExit(f"{work.relative_to(ROOT)} already exists; preserve/move earlier evidence before rebuilding")
    baseline = native / "jniLibs/arm64-v8a/libffmpegvideo.so"
    if args.reproduce_arm64 and not baseline.is_file():
        raise SystemExit("Build the original arm64-v8a candidate before comparing")
    work.mkdir(parents=True)
    with tarfile.open(source, mode="r:xz") as archive:
        archive.extractall(work, (member for member in archive if member.name.startswith("ffmpeg/")),
                           filter="data")
    if (work / "ffmpeg/RELEASE").read_text().strip() != provenance["ffmpegReleaseFile"]:
        raise SystemExit("Unexpected FFmpeg source release")

    for abi, target in TARGETS.items():
        if args.reproduce_arm64 and abi != "arm64-v8a":
            continue
        obj = work / "obj" / abi
        obj.mkdir(parents=True)
        cc = f"{target}{provenance['androidApi']}-clang"
        config = provenance["configureFlags"]
        configured = subprocess.run([
            "../../ffmpeg/configure",
            *(flag.format(cc=cc) for flag in config["common"]),
            *config[abi],
        ], cwd=obj, env=env, check=True, timeout=180, text=True, stdout=subprocess.PIPE)
        print(f"{abi} configure:\n{configured.stdout}", flush=True)
        if "License: LGPL version 2.1 or later" not in configured.stdout.splitlines():
            raise SystemExit(f"{abi}: configured FFmpeg license is not LGPL-2.1-or-later")
        codecs = re.findall(r"&ff_(\w+)_decoder,", (obj / "libavcodec/codec_list.c").read_text())
        if sorted(codecs) != provenance["decoders"]:
            raise SystemExit(f"{abi}: unexpected configured decoders: {codecs}")
        subprocess.run(["nice", "make", f"-j{provenance['makeJobs']}",
                        "libavcodec/libavcodec.a", "libavutil/libavutil.a"],
                       cwd=obj, env=env, check=True, timeout=900)

        output = work / "jniLibs" / abi / "libffmpegvideo.so"
        output.parent.mkdir(parents=True)
        command = [
            cc, "-shared", "-fPIC", "-O2", "-std=c11", "-fvisibility=hidden",
            "-Wl,-soname,libffmpegvideo.so", "-Wl,--no-undefined", "-Wl,--exclude-libs,ALL",
            # Drop path-dependent FFmpeg DWARF before LLD computes the build ID.
            "-Wl,-z,max-page-size=16384", "-Wl,--strip-debug", "-Wl,--build-id=sha1",
            f"-ffile-prefix-map={ROOT}=.", "-I.", "-I../../ffmpeg",
            str(ROOT / "src/main/jni/ffmpeg_video_jni.c"),
            "libavcodec/libavcodec.a", "libavutil/libavutil.a", "-llog", "-lm",
            "-o", str(output),
        ]
        if abi == "arm64-v8a":
            # Bind internal FFmpeg references locally, as in the audio extension.
            command.append("-Wl,-Bsymbolic")
        subprocess.run(command, cwd=obj, env=env, check=True, timeout=120)
        subprocess.run(["llvm-strip", "--strip-unneeded", str(output)],
                       env=env, check=True, timeout=60)
        shutil.rmtree(obj)
        print(f"{abi} {sha256(output)} ({output.stat().st_size} bytes)", flush=True)
        if args.reproduce_arm64:
            if sha256(output) != sha256(baseline):
                raise SystemExit("arm64-v8a reproducibility check failed: SHA-256 differs")
            print("arm64-v8a reproducibility check passed: SHA-256 matches", flush=True)
    print(f"Candidates built in {work / 'jniLibs'}; compare to pinned src/main/jniLibs before adoption")


if __name__ == "__main__":
    main()

# App-owned FFmpeg video decoder

This module supplies H.264 and MPEG-2 software decoding for the touch app only.
It is not a dependency of the Android TV app and does not replace the TV
playback path or the separate FFmpeg audio extension. The decoder passes the
interlacing, field order, colour range and matrix of each picture to the caller
alongside its YUV planes and presentation timestamp. An intact picture in an
unsupported pixel format reports a playback error; damaged pictures are skipped.
At end of stream (including decoder reinitialization on format change), it
returns delayed pictures before signaling EOS. A seek flushes the codec and
cancels any pending drain.

## Provenance and licenses

`provenance.json` records the shared source archive, toolchain, configure flags,
and shipped hashes and sizes for all four ABIs. The unchanged FFmpeg 6.0.2
source and its license files are in `../decoder-ffmpeg/ffmpeg-media3-1.11.1-sources.tar.xz`.
The rebuild uses only static avcodec and avutil, enables only H.264 and MPEG-2
decoders, and does not enable GPL or nonfree FFmpeg components. FFmpeg's
LGPL-2.1-or-later terms apply; the combined Player distribution remains GPLv3.

## Offline rebuild

Requirements: Linux x86-64, Python 3.11+ with xz support, bash, make, and Android
NDK **26.1.10909125** (clang 17.0.2). Use `--ndk PATH` if the NDK is not under
`/opt/android-sdk/ndk/`. No network access is used.

```sh
python3 decoder-ffmpeg-video/rebuild.py
python3 decoder-ffmpeg-video/rebuild.py --reproduce-arm64
```

The script verifies the shared archive hash before extraction and checks the
configured decoders and license for each ABI. It builds against Android API 28,
keeps ARM NEON, disables x86 assembly, and links the shared library with a 16 KiB
maximum ELF page size. `rebuild.py` records the JNI link and strip commands.

The first command writes candidates under `build/native/jniLibs/` and prints
their hashes. The second uses a fresh `build/native-reproduce-arm64/` directory
and compares its arm64-v8a build to the first. Neither command overwrites an
earlier build or updates pins. Gradle builds consume the pinned
`src/main/jniLibs/` files without requiring the NDK.

## Gates and release boundary

`tools/check-native-libs` checks the shared source hash, video decoder inventory,
all four video library hashes and sizes, and 16 KiB ELF load alignment on the
two 64-bit ABIs even in `--staged-sdk` mode. This does not verify touch APK packaging or
physical playback. Distribution remains behind the signed-release provenance
gate, including the corresponding source and license obligations.

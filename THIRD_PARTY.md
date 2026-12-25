# Third-party notices

The HyperZebra source code is released under the [MIT License](LICENSE.txt).
The desktop application jar builds from this repository's Java sources and
translation catalogs with the JDK alone; no third-party jars are needed for
that build. The one third-party binary it packs is Box2D's prebuilt
WebAssembly module (below). The notices below cover incorporated work,
implementation references, and optional components used by the sources in
this repository.

The Web player, its optional TeaVM compiler, the archive expanders (Peeler.jar,
jLHA.jar), wgpu-native, Tesseract, the Java runtime, and classic Mac runtime
data are separate from the application jar. Their licenses are not replaced by
HyperZebra's MIT License.

## HyperCardPreview (Pierre Lorenzi) — MIT License

The WOBA (HyperCard card/background picture) decoder in
[`src/hypercard/HCData.java`](src/hypercard/HCData.java)
(`readWOBA`, `applyDh`) is a Java port of `decodeLayer` / `applyDx` in
`HyperCardCommon/BitmapLoading.swift`. The project's `StackFormat.md` is also
a reference for the HyperCard stack format.

https://github.com/PierreLorenzi/HyperCardPreview

    MIT License

    Copyright (c) 2021 Pierre Lorenzi

    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in all
    copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
    AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
    SOFTWARE.

## Unicode Character Database mapping table — Unicode License

[`src/formats/MacJapaneseDecoder.java`](src/formats/MacJapaneseDecoder.java)
embeds the differences between Shift-JIS and Apple's
Mac OS Japanese encoding taken from the Unicode Consortium's vendor mapping
table `APPLE/JAPANESE.TXT`.

https://www.unicode.org/Public/MAPPINGS/VENDORS/APPLE/JAPANESE.TXT

    Copyright © 1991-2024 Unicode, Inc. All rights reserved.
    Distributed under the Terms of Use in https://www.unicode.org/copyright.html
    (the Unicode License, https://www.unicode.org/license.txt).

## python-rsrcfork (dgelessus) — MIT License

[`src/formats/MacResourceDecompressor.java`](src/formats/MacResourceDecompressor.java)
reimplements System 7's `dcmp` 0/1/2 compressed
resource formats following the format description published by the
python-rsrcfork project. No code was copied.

https://github.com/dgelessus/python-rsrcfork

## Executor (ARDI / ctm) — MIT License

Some Toolbox behaviour (offscreen GWorld port coordinates, Apple Event handler
table layouts) was checked against the Executor sources and documentation.
No code was copied.

https://github.com/ctm/executor

## Scale2x / EPX — approach only

The "Scale2x+" choice of the smooth zoom
([`src/vm68k/process/SmoothScaler.java`](src/vm68k/process/SmoothScaler.java)) starts from the
published rule of Eric Johnston's EPX, known as Scale2x (Andrea Mazzoleni): a
corner of a pixel takes its two side neighbours' colour when they are alike, the
pixel is not, and neither matches the neighbour across from it. Everything on
top of that rule (likeness by YUV thresholds, rectangle corners kept sharp, 2:1
slopes, area-weighted anti-aliased cuts at 2x/3x/4x directly) was written for
HyperZebra; no Scale2x code (GPL) was copied.

https://www.scale2x.it/algorithm

## LZHUF (Haruyasu Yoshizaki, Haruhiko Okumura) — public domain

The DART disk image decoder
([`src/formats/DartLzh.java`](src/formats/DartLzh.java)) implements LZHUF for
the format's "best" compression, following the public-domain LZHUF.C
algorithm. The DART layout was checked against
[CiderPress II's DART format notes](https://ciderpress2.com/formatdoc/DART-notes.html)
by Andy McFadden. CiderPress II's code was read as a reference, not copied.

## libwebp (Google) — BSD 3-Clause License (the WebP tables)

[`src/media/WebpTables.java`](src/media/WebpTables.java) holds the fixed
tables of VP8 (RFC 6386: the default and update probabilities of the
coefficient tokens, the 4x4 intra mode probabilities, the dequantization
tables) and the VP8L distance map, generated from libwebp's sources. The WebP
decoder ([`src/media/WebpDecoder.java`](src/media/WebpDecoder.java)) is
HyperZebra's own, written after the WebP container, VP8L, and RFC 6386
specifications; libwebp's decoder was read as a reference for its rounding
(the inverse transform, the loop filter, the chroma upsampling, and the YUV to
RGB conversion), so that pictures come out as dwebp shows them.

https://chromium.googlesource.com/webm/libwebp

```
Copyright (c) 2010, Google Inc. All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

  * Redistributions of source code must retain the above copyright
    notice, this list of conditions and the following disclaimer.

  * Redistributions in binary form must reproduce the above copyright
    notice, this list of conditions and the following disclaimer in
    the documentation and/or other materials provided with the
    distribution.

  * Neither the name of Google nor the names of its contributors may
    be used to endorse or promote products derived from this software
    without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

## Box2D 3.1.0 (Erin Catto) — MIT License (in the jar)

The Box2D extension
([`src/extension/box2d/Physics2D.java`](src/extension/box2d/Physics2D.java),
HyperZebra's own 2D physics words such as `physics`, `push2D`, and
`collide2D`) runs [Box2D 3.1.0](https://github.com/erincatto/box2d/tree/v3.1.0),
compiled unchanged to WebAssembly together with HyperZebra's own C boundary
and small C library. The built module,
[`native/box2d/box2d.wasm`](native/box2d/box2d.wasm), goes into the jar as
`extensions/box2d.wasm` and is run by
[`src/extension/WasmVm.java`](src/extension/WasmVm.java). Export for Web
copies it, with Box2D's license, only for a stack that declares the extension.
Box2D's license text is
[`native/box2d/LICENSE-box2d.txt`](native/box2d/LICENSE-box2d.txt)
(Copyright (c) 2022 Erin Catto).

Until December 5, 2026, the extension used the `b2k…` word names of Box2Dxt's
Kit ([xtalk-suite](https://github.com/SethMorrowSoftware/xtalk-suite), MIT
License, Copyright (c) 2026 Seth Morrow and Box2Dxt contributors). None of
Box2Dxt's code was ever part of HyperZebra. HyperZebra now recognizes those
names only to report that they were replaced.

## wgpu-native v29.0.1.1 (the gfx-rs developers) — MIT License or Apache License 2.0 (separate from the source jar)

3D scenes can be drawn on the graphics card with the prebuilt, unchanged
library of [wgpu-native](https://github.com/gfx-rs/wgpu-native) release
v29.0.1.1: Vulkan on Windows and Linux, Metal on the Mac. HyperZebra calls it
through Java's Foreign Function API
([`src/ffm/Wgpu3dRenderer.java`](src/ffm/Wgpu3dRenderer.java)); without it,
the desktop application shows why in place of each 3D scene, and only the
command line draws 3D in Java. The library is not part of this repository or of
`HyperZebra.jar`: the release packages carry it in `wgpu/` beside the jar,
with its license as `wgpu/LICENSE.MIT`. wgpu-native is dual-licensed under the
MIT License and the Apache License 2.0; HyperZebra uses it under the MIT
License (Copyright (c) 2021 The gfx-rs developers). Each library also has
Rust crates (wgpu-core, wgpu-hal, naga and the crates they use) and parts of
the Rust standard library compiled into it, mostly under the MIT License or
the Apache License 2.0, a few under the BSD 3-Clause, ISC, zlib, CC0 or
Unicode licenses. `wgpu/NOTICES.txt` in the release packages lists them and
gives their license texts.

## Archive expanders — separate programs (sources in `expanders/`)

`expanders/peeler/` is a Java port of the Peeler C library
(https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf, MIT License:
[`expanders/peeler/LICENSE`](expanders/peeler/LICENSE). The archives in
`tests/data/archives/` come from Peeler's own test suite, under the same license.

`expanders/jlha/` contains the jLHA library, Copyright (C) 2001-2002 Michel
Ishizuka, under its BSD-style license:
[`expanders/jlha/LICENSE`](expanders/jlha/LICENSE).

## Brotli (the Brotli Authors) — MIT License (`unbrotli.js`)

`tools/wasm-core/web/unbrotli.js`, part of the Web player's page, is
HyperZebra's own decoder and carries Brotli's static dictionary, word
transforms, and context lookup table (https://github.com/google/brotli). The
license is in the first lines of the file.

## Sample stacks — models and voices under other terms

The sample stack Hozuki Night contains 3D models made with Meshy 6 Lite (CC BY
4.0), and Neon Stack contains a singing voice made with VOICEVOX. The credits
and terms are in [`samples/README.md`](samples/README.md) and in the stacks.

## Tesseract OCR — Apache License 2.0 (separate download)

HyperZebra runs Tesseract as a separate process to read text in pictures
(`PictureOcr.java`, `PictureTranslation.java`, `PictTranslation.java`).
[`src/stack/TesseractInstall.java`](src/stack/TesseractInstall.java) can
download it on request from the launcher's Translation settings, or use an
existing installation. Tesseract is not part of `HyperZebra.jar`.

- **macOS**: HyperZebra's Tesseract 5.5.4 download is built from unmodified
  upstream sources and includes these components and their license texts in
  its `licenses/` directory:
  [Tesseract OCR](https://github.com/tesseract-ocr/tesseract/tree/5.5.4)
  ([Apache License 2.0](https://github.com/tesseract-ocr/tesseract/blob/5.5.4/LICENSE)),
  [Leptonica](https://github.com/DanBloomberg/leptonica)
  (BSD 2-Clause License, Copyright (C) 2001-2020 Leptonica), and
  [libpng](https://github.com/pnggroup/libpng)
  (PNG Reference Library License version 2, Copyright (c) 1995-2026 The PNG
  Reference Library Authors and the other holders named in its license).
  The download uses macOS's zlib and C++ runtime libraries, which it does not
  redistribute.
- **Windows**: HyperZebra downloads and opens the
  [UB Mannheim Tesseract installer](https://github.com/UB-Mannheim/tesseract).
  That installer supplies its own components and notices.
- **Linux and other systems**: use the system's Tesseract package.

Language models are downloaded separately from
[tessdata_fast 4.1.0](https://github.com/tesseract-ocr/tessdata_fast/tree/4.1.0)
(Apache License 2.0), or selected from the user's own files. Downloaded models
are stored in the `tessdata/` subfolder of HyperZebra's state directory.

    Licensed under the Apache License, Version 2.0 (the "License");
    you may not use this file except in compliance with the License.
    You may obtain a copy of the License at

        http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.

## TeaVM — Apache License 2.0 (Web player and optional compiler)

[TeaVM 0.14.1](https://github.com/konsoletyper/teavm/tree/0.14.1), Copyright
Alexey Andreev and the TeaVM contributors, is used to compile HyperZebra's
shared HyperTalk core to WebAssembly. TeaVM's
[Apache License 2.0](https://github.com/konsoletyper/teavm/blob/0.14.1/LICENSE)
covers its Java class library compiled into `player.wasm`,
`player-68k.wasm`, `player-classic.wasm` (the 68K and PowerPC emulation
that runs a classic Mac application exported for the browser), and
`player-classic-3d.wasm` (the same with QuickDraw 3D, RAVE and OpenGL), its
`wasm-gc-runtime.min.js`, and the TeaVM compiler jar.

The player files and `TeaVM-LICENSE.txt` are distributed separately in
`Support Files/WebPlayer/`. The optional compiler can be supplied with that
player or downloaded from a matching `web-compiler-<version>` GitHub release;
`WebAotBuild.java` checks the ZIP against the SHA-256 in the player's
`compiler.properties` before installing it. Its `compiler/teavm.jar` also
retains the upstream license information.

HyperZebra changed some of TeaVM's files; the changed files stay under the
Apache License 2.0, and `TeaVM-LICENSE.txt` lists the changes. In the
players, the runtime `wasm-gc-runtime.min.js` skips JavaScript stacks for Java
exceptions, and TeaVM's `java.io.File` keeps dots at the end of a file name
(also in the compiler's `classlib.jar`). In the compiler, `tool.jar` holds
changed copies of TeaVM's `org.teavm.vm.TeaVM` and
`org.teavm.backend.wasm.generate.methods.WasmGCMethodGenerator` and of HPPC's
`org.teavm.hppc.HashContainers` (TeaVM's copy), so that the compiler works on
several methods at once on separate threads.

The Java sources in this repository include web-export integration, but
`build.sh` and `build.ps1` do not build or bundle TeaVM, the Web player, or
the optional compiler into the application jar.

## Java runtime — separate from the source jar

The source jar uses the JDK and Java standard library provided by the user.
The ready-to-use Mac and Windows releases include their own Java runtime and
its upstream legal notices. Those runtime licenses and notices remain in the
runtime's `legal/` directory.

## Apple HyperCard runtime data — separate from the source jar

The complete release distributions include `Support Files/sampleHomeApp`
and its resource fork (`._sampleHomeApp`), a stand-alone runtime made with
HyperCard 2.4.1 (Copyright © 1987-1998 Apple Computer, Inc.). On first setup,
`HomeStack.java` reads its standard icons, sounds, cursors, patterns, and
pictures into the user's Home stack. The separate `home.hzb` template
contains no HyperCard resources. These Apple runtime files and resources
are not included in this source jar and are not covered by HyperZebra's MIT
License.

## Optional external programs

- **[FFmpeg](https://ffmpeg.org/) / FFprobe**: optional, separately installed
  programs, not bundled or linked into the application jar. HyperZebra runs
  them, when they are installed, for:
  - **Export MP4…**
    ([`src/movies/MovieExport.java`](src/movies/MovieExport.java)), which
    needs an FFmpeg built with libx264. Movie buttons in a GIF export are also
    sampled through FFmpeg.
  - MP4 movies in buttons, only where the OS's own decoder helper
    (`hz-video`, macOS and Windows) is not available
    ([`src/media/ButtonVideoTools.java`](src/media/ButtonVideoTools.java)).
  - QuickTime movies and MACE 3:1/6:1 sounds that HyperZebra's own decoders
    cannot read, as a conversion fallback (`TQTMovie.java`,
    `MaceFfmpeg.java`).

  HyperZebra has its own decoders for supported QuickTime formats, MACE
  3:1/6:1, and MP3, so those supported formats do not require FFmpeg. Its
  license depends on the selected build components; see
  [FFmpeg's license information](https://ffmpeg.org/legal.html).
- **User-supplied stacks and classic Mac applications** retain their authors'
  licenses and distribution terms. HyperZebra can also read resources from
  HyperCard files supplied by the user; this does not change ownership of
  those files or resources.

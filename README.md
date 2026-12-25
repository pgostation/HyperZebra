# HyperZebra

HyperZebra is an environment for HyperCard stacks and classic Mac
applications, written in Java for macOS, Windows, and Linux.

The sources in this repository are those of release 3.0.6. The application
version is `longVersion` in `src/core/HZ.java`.

- **HyperCard stacks**: import a stack, browse and edit its cards, and run its
  HyperTalk scripts and XCMD/XFCN externals. HyperZebra keeps HyperCard’s ease
  of use and adds color painting, editable shapes, panels, sprites, 3D, and
  modern data handling such as arrays, JSON, and regular expressions. Its
  scripting language, HyperZebraTalk, is HyperCard 2.x HyperTalk plus these
  extensions.
- **Classic Mac applications**: run supported 68K and PowerPC applications made
  for Mac OS 9 and earlier. HyperZebra emulates the 68K and PowerPC CPUs and
  implements the Mac Toolbox services that applications call (windows, menus,
  QuickDraw, sound, files, QuickTime, 3D) on the host, so no Mac ROM or classic
  Mac OS installation is needed.

[Download HyperZebra](https://github.com/pgostation/HyperZebra/releases) ·
[Website](https://pgostation.github.io/HyperZebra-site/en/) ·
[日本語サイト](https://pgostation.github.io/HyperZebra-site/)

HyperZebra is free to download, and its source code is available under the MIT
License. It is an unofficial compatibility environment and is not affiliated
with, endorsed by, or supported by Apple Inc.

HyperZebra began around 2012 as a HyperCard clone. Version 3 continues it as a
complete rewrite, developed entirely by AI coding agents.

## Features

### HyperCard stacks

- Import HyperCard stacks, including Japanese and other non-English stacks, and
  save them as single-file `.hzb` documents. Stacks can also be exported back
  to HyperCard format, without HyperZebra-only features such as color.
- Create and edit cards, backgrounds, buttons, and fields.
- Paint in color with layers, and draw editable shapes (rectangles, ellipses,
  polygons, curves, text) with gradients, opacity, and rotation. SVG files can
  be imported as shapes.
- Group parts into panels that have their own scripts and data, and show
  fields as tables or outlines. Fields can show ruby (furigana) and typewriter
  text.
- Write scripts in a script editor with live error checking, a command
  reference, and a debugger. HyperZebraTalk adds arrays, dictionaries, JSON,
  regular expressions, web requests, binary data, and image processing.
  Frequently used script blocks can run through the HyperZebraTalk JIT
  compiler.
- Edit a stack’s icons, cursors, sounds, and other resources in the built-in
  resource editor.

### Games, animation, and 3D

- Run a game loop on a card, with sprites, spawned parts, hit tests, a 2D
  camera, tile maps (Tiled and LDtk maps can be imported), way finding,
  particles, touch controls, game controllers, and save data kept apart from
  the stack.
- Write talk, choices, and scene steps as dialogues, and give objects tweens
  and states.
- Mix sounds on named channels with cross-fades, muffling, and reverb.
- Connect stacks with the WebRTC extension for voice calls, chat, and network
  play.
- Use 2D physics from the Box2D extension.
- Put a BGM, sound effects, part motions, and card changes on one timeline.
- Give a card a 3D space: models built from presets or imported from glTF,
  OBJ, and FBX, lights and shadows, cameras that follow a character, your own
  shaders, 3D physics, 3D particles, and 3D sound. The desktop application draws 3D on the graphics
  card through wgpu-native (see Optional runtime components below); the Web
  player draws it with WebGPU, or in Java where the browser has none.
- Import game assets from Godot and Unity projects and asset packs (scenes,
  prefabs, OGG, WebP, PSD, Aseprite, fonts, tile maps).

### Sharing and export

- **Export for Web…** makes a folder that plays the stack in a browser. The
  browser player runs the HyperZebraTalk core as WebAssembly, can include 68K
  XCMD/XFCN support, works on VR headsets through WebXR, and can be installed
  on phones as an app (PWA). Classic Mac applications can also be exported for
  the browser. Browser playback does not save changes back to the stack, and
  its compatibility differs from the desktop application.
- **Export for Godot…** writes a stack as a Godot 4 project, and the project
  can be brought back into the stack.
- **Export MP4…** and **Export GIF…** record a stack as a movie; MP4 export
  needs FFmpeg. VR180 and VR360 movies can be made for Apple Vision Pro.
- **Export for Apple Devices…** writes a visionOS/iOS Xcode project; it needs
  the template files supplied by the Mac release.

### Classic Mac applications

- Run supported 68K and PowerPC applications, including games that use
  QuickDraw 3D, RAVE, or OpenGL (rendered in software).
- Adjust screen size, color depth, zoom, and speed for each application, and
  change the window appearance with Kaleidoscope schemes.
- Exchange text and pictures with the host through the clipboard.
- Open Disk Copy, HFS, HFS Plus, MFS, and ISO disk images, and keep resource
  forks through MacBinary, BinHex, and AppleDouble (`._` files). StuffIt,
  Compact Pro, and LHA archives are expanded by HyperZebra's bundled archive
  expanders.
- Add extensions, control panels, and fonts to a virtual System Folder.
- Play supported QuickTime movies, MACE sounds, and MP3 audio with the built-in
  decoders. An installed FFmpeg can handle additional media conversions.

### General

- Open stacks, applications, and documents from a launcher with a history and
  a dock, several stacks at once, each in its own window.
- Use the interface in English, Japanese, German, French, Spanish, Italian,
  Portuguese, Korean, and Simplified or Traditional Chinese.
- Read HyperZebra Help for stack import, editing, the HyperZebraTalk
  extensions, and the Mac compatibility environment.
- Run stacks without a window from the command line (`hz run`), run
  HyperZebraTalk unit tests (`hz test`), keep stacks in Git as text
  (`hz unpack` / `hz pack`), and let AI assistants work on stacks through the
  MCP server (`hz mcp`). The same commands are available as
  `java -jar HyperZebra.jar run …`, `test …`, and so on.
- Use Tesseract OCR to read text in pictures. Tesseract and its language data
  can be downloaded from the launcher's Translation settings; they are not
  needed to build the application jar.

Compatibility varies by stack, script, and application: HyperTalk and the Mac
Toolbox are covered widely, but not completely.

## Downloads

Ready-to-use packages are available from
[GitHub Releases](https://github.com/pgostation/HyperZebra/releases):

- macOS (Apple silicon or Intel) and Windows (x64) packages include a Java
  runtime, so no separate Java installation is needed.
- The cross-platform jar package, for Linux and other systems, needs Java 17
  or later with desktop support.

Use a release package if you want to run HyperZebra with its supporting files.

This repository contains the sources of the application jar and of the archive
expanders, the tests, and the sample stacks. It does not contain the runtime
data or packaging tools used for the complete release distributions.

## Build from source

### Requirements

- JDK 17 or later, with `java`, `javac`, and `jar` available.
- Bash on macOS or Linux, or PowerShell on Windows.
- No third-party Java libraries or build tools are required.

TeaVM, wgpu-native, Tesseract, and FFmpeg are optional runtime components, not
prerequisites for this jar build. The browser player and its compiler are
built separately and are not generated by `build.sh` or `build.ps1`.

JDK 22 or later also compiles the optional Foreign Function & Memory (FFM)
helpers in `src/ffm/` (game controllers, native file attributes, CoreMIDI, and
3D drawing on the graphics card). These helpers are skipped with older JDKs,
and they are used only when HyperZebra runs on Java 22 or later.
Set `JAVA_HOME` to select the JDK used for the build.

### macOS / Linux

From the repository root:

```sh
./build.sh
```

### Windows

From the repository root in PowerShell:

```powershell
.\build.ps1
```

Both scripts generate `build/HyperZebra.jar`, and the archive expanders in
`build/expanders/`. Besides the compiled classes,
the jar includes:

- the UI translation catalogs from `lang/*.po`;
- the prebuilt Box2D module `native/box2d/box2d.wasm`;
- the Godot runtime from `godot/addon/hyperzebra/`, which
  **Export for Godot…** copies into every exported project.

The application version is defined by `longVersion` in `src/core/HZ.java`.

### Running a source build

The command line works with the jar alone, for example:

```sh
java -jar build/HyperZebra.jar --version
java -jar build/HyperZebra.jar run MyStack.hzb --eval "the number of cards"
```

The desktop application also reads supporting files that are not in this
repository (paint patterns and icons in `resource/`, the Home stack template,
the Web player, wgpu-native). To use the jar with
those files:

1. Extract the portable JAR package of the latest release from
   [GitHub Releases](https://github.com/pgostation/HyperZebra/releases).
2. Replace the extracted package's `HyperZebra.jar` with
   `build/HyperZebra.jar` from this source build.
3. Keep the package's other files together and start it with `sh ./run.sh`
   on macOS/Linux or `run.bat` on Windows.

Use the package of the same version as these sources: **Export for Web…** needs
a player built for them.
The package's `wgpu/` folder holds wgpu-native for 3D on the graphics card (see
below).

The jar build does not create a complete distribution. This repository omits
runtime resources (`resource/`), Home stack data, the Web player, the VS Code
extension, release packaging tools, and the optional native helpers (the MP4
helper `hz-video` and the macOS translation helper). Use a release package
for the complete runtime layout.

## Tests

```sh
./test.sh                  # builds, then runs all tests side by side
./test.sh Paint Sprite     # only the tests with these in their names
```

On Windows, use `.\test.ps1`. Each test's output goes to `build/test-logs/`.
Every test runs with a scratch home folder, so your own HyperZebra settings are
not touched. Window tests need a desktop session. Parts that need Godot, FFmpeg,
Node, or a particular system are skipped where it is missing and listed at the
end of the run.

Five tests need files that are not in this repository (`resource/`, the Home
stack template, and the Web player), and fail without them:
`App68kXcmdsFolderTest`, `BundledHomeTest`, `HzMcpImportExportTest`,
`NavigationTest`, and `PaintRegressionTest`.

### Optional runtime components

**3D on the graphics card.** HyperZebra loads
[wgpu-native](https://github.com/gfx-rs/wgpu-native) v29.0.1.1 through the FFM
helpers when it runs on Java 22 or later. It looks for the library in
`wgpu/<platform>/` beside the jar (for example
`wgpu/wgpu-macos-aarch64/libwgpu_native.dylib`,
`wgpu/wgpu-windows-x86_64-msvc/wgpu_native.dll`, or
`wgpu/wgpu-linux-x86_64/libwgpu_native.so`), or at the path given with
`-Dhz.wgpu.path=<file>`. Without the library, or on Java older than 22, stacks
still open and their scripts still run, but each 3D scene shows why it cannot
be drawn in place of its picture. The command line (for example `run`) needs no
library: it draws 3D in Java.

**Web export.** Export for Web needs the matching player files in
`Support Files/WebPlayer/` beside the runtime jar. These files are supplied by
the release package, not by this source build. If the optional script compiler
is not included, it can be downloaded from the export dialog. Its URL and
SHA-256 come from the player's `compiler.properties`; downloads are published
under tags such as `web-compiler-3.0.6` and checked before installation. The
prebuilt player can be used without installing the compiler.

**Tesseract OCR** runs as a separate program. On macOS, HyperZebra can
download its Tesseract build from a `tesseract-<version>` release; on Windows,
it opens the UB Mannheim installer. On Linux, install the system's Tesseract
package. See [THIRD_PARTY.md](THIRD_PARTY.md) for the components and their
notices.

**FFmpeg** is used, when installed, for MP4 export and as a fallback for media
that HyperZebra's own decoders cannot read.

The optional macOS system-translation and local-AI integration also needs the
separate Swift helper supplied by the Mac release; this source repository
does not build that helper.

Settings and personal data are stored outside the application: in
`~/Library/Application Support/HyperZebra` on macOS, `%LOCALAPPDATA%\HyperZebra`
on Windows, and `$XDG_STATE_HOME/HyperZebra` (default
`~/.local/state/HyperZebra`) on Linux.

## Source layout

| Path | Contents |
| --- | --- |
| [`src/`](src/) | Java application sources, organized by area; see the [source guide](src/README.md) (in Japanese). All classes are in the default package. |
| [`src/core/`](src/core/) | Shared HyperZebraTalk state, models, rendering, and host interfaces used by the desktop application, the command line, and the browser player. |
| [`src/ui/`](src/ui/) | Desktop views, menus, dialogs, and Swing host implementations. |
| [`src/render3d/`](src/render3d/), [`src/scene3d/`](src/scene3d/), [`src/physics3d/`](src/physics3d/) | 3D: models, drawing, and model files (`render3d`); a card's 3D space, its editor, and game-asset import (`scene3d`); 3D physics (`physics3d`). |
| [`src/vm68k/`](src/vm68k/), [`src/ppc/`](src/ppc/) | The 68K and PowerPC machines and their Mac Toolbox. |
| [`src/web/`](src/web/), [`src/godot/`](src/godot/), [`src/movies/`](src/movies/) | Export for Web, Godot projects, and movie export and playback. |
| [`src/cli/`](src/cli/) | The `hz` command line and the MCP server. |
| [`src/ffm/`](src/ffm/) | Optional platform helpers requiring JDK 22 or later. |
| [`tests/`](tests/) | The tests and their data; `test.sh` lists and runs them. |
| [`samples/`](samples/) | Sample stacks; see their [list and credits](samples/README.md). |
| [`expanders/`](expanders/) | The archive expanders Peeler.jar and jLHA.jar, separate programs with their own licenses. |
| [`native/apple/`](native/apple/) | The Xcode template for **Export for Apple Devices…**. |
| [`lang/`](lang/) | UI translation catalogs included in the jar. |
| [`native/box2d/`](native/box2d/) | Prebuilt Box2D 3.1.0 WebAssembly module for the Box2D extension, and its license. |
| [`godot/addon/hyperzebra/`](godot/addon/hyperzebra/) | The Godot runtime (GDScript) included in the jar and copied into exported Godot projects. |
| `build.sh`, `build.ps1` | Build scripts for macOS/Linux and Windows. |
| `test.sh`, `test.ps1` | Test runners for macOS/Linux and Windows. |
| `tools/` | JDK helpers for Windows, the `hz` launcher scripts, the layer check of the build, and what the tests use. |

## License

The source code in this repository is available under the
[MIT License](LICENSE.txt). Some sample stacks carry models and voices under
other terms: see [samples/README.md](samples/README.md). The archive expanders
have their own licenses in `expanders/`.
See [THIRD_PARTY.md](THIRD_PARTY.md) for third-party notices.

Stacks and classic Mac applications have their own authors and terms of use
and distribution.

Macintosh, HyperCard, HyperTalk, Mac, macOS, QuickDraw, and QuickTime are
trademarks of Apple Inc., registered in the U.S. and other countries. Other
product names are trademarks of their respective owners.

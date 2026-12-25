# src/ — HyperZebra のソース

分野ごとのフォルダに分けて置いている。Java のパッケージは使っておらず、どのファイルも
デフォルトパッケージのまま(パッケージ非公開のメンバーをフォルダをまたいで使っている)。
フォルダは整理のためだけのもので、ファイルを別のフォルダへ移してもコードは変えなくてよい。
ただしフォルダは下の「層」を決めるので、移すとそのファイルの層が変わることがある。
`build.sh` / `build.ps1` は `src/` の下の `*.java` を全部
(`src/ffm` を除いて)コンパイルする。

| フォルダ | 中身 | 主なファイル |
|---|---|---|
| `app/` | 起動、アプリ全体の設定・状態、サンドボックス、UI言語、終了処理、ゲームパッド、複数のスタックを同時に動かす環境([MULTI-STACK-ja.md](../MULTI-STACK-ja.md)) | HyperZebra, PCARD, StackSpaces, StackSpace, OwnWindows, Sandbox, International, QuitSequence |
| `launcher/` | ランチャーのウインドウと、そこから開く設定・情報ダイアログ | GLauncher, LauncherStore, GPreferencesDialog, GHelpWindow |
| `stack/` | スタックのモデル(スタック/カード/背景/部品)と読み書き・保存。macOS の翻訳機能での翻訳(`Translation`: 訳のキャッシュと補助プログラム hz-translate。スタックも VM のプログラムも使う) | OStack, OCard, OButton, OField, XMLRead, XMLwrite, StackBundle, Translation, StackTranslation |
| `hypercard/` | 本物の HyperCard スタック(.stak)の読み込み・書き出しと文字コード | HCData, HCConvert, HCExport, StackEncodingDetector |
| `hypertalk/` | HyperTalk インタプリタと、そのコマンド・関数の実装。JIT が使うクラスファイルの書き出し(`JitClassFile`、PowerPC の JIT も使う) | TTalk, TUtil, TXcmd, TSound, TalkRegex, JitClassFile |
| `script/` | スクリプトエディタ、デバッガ、メッセージ/変数ウォッチャー、クイックリファレンス | ScriptEditor, ScriptLint, ScriptDebugger |
| `ui/` | カードウインドウまわりの画面:メニュー、メッセージボックス、ツールパレット、ダイアログ、視覚効果 | GUI, GMenu, GMsg, GToolBar, VEffect |
| `paint/` | ペイントツール、レイヤー、フィルタ、ペイント用パレット | PaintTool, PaintFilter, PaintLayer, GPaintPalette |
| `shape/` | ベクターシェイプ(SVG)の編集 | ShapeTool, ShapeEditor, ShapeSvg, SvgFilter |
| `resedit/` | リソースエディタ(ResEdit 風)と個々のリソースのエディタ | ResEdit, ResEditIndex, IconEditor, SoundEditor |
| `media/` | 音声・動画・画像の自前デコーダとファイル形式(MACE, MP3, QuickTime ファイル, GIF, WebP, Aseprite, 空間写真)。jvm 層(WebP などブラウザでも使うものは core) | MaceDecoder, Mp3Decoder, QuickTimeFile, GifImport, SpatialMedia |
| `movies/` | 動画の書き出し(MP4・GIF・Vision Pro 用)、記録(リプレイ)、デスクトップでのメディアの再生(落とした動画・音、ボタンの動画、QuickTime の再生サービス) | MovieExport, StackMovie, ScriptedMovie, CardRecording, MediaDocument |
| `formats/` | ディスクイメージ・アーカイブ・Mac 固有のファイル形式とエンコーディング。リソースフォークと Finder 情報、ホストに書く Mac のファイルの名前と日付(68K の VM もここのものを使う) | DiskImage, HfsVolume, ZipExpander, BinHex, MacJapaneseDecoder, ResourceFile68k, FinderInfo68k, HostMacFiles |
| `vm68k/cpu/` | 68K CPU・FPU・メモリ・I/O チップ・SANE | M68kCpu, M68kFpu, M68kMemory |
| `vm68k/process/` | 68K プログラムの起動とホスト(プロセス、トラップの入口、cdev/DA/機能拡張、画面表示)。プログラムの表示の翻訳(`VMTranslation`: リソースの文字列、先行翻訳、訳したリソース) | MacApp68k, MacAppHost, Toolbox68k, Mac68kApi, VMTranslation, ResourceTranslation |
| `vm68k/hypercard/` | XCMD/XFCN と、外部コマンドから見た HyperCard。スクリプトから見た外部コマンドの窓口は core 側: `OXWindow.External`(外部コマンドのウインドウ。`Xcmd68k.ExternalWindow` が実装)、`UiHost` の `xcmd68k…`、ブラウザでは `Externals68k`、共有する定数は `ClassicMac` | Xcmd68k, XWindows68k, HyperCard68kCallbacks |
| `vm68k/toolbox/` | Toolbox の各マネージャ(ウインドウ、メニュー、ダイアログ、イベント、Apple Event など) | WindowManager68k, MenuManager68k, DialogManager68k |
| `vm68k/quickdraw/` | QuickDraw、フォント、TextEdit | QuickDraw68k, QdRegion, Fonts68k, TextEdit68k |
| `vm68k/files/` | ファイルマネージャ、リソースマネージャ、ホストのファイルの見せ方、Mac のファイルのコピー、ディスクイメージのマウント(ASR の復元も) | FileManager68k, ResourceManager68k, MacFileCopy, DiskImages, AsrRestore |
| `vm68k/sound/` | サウンドマネージャ、ミキサー、MIDI | SoundManager68k, SoundMixer68k, MidiManager68k |
| `vm68k/quicktime/` | QuickTime(Movie Toolbox, Image Compression Manager, グラフィックインポータ) | QuickTime68k, ImageCompression68k |
| `vm68k/net/` | AppleTalk, MacTCP, Open Transport, Communications Toolbox | AppleTalk68k, MacTCP68k, OpenTransport |
| `ppc/runtime/` | PowerPC CPU、PEF/CFM、標準ライブラリ | PpcCpu, Pef, PpcRuntime, PpcStdCLib |
| `ppc/carbon/` | CarbonLib とその周辺のライブラリ | PpcCarbon, PpcCoreFoundation, PpcNavServices |
| `ppc/graphics3d/` | QuickDraw 3D, RAVE, OpenGL, Game Sprockets | PpcQuickDraw3D, Q3View, PpcRave, PpcOpenGL |
| `extension/` | 公式拡張(スタックが宣言して使う。Web出力は宣言したものだけ同梱: `../EXTENSIONS-ja.md`)。`box2d/` 物理演算、`timeline/` アニメーション・タイムラインの再生、`pixels/` 画素スクリプト、`rtc/` 通話・通信対戦の語と部屋(`../RTC-ja.md`)。拡張の Wasm をデスクトップで動かすインタプリタ | Extensions, Timelines, Pixels, Physics2D, WasmVm |
| `webrtc/` | デスクトップの WebRTC(自前の Java: STUN・TURN・ICE、DTLS、SCTP、SRTP、G.722、マイクとスピーカー)と、シグナリングサーバー(`hz signal`・`rtcHost`)。`extension/rtc/` の `RtcBackend` として働く。層は jvm | RtcDesktop, RtcPeer, RtcIce, RtcDtls, RtcSctp, RtcAudio, RtcSignalServer |
| `physics3d/` | 3D の物理(自前のエンジン: 球・カプセル・凸多面体、接触・摩擦・反発・眠り。`../3D-BASIC-SPEC-ja.md` §14) | Physics3D, ScenePhysics3D |
| `cli/` | コマンドライン `hz run` / `hz test`(ウインドウなしでスタックを動かす・HyperTalk の単体テスト。`../COMMAND-LINE-ja.md`)。`hz` の各コマンドは app 層、ウインドウなしでスタックを動かす `CliSession`・`CliUiHost` は core 層(デスクトップのフォルダ・URL・画像・68K のパスは app 層の `CliDesktopHost` が足す) | HzCli, HzTest, CliSession, CliUiHost, CliDesktopHost |
| `godot/` | スタックと Godot 4 のプロジェクトの行き来(書き出し、読み戻し、HyperZebraTalk → GDScript。`../GODOT-INTEROP-SPEC-ja.md`)。プロジェクトに入るランタイムは `../godot/addon/hyperzebra/` | GodotExport, GodotReturn, GodotScriptCompiler, GodotRuntime |
| `web/` | Web 用の書き出し:スタックやクラシック Mac のプログラムをブラウザのプレーヤーで遊べるフォルダにする(プレーヤーのファイル、スクリプトの事前コンパイル、スマートフォン用のアプリ(PWA)、テスト用サーバー)。メニューのダイアログは app 層の `ui/WebExportDialog` | WebExport, WebAotBuild, ClassicAppWebExport, PwaExport, WebTestServer |
| `ffm/` | Java 22 以降の Foreign Function API を使う補助クラス(別にコンパイルし、リフレクションで読む) | NativeGamepadHid, NativeXattr, NativeCoreMidi |

テストは `../tests/`、開発用の道具は `../tools/` にある。

## 層

クラスはどれも次のどれかの層に入る。層は下から順に並べてあり、上の層は下の層を使えるが、下の層は上の層を使えない。

| 層 | 中身 | 使える層 |
|---|---|---|
| core | スタックのモデル、HyperZebraTalk、描画、3D、公式拡張、ウインドウなしのホスト。ブラウザでも動くもの(Web プレーヤーのコアと同じ線: `../tools/wasm-core/desktop.txt`) | — |
| jvm | JVM のファイル・ZIP・画像・音・フォント・ネットワークは使うがウインドウは使わないもの(`media/` のデコーダ、HyperZebra のフォルダ `AppPaths`、`StackFiles`、`StackBundle`、`XMLwrite`、`StackSeal`、`Downloads`、作成の取り消しの履歴 `AuthoringUndo`、スタックの保護 `StackProtection`、絵の文字の翻訳 `PictureTranslation`・`PictureOcr`、設定 `TranslationSettings`・`PrintSettings`、Godot・Unity の読み込み `EngineAssetImport` など、SVG の読み込み `ShapeSvg` など。core からは `UiHost` の `appPaths…` で聞く)。`hz` と変換が使う | core |
| classic | クラシック Mac のプログラムと外部コマンドを動かすもの(`vm68k/`、`ppc/`)。VM でなくても使う部品(リソースフォーク、Finder 情報、クラスファイルの書き出し、外部コマンドのメニューの型)は下の層のフォルダに置く。VM のデスクトップ側(Swing のウインドウ `CardViews68kSwing`、`Toolbox68kDesktopParts` など、窓口から名前で見つけるもの。プログラムの窓 `MacAppHost` と `ExternalScreenArea`)は `layers.txt` でファイルごとに app 層。メニューバーの高さなどの値は `VmHost` に、デスクトップだけのことは `MacApp68kShell` の窓口に置く。classic から app への参照は 0。ディスクイメージのメニューとダイアログは `ui/DiskImagesUI`、ファイル選択の Mac のアイコン `FileChooserIcons` は classic 層 | core, jvm |
| godot | スタックと Godot のプロジェクトの行き来(`godot/`) | core, jvm |
| web | Web 用の書き出し(`web/`)。ダイアログは持たない | core, jvm, classic |
| app | プログラム: デスクトップのアプリ(ウインドウ、エディタ、ランチャー)と `hz` のコマンド。ほかの層を組み立てる | すべて |

どのクラスがどの層かは `layers.txt` が決める(フォルダ、ファイル、クラスの単位。決めていないものは core)。
`build.sh` / `build.ps1` はコンパイルのあとにクラスファイルを読んで確かめ(`../tools/layers/LayerCheck.java`)、
下の層から上の層への参照が新しく増えていればビルドを止める。すでにある参照は `../tools/layers/baseline.txt` に載っている作業リストで、
減らすだけにする(コードを正しい層へ移す、または `UiHost`・`Host`・`Platform` の窓口を通す。減ったら
`java tools/layers/LayerCheck.java build/classes --save-baseline` で基準を縮める)。参照の一覧は `build/layers/edges.txt`。

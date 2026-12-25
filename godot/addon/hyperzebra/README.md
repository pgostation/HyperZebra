# HyperZebra runtime for Godot

HyperZebra writes this folder into every Godot project it exports, and writes it again on the next export: change the
stack in HyperZebra, not these files.

- `runtime/hz.gd` is the `HZ` autoload: the card shown, going between cards, the message path (part, card, background,
  stack, then HyperCard's own behaviour), values, chunks, dialogs, visual effects and sound.
- `runtime/hz_*.gd` are the classes of the nodes: `HZStack`, `HZCard`, `HZBackground`, `HZButton`, `HZField`, `HZShape`.
- `runtime/hz_walk2d.gd`, `hz_pathgrid2d.gd` and `hz_walk_parts.gd` find the ways of `walk2D`; `hz_animation.gd` plays the
  pictures of a sprite's `animation`.
- `runtime/hz_dialogue.gd` plays the dialogues (`dialogue "…" … end dialogue`): the window, the player's keys and clicks, the
  choices and the log. Each dialogue is a function of its script's `.hz.gd` that awaits it.
- A script of the stack is a `.hts` file (HyperZebraTalk, the source) with the GDScript made from it beside it (`.hz.gd`).
  A line that could not be made calls `HZ.unsupported`, which stops with an error when it runs.
- `plugin.gd` is the editor plugin (the export turns it on). Its HyperZebra dock lists the cards (double-click opens one)
  and adds a card with a background (`editor/hz_stack_tools.gd`). A `.hts` opens in the script editor as text; when it is
  saved, HyperZebra's command line makes its `.hz.gd` again (`hz godot compile --write`): set Editor Settings >
  HyperZebra > Hz Command when `hz` is not found. Without it, the script is made when the project goes back to HyperZebra.
  Cards added and `.hts` changed here come back with `hz godot import <folder> --into <stack>`.

GODOT-INTEROP-SPEC-ja.md in HyperZebra tells the whole design. MIT licence (LICENSE.txt).

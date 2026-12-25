class_name HZStackData
extends Resource
## What the runtime needs to know of the whole stack: its cards in order, their scenes and backgrounds, its sounds and
## icons. HyperZebra writes it (stack/stack.tres).

@export var stack_name: String = ""
@export var card_size: Vector2i = Vector2i(512, 342)
@export var card_ids: PackedInt32Array = PackedInt32Array()
@export var card_scenes: PackedStringArray = PackedStringArray()
@export var card_names: PackedStringArray = PackedStringArray()
@export var card_backgrounds: PackedInt32Array = PackedInt32Array()
@export var background_ids: PackedInt32Array = PackedInt32Array()
@export var background_names: PackedStringArray = PackedStringArray()
## A sound's name (lower case) or id → its file (res://…; a 'snd ' or AIFF made WAV in res://stack/media/)
@export var sounds: Dictionary = {}
## A sound's name (lower case) or id → the MIDI note its notes are played against when not middle C (60): its 'snd '
## header's or AIFF's base note, HyperCard's Harpsichord, Boing and flute by name (PlayerSound, HzSound.builtInNote)
@export var sound_notes: Dictionary = {}
## Whether a script uses a sound channel's muffle or reverb: in a browser Godot mixes the sounds then (HZChannels)
@export var sound_effects: bool = false
## Whether a script says dialogueSkip: the lines of dialogues read are kept then (HZGame.read_line)
@export var dialogue_skip: bool = false
## An icon's id or name (lower case) → its picture (res://…)
@export var icons: Dictionary = {}
## An animation's (ANIM) id or name (lower case) → its file (res://stack/files/….hza, HZAnimation): what sprites show
@export var animations: Dictionary = {}
## A picture resource's (PICT) id or name (lower case) → its picture (res://…): picture layers and picture particles
@export var pictures: Dictionary = {}
## The stack's tilesets (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.1) as JSON: [{id, name, picture, tileSize, spacing, margin,
## tiles: {"n": {property: value}}, terrains: [[name, kind, [tiles]]]}] (HZTileset.from_dict)
@export var tilesets_json: String = ""
## The stack's timelines and card animations (GODOT-INTEROP-SPEC-ja.md §5.6) as JSON (GodotTimelines): the stack's shows,
## each card's shows and clips, the motion paths, the sounds' analysis; HZTimelines plays them
@export var timelines_json: String = ""
## The encoding HyperCard kept the stack's text in (japanese, roman, …): a Japanese stack cuts words where one-byte and
## two-byte characters meet, and find reads the bytes before a match as HyperCard J does
@export var text_encoding: String = "japanese"
## Made by HyperCard (compat hc1/hc2): the length of a Japanese text counts Shift-JIS bytes
@export var made_by_hypercard: bool = false
## Made from an OpenXTalk stack (origin="OXT", compat oxt): a condition reads anything but true as false (TTalk.conditionIsTrue)
@export var oxt_origin: bool = false
## The stack as exported (a short text): the player's changes kept in user:// are for this export only (HZChanges)
@export var fingerprint: String = ""
## The stack's cantModify: the runtime keeps none of the player's changes (but what save stack writes)
@export var cant_modify: bool = false
## HyperZebra's standard menus as JSON (GodotExport.standardMenusJson): what menu "Edit" and the menus give a script
@export var menus_json: String = "[]"
## the version and the long version as the scripts see them: the HyperZebra that exported the stack
@export var hz_version: String = "3.0"
@export var hz_long_version: String = "03008000"
## The version of this stack without its date: the versions that made, compacted and changed it
@export var stack_versions: String = ""
## The stack's look of its 3D as HyperZebra keeps it (its <look3d>: one key=value a line, HZLook3D.parse)
@export var look3d: String = ""
## The runtime's version the scripts were made for
@export var runtime: String = "1"
## The built-in commands some script of the stack has a handler for (on go, on answer…): those go up the path first
@export var caught_commands: PackedStringArray = PackedStringArray()
## The template2Ds (SPRITE-GAMELOOP-SPEC-ja.md §4.3): their ids, names, sprites (templates/<id>.tscn) and scripts ("" none)
@export var template_ids: PackedInt32Array = PackedInt32Array()
@export var template_names: PackedStringArray = PackedStringArray()
@export var template_scenes: PackedStringArray = PackedStringArray()
@export var template_scripts: PackedStringArray = PackedStringArray()
## The stack's other behaviors (OBehavior: shared scripts of buttons, fields, shapes and panels): their ids, names and
## scripts (behaviors/behavior-<id>.hz.gd extending HZTemplate; "" none)
@export var behavior_ids: PackedInt32Array = PackedInt32Array()
@export var behavior_names: PackedStringArray = PackedStringArray()
@export var behavior_scripts: PackedStringArray = PackedStringArray()
## The last id the stack gave a behavior or template, when none of those above has it (a deleted one's is not given again)
@export var last_behavior_id: int = 0
## The stack's own actions (INPUT-TOUCH-PWA-SPEC-ja.md §3): lines "name: bindings"
@export var actions: String = ""
## The touch controls every card shows unless it names its own (INPUT-TOUCH-PWA-SPEC-ja.md §4.2): action names, "auto" or "none"
@export var touch_controls: String = ""
## Whether a touch control's button shakes the phone when pressed
@export var touch_feedback: bool = true
## The save data's id and version (SAVE-INSPECT-SPEC-ja.md): user://Saves/<saveId>/<slot>.json
@export var save_id: String = ""
@export var save_version: int = 1
## The most things spawn may make on a card (0: 20,000)
@export var spawn_limit: int = 0
## Whether the game stands still while its window is in the back (the stack's pauseWhenInactive)
@export var pause_when_inactive: bool = true
## Whether the numbers of the game are shown over the card (the stack's showStats: HZStats)
@export var show_stats: bool = false

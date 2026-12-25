@tool
class_name HZLayer
extends Control
## A card or a background. Its sprite layer's settings (SPRITE-GAMELOOP-SPEC-ja.md §3.2; the view: TILE-PARTICLE-CAMERA-
## RUBY-SPEC-ja.md §5.1) and stepRate are kept here; its sprites, tile layers and emitters are in its "Sprites" node.

@export var hz_id: int = 0
@export var hz_name: String = ""
## Its display effects (effects, effectStrength: the card's over its own layer, the background's over the background's) and
## its picture's (pictureEffects, pictureEffectStrength); drawn by HZEffects
@export var effects: String = ""
@export var effect_strength: float = 100.0
@export var picture_effects: String = ""
@export var picture_effect_strength: float = 100.0

@export_group("Sprite layer")
## Over how many of the card's parts the sprite layer is drawn
@export var sprite_layer: int = 0
@export var sprite_scroll_x: float = 0.0
@export var sprite_scroll_y: float = 0.0
@export var sprite_zoom: float = 1.0
## Pairs of groups whose touches send spriteHit: a:b,c:d
@export var hit_groups: String = ""
## The sprite the view follows: its name, or "id n"
@export var sprite_follow: String = ""
## left, top, right, bottom the view stays in; empty: none
@export var sprite_bounds: PackedFloat64Array = PackedFloat64Array()
@export var follow_lag: float = 0.0
@export var deadzone_w: float = 0.0
@export var deadzone_h: float = 0.0
@export var look_ahead_x: float = 0.0
@export var look_ahead_y: float = 0.0
@export var sprite_pixel_snap: bool = true
## left, top, right, bottom of the card the following view is seen in; empty: the whole card
@export var follow_rect: PackedFloat64Array = PackedFloat64Array()
@export var last_sprite_id: int = 0
## The squares a card without tile layers is walked on in (walk2D, PATHFINDING-2D-SPEC-ja.md §4.1); 0: not its own
@export var walk_cell: float = 0.0
## Steps a second of the game loop; -1: not its own (the background's, else 60)
@export var step_rate: float = -1.0
## The view following a sprite has not got there yet (spriteFollowLag)
var camera_settling := false

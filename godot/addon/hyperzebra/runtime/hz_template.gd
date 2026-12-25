class_name HZTemplate
extends Node
## A template2D (SPRITE-GAMELOOP-SPEC-ja.md §4.3), or a template3D (3D-BASIC-SPEC-ja.md §8): its script (templates/<id>.hz.gd extends this class) runs for every
## sprite made from it, after the sprite's own script; "me" there is the sprite. Its sprite is templates/<id>.tscn.
## Also a plain behavior of the stack (OBehavior, behaviors/behavior-<id>.hz.gd): its script runs for each button, field,
## shape or panel that has it, after the object's own; "me" there is that object.

@export var hz_id: int = 0
@export var hz_name: String = ""
## A template3D's model (create template3D … from model3D …, Scene3DTemplates): the node its models start as a copy of (not
## in a space); null for a template2D
var prototype: HZNode3D = null
## The sprite of a template2D a script made (create template2D … from sprite …, HZGame.make_template2d): the one its sprites
## start as a copy of (not on a card); null for an exported one (its scene has it), a template3D and a plain behavior
var sprite: HZSprite = null


func _notification(what: int) -> void:
	# (a template's model or sprite is no node of the tree: it goes with the template)
	if what == NOTIFICATION_PREDELETE:
		for p in [prototype, sprite]:
			if p != null and is_instance_valid(p):
				p.free()

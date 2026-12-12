class_name HZMessage
extends RefCounted
## One message being handled: its name, its values, the object whose script runs (me) and the object it was sent to
## (the target).

var name: StringName = &""
var args: Array = []
var me: Object = null
var target: Object = null
## A function call (name(…)): the params write its values in parentheses
var is_function: bool = false
## "the params" of a built-in command a script handler takes (HZCommandMessage); null: the name and the values
var params_text: Variant = null
## Set when every handler must stop (exit to HyperCard, an error): the generated code returns when it sees it.
var stopped: bool = false


func _init(p_name: StringName = &"", p_args: Array = [], p_me: Object = null, p_target: Object = null) -> void:
	name = p_name
	args = p_args
	me = p_me
	target = p_target


## The value given at n (from 0); empty when there is none, as in HyperCard
func arg(n: int) -> Variant:
	return args[n] if n < args.size() else ""

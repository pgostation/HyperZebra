extends Node
## What the game is showing (the script names it State: a game started again keeps this node)

var screen := "title"
var score := 0
## The crew on the boat: Bonus gives points to the ones on deck (Godot's dictionaries are shared, §9.6)
var crew: Array[Dictionary] = [{"name": "Ann", "points": 0}, {"name": "Bo", "points": 0, "away": true}]


func on_deck() -> Array[Dictionary]:
	var out: Array[Dictionary] = []
	for member in crew:
		if not member.get("away", false):
			out.append(member)
	return out

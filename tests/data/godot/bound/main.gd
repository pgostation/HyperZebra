extends Control
## Counter: its nodes are in the scene, their words set here; the script names them ($Score in a member, %Score, $Add)
## and the scene connects Add to _on_add

@onready var score_label: Label = $Score
var score := 0


func _ready() -> void:
	score_label.text = "Score: 0"
	$Add.text = "Add"
	%Score.visible = false


func _on_add() -> void:
	score += 5
	score_label.text = "Score: %d" % score
	if score >= 10:
		%Score.visible = true

extends Node
## Timed: a job that waits, then says it is done

signal done(n: int)

var jobs: Array = []


func job(n: int) -> void:
	await get_tree().create_timer(0.1).timeout
	jobs.append(n)
	done.emit(n)

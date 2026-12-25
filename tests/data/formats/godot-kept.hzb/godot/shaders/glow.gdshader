shader_type canvas_item;
// The author's own shader (kept by the stack)
uniform float strength = 0.5;
void fragment() {
	COLOR.rgb += strength * 0.2;
}

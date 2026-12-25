shader_type canvas_item;

// A sheet's background colour taken out when key_background is on
uniform bool key_background = false;
uniform vec4 key_color : source_color = vec4(1.0, 0.0, 1.0, 1.0);

void fragment() {
	vec4 c = texture(TEXTURE, UV);
	if (key_background && distance(c.rgb, key_color.rgb) < 0.2) {
		c.a = 0.0;
	}
	COLOR = c;
}

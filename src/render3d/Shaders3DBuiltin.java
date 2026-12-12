/**
 * The built-in shaders written as shader text (SHADER-SPEC-ja.md §4, S5): the same form a stack's own will have, so one can be
 * opened and copied. toon … watercolor are H0's formulas as they were (the same pictures); water, glow, matcap, triplanar and
 * pixelate came with H1, cel with H4 (§13.6: lit by itself from the key light). Their order is their Shaders3D id (0 is standard: no graph), never to be changed: the GPUs' uniform
 * carries the id. Each one's parameters keep their order (a script's shaderParams by position).
 */
final class Shaders3DBuiltin {
	private Shaders3DBuiltin(){}

	static final String[] TEXTS={
		null, // standard: the material as it is

		"""
		shader3D "toon"
		  lighting toon
		  param steps number 1..8 step 1 default 3
		  param softness number 0..1 step 0.02 default 0.08
		  param highlight number 0..0.5 step 0.01 default 0.05
		  param rim number 0..2 step 0.05 default 0.35
		  param outline number 0..0.1 step 0.002 default 0.008   -- (the model's outline: ONode3D)
		  param shadow color 124,134,168
		  toonBands = steps
		  toonSoftness = softness
		  toonHighlight = highlight
		  toonRim = rim
		  shadowColor = shadow
		end shader3D
		""",

		"""
		shader3D "rim"
		  param strength number 0..4 step 0.1 default 1
		  param width number 0.5..8 step 0.5 default 3
		  param color color 255,255,255
		  emissive = emissive + color * (strength * fresnel(width))
		end shader3D
		""",

		"""
		shader3D "hologram"
		  lighting unlit
		  seeThrough
		  param lines number 1..80 step 1 default 12
		  param speed number -10..10 step 0.1 default 1
		  param opacity number 0..1 step 0.05 default 0.8
		  param color color 76,216,255
		  fr = fresnel(2)
		  stripe = 0.5 + 0.5 * sin(6.2831853 * (worldPosition.y * lines - time * speed))
		  baseColor = color * (0.35 + 0.65 * stripe + fr)
		  alpha = clamp(opacity * (0.35 + 0.65 * max(stripe, fr)), 0, 1)
		end shader3D
		""",

		"""
		shader3D "dissolve"
		  param progress number 0..1 step 0.02 default 0.5
		  param scale number 0.5..40 step 0.5 default 6
		  param edge number 0..0.5 step 0.01 default 0.06
		  param color color 255,138,32
		  n = noise2d(uv * scale)
		  keep = step(progress, n)
		  -- (just above the progress the edge glows, once it has started)
		  emissive = emissive + color * (4 * (1 - step(progress, 0)) * (1 - step(progress + edge, n)))
		end shader3D
		""",

		"""
		shader3D "gradient"
		  param bottom number -50..50 step 0.1 default 0
		  param top number -50..50 step 0.1 default 2
		  param color color 0,0,0
		  t = ifgreater(abs(top - bottom), 0, clamp((worldPosition.y - bottom) / (top - bottom), 0, 1), 1)
		  baseColor = color + (baseColor - color) * t
		end shader3D
		""",

		"""
		shader3D "wave"
		  param amplitude number 0..2 step 0.01 default 0.05
		  param wavelength number 0.05..20 step 0.05 default 1
		  param speed number -10..10 step 0.1 default 1
		  param direction number -360..360 step 5 default 0
		  d = radians(direction)
		  along = worldPosition.x * cos(d) + worldPosition.z * sin(d)
		  offset = worldNormal * (amplitude * sin(6.2831853 * (along / max(wavelength, 0.01) - time * speed)))
		end shader3D
		""",

		"""
		shader3D "watercolor"
		  lighting toon
		  param steps number 1..8 step 1 default 3
		  param bleed number 0..1 step 0.02 default 0.3
		  param edges number 0..2 step 0.05 default 0.5
		  param grain number 0..1 step 0.05 default 0.3
		  param mottle number 0..1 step 0.05 default 0.35
		  param outline number 0..0.1 step 0.002 default 0.006
		  param shadow color 140,136,180
		  toonBands = steps
		  toonSoftness = bleed
		  shadowColor = shadow
		  -- the paint lies thicker at the outline, in large blotches and in the paper's grain, laid on the world point
		  q = vec2(worldPosition.x + 0.37 * worldPosition.z, worldPosition.y + 0.61 * worldPosition.z)
		  e = smoothstep(0.3, 0.9, 1 - max(0, dot(worldNormal, viewDirection)))
		  pigment = edges * e + mottle * (noise2d(q * 1.7) - 0.5) * 1.2 + grain * (noise2d(q * 31 + vec2(5, 11)) - 0.5) * 0.8
		end shader3D
		""",

		"""
		shader3D "water"
		  seeThrough
		  param scale number 0.5..40 step 0.5 default 6
		  param speed number -5..5 step 0.05 default 0.4
		  param strength number 0..2 step 0.05 default 0.5
		  param opacity number 0..1 step 0.05 default 0.8
		  param color color 46,120,176
		  -- two layers of ripples running different ways; their slope tilts the normal
		  t = time * speed
		  a = uv * scale + vec2(t, t * 0.6)
		  b = uv * (scale * 1.7) - vec2(t * 0.8, t * -0.5)
		  h = noise2d(a) + noise2d(b)
		  hx = noise2d(a + vec2(0.05, 0)) + noise2d(b + vec2(0.05, 0)) - h
		  hy = noise2d(a + vec2(0, 0.05)) + noise2d(b + vec2(0, 0.05)) - h
		  normal = normalize(vec3(-hx * strength * 20, -hy * strength * 20, 1))
		  baseColor = color
		  metallic = 0
		  roughness = 0.08
		  alpha = opacity
		  emissive = emissive + vec3(0.55, 0.65, 0.75) * (0.5 * fresnel(4))
		end shader3D
		""",

		"""
		shader3D "glow"
		  lighting add
		  param strength number 0..4 step 0.1 default 1
		  param edge number 0..8 step 0.5 default 2
		  param speed number 0..10 step 0.1 default 0   -- (pulses so many times a second; 0: steady)
		  param color color 255,190,90
		  p = ifgreater(speed, 0, 0.75 + 0.25 * sin(6.2831853 * time * speed), 1)
		  baseColor = color * (strength * (0.3 + fresnel(edge)) * p)
		end shader3D
		""",

		"""
		shader3D "matcap"
		  lighting unlit
		  -- the base texture is the matcap picture: the normal seen from the camera picks its point
		  m = viewNormal.xy * 0.5 + 0.5
		  baseColor = materialColor * texture(baseTexture, vec2(m.x, 1 - m.y))
		end shader3D
		""",

		"""
		shader3D "triplanar"
		  param size number 0.05..20 step 0.05 default 1
		  baseColor = materialColor * triplanar(baseTexture, size)
		end shader3D
		""",

		"""
		shader3D "pixelate"
		  param cells number 2..256 step 1 default 32
		  param levels number 2..32 step 1 default 6
		  c = materialColor * texture(baseTexture, (floor(uv * cells) + 0.5) / cells)
		  baseColor = floor(c * levels + 0.5) / levels
		end shader3D
		""",

		"""
		shader3D "cel"
		  lighting unlit
		  param border number -1..1 step 0.01 default 0.2
		  param border2 number -1..1 step 0.01 default -0.3
		  param blur number 0.005..0.5 step 0.005 default 0.03
		  param rim number 0..2 step 0.05 default 0.35
		  param rimWidth number 0.5..8 step 0.5 default 4
		  param outline number 0..0.1 step 0.002 default 0.006   -- (the model's outline: ONode3D)
		  param shadow color 220,190,210
		  -- the key light; a shadow it casts puts the point in the first shadow
		  l = min(dot(worldNormal, lightDirection), mix(border - blur * 2, 1, lightShadow))
		  s1 = smoothstep(border - blur, border + blur, l)
		  s2 = smoothstep(border2 - blur, border2 + blur, l)
		  dark = baseColor * mix(shadow * shadow, shadow, s2)
		  -- the light's colour, held to 1 so a strong light does not burn it white
		  k = clamp(lightColor + ambientLight, 0, 1)
		  baseColor = (mix(dark, baseColor, s1) + rim * fresnel(rimWidth)) * k
		end shader3D
		"""
	};

	/** The graphs, by id (0: none) */
	static ShaderGraph3D[] graphs(){
		ShaderGraph3D[] g=new ShaderGraph3D[TEXTS.length];
		for(int i=1;i<TEXTS.length;i++)g[i]=ShaderText3D.parse(TEXTS[i]);
		return g;
	}
}

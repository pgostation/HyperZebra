/** The names the screen shows for the 3D looks, shaders and shader parameters (SHADER-SPEC-ja.md §11, §12), translated */
final class Look3DNames {
	private Look3DNames(){}

	static String preset(String id){
		switch(id){
			case "standard": return International.t("Standard");
			case "natural": return International.t("Natural");
			case "film": return International.t("Film");
			case "picturebook": return International.t("Picture Book");
			case "watercolor": return International.t("Watercolour");
			case "retro": return International.t("Retro");
			case "dusk": return International.t("Dusk");
			case "night": return International.t("Night");
			case "mono": return International.t("Black and White");
			case "hypercard": return International.t("HyperCard");
		}
		return id;
	}

	static String shader(String id){
		switch(id){
			case "standard": return International.t("Standard");
			case "toon": return International.t("Toon");
			case "rim": return International.t("Rim Light");
			case "hologram": return International.t("Hologram");
			case "dissolve": return International.t("Dissolve");
			case "gradient": return International.t("Gradient");
			case "wave": return International.t("Wave");
			case "watercolor": return International.t("Watercolour");
			case "water": return International.t("Water");
			case "glow": return International.t("Glow");
			case "matcap": return International.t("Matcap");
			case "triplanar": return International.t("Triplanar");
			case "pixelate": return International.t("Pixelate");
			case "cel": return International.t("Cel Shading");
		}
		return id;
	}

	static String param(String name){
		switch(name){
			case "steps": return International.t("Steps");
			case "strength": return International.t("Strength");
			case "width": return International.t("Width");
			case "lines": return International.t("Lines a metre");
			case "speed": return International.t("Speed");
			case "opacity": return International.t("Opacity");
			case "progress": return International.t("Progress");
			case "scale": return International.t("Fineness");
			case "edge": return International.t("Edge");
			case "bottom": return International.t("Bottom (m)");
			case "top": return International.t("Top (m)");
			case "amplitude": return International.t("Amplitude (m)");
			case "wavelength": return International.t("Wavelength (m)");
			case "direction": return International.t("Direction (°)");
			case "softness": return International.t("Softness");
			case "highlight": return International.t("Highlight");
			case "rim": return International.t("Rim");
			case "outline": return International.t("Outline (m)");
			case "bleed": return International.t("Bleed");
			case "edges": return International.t("Dark edges");
			case "grain": return International.t("Paper grain");
			case "mottle": return International.t("Mottle");
			case "size": return International.t("Size (m)");
			case "cells": return International.t("Cells");
			case "levels": return International.t("Colour levels");
			case "border": return International.t("Shadow border");
			case "border2": return International.t("Second shadow border");
			case "blur": return International.t("Border blur");
			case "rimWidth": return International.t("Rim width");
		}
		return name;
	}

	static String paper(String id){
		switch(id){
			case "washi": return International.t("Washi");
			case "watercolor": return International.t("Watercolour paper");
			case "canvas": return International.t("Canvas");
		}
		return id;
	}

	static String dither(String id){
		switch(id){
			case "none": return International.t("None");
			case "atkinson": return International.t("Atkinson (HyperCard)");
			case "ordered": return International.t("Ordered pattern");
		}
		return id;
	}
}

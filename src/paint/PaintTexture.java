import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

//AppleWorksの「テクスチャ」塗り。パターン(8〜64のppat、前景色/背景色で色付け)と
//違って、任意の大きさのフルカラーの絵をそのまま敷き詰めて塗る。塗りの種類
//(GradButton)の一つで、バケツ・図形の塗り・選択範囲のFillがgradfill経由で
//ここへ来る。内蔵テクスチャは起動時に持たず、初めて使うときに乱数で作る
//(端がつながるように周期ノイズで作る: NoiseTexture)。読み込んだ絵や選択範囲から作った絵は
//"custom"として1つ持つ。スタックには保存しない(セッション限り)。
class PaintTexture {
	static final int TILE = 128;
	static final String CUSTOM = "custom";
	//内蔵テクスチャの名前(メニュー/ポップアップの並び順)
	static final String[] BUILT_IN = {"Wood", "Marble", "Clouds", "Sand", "Granite", "Brick", "Canvas", "Water"};

	//今の塗りに使うテクスチャ。nullなら未選択(the fillTexture = "none")
	static BufferedImage current;
	static String currentName = "none";
	//読み込んだ/選択範囲から作ったテクスチャ
	static BufferedImage custom;

	private static final Map<String, BufferedImage> cache = new LinkedHashMap<>();

	//名前のテクスチャを返す(内蔵名は大文字小文字を区別しない、"custom"は読み込んだ絵)。無ければnull
	static BufferedImage named(String name){
		if(name==null) return null;
		if(name.equalsIgnoreCase(CUSTOM)) return custom;
		for(String n : BUILT_IN){
			if(n.equalsIgnoreCase(name)){
				BufferedImage img = cache.get(n);
				if(img==null){ img = generate(n); cache.put(n, img); }
				return img;
			}
		}
		return null;
	}

	//名前で選ぶ。内蔵名・"custom"・"none"のほか、画像ファイルのパスも受け付ける
	//(読み込んでcustomにする)。選べなければfalse。
	static boolean select(String name){
		if(name==null) return false;
		String v = name.trim();
		if(v.isEmpty() || v.equalsIgnoreCase("none")){
			current = null; currentName = "none";
			return true;
		}
		BufferedImage img = named(v);
		if(img!=null){
			current = img;
			currentName = v.equalsIgnoreCase(CUSTOM) ? CUSTOM : canonical(v);
			return true;
		}
		File f = new File(v);
		if(f.isFile()){
			try{ return setCustom(PaintFile.read(f)); }catch(IOException e){ return false; }
		}
		return false;
	}

	private static String canonical(String name){
		for(String n : BUILT_IN) if(n.equalsIgnoreCase(name)) return n;
		return name;
	}

	//読み込んだ絵をcustomテクスチャにして選ぶ
	static boolean setCustom(BufferedImage img){
		if(img==null) return false;
		BufferedImage argb = PaintTool.newArgb(img.getWidth(), img.getHeight());
		Graphics2D g = argb.createGraphics();
		g.drawImage(img, 0, 0, null);
		g.dispose();
		custom = argb;
		current = argb;
		currentName = CUSTOM;
		return true;
	}

	//何も選ばれていなければ最初の内蔵テクスチャにする(set the gradient to texture)
	static void ensureSelected(){
		if(current==null) select(BUILT_IN[0]);
	}

	//imgの不透明な部分をテクスチャで塗る。テクスチャは(ox,oy)がキャンバスの原点に
	//なるように敷き詰める(図形やバケツはキャンバスに揃い、隣り合う塗りがつながる)。
	//元の画素のアルファは残す(gradfillと同じ)ので、テクスチャのアルファと掛けた値が
	//結果のアルファになる。
	static void fill(BufferedImage img, BufferedImage tex, int ox, int oy){
		if(tex==null) return;
		int[] px = PaintTool.directPixels(img);
		int[] tp = PaintTool.directPixels(tex);
		int w = img.getWidth(), h = img.getHeight();
		int tw = tex.getWidth(), th = tex.getHeight();
		for(int y=0; y<h; y++){
			int ty = Math.floorMod(y+oy, th);
			for(int x=0; x<w; x++){
				int i = x+y*w;
				int src = px!=null ? px[i] : img.getRGB(x, y);
				int sa = (src>>>24)&0xFF;
				if(sa==0) continue;
				int tx = Math.floorMod(x+ox, tw);
				int t = tp!=null ? tp[tx+ty*tw] : tex.getRGB(tx, ty);
				int ta = (t>>>24)&0xFF;
				int out = ((sa*ta/255)<<24) | (t&0x00FFFFFF);
				if(px!=null) px[i] = out; else img.setRGB(x, y, out);
			}
		}
	}

	//内蔵テクスチャは3Dの生成テクスチャ(NoiseTexture、3D-MODELER-SPEC-ja.md M9)と同じ作り方・同じseed
	static BufferedImage generate(String name){
		BufferedImage img = PaintTool.newArgb(TILE, TILE);
		int[] px = PaintTool.directPixels(img);
		int[] made = NoiseTexture.paintTile(name, TILE);
		for(int i=0; i<TILE*TILE; i++){
			int c = made!=null ? made[i] : 0xFF808080;
			if(px!=null) px[i] = c; else img.setRGB(i%TILE, i/TILE, c);
		}
		return img;
	}

	//ポップアップ等の見本用: 大きなテクスチャを縮めた絵
	static BufferedImage thumbnail(BufferedImage tex, int size){
		BufferedImage out = PaintTool.newArgb(size, size);
		if(tex==null) return out;
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		int side = Math.min(tex.getWidth(), tex.getHeight());
		g.drawImage(tex, 0, 0, size, size, 0, 0, side, side, null);
		g.dispose();
		return out;
	}
}

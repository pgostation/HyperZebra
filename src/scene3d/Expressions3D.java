import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The expressions of 3D models (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.5): a made figure's morphs (blink, smile, open …) and a file
 * model's (GltfReader.Model.expressions: VRM 1.0 aa, ih, ou, ee, oh, blink …; VRM 0.x A, I, U, E, O, Blink …; glTF target
 * names) are set the same way, by the expression property ("aa 0.8, blink 1") and by EXPRESSION3D tracks of a timeline (the
 * weight in % of one, over the property's). Names are read without regard to case, and one model's word stands for
 * another's where they mean the same: open is aa (VRM 1.0), A (VRM 0.x) or jawOpen (ARKit's names) and the other way round,
 * a VRM 0.x vowel the VRM 1.0 one, blink both eyes' blinks when there is no blink of both.
 */
final class Expressions3D {
	private Expressions3D(){}

	/** Japanese words for the expressions */
	private static final Map<String,String> WORDS=Map.of("まばたき","blink","笑う","smile","口","open","怒る","angry","驚く","surprised",
		"あ","aa","い","ih","う","ou","え","ee");
	/** Words that mean the same (each group's names, any of them for any other) */
	private static final String[][] SAME={
		{"open","aa","a","jawopen","mouthopen","mouth_open"},
		{"ih","i"},{"ou","u"},{"ee","e"},{"oh","o"},
		{"happy","joy","smile"},{"sad","sorrow"},{"relaxed","fun"},{"surprised","surprise"},
		{"blinkleft","blink_l","eyeblinkleft"},{"blinkright","blink_r","eyeblinkright"},
	};

	/** A model's expression names as it has them (a figure's morphs, a file model's), or null when it has none */
	static List<String> names(ONode3D n){
		Presets3D.Made f=Scene3DFigures.figure(n);
		if(f!=null)return f.morphs;
		GltfReader.Model m=n.model();
		return m==null||m.expressions.isEmpty()?null:new ArrayList<>(m.expressions.keySet());
	}

	/** The model's names a word stands for (one, or both eyes for blink), or null when none */
	static List<String> resolve(List<String> names,String word){
		if(names==null||word==null)return null;
		String w=word.strip().toLowerCase(Locale.ROOT);
		w=WORDS.getOrDefault(w,w);
		String own=find(names,w);
		if(own!=null)return List.of(own);
		for(String[] group:SAME){
			if(!List.of(group).contains(w))continue;
			for(String other:group){ String o=find(names,other); if(o!=null)return List.of(o); }
		}
		if(w.equals("blink")){
			String l=resolveOne(names,"blinkleft"),r=resolveOne(names,"blinkright");
			if(l!=null&&r!=null)return List.of(l,r);
		}
		return null;
	}
	private static String resolveOne(List<String> names,String word){ List<String> r=resolve(names,word); return r==null?null:r.get(0); }
	private static String find(List<String> names,String lower){
		for(String n:names)if(n.toLowerCase(Locale.ROOT).equals(lower))return n;
		return null;
	}

	/**
	 * An expression as the model's names and weights (0-1): "smile,0.8" / "aa 0.8, blink 1" / "smile" (1); null when a word is
	 * none of the model's (the word in problem[0])
	 */
	static Map<String,Float> parse(List<String> names,String text,String[] problem){
		Map<String,Float> out=new LinkedHashMap<>();
		if(text==null||text.isBlank())return out;
		String[] items=text.replace(',',' ').trim().split("\\s+");
		for(int i=0;i<items.length;i++){
			String word=items[i];
			float k=1;
			if(i+1<items.length&&isNumber(items[i+1])){ k=Float.parseFloat(items[i+1]); i++; }
			if(!Float.isFinite(k))k=0;
			List<String> real=resolve(names,word);
			if(real==null){ if(problem!=null)problem[0]=word; return null; }
			for(String r:real)out.put(r,Math.max(0,Math.min(1,k)));
		}
		return out;
	}
	private static boolean isNumber(String s){ try{ Float.parseFloat(s); return true; }catch(NumberFormatException e){ return false; } }

	/**
	 * The node's expression now: its expression property, with what a timeline playing gives it (EXPRESSION3D, in %) in place
	 * of the same names; empty when none. Unknown names are left out.
	 */
	static Map<String,Float> current(ONode3D n,List<String> names){
		Map<String,Float> out=parse(names,n.expression,null);
		if(out==null)out=new LinkedHashMap<>();
		Map<String,Double> live=n.animatedExpressions;
		if(live!=null)for(Map.Entry<String,Double> e:live.entrySet()){
			List<String> real=resolve(names,e.getKey());
			if(real!=null)for(String r:real)out.put(r,(float)Math.max(0,Math.min(1,e.getValue()/100)));
		}
		return out;
	}

	/** A file model's expression as an adjustment of its pose: each name's morph weights added to the clip's (held to 0-1) */
	static GltfAnimation.Adjust adjust(GltfReader.Model m,Map<String,Float> weights){
		if(weights==null||weights.isEmpty())return null;
		List<float[]> binds=new ArrayList<>();
		for(Map.Entry<String,Float> e:weights.entrySet()){
			List<float[]> list=m.expressions.get(e.getKey());
			if(list==null||e.getValue()<=0)continue;
			for(float[] b:list)binds.add(new float[]{b[0],b[1],b[2]*e.getValue()});
		}
		if(binds.isEmpty())return null;
		return (t,r,s,w)->{
			for(float[] b:binds){
				float[] ws=w[(int)b[0]];
				int i=(int)b[1];
				if(ws!=null&&i<ws.length)ws[i]=Math.max(0,Math.min(1,ws[i]+b[2]));
			}
		};
	}
}

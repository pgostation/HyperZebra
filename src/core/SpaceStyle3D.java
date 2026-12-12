import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How the stack is shown in space (REALITYKIT-SPEC-ja.md §3): the five styles - window (the card), volume (the 3D in a box
 * beside it), mixed (in the room), progressive (a part of the surroundings), full (all round) - of which the stack's author
 * allows some ({@code spaceStyles3D}) and starts with one ({@code defaultSpaceStyle3D}); the viewer switches among them (the
 * Apple app's buttons) and a script with {@code set the spaceStyle3D to …}. When the style changes the card gets
 * {@code spaceStyleChanged3D <the new style>}.
 * <p>
 * Only the Apple app (visionOS, and iOS/iPadOS for mixed as AR) can show the others; elsewhere the style is the card's
 * ("window") and setting another says why in the result. The host learns the stack's allowed styles each time they change
 * ({@link #poll}), asks the app to switch ({@link UiHost#spaceStyleRequest}) and tells back what it shows ({@link #shown}).
 */
final class SpaceStyle3D {
	private SpaceStyle3D(){}

	static final String[] NAMES={"window","volume","mixed","progressive","full"};
	/** what this device can show (the app says, a comma list), and what it shows now */
	private static volatile String device="window";
	private static volatile String current="window";
	private static String told=null;

	static boolean known(String name){ for(String n:NAMES)if(n.equals(name))return true; return false; }

	/** A spaceStyles3D value checked and written plainly ("window,mixed"); empty: the default (window). Null: a name not known */
	static String list(String value){
		if(value==null)return "";
		List<String> out=new ArrayList<>();
		for(String p:value.split(",")){
			String n=p.trim().toLowerCase(Locale.ROOT);
			if(n.isEmpty())continue;
			if(!known(n))return null;
			if(!out.contains(n))out.add(n);
		}
		return String.join(",",out);
	}

	/** The styles the stack allows (window when it says none) */
	static List<String> allowed(OStack st){
		List<String> out=new ArrayList<>();
		String v=st==null?"":st.spaceStyles3D;
		if(v!=null)for(String p:v.split(",")){ String n=p.trim().toLowerCase(Locale.ROOT); if(known(n)&&!out.contains(n))out.add(n); }
		if(out.isEmpty())out.add("window");
		return out;
	}
	/** The style the stack starts in: its defaultSpaceStyle3D when that is allowed, else the first allowed */
	static String first(OStack st){
		List<String> a=allowed(st);
		String d=st==null||st.defaultSpaceStyle3D==null?"":st.defaultSpaceStyle3D.trim().toLowerCase(Locale.ROOT);
		return a.contains(d)?d:a.get(0);
	}
	/** volumeSize3D: width, height, depth in metres (each 0.1 to 10), "1,1,1" when not set */
	static float[] volume(OStack st){
		float[] v={1,1,1};
		String s=st==null?null:st.volumeSize3D;
		if(s==null||s.trim().isEmpty())return v;
		String[] p=s.split(",");
		for(int i=0;i<3&&i<p.length;i++){
			try{ v[i]=Math.max(0.1f,Math.min(10,Float.parseFloat(p[i].trim()))); }catch(NumberFormatException e){}
		}
		return v;
	}
	/** volumeSize3D as a script gives it, checked: null when it is not 1 to 3 numbers */
	static String volumeValue(String s){
		if(s==null||s.trim().isEmpty())return "";
		String[] p=s.split(",");
		if(p.length>3)return null;
		float[] v={1,1,1};
		for(int i=0;i<p.length;i++){
			try{ v[i]=Float.parseFloat(p[i].trim()); }catch(NumberFormatException e){ return null; }
			if(!(v[i]>0))return null;
		}
		if(p.length==1)v[1]=v[2]=v[0];
		return ONode3D.num(v[0])+","+ONode3D.num(v[1])+","+ONode3D.num(v[2]);
	}

	/** the spaceStyle3D: what is shown now */
	static String current(){ return current; }

	/** set the spaceStyle3D: asks the host; "" when asked, else why not (the result) */
	static String set(OStack st,String want){
		String w=want==null?"":want.trim().toLowerCase(Locale.ROOT);
		if(!known(w))return "no such space style: "+want;
		if(w.equals(current))return "";
		if(!allowed(st).contains(w))return "the stack does not allow "+w+" (spaceStyles3D)";
		if(!deviceCan(w))return "this device can't show "+w;
		UiHost.get().spaceStyleRequest(w);
		return "";
	}
	private static boolean deviceCan(String w){
		for(String p:device.split(","))if(p.trim().equals(w))return true;
		return false;
	}

	/**
	 * The host tells what the device can show and what it shows now (text: "styles\ncurrent"); a change of the shown style
	 * sends spaceStyleChanged3D to the card
	 */
	static void shown(String text){
		String[] l=(text==null?"":text).split("\n",-1);
		if(l.length>0&&!l[0].trim().isEmpty())device=l[0].trim();
		String now=l.length>1?l[1].trim().toLowerCase(Locale.ROOT):current;
		if(!known(now)||now.equals(current))return;
		current=now;
		OStack st=HZ.stack();
		if(st!=null&&st.curCard!=null){
			try{ TTalk.CallMessage("spaceStyleChanged3D",now,st.curCard,false,false); }catch(RuntimeException e){ /* (no card) */ }
		}
	}

	/** Each turn of the player's loop: the stack's styles told to the host when they changed (a new stack, a script set them) */
	static void poll(OStack st){
		if(st==null)return;
		float[] v=volume(st);
		// (and whether the stack set its styles: the browser's VR and AR buttons follow them only then - a stack from before
		// they were there keeps its buttons)
		String now=String.join(",",allowed(st))+"\n"+first(st)+"\n"+ONode3D.num(v[0])+","+ONode3D.num(v[1])+","+ONode3D.num(v[2])
			+"\n"+(st.spaceStyles3D==null||st.spaceStyles3D.isEmpty()?"":"set");
		if(now.equals(told))return;
		told=now;
		UiHost.get().spaceStylesOf(now);
	}
}

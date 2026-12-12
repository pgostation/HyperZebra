/**
 * The 3D a card shows as a USDZ file (SHADER-SPEC-ja.md §9, H3; UsdzScene3D): {@code export scene3D to file "room.usdz"}
 * and File ▸ Export 3D as USDZ… (Scene3DUsdzExport). The scene as it is now, its nodes named by their names.
 */
final class Scene3DUsdz {
	private Scene3DUsdz(){}

	/** The part's scene as a USDZ file */
	static UsdzScene3D.Made of(Scene3DPart part){
		Render3DScene scene=part.scene();
		java.util.Map<Integer,String> names=new java.util.HashMap<>();
		name(names,part);
		OStack st=HZ.stack();
		if(part.world&&st!=null&&st.curCard!=null)name(names,Scene3DWorld.of(st.curCard.bg,false)); // (the background's nodes drawn in the card's world)
		return UsdzScene3D.write(scene,names::get);
	}
	private static void name(java.util.Map<Integer,String> names,Scene3DPart part){
		if(part==null)return;
		for(ONode3D n:new java.util.ArrayList<>(part.nodes))if(n.name!=null&&!n.name.isEmpty())names.putIfAbsent(n.id,n.name);
	}

	/** export scene3D to file &lt;path&gt;: the card's 3D (Scene3DPanorama.shown) written there; what was left out, one a line */
	static String export(String path) throws xTalkException {
		UsdzScene3D.Made m=of(Scene3DPanorama.shown());
		UiHost.get().scriptWebStore("binfile:"+path,TalkBinary.string(m.bytes),false); // (binary data as scripts hold it: CR and LF swapped back on writing)
		return String.join("\n",m.notes);
	}

}

import java.util.Map;
import java.util.TreeMap;

/**
 * The stack shaders a GPU renderer's code holds (SHADER-SPEC-ja.md §8, H2): the built-in ones are always in it, a stack's own
 * (Shaders3D ids from BUILTIN up) as the scenes drawn need them. {@link #update} tells, before a scene is drawn, whether the
 * code must be made again - a shader the scene chooses is not in it, or one in it has another graph now (edited) - and then
 * holds the new set: what the scene needs, and those it held before that are unchanged (two stacks' scenes drawn in turn do
 * not make it again each time), up to {@link #MAX} of them.
 */
final class ShaderSet3D {
	/** at most this many stack shaders kept in the code beyond those the scene needs */
	static final int MAX=24;
	/** id → the stamp of the graph the code was made from */
	private final TreeMap<Integer,Integer> held=new TreeMap<>();

	/** Whether the code must be made again for this scene (and then the set it holds is the new one: {@link #graphs}) */
	synchronized boolean update(Render3DScene scene){
		int[] need=Shaders3D.customsOf(scene);
		boolean stale=false;
		for(int id:need){ Integer st=held.get(id); if(st==null||st!=Shaders3D.stamp(id)){ stale=true; break; } }
		if(!stale)return false;
		TreeMap<Integer,Integer> next=new TreeMap<>();
		for(int id:need)next.put(id,Shaders3D.stamp(id));
		for(Map.Entry<Integer,Integer> e:held.entrySet()){
			if(next.size()>=MAX)break;
			if(!next.containsKey(e.getKey())&&e.getValue()==Shaders3D.stamp(e.getKey())&&Shaders3D.graph(e.getKey())!=null)next.put(e.getKey(),e.getValue());
		}
		held.clear();
		held.putAll(next);
		return true;
	}
	/** The graphs of the code as it is to be (Shaders3D.graphsFor the ids held) */
	synchronized ShaderGraph3D[] graphs(){
		int[] ids=new int[held.size()];
		int k=0;
		for(int id:held.keySet())ids[k++]=id;
		return Shaders3D.graphsFor(ids);
	}
	/** The code holds only the built-in shaders again (a device made afresh) */
	synchronized void reset(){ held.clear(); }
}

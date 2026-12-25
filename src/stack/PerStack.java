import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * What a class works out for each open stack and keeps (its translator, its loaded extensions, the names in its scripts). The
 * value is held by the stack itself ({@link OStack#perStack}), so it goes with the stack even when it refers back to it: in a
 * static {@code WeakHashMap<OStack,V>} such a value holds its own key, and a closed stack was never let go (2026-12-24).
 * Here only the stacks are known, weakly, for {@link #values} and {@link #clear}.
 */
final class PerStack<V> {
	private final Set<OStack> stacks=Collections.newSetFromMap(new WeakHashMap<OStack,Boolean>());

	/** The value kept for a stack, or null */
	@SuppressWarnings("unchecked")
	synchronized V get(OStack st){return st==null?null:(V)st.perStack.get(this);}
	synchronized void put(OStack st,V value){st.perStack.put(this,value);stacks.add(st);}
	synchronized void remove(OStack st){if(st!=null){st.perStack.remove(this);stacks.remove(st);}}
	/** The values of the stacks still in memory */
	synchronized List<V> values(){
		List<V> out=new ArrayList<V>();
		for(OStack st:stacks){V v=get(st);if(v!=null)out.add(v);}
		return out;
	}
	synchronized void clear(){
		for(OStack st:stacks)st.perStack.remove(this);
		stacks.clear();
	}
}

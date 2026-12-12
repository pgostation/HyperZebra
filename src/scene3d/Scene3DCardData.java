import java.util.Map;
import java.util.TreeMap;

/**
 * A card's own values for the nodes of its background's 3D scenes (3D-BASIC-SPEC-ja.md §8, 0.3), as a background field keeps
 * a text per card: only what was changed on this card, by scene (the shape's id), node (its id) and property. The properties
 * that can be a card's own are {@link #PROPERTIES}; the others are the background's for every card.
 * <p>
 * Saved inside the card: {@code <scene3dCard><node scene="5" id="3" position="…" rotation="…" scale="…" visible="false"/>…}
 * (rotation as a quaternion, every digit of the floats, as the background's own node elements are).
 */
final class Scene3DCardData {
	/** What a card can have its own of: where a node is, how it is turned and sized, and whether it shows */
	static final String[] PROPERTIES={"position","rotation","scale","visible"};

	final TreeMap<Integer,TreeMap<Integer,TreeMap<String,String>>> values=new TreeMap<>();

	boolean isEmpty(){ return values.isEmpty(); }

	Map<String,String> node(int scene,int node){
		TreeMap<Integer,TreeMap<String,String>> s=values.get(scene);
		return s==null?null:s.get(node);
	}
	void put(int scene,int node,String property,String value){
		values.computeIfAbsent(scene,k->new TreeMap<>()).computeIfAbsent(node,k->new TreeMap<>()).put(property,value);
	}
	/** Takes a value back (the background's shows again); true when there was one */
	boolean remove(int scene,int node,String property){
		TreeMap<Integer,TreeMap<String,String>> s=values.get(scene);
		TreeMap<String,String> n=s==null?null:s.get(node);
		if(n==null||n.remove(property)==null)return false;
		if(n.isEmpty())s.remove(node);
		if(s.isEmpty())values.remove(scene);
		return true;
	}
	/** Drops a node's values (the node was deleted from the background's scene) */
	void removeNode(int scene,int node){
		TreeMap<Integer,TreeMap<String,String>> s=values.get(scene);
		if(s!=null){ s.remove(node); if(s.isEmpty())values.remove(scene); }
	}

	Scene3DCardData copy(){
		Scene3DCardData c=new Scene3DCardData();
		for(Map.Entry<Integer,TreeMap<Integer,TreeMap<String,String>>> s:values.entrySet())
			for(Map.Entry<Integer,TreeMap<String,String>> n:s.getValue().entrySet())
				for(Map.Entry<String,String> p:n.getValue().entrySet())c.put(s.getKey(),n.getKey(),p.getKey(),p.getValue());
		return c;
	}

	void writeXML(XmlOut w) throws XmlException {
		if(isEmpty())return;
		w.writeStartElement("scene3dCard");
		for(Map.Entry<Integer,TreeMap<Integer,TreeMap<String,String>>> s:values.entrySet())
			for(Map.Entry<Integer,TreeMap<String,String>> n:s.getValue().entrySet()){
				w.writeEmptyElement("node");
				w.writeAttribute("scene",Integer.toString(s.getKey()));
				w.writeAttribute("id",Integer.toString(n.getKey()));
				for(String p:PROPERTIES){ String v=n.getValue().get(p); if(v!=null)w.writeAttribute(p,v); }
			}
		w.writeEndElement();
	}

	/** Reads what {@link #writeXML} wrote (the reader at its start element) */
	static Scene3DCardData readXML(XmlIn r){
		Scene3DCardData d=new Scene3DCardData();
		try{
			while(r.hasNext()){
				int e=r.next();
				if(e==XmlIn.START_ELEMENT&&r.getLocalName().equals("node")){
					int scene,node;
					try{ scene=Integer.parseInt(r.getAttributeValue(null,"scene")); node=Integer.parseInt(r.getAttributeValue(null,"id")); }
					catch(RuntimeException x){ continue; }
					for(String p:PROPERTIES){
						String v=r.getAttributeValue(null,p);
						if(v==null)continue;
						float[] f=ONode3D.numbers(v);
						boolean ok=p.equals("visible")?v.equals("true")||v.equals("false"):f!=null&&f.length==(p.equals("rotation")?4:3);
						if(ok)d.put(scene,node,p,v);
					}
				}else if(e==XmlIn.END_ELEMENT&&r.getLocalName().equals("scene3dCard"))break;
			}
		}catch(Exception ignored){}
		return d;
	}
}

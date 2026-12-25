import java.awt.image.BufferedImage;
import java.util.ArrayList;

import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;


public class OCardBase extends OObject {
	OStack stack;
	BufferedImage pict;
	/** pict was made by import paint on a card that had no picture (not saved yet): the card shows it (PartViews.buildOCard) */
	boolean pictImported;
	Boolean showPict = true;
	MyLabel label;
	OPicture picture;
	OPicture pictureObject(){if(picture==null)picture=new OPicture(this);return picture;}
	VisualEffects pictureEffects = VisualEffects.NONE;
	String bitmapName;
	//pict differs from its file: a paint tool changed it (PaintTool.toCdPict) and it has not been saved
	boolean pictChanged;
	
	boolean changed;

	//pictの上に重ねる追加のペイントレイヤー(下から順)。無ければ空。PaintLayer参照
	ArrayList<PaintLayer> layers = new ArrayList<PaintLayer>();
	//レイヤーの構成・属性が変わるたびに増える(表示側のキャッシュの鍵)
	int layerVersion;
	private BufferedImage compositeCache;
	private int compositeVersion = -1;
	private BufferedImage compositeBase;

	//レイヤーの構成・属性・画素が変わったら呼ぶ(平らにした絵のキャッシュを捨てる)
	void invalidateComposite(){
		layerVersion++;
		compositeCache = null;
	}

	//pictと(見えている)追加レイヤーを平らにした絵。追加レイヤーが無ければpictそのもの。
	//ブラウズモードの表示・サムネイル・HyperCardへの書き出しに使う。
	BufferedImage composite(){
		if(layers==null || layers.isEmpty()) return pict;
		if(compositeCache!=null && compositeVersion==layerVersion && compositeBase==pict) return compositeCache;
		int w = stack!=null ? stack.width : (pict!=null ? pict.getWidth() : 1);
		int h = stack!=null ? stack.height : (pict!=null ? pict.getHeight() : 1);
		compositeCache = UiHost.get().withPaintLayers(pict, layers, w, h);
		compositeVersion = layerVersion;
		compositeBase = pict;
		return compositeCache;
	}

	//追加レイヤーがあるか
	boolean hasLayers(){
		return layers!=null && !layers.isEmpty();
	}

	//このカード/バックグラウンドのレイヤーの画像を(まだなら)ファイルから読む
	void loadLayerImages(){
		if(layers==null || stack==null || stack.file==null) return;
		for(PaintLayer l : layers){
			if(l.image!=null || l.fileName==null) continue;
			java.io.File f = new java.io.File(stack.file.getParent(), l.fileName);
			if(!f.isFile()) continue;
			try{
				BufferedImage img = StackProtection.readImage(f);
				if(img!=null) l.image = PaintUndo.copyInto(null, img);
			}catch(java.io.IOException e){
				e.printStackTrace();
			}
		}
		invalidateComposite();
	}
	
	//ボタン、フィールド情報
	ArrayList<OObject> partsList;
	ArrayList<OButton> btnList;
	ArrayList<OField> fldList;
	volatile ArrayList<OShape> shapeList = new ArrayList<OShape>();
	/** The card's or background's 3D space (Scene3DWorld, 3D-BASIC-SPEC-ja.md §4.1): a scene3d shape not among the parts; null until needed */
	OShape world3d;
	/** The sprites (SPRITE-GAMELOOP-SPEC-ja.md §3), in the order made; empty for most cards */
	final java.util.ArrayList<OSprite> sprites = new java.util.ArrayList<>();
	/** Its tile layers (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.2), drawn in the sprite layer by depth with the sprites */
	java.util.ArrayList<OTileLayer> tileLayers = new java.util.ArrayList<>();
	/** Its picture layers (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3), drawn in the sprite layer by depth with the sprites */
	java.util.ArrayList<OPictureLayer> pictureLayers = new java.util.ArrayList<>();
	/** its particle emitters (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4), in the order made */
	java.util.ArrayList<OEmitter> emitters = new java.util.ArrayList<>();
	/** How many of the card's parts lie under the sprite layer (0: right over the card's picture) */
	int spriteLayer;
	/** The layer's scroll: a sprite at loc x,y is drawn at x - scrollX, y - scrollY */
	double spriteScrollX, spriteScrollY;
	/** The layer's zoom (1: as it is): a sprite at loc x,y is drawn at (x - scrollX) * zoom (SPRITE-GAMELOOP-SPEC-ja.md §11) */
	double spriteZoom = 1;
	/** The squares walk2D goes by on a card without tile layers (walkCell, pixels); 0: not set (Walk2D.DEFAULT_CELL) */
	double walkCell;
	/** The sprite the layer's scroll follows at every game step (its name, or sprite id n; empty: none), and the stage's
	 *  rectangle the view stays in while it follows (null: anywhere) */
	String spriteFollow = "";
	/** How the view follows (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1): lag 0-0.99 (0: at once), a deadzone w,h in the middle the
	 *  followed sprite moves in without the view moving, a look-ahead x,y in seconds of its velocity, and whether the layer is
	 *  drawn at whole pixels */
	double spriteFollowLag, spriteDeadzoneW, spriteDeadzoneH, spriteLookAheadX, spriteLookAheadY;
	boolean spritePixelSnap = true;
	/** the view moved at the last game step while following (the loop runs on until it settles) */
	transient boolean cameraSettling;
	/** A card's own touch controls (INPUT-TOUCH-PWA-SPEC-ja.md §4.2): null or empty: its stack's */
	String touchControls;
	double[] spriteBounds;
	/** The part of the card the following view is seen in (spriteFollowRect: card pixels left, top, right, bottom; null: the
	 *  whole card): the followed sprite is kept in its middle, the deadzone is there, and spriteBounds keep it inside */
	double[] spriteFollowRect;
	/** The highest sprite id given so far (ids are not given again) */
	int lastSpriteId;
	/** Which groups' sprites are told when they touch (SPRITE-GAMELOOP-SPEC-ja.md §5.2 ⑥): "a:b,c:d"; empty: none */
	String hitGroups = "";
	/** A later HyperZebra's attributes of the sprites element, written back as they came */
	java.util.List<String[]> keptSpriteAttrs;
	java.util.List<XmlKeep.Node> keptSpriteXml;
	ArrayList<JScrollPane> paneList = new ArrayList<JScrollPane>();

	@Override
	public void clean(){
		//stack.mainPane.removeAll(); //すでに新しいスタックを読み込んでいるのでremoveしてはいけない
		stack = null;
		pict = null;
		label = null;
		picture = null;
		bitmapName = null;
		layers = new ArrayList<PaintLayer>();
		compositeCache = null;
		partsList = null;
		btnList = null;
		fldList = null;
		shapeList = null;
		paneList = null;
	}
	
	public OCardBase(OStack st){
		stack = st;
	}

	/**
	 * A part was moved by hand (dragged or by the arrow keys, with a part tool): the other parts of its panel go with it, unless
	 * Objects > Select Parts in Panels is on. As a group in LiveCode and OpenXTalk (selectGroupedControls); a script or an info
	 * window that sets the place of a part moves that part alone, and one that moves the panel moves them all (OPanel.setTopLeft).
	 */
	void movePanelPeers(OObject anchor, int dx, int dy){
		if(HZ.selectPanelParts || (dx==0 && dy==0)) return;
		OPanel panel = panelOf(anchor);
		if(panel==null) return;
		ArrayList<OObject> peers = panel.members();
		peers.remove(anchor);
		moveParts(peers, dx, dy);
	}
	/** Moves a part by dx, dy as the arrow keys do: with its panel, or alone (see movePanelPeers). */
	void moveByHand(OObject part, int dx, int dy){
		moveParts(java.util.List.of(part), dx, dy);
		movePanelPeers(part, dx, dy);
	}
	/** Moves each of these parts by dx, dy. */
	static void moveParts(java.util.List<OObject> parts, int dx, int dy){
		if(parts.isEmpty() || (dx==0 && dy==0)) return;
		//部品ごとにEDTへ同期で渡すと、数千部品のPanel(スクロールするマップ)では1回の移動に数十msかかる
		Host.get().batchOnEDT(() -> {
			for(OObject part : parts){
				if(part instanceof OButton) ((OButton)part).setTopLeft(part.left+dx, part.top+dy);
				else if(part instanceof OField) ((OField)part).setTopLeft(part.left+dx, part.top+dy);
				else if(part instanceof OShape) ((OShape)part).setTopLeft(part.left+dx, part.top+dy);
			}
		});
	}

	/** The panels of this card or background, in the order they were made (panel 1 first). */
	ArrayList<OPanel> panelList = new ArrayList<OPanel>();

	/** panel "name", panel N (its number) or, byId, panel id N; null when there is none. */
	OPanel getPanel(String ref, boolean byId){
		if(ref==null || panelList==null) return null;
		String r = ref.trim();
		if(byId){
			try{ return panelById(Integer.parseInt(r)); }catch(NumberFormatException ignored){ return null; }
		}
		if(r.matches("[0-9]+")){
			try{ int n = Integer.parseInt(r); return n>=1 && n<=panelList.size() ? panelList.get(n-1) : null; }
			catch(NumberFormatException ignored){ return null; }
		}
		for(OPanel p : panelList) if(p.name.equalsIgnoreCase(r)) return p;
		return null;
	}
	OPanel getPanel(String name){ return getPanel(name, false); }
	/** panel "1" in quotes: a name, never a number. */
	OPanel panelNamed(String name){
		if(name==null || panelList==null) return null;
		for(OPanel p : panelList) if(p.name.equalsIgnoreCase(name.trim())) return p;
		return null;
	}
	OPanel panelById(int id){
		if(id==0 || panelList==null) return null;
		for(OPanel p : panelList) if(p.id==id) return p;
		return null;
	}
	/** The panel a button, field or shape passes its messages to (null when it is in none). */
	OPanel panelOf(OObject part){
		if(part==null || part instanceof OPanel || part.panelId==0 || part.parent!=this) return null;
		return panelById(part.panelId);
	}
	/** The id the next new button or field here gets, as HyperCard's card and background blocks keep it (the next part id): one
	 *  more than the highest id given out, never the id of a part deleted meanwhile (HC J-2.3 measured, probe NAT New Part Id;
	 *  HyperZebra used to take the lowest free id - コリントゲームミニ's pasted pins got id 1, 2…). 0 while unknown (a stack
	 *  saved before it was kept): the highest id + 1 then. */
	int nextPartId;
	/** The id for a button or field made here now (see {@link #nextPartId}); while hz mcp does a 3D change again, the id it
	 *  gave the first time (GivenIds: a preset's boards), when that one is free. */
	int newPartId(){
		Integer again = GivenIds.partAgain();
		int id = again!=null && again>0 && again<=32767 && !partOrShapeIdInUse(again) ? again : newPartIdAsUsual();
		if(again!=null && id==again) nextPartId = Math.max(nextPartId, id+1);
		GivenIds.gavePart(id);
		return id;
	}
	private int newPartIdAsUsual(){
		if(stack!=null && stack.mergeSafeIds){
			//a free id anywhere in 1…32767 (OStack.mergeSafeIds): not "the next", which two copies of the stack would both take.
			//(unlike HyperCard, a deleted part's id may come again: keeping them out would leave fewer and fewer ids)
			for(int tries=0; tries<1000; tries++){
				int id = 1 + (int)(Math.random()*32767);
				if(!partOrShapeIdInUse(id)) return id;
			}
		}
		int id = Math.max(1, nextPartId);
		if(partsList!=null) for(OObject p : partsList) id = Math.max(id, p.id+1);
		//a shape's id is looked up on its own (shape id N), but a script's `the long id` is read by both: no id twice on a card
		ArrayList<OShape> shapes = shapeList;
		if(shapes!=null) try{ for(OShape sh : shapes.toArray(new OShape[0])) id = Math.max(id, sh.id+1); }catch(RuntimeException ignored){}
		if(id>32767){ id = 1; while(id<32767 && GetPartbyId(id)!=null) id++; } //HyperCard's part ids are 16-bit
		nextPartId = id+1;
		return id;
	}
	/** whether a button, field or shape here has the id now */
	private boolean partOrShapeIdInUse(int id){
		if(partsList!=null) for(OObject p : partsList) if(p.id==id) return true;
		ArrayList<OShape> shapes = shapeList;
		if(shapes!=null) try{ for(OShape sh : shapes.toArray(new OShape[0])) if(sh.id==id) return true; }catch(RuntimeException ignored){}
		return false;
	}

	/** The next part id for the stack XML: written only when it says more than the parts do (a part with a higher id was deleted). */
	void writeNextPartId(XmlOut writer) throws XmlException {
		int max = 0;
		if(partsList!=null) for(OObject p : partsList) max = Math.max(max, p.id);
		if(nextPartId<=max+1) return;
		writer.writeStartElement("nextPartId");
		writer.writeCharacters(Integer.toString(nextPartId));
		writer.writeEndElement();
		writer.writeCharacters("\n\t\t");
	}

	/** The highest panel id given out here since the card or background was read (a deleted panel's id is not given again). */
	private int lastPanelId;
	/** A new panel at the end of the list, with an id no panel here has had (one more than the highest). */
	OPanel newPanel(String name){
		int id = lastPanelId+1;
		for(OPanel p : panelList) id = Math.max(id, p.id+1);
		Integer again = GivenIds.partAgain(); //(hz mcp doing a change again: the id it gave the first time, when free)
		if(again!=null && again>0){ boolean free = true; for(OPanel p : panelList) if(p.id==again) free = false; if(free) id = again; }
		GivenIds.gavePart(id);
		lastPanelId = Math.max(lastPanelId, id);
		OPanel p = new OPanel(this, id, name);
		panelList.add(p);
		changed = true;
		return p;
	}
	/** Puts a panel made elsewhere (a template's, a copy's) at the end of the list under a new id, as newPanel would give it. */
	void adoptPanel(OPanel p){
		int id = lastPanelId+1;
		for(OPanel q : panelList) id = Math.max(id, q.id+1);
		lastPanelId = id;
		p.id = id;
		panelList.add(p);
		changed = true;
	}
	/** Deletes a panel: its members stay on the card or background, out of any panel (shown again if it was hidden). */
	void deletePanel(OPanel panel){
		if(panel==null || !panelList.contains(panel)) return;
		ArrayList<OObject> members = panel.members();
		panelList.remove(panel);
		for(OObject part : members) part.setPanel(null);
		changed = true;
	}
	/** The panel elements, after the parts and shapes of a card or background. */
	void writePanels(XmlOut writer) throws XmlException {
		for(OPanel p : panelList){
			p.writeXML(writer);
			writer.writeCharacters("\n\t\t");
		}
	}
	void readPanel(XmlIn reader) throws XmlException {
		OPanel p = OPanel.readXML(reader, this);
		if(p.id<=0 || panelById(p.id)!=null){
			int id = 1;
			for(OPanel q : panelList) id = Math.max(id, q.id+1);
			p.id = id;
		}
		panelList.add(p);
	}
	OShape getShape(String ref, boolean byId){
		if(shapeList==null)return null;
		if(byId){
			try{int id=Integer.parseInt(ref);for(OShape shape:shapeList)if(shape.id==id)return shape;}catch(NumberFormatException ignored){}
			return null;
		}
		try{int number=Integer.parseInt(ref);return number>=1&&number<=shapeList.size()?shapeList.get(number-1):null;}catch(NumberFormatException ignored){}
		for(OShape shape:shapeList)if(shape.name.equalsIgnoreCase(ref))return shape;
		return null;
	}

	//部品は手前のものから順にmainPaneの末尾へ足していく(先に足したものほど手前)。
	//シェイプもボタン・フィールドと同じ重なり順に入る(stacking)
	static void buidParts(OCardBase cdbase){
		ArrayList<OObject> order = cdbase.stacking();
		for(int i=order.size()-1; i>=0; i--){
			OObject obj = order.get(i);
			if(obj instanceof OShape){
				((OShape)obj).build();
			}
			else if(obj.getClass()==OButton.class){
				OButton.buildOButton((OButton)obj);
			}
			else{
				OField.buildOField((OField)obj);
			}
		}
		//the sprite layer among the card's part views (SPRITE-GAMELOOP-SPEC-ja.md §3.3: the desktop's one view)
		if(cdbase instanceof OCard cd && SpriteLayer.any(cd)) UiHost.get().spriteLayerBuilt(cd);
	}

	/**
	 * partsList as it was when the shapes' layers were last worked out. A shape's layer (OShape.layer) is the number of parts beneath
	 * it; a part deleted since then leaves the count, so a shape keeps its place among the parts that remain. null until first used
	 * (a card that was just read: its layers are taken as they are).
	 * A shape made now is added with addShapeOnTop.
	 */
	ArrayList<OObject> layeredParts;

	/** Brings the shapes' layers up to date with partsList (see layeredParts). */
	void normalizeLayers(){
		ArrayList<OObject> parts = partsList;
		ArrayList<OShape> shapes = shapeList;
		if(parts==null || shapes==null) return;
		normalizeLayers(parts.toArray(), shapes.toArray());
	}

	/**
	 * Adds a shape just made over every button, field and shape there is now, under those made after it. Its layer is worked out
	 * here: left unset (Integer.MAX_VALUE) until the layers were next needed (a redraw, a save), the shape came out under the
	 * buttons and fields made since the time before ("create button" and "create shape" in one run), or, on a card or background
	 * not drawn yet, over those made after it (hz mcp's new_part).
	 */
	void addShapeOnTop(OShape shape){
		normalizeLayers();
		shape.layer = partsList==null ? 0 : partsList.size();
		shapeList.add(shape);
	}

	/**
	 * The layers worked out on copies of partsList and shapeList (Object[] from ArrayList.toArray, which a change made at the
	 * same time cannot make throw; a place it had not yet filled reads null): the EDT draws the card (stacking) while the
	 * script thread spawns parts and shapes, Box2D publishes a new shape list, or the stack closes and the lists go
	 */
	private void normalizeLayers(Object[] parts, Object[] shapes){
		java.util.List<Object> partsNow = java.util.Arrays.asList(parts);
		ArrayList<OObject> layered = layeredParts;
		boolean same = layered!=null && layered.equals(partsNow);
		//parts only added at the end: the count beneath each shape stays (spawn may add hundreds a frame)
		boolean grown = layered!=null && !same && partsNow.size()>layered.size() && partsNow.subList(0, layered.size()).equals(layered);
		if(grown){ for(Object o : shapes) if(o instanceof OShape shape) shape.layer = Math.min(Math.max(0, shape.layer), layered.size()); }
		else if(layered!=null && !same){
			for(Object o : shapes){
				if(!(o instanceof OShape shape)) continue;
				int below = Math.min(Math.max(0, shape.layer), layered.size()), kept = 0;
				for(int i=0; i<below; i++) if(partsNow.contains(layered.get(i))) kept++;
				shape.layer = kept;
			}
		}
		int size = parts.length;
		for(Object o : shapes) if(o instanceof OShape shape) shape.layer = Math.min(Math.max(0, shape.layer), size);
		if(!same){ //an unchanged list needs no new copy at every call
			ArrayList<OObject> copy = new ArrayList<OObject>(parts.length);
			for(Object p : parts) if(p instanceof OObject part) copy.add(part);
			layeredParts = copy;
		}
	}

	/** Buttons, fields and shapes from back to front (shapes of the same layer in shapeList order). */
	ArrayList<OObject> stacking(){
		// Made from copies of the lists (see normalizeLayers(Object[], Object[])): the EDT builds this order for every frame
		// while Box2D Stress Lab's script spawns shapes and parts, and a shape added meanwhile kept its unset layer
		// (Integer.MAX_VALUE): ConcurrentModificationException and an index of -2147483648 here
		ArrayList<OObject> partsNow = partsList;
		ArrayList<OShape> shapesNow = shapeList;
		if(partsNow==null) return new ArrayList<OObject>();
		Object[] parts = partsNow.toArray(), shapeArray = shapesNow==null ? new Object[0] : shapesNow.toArray();
		normalizeLayers(parts, shapeArray);
		int n = parts.length, shapes = shapeArray.length;
		ArrayList<OObject> order = new ArrayList<OObject>(n+shapes);
		if(shapes==0){ for(Object p : parts) if(p instanceof OObject part) order.add(part); return order; }
		//counting sort of the shapes by layer (0..n), keeping shapeList order within a layer: O(parts+shapes). Each layer is read
		//once (another thread may work the layers out again meanwhile)
		int[] layerOf = new int[shapes];
		int[] first = new int[n+2];
		for(int s=0; s<shapes; s++){
			layerOf[s] = shapeArray[s] instanceof OShape shape ? Math.min(Math.max(0, shape.layer), n) : -1;
			if(layerOf[s]>=0) first[layerOf[s]+1]++;
		}
		for(int slot=0; slot<=n; slot++) first[slot+1] += first[slot];
		OShape[] sorted = new OShape[shapes];
		int[] next = java.util.Arrays.copyOf(first, n+1);
		for(int s=0; s<shapes; s++) if(layerOf[s]>=0) sorted[next[layerOf[s]]++] = (OShape)shapeArray[s];
		for(int slot=0; slot<=n; slot++){
			for(int i=first[slot]; i<first[slot+1]; i++) order.add(sorted[i]);
			if(slot<n && parts[slot] instanceof OObject part) order.add(part);
		}
		return order;
	}

	/** Takes a back-to-front order of this card's (or background's) parts and shapes as the new stacking. */
	void applyStacking(java.util.List<OObject> order){
		ArrayList<OObject> parts = new ArrayList<OObject>();
		ArrayList<OShape> shapes = new ArrayList<OShape>();
		for(OObject o : order){
			if(o instanceof OShape){ ((OShape)o).layer = parts.size(); shapes.add((OShape)o); }
			else parts.add(o);
		}
		partsList.clear(); partsList.addAll(parts);
		if(shapeList!=null){ shapeList.clear(); shapeList.addAll(shapes); }
		if(btnList!=null){
			ArrayList<OButton> b = new ArrayList<OButton>();
			for(OObject o : partsList) if(o instanceof OButton && btnList.contains(o)) b.add((OButton)o);
			for(OButton o : btnList) if(!b.contains(o)) b.add(o);
			btnList.clear(); btnList.addAll(b);
		}
		if(fldList!=null){
			ArrayList<OField> f = new ArrayList<OField>();
			for(OObject o : partsList) if(o instanceof OField && fldList.contains(o)) f.add((OField)o);
			for(OField o : fldList) if(!f.contains(o)) f.add(o);
			fldList.clear(); fldList.addAll(f);
		}
		layeredParts = new ArrayList<OObject>(partsList);
		changed = true;
	}

	/** Bring Closer / Send Farther: a button, field or shape swaps with the next one in the whole stacking. */
	void stepInStack(OObject item, boolean closer){
		ArrayList<OObject> order = stacking();
		int from = order.indexOf(item), to = from+(closer ? 1 : -1);
		if(from<0 || to<0 || to>=order.size()) return;
		java.util.Collections.swap(order, from, to);
		applyStacking(order);
	}
	
	public OButton GetBtnbyId(int btnId) {
		for(int i=0; i<btnList.size(); i++){
			if(btnId==btnList.get(i).id)
				return btnList.get(i);
		}
		return null;
	}
	
	public OButton GetBtnbyNum(int number) {
		if(number-1>=0 && number-1<btnList.size())
		{
			return btnList.get(number-1);
		}
		return null;
	}
	
	public OButton GetBtn(String name) {
		for(int i=0; i<btnList.size(); i++){
			if(0==btnList.get(i).name.compareToIgnoreCase(name))
				return btnList.get(i);
		}
		return null;
	}

	public OField GetFldbyId(int fldId) {
		for(int i=0; i<fldList.size(); i++){
			if(fldId==fldList.get(i).id)
				return fldList.get(i);
		}
		return null;
	}
	
	public OField GetFldbyNum(int number) {
		if(number-1>=0 && number-1<fldList.size())
		{
			return fldList.get(number-1);
		}
		return null;
	}
	
	public OField GetFld(String name) {
		for(int i=0; i<fldList.size(); i++){
			if(0==fldList.get(i).name.compareToIgnoreCase(name))
				return fldList.get(i);
		}
		return null;
	}

	public OObject GetPartbyId(int pid) {
		for(int i=0; i<partsList.size(); i++){
			if(pid==partsList.get(i).id)
				return partsList.get(i);
		}
		return null;
	}

	
	OBackground getBg(){
		OBackground bg = null;
		if(this.objectType.equals("background")) bg = (OBackground)this;
		else if(this.objectType.equals("card")) {
			OCard cd = (OCard)this;
			if(cd.bg != null) {bg = cd.bg;}
			else { bg = cd.stack.GetBackgroundbyId(cd.bgid); }
		}
		return bg;
	}
	
	public OButton GetBgBtnbyId(int btnId) {
		OBackground bg = getBg();
		if(bg==null) return null;
		for(int i=0; i<bg.btnList.size(); i++){
			if(btnId==bg.btnList.get(i).id)
				return bg.btnList.get(i);
		}
		return null;
	}
	
	public OButton GetBgBtnbyNum(int number) {
		OBackground bg = getBg();
		if(bg==null) return null;
		if(number-1>=0 && number-1<bg.btnList.size())
		{
			return bg.btnList.get(number-1);
		}
		return null;
	}
	
	public OButton GetBgBtn(String name) {
		OBackground bg = getBg();
		if(bg==null) return null;
		for(int i=0; i<bg.btnList.size(); i++){
			if(0==bg.btnList.get(i).name.compareToIgnoreCase(name))
				return bg.btnList.get(i);
		}
		return null;
	}

	public OField GetBgFldbyId(int fldId) {
		OBackground bg = getBg();
		if(bg==null) return null;
		for(int i=0; i<bg.fldList.size(); i++){
			if(fldId==bg.fldList.get(i).id)
				return bg.fldList.get(i);
		}
		return null;
	}
	
	public OField GetBgFldbyNum(int number) {
		OBackground bg = getBg();
		if(bg==null) return null;
		if(number-1>=0 && number-1<bg.fldList.size())
		{
			return bg.fldList.get(number-1);
		}
		return null;
	}
	
	public OField GetBgFld(String name) {
		OBackground bg = getBg();
		if(bg==null) return null;
		for(int i=0; i<bg.fldList.size(); i++){
			if(0==bg.fldList.get(i).name.compareToIgnoreCase(name))
				return bg.fldList.get(i);
		}
		return null;
	}
	
	public int GetNumberof(OButton obj) {
		for(int number=0; number < btnList.size(); number++)
		{
			if(btnList.get(number).id==obj.id){
				return number+1;
			}
		}
		return 0;
	}
	
	public int GetNumberof(OField obj) {
		for(int number=0; number < fldList.size(); number++)
		{
			if(fldList.get(number).id==obj.id){
				return number+1;
			}
		}
		return 0;
	}
	
	//set the partNumber of <part> to N: 部品の重なり順(partsList)を変える。
	//ボタン/フィールドそれぞれの番号(btnList/fldList)もその順に合わせる。
	//順番が変わったときだけ true
	public boolean setPartNumber(OObject part, int number) {
		if(partsList==null || !partsList.contains(part)) return false;
		int count = partsList.size();
		if(number<1) number = 1;
		if(number>count) number = count;
		if(partsList.indexOf(part)==number-1) return false;
		partsList.remove(part);
		partsList.add(number-1, part);
		if(btnList!=null){
			ArrayList<OButton> b = new ArrayList<OButton>();
			for(OObject o : partsList) if(o instanceof OButton && btnList.contains(o)) b.add((OButton)o);
			for(OButton o : btnList) if(!b.contains(o)) b.add(o);
			btnList.clear(); btnList.addAll(b);
		}
		if(fldList!=null){
			ArrayList<OField> f = new ArrayList<OField>();
			for(OObject o : partsList) if(o instanceof OField && fldList.contains(o)) f.add((OField)o);
			for(OField o : fldList) if(!f.contains(o)) f.add(o);
			fldList.clear(); fldList.addAll(f);
		}
		changed = true;
		return true;
	}

	/**
	 * Puts the shown components of this card's (or background's) parts in the stacking() order without taking them off mainPane.
	 * Rebuilding the card for set the partNumber took the pressed button's component out of the window when a mouseDown handler
	 * did it (Rescue George UR brings the clicked piece forward), so the release went to the frame and mouseUp never came.
	 * false when the components do not match the parts; the caller then rebuilds the card.
	 */
	boolean restackComponents(){ return UiHost.get().restackComponents(this); }

	boolean restackComponentsOnEDT(java.awt.Container pane){
		ArrayList<java.awt.Component> front = new ArrayList<java.awt.Component>();
		ArrayList<OObject> order = stacking();
		for(int i=order.size()-1; i>=0; i--){
			OObject o = order.get(i);
			ArrayList<java.awt.Component> comps = new ArrayList<java.awt.Component>();
			if(o instanceof OShape){ if(((OShape)o).view!=null) comps.add(((OShape)o).view); }
			else if(o instanceof OButton){
				OButton b = (OButton)o;
				if(b.getComponent()!=null) comps.add(b.getComponent());
				if(b.popupNameLabel!=null) comps.add(b.popupNameLabel);
			}
			else if(o instanceof OField){ if(((OField)o).getComponent()!=null) comps.add(((OField)o).getComponent()); }
			for(java.awt.Component c : comps) if(c.getParent()!=pane) return false; //Panelの中など
			comps.sort(java.util.Comparator.comparingInt(pane::getComponentZOrder));
			front.addAll(comps);
		}
		java.util.HashSet<java.awt.Component> ours = new java.util.HashSet<java.awt.Component>(front);
		if(ours.size()!=front.size()) return false;
		//ほかの部品(背景の部品、カードのラベルなど)の位置はそのままで、この部品たちの占める位置に新しい順で入れる
		ArrayList<java.awt.Component> desired = new ArrayList<java.awt.Component>();
		int k = 0;
		for(java.awt.Component c : pane.getComponents()) desired.add(ours.contains(c) ? front.get(k++) : c);
		if(k!=front.size()) return false;
		//同じ親の中での setComponentZOrder は removeNotify しないので、押されているボタンもそのまま
		for(int i=0; i<desired.size(); i++){
			if(pane.getComponentZOrder(desired.get(i))!=i) pane.setComponentZOrder(desired.get(i), i);
		}
		if(!HZ.lockedScreen) pane.repaint();
		return true;
	}

	public int GetNumberofParts(OObject obj) {
		for(int number=0; number < partsList.size(); number++)
		{
			if(partsList.get(number).id==obj.id &&
				partsList.get(number).objectType.equals(obj.objectType)){
				return number+1;
			}
		}
		return 0;
	}
	
	public void removeData(){
		//mainPaneの子コンポーネント除去はEDT上で行わないと、描画中のAWTスレッドと
		//競合してArrayIndexOutOfBoundsExceptionが起きることがある。
		//removeDataはスクリプト実行スレッドとEDTの両方から呼ばれ得るため、
		//すでにEDT上ならそのまま実行し、そうでなければinvokeAndWaitで同期的に実行する
		//(このあとの処理が「除去済み」を前提にしているためinvokeLaterでは不可)
		UiHost.get().clearCardPane(this);
		UiHost.get().dropButtonViews(this);
		UiHost.get().dropFieldViews(this);
		//(removeAll済みなので、参照だけ捨てる。以前はremove(i)しながら回して
		//半分しか消えていなかった)
		paneList.clear();
		UiHost.get().removeDataView605(this);
		UiHost.get().clearButtonGroups();
	}
}

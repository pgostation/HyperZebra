import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
//import java.lang.reflect.Field;

import javax.imageio.ImageIO;
import javax.swing.JLabel;


public class OCard extends OCardBase {
	OBackground bg = null;
	int bgid;

	ArrayList<OBgButtonData> bgbtnList;
	ArrayList<OBgFieldData> bgfldList;
	/** This card's own values for the nodes of its background's 3D scenes (3D-BASIC-SPEC-ja.md §8), or null */
	Scene3DCardData scene3dCard;
	
	//プロパティ
	Boolean cantDelete=false;
	Boolean cantModify=false;
	Boolean dontSearch=false;
	Boolean marked=false;
	//number (スタックの情報から求める)
	//rect (スタック情報)
	
	//追加プロパティ
	
	//toc.xml
	@SuppressWarnings("unused")
	private String filler1;
	
	public void clean(){
		super.clean();
		bg = null;
	}
	
	//get
	public String getName() {return name;}
	public ArrayList<String> getScript() {return scriptList;}

	//set
	public void setName(String in) {
		name=in;
		changed = true;
	}
	
	//メイン
	public static OCard getOCard(OStack st, int cardId, boolean dataonly) throws xTalkException {
		for(int i=0; i<st.cdCacheList.size(); i++){
			OCard cd = st.cdCacheList.get(i);
			if(st==cd.stack && cardId==cd.id){
				if(dataonly) return cd;
				else {
					buidParts(cd);
					return buildOCard(cd);
				}
			}
		}
		
		return new OCard(st, cardId, dataonly);
	}
	
	private OCard(OStack st, int cardId, boolean dataonly) throws xTalkException {
		super(st);
		
		id = cardId;
    	objectType="card";
		this.btnList = new ArrayList<OButton>();
		this.fldList = new ArrayList<OField>();
		this.partsList = new ArrayList<OObject>();
		this.scriptList = new ArrayList<String>();
		
		this.bgbtnList = new ArrayList<OBgButtonData>();
		this.bgfldList = new ArrayList<OBgFieldData>();
		
		{
			throw new xTalkException("No data file for the card with that id");
		}
	}
	
	
	public OCard(OStack st){
		super(st);
		
    	objectType="card";
		this.btnList = new ArrayList<OButton>();
		this.fldList = new ArrayList<OField>();
		this.partsList = new ArrayList<OObject>();
		this.scriptList = new ArrayList<String>();
		
		this.bgbtnList = new ArrayList<OBgButtonData>();
		this.bgfldList = new ArrayList<OBgFieldData>();
		
		st.cdCacheList.add(this);
	}
	

	java.util.List<Timeline.Clip> timelines = java.util.List.of();
	/** The card's own timelines (Show): empty unless one was made in the Timeline editor. */
	java.util.List<Show.Def> shows = java.util.List.of();

	@SuppressWarnings("unchecked")
	public XmlIn readXML(XmlIn reader) throws Exception {
        while (reader.hasNext()) {
    	    try {
	            int eventType = reader.next();
	            if (eventType == XmlIn.START_ELEMENT) {
	            	String elm = reader.getLocalName().intern();
				if(elm.equals("effects")){ effects=VisualEffects.readXML(reader); }
				else if(elm.equals("timelines")){ timelines=Timeline.read(reader); }
				else if(elm.equals("shows")){ shows=Show.read(reader); }
				else if(elm.equals("pictureEffects")){ pictureEffects=VisualEffects.readXML(reader); }
				else if(elm.equals("id")){ id = Integer.valueOf(reader.getElementText()); }
	            	else if(elm.equals("filler1")){ filler1 = reader.getElementText(); } //markedかな？
	            	else if(elm.equals("bitmap")){ bitmapName = reader.getElementText(); }
	            	else if(elm.equals("paintLayer")){ { PaintLayer layer = UiHost.get().readPaintLayer(reader); if(layer!=null) layers.add(layer); } }
				else if(elm.equals("shape")){ shapeList.add(OShape.readXML(reader,this)); }
				else if(elm.equals("world3d")){ Scene3DWorld.readXML(reader,this); }
				else if(elm.equals("sprites")){ OSprite.readLayer(reader,this); } //(SPRITE-GAMELOOP-SPEC-ja.md §7.1)
				else if(elm.equals("touchControls")){ touchControls = reader.getElementText().trim(); } //(INPUT-TOUCH-PWA-SPEC-ja.md §4.2)
				else if(elm.equals("panel")){ readPanel(reader); }
	            	else if(elm.equals("cantDelete")){ cantDelete = XMLRead.bool(reader);reader.next(); }
	            	else if(elm.equals("cantModify")){ cantModify = XMLRead.bool(reader);reader.next(); }
	            	else if(elm.equals("showPict")){ showPict = XMLRead.bool(reader);reader.next(); }
	            	else if(elm.equals("dontSearch")){ dontSearch = XMLRead.bool(reader);reader.next(); }
	            	else if(elm.equals("nextPartId")){ try{ nextPartId = Integer.parseInt(reader.getElementText().trim()); }catch(NumberFormatException e){} }
	            	else if(elm.equals("marked")){ marked = XMLRead.bool(reader);reader.next(); }
	            	else if(elm.equals("owner") || elm.equals("background")){
	            		bgid = Integer.valueOf(reader.getElementText());
	            	}
	            	else if(elm.equals("name")){ 
	            		name = reader.getElementText();
	            	}
	            	else if(elm.equals("osaScript")) osaScript = UiHost.get().readOsaScript(reader);
	            	else if(elm.equals("userProps")) readUserProps(reader);
	            	else if(elm.equals("scene3dCard")) scene3dCard = Scene3DCardData.readXML(reader);
	            	else if(elm.equals("script"))
	            	{
	            		String scrStr = reader.getElementText();
	            		//末尾の空行を保つため、limit引数に-1を指定する(下記参照)
	            		String[] scriptAry = scrStr.split("\n", -1);
	            		for(int i=0; i<scriptAry.length; i++)
	            		{
	            			scriptList.add(scriptAry[i]);
	            		}
	            		stringList = new ArrayList[scriptList.size()];
	            		typeList = new ArrayList[scriptList.size()];
	            	}else if(elm.equals("part")){
	            		int partid=0;
	    	            while(reader.hasNext()){
	    	            	int eventType2 = reader.next();
	    	            	if (eventType2 == XmlIn.START_ELEMENT) {
	    		            	String elm2 = reader.getLocalName();
	    		            	if(elm2.equals("id")){ partid = Integer.valueOf(reader.getElementText()); }
	    		            	else if(elm2.equals("type")){ 
	    		            		String type = reader.getElementText();
	    		            		if(type.equals("button")){
	    		            			OButton btn = new OButton(this, partid);
	    		            			reader = btn.readXML(reader);
	    		            			btnList.add(btn);
	    		            			partsList.add(btn);
	    		            		}
	    		            		else if(type.equals("field")){
	    		            			OField fld = new OField(this, partid);
	    		            			reader = fld.readXML(reader);
	    		            			fldList.add(fld);
	    		            			partsList.add(fld);
	    		            		}
	    		            		else keptXml = XmlKeep.add(keptXml, XmlKeep.readRest(reader, "part", XmlKeep.leaf("id", Integer.toString(partid)), XmlKeep.leaf("type", type))); //a part type of a later HyperZebra: kept whole
    		    	            	break;
	    		            	}
	    		            	else
	    		            	{
	    		            		System.out.println("Local Name: " + reader.getLocalName());
	    		            		System.out.println("Element Text: " + reader.getElementText());
	    		            	}
	    	            	}
	    	            	else if (eventType2 == XmlIn.END_ELEMENT) {
	    		            	String elm2 = reader.getLocalName();
	    		            	if(elm2.equals("part")){
	    		            		break;
	    		            	}
	    		            }
	    	            }
		}else if(elm.equals("content")){
			int partid=0;
			String layer = "";
			OField contentField = null;
			OBgFieldData contentBgField = null;
			ArrayList<styleClass> contentStyles = new ArrayList<styleClass>();
			ArrayList<Ruby> contentRubies = new ArrayList<Ruby>();
		            while(reader.hasNext()){
			int eventType2 = reader.next();
			if (eventType2 == XmlIn.START_ELEMENT) {
				String elm2 = reader.getLocalName();
				if(elm2.equals("layer")){ layer = reader.getElementText(); }
				else if(elm2.equals("id")){ partid = Integer.valueOf(reader.getElementText()); }
				else if(elm2.equals("text")){
					if(layer.equals("card")){
						OObject part = this.GetPartbyId(partid);
						if(part!=null){
							part.setTextInternal(reader.getElementText());
							if(part instanceof OField) contentField = (OField)part;
						}else{
							System.out.println("No Part: "+layer + " part id " + partid);
						}
					}else{
						OBgFieldData bgfld = new OBgFieldData(this, partid);
						bgfld.text = reader.getElementText();
						this.bgfldList.add(bgfld);
						contentBgField = bgfld;
					}
				}
			else if(elm2.equals("highlight")){
					OBgButtonData bgbtn = new OBgButtonData(this, partid);
					bgbtn.check_hilite = XMLRead.bool(reader);reader.next();
					this.bgbtnList.add(bgbtn);
				}
				else if(elm2.equals("stylerun")){
					int styleid = 0;
					int offset = 0;
				            while(reader.hasNext()){
					int eventType3 = reader.next();
					if (eventType3 == XmlIn.START_ELEMENT) {
						String elm3 = reader.getLocalName();
						if(elm3.equals("offset")){ offset = Integer.valueOf(reader.getElementText()); }
						else if(elm3.equals("id")){
							styleid = Integer.valueOf(reader.getElementText());
						}
						else
						{
							System.out.println("Local Name: " + reader.getLocalName());
							System.out.println("Element Text: " + reader.getElementText());
						}
					}
					else if (eventType3 == XmlIn.END_ELEMENT) {
						String elm3 = reader.getLocalName();
						if(elm3.equals("stylerun")){
							contentStyles.add(new styleClass(offset, styleid));
							break;
						}
					            }
				            }
				}
				else if(elm2.equals("ruby")){ Ruby r = OField.readRuby(reader); if(r!=null) contentRubies.add(r); } //(its readings: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §7)
				else
				{
					System.out.println("Local Name: " + reader.getLocalName());
					System.out.println("Element Text: " + reader.getElementText());
				}
			}
			else if (eventType2 == XmlIn.END_ELEMENT) {
				String elm2 = reader.getLocalName();
			if(elm2.equals("content")){
				if(contentField!=null && !contentStyles.isEmpty())
					contentField.styleList = new ArrayList<styleClass>(contentStyles);
				if(contentBgField!=null && !contentStyles.isEmpty())
					contentBgField.styleList = new ArrayList<styleClass>(contentStyles);
				if(contentField!=null && !contentRubies.isEmpty()) contentField.rubyList = new ArrayList<Ruby>(contentRubies);
				if(contentBgField!=null && !contentRubies.isEmpty()) contentBgField.rubyList = new ArrayList<Ruby>(contentRubies);
				break;
				}
			            }
		            }
	            	}
	            	else if(elm.equals("true")); //dummy 
	            	else if(elm.equals("false")); //dummy 
	            	else keptXml = XmlKeep.add(keptXml, reader); //written by a later HyperZebra: kept and written back (FORMAT-VERSIONING-SPEC-ja.md)
	            }
	            if (eventType == XmlIn.END_ELEMENT) {
	            	String elm = reader.getLocalName();
	            	if(elm.equals("card")){
	            		break;
	            	}
	            }
		    } catch (Exception ex) {
			    XMLRead.readError(ex);
			    break;
	        }
	    }
	    if(!shapeList.isEmpty()) normalizeLayers(); //(a shape saved without a layer: over the parts read, under those made later)
	    return reader;
	}
	
	
	public void writeXML(XmlOut writer) throws XmlException {
        writer.writeStartElement("card");
        effects.writeXML(writer,"effects");
        Timeline.write(writer,timelines);
        Show.write(writer,shows);
        pictureEffects.writeXML(writer,"pictureEffects");
        writer.writeCharacters("\n\t\t");

        writer.writeStartElement("id");
        writer.writeCharacters(Integer.toString(id));
        writer.writeEndElement();
        writer.writeCharacters("\n\t\t");

        writer.writeStartElement("bitmap");
        writer.writeCharacters(bitmapName==null ? "" : bitmapName); //(a card the player made: New Card leaves it null)
        writer.writeEndElement();
        writer.writeCharacters("\n\t\t");
        //追加のペイントレイヤー(pictの上、下から順)
        if(layers!=null) for(PaintLayer l : layers) l.writeXML(writer);
        
        writer.writeStartElement("cantDelete");
        writer.writeCharacters(" ");
        writer.writeEmptyElement(cantDelete.toString()+" ");
        writer.writeCharacters(" ");
        writer.writeEndElement();
        writer.writeCharacters("\n\t\t");
        
        writer.writeStartElement("showPict");
        writer.writeCharacters(" ");
        writer.writeEmptyElement(showPict.toString()+" ");
        writer.writeCharacters(" ");
        writer.writeEndElement();
        writer.writeCharacters("\n\t\t");
        
        writer.writeStartElement("dontSearch");
        writer.writeCharacters(" ");
        writer.writeEmptyElement(dontSearch.toString()+" ");
        writer.writeCharacters(" ");
        writer.writeEndElement();
        writer.writeCharacters("\n\t\t");
        writeNextPartId(writer);
        
        if(marked){
            writer.writeStartElement("marked");
            writer.writeCharacters(" ");
            writer.writeEmptyElement("true ");
            writer.writeCharacters(" ");
            writer.writeEndElement();
            writer.writeCharacters("\n\t\t");
        }
        
        writer.writeStartElement("background");
        writer.writeCharacters(Integer.toString(bgid));
        writer.writeEndElement();
        writer.writeCharacters("\n\t\t");
        
        for(int i=0; i<partsList.size(); i++){
            OObject part = partsList.get(i);
            if(part.spawned) continue; //(made by spawn: not kept, SPRITE-GAMELOOP-SPEC-ja.md §4.4)
            if(part.getClass()==OButton.class){
            	((OButton)part).writeXML(writer);
            }
            else if(part.getClass()==OField.class){
            	((OField)part).writeXML(writer);
            }
        }
		if(shapeList!=null) for(OShape shape:shapeList){if(shape.spawned)continue;shape.writeXML(writer);writer.writeCharacters("\n\t\t");}
		Scene3DWorld.writeXML(this,writer); //the card's or background's 3D space (3D-BASIC-SPEC-ja.md §4.1)
		OSprite.writeLayer(this,writer); //its sprites (SPRITE-GAMELOOP-SPEC-ja.md §7.1)
		if(touchControls!=null && !touchControls.isEmpty()){ //its own touch controls (INPUT-TOUCH-PWA-SPEC-ja.md §4.2; an addition an older reader may ignore)
			writer.writeStartElement("touchControls"); writer.writeCharacters(touchControls); writer.writeEndElement(); writer.writeCharacters("\n\t\t");
		}
		writePanels(writer);

        for(int i=0; i<partsList.size(); i++){
            OObject part = partsList.get(i);
        	if(!part.spawned && part.getText().length()>0){
                writer.writeStartElement("content");
                writer.writeCharacters("\n\t\t\t");
                {
                    writer.writeStartElement("layer");
                    writer.writeCharacters("card");
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t\t");
                    
                    writer.writeStartElement("id");
                    writer.writeCharacters(Integer.toString(part.id));
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t\t");
                    
                    writer.writeStartElement("text");
                    writer.writeCharacters(part.getText());
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t");
                    
                    if(part.objectType.equals("field") && 
                    	((OField)part).styleList!=null)
                    {
                    	for(int j=0; j<((OField)part).styleList.size(); j++){
	                        writer.writeStartElement("stylerun");
	                        writer.writeCharacters("\n\t\t\t");
	                        {
		                        writer.writeStartElement("offset");
		                        writer.writeCharacters(Integer.toString(((OField)part).styleList.get(j).textPosition));
		                        writer.writeEndElement();
		                        writer.writeCharacters("\n\t\t\t");
	                        }
	                        {
		                        writer.writeStartElement("id");
		                        writer.writeCharacters(Integer.toString(((OField)part).styleList.get(j).styleId));
		                        writer.writeEndElement();
		                        writer.writeCharacters("\n\t\t");
	                        }
	                        writer.writeEndElement();
	                        writer.writeCharacters("\n\t\t");
                    	}
                    }
                    if(part instanceof OField && Ruby.any(((OField)part).rubyList)) OField.writeRubies(writer, ((OField)part).rubyList, "\n\t\t\t"); //(its readings: §7)
                }
                writer.writeEndElement();
                writer.writeCharacters("\n\t\t");
        	}
        }

        for(int i=0; i<bgfldList.size(); i++){
            OBgFieldData part = bgfldList.get(i);
        	if(part.text.length()>0){
                writer.writeStartElement("content");
                writer.writeCharacters("\n\t\t\t");
                {
                    writer.writeStartElement("layer");
                    writer.writeCharacters("background");
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t\t");
                    
                    writer.writeStartElement("id");
                    writer.writeCharacters(Integer.toString(part.id));
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t\t");
                    
                    writer.writeStartElement("text");
                    writer.writeCharacters(part.text);
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t");
                    
                    if(part.styleList!=null)
                        {
                        	for(int j=0; j<part.styleList.size(); j++){
    	                        writer.writeStartElement("stylerun");
    	                        writer.writeCharacters("\n\t\t\t");
    	                        {
    		                        writer.writeStartElement("offset");
    		                        writer.writeCharacters(Integer.toString(part.styleList.get(j).textPosition));
    		                        writer.writeEndElement();
    		                        writer.writeCharacters("\n\t\t\t");
    	                        }
    	                        {
    		                        writer.writeStartElement("id");
    		                        writer.writeCharacters(Integer.toString(part.styleList.get(j).styleId));
    		                        writer.writeEndElement();
    		                        writer.writeCharacters("\n\t\t");
    	                        }
    	                        writer.writeEndElement();
    	                        writer.writeCharacters("\n\t\t");
                        	}
                        }
                    if(Ruby.any(part.rubyList)) OField.writeRubies(writer, part.rubyList, "\n\t\t\t"); //(its readings on this card: §7)
                }
                writer.writeEndElement();
                writer.writeCharacters("\n\t\t");
        	}
        }

        for(int i=0; i<bgbtnList.size(); i++){
            OBgButtonData part = bgbtnList.get(i);
            //bgボタンが削除済み(またはbgが見つからない)ならそのカードのハイライト
            //情報は書かない。以前はここでNPEになり、自動保存スレッドが止まっていた。
            OButton bgBtn = GetBgBtnbyId(part.id);
        	if(bgBtn!=null && bgBtn.sharedHilite==false){
                writer.writeStartElement("content");
                writer.writeCharacters("\n\t\t\t");
                {
                    writer.writeStartElement("layer");
                    writer.writeCharacters("background");
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t\t");
                    
                    writer.writeStartElement("id");
                    writer.writeCharacters(Integer.toString(part.id));
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t\t");
                    
                    writer.writeStartElement("highlight");
                    writer.writeCharacters(" ");
                    writer.writeEmptyElement(Boolean.toString(part.check_hilite)+" ");
                    writer.writeCharacters(" ");
                    writer.writeEndElement();
                    writer.writeCharacters("\n\t\t");
                }
                writer.writeEndElement();
                writer.writeCharacters("\n\t\t");
        	}
        }
        
        writer.writeStartElement("name");
        writer.writeCharacters(name);
        writer.writeEndElement();
        writer.writeCharacters("\n\t\t");
        
        writeUserProps(writer);
        if(scene3dCard!=null && !scene3dCard.isEmpty()){ scene3dCard.writeXML(writer); writer.writeCharacters("\n\t\t"); } //the card's own values for its background's 3D scenes
        writer.writeStartElement("script");
        for(int i=0; i<scriptList.size(); i++){
        	writer.writeCharacters(scriptList.get(i));
        	if(i<scriptList.size()-1){
        		writer.writeCharacters("\n");
        	}
		}
        writer.writeEndElement();
        writer.writeCharacters("\n\t");
        
        if(osaScript!=null) UiHost.get().writeOsaScript(osaScript, writer, "\n\t"); //HyperCard 2.2+ compiled AppleScript, kept as is (OsaScript)

        XmlKeep.write(writer, keptXml, "\n\t\t"); //what a later HyperZebra wrote here (XmlKeep)
        writer.writeEndElement();
        writer.writeCharacters("\n\t");
	}


	/** The largest card or background block read: a sanity bound only (64 MB), the block walk has checked the size already. */
	static final int MAX_BLOCK_SIZE = 64<<20;

	//HCのスタックを変換
	@SuppressWarnings("unchecked")
	public boolean readCardBlock(DataInputStream dis, int blockSize){
		//System.out.println("====readCardBlock====");

		//(a card full of text fields can pass 2 MB: LottoGlueck's 196-field "Haufen" data card is 2491200 bytes)
		if(blockSize>MAX_BLOCK_SIZE || blockSize<50){
			stack.cdCacheList.remove(this); //no card was read: the listed cards are counted without it
			return false;
		}
		
		int offset = HCData.isV1() ? 50 : 54;
		
		//ブロックのデータを順次読み込み
		id = HCData.readCode(dis, 4);
		//HCStackDebug.debuginfo("id:"+Integer.toString(id));
		//System.out.println("id:"+id);
		if(id<0 || id >= 2265535){
			//System.out.println("!");
		}
		/*String tygersStr =*/ HCData.readStr(dis, HCData.isV1() ? 0 : 4); //1.x: ブロックIDの後の詰め物が無く、以降の項目が4バイト前にある
		//HCStackDebug.debuginfo("tygersStr:"+tygersStr);
		//System.out.println("tygersStr:"+tygersStr);
		int bitmapId = HCData.readCode(dis, 4);
		//HCStackDebug.debuginfo("bitmapId:"+Integer.toString(bitmapId));
		//System.out.println("bitmapId:"+bitmapId);
		if(bitmapId>0){
			bitmapName = "BMAP_"+bitmapId+".png";
		}
		int flags = HCData.readCode(dis, 2);
		//HCStackDebug.debuginfo("flags:0x"+Integer.toHexString(flags));
		//System.out.println("flags:"+flags);
		dontSearch = ((flags>>11)&0x01)!=0;
		showPict = !( ((flags>>13)&0x01)!=0);
		cantDelete = ((flags>>14)&0x01)!=0;
		/*String tygers2Str =*/ HCData.readStr(dis, 10);
		//System.out.println("tygers2Str:"+tygers2Str);
		/*int pageId =*/ HCData.readCode(dis, 4);
		//HCStackDebug.debuginfo("pageId:"+Integer.toString(pageId));
		//System.out.println("pageId:"+pageId);
		bgid = HCData.readCode(dis, 4);
		//HCStackDebug.debuginfo("bgid:"+Integer.toString(bgid));
		//System.out.println("bgid:"+bgid);
		int numofParts = HCData.readCode(dis, 2);
		//HCStackDebug.debuginfo("numofParts:"+Integer.toString(numofParts));
		//System.out.println("numofParts:"+numofParts);
		nextPartId = HCData.readCode(dis, 2); //the id the next new part gets (newPartId)
		/*int partListSize =*/ HCData.readCode(dis, 4);
		//System.out.println("tygers3Str:"+tygers3Str);
		int numofContents = HCData.readCode(dis, 2);
		//HCStackDebug.debuginfo("numofContents:"+Integer.toString(numofContents));
		//System.out.println("numofContents:"+numofContents);
		//the total size of the content records - not a script type: a script in AppleScript is told by its 'WOSA'
		//record after the script text (OsaScript)
		int contentsSize = HCData.readCode(dis, 4);
		
		for(int i=0; i<numofParts; i++){
			//System.out.println("==part "+i+"==");
			//HCStackDebug.debuginfo("==part "+i+"==");
			int dataLen = HCData.readCode(dis, 2);
			//System.out.println("dataLen:"+dataLen);
			//HCStackDebug.debuginfo("dataLen:"+Integer.toString(dataLen));
			if(dataLen<30){
				//System.out.println("!");
				/*if(dataLen>=0){
					dataLen = (dataLen<<8) + HCData.readCode(dis, 1);
				}*/
			}
			int pid = HCData.readCode(dis, 2);
			//System.out.println("part id:"+pid);
			//HCStackDebug.debuginfo("partid:"+Integer.toString(pid));
			offset += dataLen;
			if(offset > blockSize){
				//System.out.println("!");
			}
			if(pid<0 || pid >= 32768){
				//System.out.println("!");
			}
			int partType = HCData.readCode(dis, 1);
			//System.out.println("partType:"+partType);
			//HCStackDebug.debuginfo("partType:"+Integer.toString(partType));
			if(partType==1){
				OButton btn = new OButton(this, pid);
				btn.readButtonBlock(dis, dataLen);
				btnList.add(btn);
				partsList.add(btn);
			}
			else if(partType==2){
				OField fld = new OField(this, pid);
				fld.readFieldBlock(dis, dataLen);
				fldList.add(fld);
				partsList.add(fld);
			}
			else return false;
			
			//System.out.println("==end of part==");
		}

		for(HCData.PartContent content : HCData.readContents(dis, numofContents, contentsSize)){
			int rawPartId = content.partId;
			int encodedPartId = rawPartId;
			// A negative part ID denotes a card part; a positive ID denotes a
			// background part. readPartContent normalizes the numeric ID.
			// Recover the layer from the first two bytes already represented by
			// whether a matching card part exists.
			OObject cardPart = null;
			if(content.cardPart){
				for(int k=0; k<partsList.size(); k++){
					if(partsList.get(k).id == encodedPartId){
						cardPart = partsList.get(k);
						break;
					}
				}
			}
			if(content.cardPart && cardPart!=null){
				if(cardPart instanceof OField) HCData.decodeOneByteFonts(content, ((OField)cardPart).textFont, stack);
				cardPart.setText(content.text);
				if(cardPart.objectType.equals("field") && !content.styles.isEmpty()){
					OField fld = (OField)cardPart;
					if(fld.styleList==null) fld.styleList = new ArrayList<styleClass>();
					fld.styleList.addAll(content.styles);
				}
			}else if(!content.cardPart){
				OObject backgroundPart = null;
				for(OBackground background: stack.bgCacheList){
					if(background.id==bgid){
						backgroundPart = background.GetPartbyId(encodedPartId);
						break;
					}
				}
				if(backgroundPart instanceof OButton){
					OBgButtonData bgbtn = new OBgButtonData(this, encodedPartId);
					bgbtn.check_hilite = content.text.equals("1") ||
						content.text.equalsIgnoreCase("true");
					bgbtnList.add(bgbtn);
				}else{
					if(backgroundPart instanceof OField) HCData.decodeOneByteFonts(content, ((OField)backgroundPart).textFont, stack);
					OBgFieldData bgfld = new OBgFieldData(this, encodedPartId);
					bgfld.text = content.text;
					if(!content.styles.isEmpty()) bgfld.styleList = content.styles;
					bgfldList.add(bgfld);
				}
			}
		}

		// 宣言サイズで切り分けられたCARDストリームの残量を基準にする。
		// 旧offset計算にはcontentのパディング差によるずれがあり、次の
		// ブロックまで読み越すことがあった。
		resultStr nameResult = HCData.readTextToZero(dis, HCData.remaining(dis));
		name = nameResult.str;
		//System.out.println("name:"+name);
		//HCStackDebug.debuginfo("name:"+name);

		//CARDレベルのname(NUL終端文字列)の直後にパディングは無い。
		//以前はここに(条件付き、さらには無条件の)パディング読み飛ばしを
		//入れていたが、どちらも誤りだった。HyperZebraで書き出したものではない
		//複数のHyperCardスタックを読み込んで確認したところ、CARDレベルのnameの
		//直後にはパディングが一切無く、scriptがNULの直後に直接続いていた。
		//誤って1バイト読み飛ばしていたせいで、カードスクリプトの先頭1文字が
		//失われていた(例:「on opencard」が「n opencard」に化ける)。
		//なお、PART(ボタン/フィールド)レベルのname・scriptには実際に
		//無条件で1バイトパディングが入る(HCExport.writeCString参照)。
		//これはPARTレコード固有の仕様であり、CARD/BACKGROUNDレベルの
		//nameには当てはまらない。

		//HyperCard 2.2+: an AppleScript (OSA) script is source text + NUL + a compiled 'WOSA' record (OsaScript)
		resultStr scriptResult = HCData.readOsaScript(dis, HCData.remaining(dis), 0);
		if(scriptResult!=null) osaScript = scriptResult.osa;
		else scriptResult = HCData.readScriptToZero(dis, HCData.remaining(dis));
		String scriptStr = scriptResult.str;
		//System.out.println("scriptStr:"+scriptStr);
		//HCStackDebug.debuginfo("scriptStr:"+scriptStr);
		
		int remainLength = HCData.remaining(dis);
		//System.out.println("remainLength:"+remainLength);
		//HCStackDebug.debuginfo("remainLength:"+remainLength);
		if(remainLength > 100){
			//System.out.println("!");
		}
		if(remainLength<0){
			//System.out.println("!");
		}
		if(blockSize==800){
			//System.out.println("!");
		}
		if(remainLength>0) HCData.readStr(dis, remainLength);
		
		//スクリプト
		//limit引数を-1にして、末尾の空行(空文字列)が切り捨てられないようにする
		//(デフォルトのsplit("\n")は末尾の空文字列要素を削除してしまうため、
		//スクリプト末尾の空行が書き出すたびに失われてしまっていた)。
		String[] scriptAry = scriptStr.split("\n", -1);
		for(int i=0; i<scriptAry.length; i++)
		{
			scriptList.add(scriptAry[i]);
		}
		stringList = new ArrayList[scriptList.size()];
		typeList = new ArrayList[scriptList.size()];
		
		return true;
	}
	
	
	private static OCard buildOCard(OCard cd)
	{ return UiHost.get().buildOCard(cd); }

	
	public static BufferedImage makeAlphaImage(BufferedImage src, BufferedImage mask) {
		int width = src.getWidth();
		int height = src.getHeight();
		
		if(mask.getWidth() != width) return null;
		if(mask.getHeight() != height) return null;
		
		BufferedImage dst = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
	
		DataBuffer srcb = src.getRaster().getDataBuffer();
		DataBuffer maskb = mask.getRaster().getDataBuffer();
		DataBuffer dstb = dst.getRaster().getDataBuffer();
		
		for(int y=0; y<height; y++) {
			for(int x=0; x<width; x++) {
				int a = maskb.getElem(0, y * width + x);
				int rgb = srcb.getElem(0, y * width + x);
				// Replace, rather than OR, the source alpha. Color-table images are
				// initially opaque, and OR would make transparent cicn pixels opaque.
				dstb.setElem(0, y * width + x, (rgb & 0x00FFFFFF) | ((a & 0xFF) << 24));
			}
		}
		
		return dst;
	}
	
	public static BufferedImage makeAlphaImage2(BufferedImage in) {
		int width = in.getWidth();
		int height = in.getHeight();
		
		BufferedImage src = new BufferedImage(width,height, BufferedImage.TYPE_INT_RGB);
		BufferedImage dst = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
	
		Graphics2D g=src.createGraphics();
		g.drawImage(in, 0, 0, null);
		
		DataBuffer srcb = src.getRaster().getDataBuffer();
		DataBuffer dstb = dst.getRaster().getDataBuffer();
		
		for(int y=0; y<height; y++) {
			for(int x=0; x<width; x++) {
				int rgb = srcb.getElem(0, y * width + x);
				int mask = 0xFF000000;
				if((rgb&0xFF) > 0xE0) mask = 0x00000000;
				dstb.setElem(0, y * width + x, rgb | mask);
			}
		}
		
		return dst;
	}

	static void reloadCurrentCard(){
		if(HZ.stack().curCard==null) return;
		
		//画面作り直し
		int id = HZ.stack().curCard.id;
		//a tool chosen in openStack runs later on the event thread; when the stack was replaced meanwhile (an imported stack
		//reopened from its .hzb, cards still loading: AOL HyperDark modules) its card is not there yet - keep the screen as it is
		boolean cached = false;
		for(OCard cd : HZ.stack().cdCacheList) if(cd.stack==HZ.stack() && cd.id==id){ cached = true; break; }
		if(!cached) return;
		HZ.stack().curCard.removeData();
		if(HZ.stack().curCard.bg!=null) HZ.stack().curCard.bg.removeData();
		HZ.stack().curCard.bg = null;
		try {
			HZ.stack().curCard = OCard.getOCard(HZ.stack(), id, false);
			HZ.stack().curCard.bg = OBackground.getOBackground(HZ.stack(), HZ.stack().curCard, HZ.stack().curCard.bgid, false);
			HZ.stack().curCard.parent = HZ.stack().curCard.bg;
		} catch (xTalkException e1) {
			e1.printStackTrace();
		}
		
		//バックグラウンド編集の場合、カードのコンポーネントを外す
		UiHost.get().reattachCardViews();
	}
}

class MyLabel extends JLabel {
	/**
	 * 
	 */
	private static final long serialVersionUID = 1L;
	
	static MyLabel cdlabel = null;
	static MyLabel bglabel = null;
	OCardBase cd;
	//VoiceOver/NVDA: "Card picture"/"Background picture", not a nameless image
	@Override
	public javax.accessibility.AccessibleContext getAccessibleContext(){
		if(accessibleContext==null) accessibleContext = new AccessibleJLabel(){
			private static final long serialVersionUID = 1L;
			@Override public String getAccessibleName(){ return PartAccess.pictureName(cd); }
		};
		return accessibleContext;
	}
	
	static MyLabel getMyCdLabel(OCardBase in_cd){
		if(cdlabel==null) cdlabel = new MyLabel();
		cdlabel.cd = in_cd;
		cdlabel.setDoubleBuffered(HZ.useDoubleBuffer);
		return cdlabel;
	}
	
	static MyLabel getMyBgLabel(OCardBase in_cd){
		if(bglabel==null) bglabel = new MyLabel();
		bglabel.cd = in_cd;
		bglabel.setDoubleBuffered(HZ.useDoubleBuffer);
		return bglabel;
	}

	//2倍拡大表示モードでは、呼び出し元は今まで通り論理座標(x,y,w,h)を渡してよい。
	//実際のSwing上のサイズ・位置だけをここで拡大率倍する。
	@Override
	public void setBounds(int x, int y, int width, int height){
		Rectangle physical = Host.get().toPhysical(x, y, width, height);
		super.setBounds(physical.x, physical.y, physical.width, physical.height);
	}


    //@SuppressWarnings("restriction")
	@Override
    protected void paintComponent(Graphics g) {
    	if(Host.get().paintToolActive())return;
    	if(cd.objectType.equals("card")&&HZ.editBackground)return;
		//Graphics mainpaneg = PCARD.pc.mainPane.getGraphics();
		//Graphics paneg = PCARD.pc.getContentPane().getGraphics();
		//Field f = null;
		try {
			//f = sun.java2d.SunGraphics2D.class.getDeclaredField("surfaceData");
			//f.setAccessible(true);
		} catch (SecurityException e) {
			e.printStackTrace();
		//} catch (NoSuchFieldException e) {
		//	e.printStackTrace();
		}
		try {
		//	if(HZ.lockedScreen&&(f.get(paneg)==f.get(g)||f.get(mainpaneg)==f.get(g))) return;//g.drawImage(VEffect.oldoff,0,0,PCARD.pc.mainPane);
		} catch (IllegalArgumentException e) {
			e.printStackTrace();
		//} catch (IllegalAccessException e) {
		//	e.printStackTrace();
		}
    	
		//追加のペイントレイヤーがあれば平らにした絵(無ければpictそのもの)。絵の中の文字を訳したスタックでは訳した写し(PictureTranslation)
		BufferedImage pict = UiHost.get().pictureTranslationShown(cd, cd.composite());
		if(!cd.showPict||pict==null){
			if(cd.objectType.equals("background")){
				g.setColor(Color.WHITE);
				Rectangle r = g.getClipBounds();
				g.fillRect(r.x, r.y, r.width, r.height);
			}
			return;
		}
		if(cd.objectType.equals("card")&& cd!=HZ.stack().curCard) return;
		//a background picture narrower or shorter than the card (truePrint: 128 wide on a 160-wide card) leaves the rest
		//white in HyperCard; here the window's black showed through
		if(cd.objectType.equals("background")){
			int pw = Host.get().toPhysical(pict.getWidth()), ph = Host.get().toPhysical(pict.getHeight());
			if(pw<getWidth() || ph<getHeight()){
				g.setColor(Color.WHITE);
				g.fillRect(pw, 0, Math.max(0, getWidth()-pw), getHeight());
				g.fillRect(0, ph, Math.min(pw, getWidth()), Math.max(0, getHeight()-ph));
			}
		}

		//整数倍ならドット絵をにじませず、ピクセルパーフェクトに拡大表示する(最大125%などは滑らかに)
		PCARD.drawScaled(g, pict, 0, 0, PCARD.pc.mainPane);

		//addColor用
		/*if(HZ.stack().addColor != null){
			Graphics2D g2 = (Graphics2D) g;
			g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
			g2.drawImage(HZ.stack().addColor,0,0,null);
		}*/
    }
}

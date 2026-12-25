import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;
import java.io.StringReader;
import java.io.StringWriter;

/** Panel templates (OPanelTemplate) on the desktop: undo / redo of insert, rename and delete; what saving one reports and
 *  rewrites; shapes keep their place among the members; control characters survive; copy panel shares the snapshot; a
 *  stack without templates writes nothing new. */
public class PanelTemplateTest {
	private static void check(boolean condition, String label){
		if(!condition) throw new AssertionError(label);
	}
	private static Result execute(String script) throws Exception {
		MemoryData memory=new MemoryData();
		memory.treeset=new TreeSet<>();
		memory.nameList=new ArrayList<>();
		memory.valueList=new ArrayList<>();
		Method method=TTalk.class.getDeclaredMethod("doScript",OObject.class,OObject.class,String.class,String.class,MemoryData.class,String[].class,int.class);
		method.setAccessible(true);
		return (Result)method.invoke(TTalk.talk,null,null,"test",script,memory,new String[0],1);
	}

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk(); init.invoke(TTalk.talk);
		PCARD original=PCARD.pc;
		try{
			PCARD.pc=new PCARD(); HZ.setIntl(new International("English")); //the notes are checked in English
			OStack stack=new OStack(null);
			OCard card=new OCard(stack); card.id=1; stack.curCard=card; HZ.setStack(stack);
			OBackground bg=new OBackground(stack); card.bg=bg;
			bg.viewCard=card; card.parent=bg; bg.parent=stack;
			stack.bgCacheList.add(bg); stack.cdCacheList.add(card);
			OPanel box=card.newPanel("Box");
			OButton plus=new OButton(card,card.newPartId()); plus.name="Plus"; plus.setRect(10,10,50,40);
			OField value=new OField(card,card.newPartId()); value.name="Value"; value.setRect(60,10,120,40);
			OButton outside=new OButton(card,card.newPartId()); outside.name="Outside";
			for(OObject p : new OObject[]{plus,value,outside}){ card.partsList.add(p); if(p instanceof OButton) card.btnList.add((OButton)p); else card.fldList.add((OField)p); }
			plus.panelId=box.id; value.panelId=box.id;
			value.setTextInternal("a\u0001b"); //binary in a field (not valid XML 1.0 as it is)
			OShape ring=new OShape(card,50); ring.name="Ring"; ring.kind="ellipse"; ring.left=0; ring.top=0; ring.width=130; ring.height=50; ring.panelId=box.id;
			card.shapeList.add(ring);
			card.normalizeLayers();
			ring.layer=1; //between Plus and Value
			box.setScript("on refresh\n  put 1 into card field id "+value.id+" -- a comment: field \"Nope\"\n  set the hilite of btn id "+plus.id+" to true\n"
				+"  put 2 into field \"Value\"\n  get field \"Outside\"\n  put \"field id "+outside.id+"\" into x\n  set the hilite of button id "+outside.id+" to false\nend refresh");
			plus.setScript("on mouseUp\n  send \"step\" to panel \"Box\"\n  put 3 into field \"Value\"\nend mouseUp");

			//saving reports and rewrites what can be rewritten in the panel's own script only
			OPanelTemplate.Registration reg=OPanelTemplate.register(box,"Counter");
			String notes=String.join("\n",reg.notes);
			check(notes.contains("card field id "+value.id+" written as field \"Value\" of me"),"id reference rewritten: "+notes);
			check(notes.contains("btn id "+plus.id+" written as button \"Plus\" of me"),"btn id rewritten: "+notes);
			check(notes.contains("field \"Value\" written as field \"Value\" of me"),"unscoped name rewritten: "+notes);
			check(notes.contains("field \"Outside\" is outside the panel") && notes.contains("button id "+outside.id+" is outside the panel"),"outside references reported: "+notes);
			check(!notes.contains("Nope") && !notes.contains("\"field id "),"comments and strings are not references: "+notes);
			check(notes.contains("panel \"Box\" reaches the panel by its name"),"the panel by name reported: "+notes);
			check(notes.contains("button \"Plus\", line 3") && notes.contains("finds the first part of that name"),"a member script's unscoped name reported: "+notes);
			check(box.getScriptText().contains("card field id "+value.id),"the panel itself keeps its script");
			check(reg.template.memberCount==3,"three members");

			//insert as one undo step; redo brings the same panel back
			AuthoringUndo history=stack.authoringUndo; history.context(card);
			AuthoringUndo.Snapshot before=history.snapshot();
			reg.template.insertInto(card, "Copy"); //(the script command, which reloads the card on screen: PanelTemplatePlayerTest)
			history.record(before);
			OPanel copy=card.getPanel("Copy");
			check(copy!=null && copy.members().size()==3,"inserted: "+card.panelList);
			check(copy.getScriptText().contains("into field \"Value\" of me -- a comment") && copy.getScriptText().contains("button \"Plus\" of me to true")
				&& copy.getScriptText().contains("button id "+outside.id+" to false"),"inserted script: "+copy.getScriptText());
			OField copiedValue=(OField)copy.members().get(1);
			check(copiedValue.getText().equals("a\u0001b"),"control characters survive: "+copiedValue.getText());
			check(copiedValue.id!=value.id && copiedValue.name.equals("Value"),"new id, same name");
			OShape copiedRing=(OShape)copy.members().get(2);
			card.normalizeLayers();
			int plusAt=card.partsList.indexOf(copy.members().get(0));
			check(copiedRing.layer==plusAt+1 && copiedRing.id!=ring.id,"the shape lies between the copied Plus and Value: "+copiedRing.layer+" "+plusAt);
			int panels=card.panelList.size(), parts=card.partsList.size(), shapes=card.shapeList.size();
			check(history.restore(false) && card.getPanel("Copy")==null && card.partsList.size()==parts-2 && card.shapeList.size()==shapes-1,"insert undone");
			check(history.restore(true) && card.getPanel("Copy")==copy && card.partsList.size()==parts && card.panelList.size()==panels,"insert redone");

			//rename and delete of a template are undo steps; a deleted template's panels stay
			before=history.snapshot();
			OPanelTemplate.rename(stack, reg.template, "Counter 2");
			history.record(before);
			check(OPanelTemplate.named(stack,"Counter 2")!=null && OPanelTemplate.named(stack,"Counter")==null,"renamed");
			check(history.restore(false) && OPanelTemplate.named(stack,"Counter")!=null,"rename undone");
			before=history.snapshot();
			OPanelTemplate.delete(stack, OPanelTemplate.named(stack,"Counter"));
			history.record(before);
			check(stack.panelTemplates.isEmpty() && card.getPanel("Copy")!=null,"deleted; the inserted panel stays");
			check(history.restore(false) && stack.panelTemplates.size()==1,"delete undone");

			//XML round trip: ids, names, the snapshot with its control character
			StringWriter text=new StringWriter();
			var w=StaxXml.out(text);
			w.writeStartElement("stack");
			OPanelTemplate.writeAll(w, stack);
			w.writeEndElement();
			w.close();
			OStack read=new OStack(null);
			var r=XmlText.decodingReader(StaxXml.in(new StringReader(text.toString())));
			while(r.hasNext()) if(r.next()==XmlIn.START_ELEMENT && r.getLocalName().equals("panelTemplates")){ OPanelTemplate.readAll(r, read); break; }
			check(read.panelTemplates.size()==1 && read.panelTemplates.get(0).id==reg.template.id && read.panelTemplates.get(0).xml.equals(reg.template.xml)
				&& read.lastPanelTemplateId==reg.template.id,"templates XML round trip");
			StringWriter none=new StringWriter();
			var nw=StaxXml.out(none); nw.writeStartElement("stack"); OPanelTemplate.writeAll(nw, new OStack(null)); nw.writeEndElement(); nw.close();
			check(!none.toString().contains("panelTemplate"),"a stack without templates writes nothing new");

			//copy panel uses the same snapshot: custom properties of the panel and members come along, the name stays
			box.setUserProp("kind","counter");
			plus.setUserProp("role","up");
			OCard other=new OCard(stack); other.id=2; other.bg=bg; other.parent=bg; stack.cdCacheList.add(other);
			OPanel copied=box.copyTo(other);
			check(copied!=box && copied.name.equals("Box") && "counter".equals(copied.userProp("kind"))
				&& "up".equals(copied.members().get(0).userProp("role")) && copied.members().size()==3,"copy panel copies custom properties");
			check(copied.getScriptText().equals(box.getScriptText()),"copy panel does not rewrite the script");
			//a panel's reference in a variable (as insert panel template puts it in it): writing and reading reach that panel's
			//members, not the card's first part of the name (a member of Box)
			String boxValue=value.getText();
			card.setScript("on probe\n  put \"card panel id "+copy.id+"\" into p\n  put \"Q\" into field \"Value\" of p\n"
				+"  put field \"Value\" of p into a\n  put the short name of button 1 of p into b\n  put the long name of field \"Value\" of p into c\n  put a & \"|\" & b & \"|\" & c into r\n"
				+"  set the name of button \"Outside\" to r\nend probe");
			execute("send \"probe\" to this card");
			check(copiedValue.getText().equals("Q") && value.getText().equals(boxValue),"put into field of a panel variable: "+copiedValue.getText()+" / "+value.getText());
			check(outside.name.startsWith("Q|Plus|card field \"Value\""),"read through a panel variable: "+outside.name);
			card.setScript("");
			System.out.println("PanelTemplateTest OK");
		}finally{
			PCARD.pc=original;
		}
	}
}

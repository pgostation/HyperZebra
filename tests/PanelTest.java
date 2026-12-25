import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;
import java.io.StringReader;
import java.io.StringWriter;

public class PanelTest {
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
	private static String xml(OObject part) throws Exception {
		StringWriter text=new StringWriter();
		var writer=StaxXml.out(text);
		if(part instanceof OButton) ((OButton)part).writeXML(writer);
		else ((OField)part).writeXML(writer);
		writer.close();
		return text.toString();
	}
	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk(); init.invoke(TTalk.talk);
		PCARD original=PCARD.pc;
		try{
			PCARD.pc=new PCARD();
			OStack stack=new OStack(null);
			OCard card=new OCard(stack); card.id=1; stack.curCard=card; HZ.setStack(stack);
			OBackground bg=new OBackground(stack); card.bg=bg;
			OButton button=new OButton(card,1); button.name="OK"; button.left=10; button.top=20; button.width=30; button.height=20;
			OField field=new OField(card,2); field.name="Label"; field.left=50; field.top=30; field.width=60; field.height=20;
			OButton other=new OButton(card,3); other.left=200; other.top=100;
			card.btnList.add(button); card.btnList.add(other); card.fldList.add(field);
			card.partsList.add(button); card.partsList.add(field); card.partsList.add(other);
			AuthoringUndo history=stack.authoringUndo; history.context(card);
			//a panel is made like a button (create panel / New Panel) and gets newPanel
			card.setScript("on newPanel\nglobal log\nput the name of the target into log\nend newPanel");
			execute("global log\nput empty into log\ncreate panel \"Header\"");
			check(card.panelList.size()==1 && card.panelList.get(0).id==1 && "Header".equals(card.panelList.get(0).name),"create panel");
			check("card panel \"Header\"".equals(execute("global log\nreturn log").theResult),"newPanel goes to the new panel: "+execute("global log\nreturn log").theResult);
			card.setScript("");
			OPanel header=card.getPanel("Header");
			check(header.members().isEmpty() && "0,0,0,0".equals(execute("return the rect of panel \"Header\"").theResult),"a new panel has no members");
			AuthoringUndo.Snapshot before=history.snapshot();
			execute("set the panel of button \"OK\" to \"Header\"\nset the panel of field \"Label\" to \"header\"");
			history.record(before);
			check(button.panelId==header.id && field.panelId==header.id,"script assigns membership by the panel's id");
			check(history.restore(false) && button.panelId==0 && field.panelId==0,"membership undo");
			check(history.restore(true) && button.panelId==header.id && field.panelId==header.id,"membership redo");
			boolean refused=false;
			try{ execute("set the panel of button \"OK\" to \"Nowhere\""); }catch(Exception e){ refused=true; }
			check(refused && button.panelId==header.id,"a panel must exist before a part goes into it");
			OButton savedButton=new OButton(card,10);
			savedButton.readXML(StaxXml.in(new StringReader(xml(button))));
			check(savedButton.panelId==header.id,"button XML round trip");
			OField savedField=new OField(card,11);
			savedField.readXML(StaxXml.in(new StringReader(xml(field))));
			check(savedField.panelId==header.id,"field XML round trip");
			check("Header".equals(execute("return the panel of button \"OK\"").theResult),"the panel of a part is its panel's name");
			//referred to like a button: by name, number or id; with a name, number, id and long name of its own
			check(execute("return the id of panel 1").theResult.equals("1"),"panel N, the id of panel");
			check(execute("return the short name of panel id 1").theResult.equals("Header"),"panel id N");
			check(execute("return the number of panel \"Header\"").theResult.equals("1"),"the number of panel");
			check(execute("return the number of panels").theResult.equals("1"),"the number of panels");
			check(execute("return the number of card panels").theResult.equals("1"),"the number of card panels");
			check(execute("return the number of bkgnd panels").theResult.equals("0"),"the number of bkgnd panels");
			check(execute("return the name of panel \"Header\"").theResult.equals("card panel \"Header\""),"the name of panel");
			check(execute("return the long name of panel \"Header\"").theResult.startsWith("card panel \"Header\" of card id 1"),"the long name of panel: "+execute("return the long name of panel \"Header\"").theResult);
			check(execute("return there is a panel \"Header\"").theResult.equals("true") && execute("return there is a panel \"None\"").theResult.equals("false"),"there is a panel");
			execute("create panel \"2\"");
			check(execute("return the id of panel \"2\"").theResult.equals("2") && execute("return the short name of panel 2").theResult.equals("2"),"a quoted number is a name");
			execute("delete panel \"2\"");
			check(card.panelList.size()==1,"delete panel");
			execute("create panel \"Spare\"");
			check(card.getPanel("Spare").id==3,"ids are not reused");
			execute("delete panel \"Spare\"");
			//its rectangle is the members'; moving it moves them
			check("10,20,110,50".equals(execute("return the rect of panel \"Header\"").theResult),"panel bounds");
			execute("set the loc of panel \"Header\" to 100,100");
			check(button.left==50 && button.top==85 && field.left==90 && field.top==95,"script moves panel");
			check(other.left==200 && other.top==100,"unrelated part stays put");
			//its own visible: hiding it hides the members without changing theirs
			execute("hide panel \"Header\"");
			check("false".equals(execute("return the visible of panel \"Header\"").theResult),"the panel is hidden");
			check(button.getVisible() && field.getVisible() && !button.isShown() && !field.isShown(),"members keep their visible but are not shown");
			check("true".equals(execute("return the visible of button \"OK\"").theResult),"the visible of a member is its own");
			execute("show panel \"Header\"");
			check(button.isShown() && field.isShown(),"script shows panel");
			execute("hide button \"OK\"\nhide panel \"Header\"\nshow panel \"Header\"");
			check(!button.isShown() && field.isShown(),"showing the panel leaves a hidden member hidden");
			execute("show button \"OK\"");
			check(button.isShown(),"member shown again");
			execute("create panel \"Spare\"\nhide panel \"Spare\"\nset the panel of button id 3 to \"Spare\"");
			check(!other.isShown() && other.getVisible(),"a part going into a hidden panel is hidden");
			execute("delete panel \"Spare\"");
			check(other.panelId==0 && other.isShown(),"deleting a panel keeps its members, out of any panel");
			//card and background panels, as card and background buttons
			HZ.editBackground=true;
			try{ execute("create panel \"Header\""); }finally{ HZ.editBackground=false; }
			OButton bgButton=new OButton(bg,4);
			bg.partsList.add(bgButton); bg.btnList.add(bgButton);
			bgButton.panelId=bg.getPanel("Header").id;
			check(execute("return the number of bkgnd panels").theResult.equals("1"),"background panels are counted apart");
			execute("hide card panel \"Header\"");
			check(!button.isShown() && !field.isShown() && bgButton.isShown(),"card panel scope");
			execute("show card panel \"Header\"\nhide background panel \"Header\"");
			check(button.isShown() && field.isShown() && !bgButton.isShown(),"background panel scope");
			execute("show background panel \"Header\"");
			//as a group in LiveCode and OpenXTalk: a script that moves a member moves that member alone
			execute("set the topLeft of button \"OK\" to 60,90");
			check(button.left==60 && button.top==90 && field.left==90 && field.top==95,"a script moves a member alone");
			execute("set the left of field \"Label\" to 120\nset the loc of field \"Label\" to the loc of field \"Label\"");
			check(button.left==60 && button.top==90 && field.left==120,"and a field");
			execute("set the topLeft of button \"OK\" to 50,85\nset the topLeft of field \"Label\" to 90,95");
			execute("set the left of panel \"Header\" to 60\nset the top of panel \"Header\" to 90");
			check(button.left==60 && button.top==90 && field.left==100 && field.top==100,"the panel's own place moves them all");
			//by hand (a part tool's drag, the arrow keys): the whole panel, or with Select Parts in Panels the part alone
			card.moveByHand(button,5,-3);
			check(button.left==65 && button.top==87 && field.left==105 && field.top==97,"moved by hand: the whole panel");
			HZ.selectPanelParts=true;
			try{ card.moveByHand(button,-5,3); }finally{ HZ.selectPanelParts=false; }
			check(button.left==60 && button.top==90 && field.left==105 && field.top==97,"Select Parts in Panels: the part alone");
			card.moveByHand(field,-5,3);
			check(button.left==55 && button.top==93 && field.left==100 && field.top==100,"moved by hand again: the whole panel");
			execute("set the panel of field \"Label\" to empty");
			card.moveByHand(button,15,2);
			check(field.left==100 && field.top==100,"clearing membership separates part");
			//renaming leaves the members in it
			execute("set the name of panel \"Header\" to \"Top\"");
			check(button.panelId==header.id && "Top".equals(execute("return the panel of button \"OK\"").theResult),"rename keeps the members");
			//contents and data: kept by the panel, even with no members
			execute("set the panel of button \"OK\" to empty\ncreate panel \"Player\"");
			button.panelId=card.getPanel("Player").id; field.panelId=card.getPanel("Player").id;
			execute("put \"Hello\" into panel \"Player\"");
			check("Hello".equals(execute("return the text of panel \"Player\"").theResult),"panel text");
			check("Hello!".equals(execute("return panel \"Player\" & \"!\"").theResult),"panel as a container");
			execute("put \"a,b\" into line 2 of panel \"Player\"\nput \"X\" into item 2 of line 2 of panel \"Player\"");
			check("Hello\na,X".equals(execute("return panel \"Player\"").theResult),"chunks of the panel text");
			check("X".equals(execute("return item 2 of line 2 of panel \"Player\"").theResult),"read a chunk of the panel text");
			execute("put \"Hello\" into panel \"Player\"");
			execute("set the data \"score\" of panel \"Player\" to 100");
			check("100".equals(execute("return the data \"score\" of panel \"Player\"").theResult),"set/get the data key");
			check("101".equals(execute("return the data \"SCORE\" of panel \"Player\" + 1").theResult),"keys ignore case, value in an expression");
			execute("put \"Taro\" into the data[\"name\"] of panel \"Player\"");
			check("Taro".equals(execute("return the data[\"name\"] of panel \"Player\"").theResult),"bracket form with put");
			execute("put \"k\" into x\nset the data x of panel \"Player\" to \"by variable\"");
			check("by variable".equals(execute("return the data \"k\" of panel \"Player\"").theResult),"key from a variable");
			//the panel named by a variable or a value in parentheses (read before the expression's variables get their values)
			int playerNumber=card.panelList.indexOf(card.getPanel("Player"))+1;
			check("101".equals(execute("put "+playerNumber+" into i\nreturn the data \"score\" of panel i + 1").theResult),"panel number from a variable");
			check("100".equals(execute("put "+(playerNumber-1)+" into i\nreturn the data \"score\" of panel (i + 1)").theResult),"panel number in parentheses");
			check("100x".equals(execute("put \"Player\" into p\nreturn the data \"score\" of panel p & \"x\"").theResult),"panel name from a variable");
			check("100".equals(execute("put the id of panel \"Player\" into n\nreturn the data \"score\" of panel id n of this card").theResult),"panel id from a variable");
			execute("put \"Player\" into p\nset the data \"tmp\" of panel p to 5\nadd 2 to the data \"tmp\" of panel p");
			check("7".equals(execute("put \"Player\" into p\nreturn the data \"tmp\" of panel p").theResult),"set and add through a variable");
			execute("set the data \"tmp\" of panel \"Player\" to empty");
			execute("put \" pts\" after the data \"score\" of panel \"Player\"");
			check("100 pts".equals(execute("return the data \"score\" of panel \"Player\"").theResult),"put after a data key");
			check("score\nname\nk".equals(execute("return the dataKeys of panel \"Player\"").theResult),"dataKeys in order");
			check("Taro".equals(execute("put the data of panel \"Player\" into d\nreturn d[\"name\"]").theResult),"the data is a dictionary");
			check("3".equals(execute("put 0 into n\nrepeat for each key in the data of panel \"Player\"\nadd 1 to n\nend repeat\nreturn n").theResult),"repeat over the data keys");
			execute("set the data \"k\" of panel \"Player\" to empty");
			check("score\nname".equals(execute("return the dataKeys of panel \"Player\"").theResult),"empty removes a key");
			check("x".equals(execute("put \"x\" into data\nreturn data").theResult),"a variable named data still works");
			check("Taro".equals(execute("put {data: \"Taro\"} into person\nreturn the data of person").theResult),"collection key named data still works");
			execute("set the panel of button \"OK\" to empty\nset the panel of field \"Label\" to empty");
			check("Hello".equals(execute("return the text of panel \"Player\"").theResult) && card.getPanel("Player")!=null,"a panel without members stays, with its contents");
			execute("set the data of panel \"Player\" to {a: 1, b: 2}");
			check("a\nb".equals(execute("return the dataKeys of panel \"Player\"").theResult),"set the data to a dictionary");
			execute("set the data of panel \"Player\" to \"{\" & quote & \"level\" & quote & \": 3}\"");
			check("level".equals(execute("return the dataKeys of panel \"Player\"").theResult) && "3".equals(execute("return the data \"level\" of panel \"Player\"").theResult),"set the data to a JSON object");
			execute("set the data of panel \"Player\" to empty\nput empty into panel \"Player\"");
			check(card.getPanel("Player")!=null,"an empty panel stays until it is deleted");
			//saved with the card and read back: id, name, visible, contents, values, script
			OPanel player=card.getPanel("Player");
			player.setText("Hello"); player.setData("score","100 pts"); player.setData("name","Taro"); player.setVisible(false);
			player.setScript("on mouseUp\nbeep\nend mouseUp");
			StringWriter cardXml=new StringWriter();
			var cw=StaxXml.out(cardXml);
			cw.writeStartElement("card"); card.writePanels(cw); cw.writeEndElement(); cw.close();
			OCard loaded=new OCard(stack);
			var cr=StaxXml.in(new StringReader(cardXml.toString()));
			while(cr.hasNext()){ if(cr.next()==XmlIn.START_ELEMENT && cr.getLocalName().equals("panel")) loaded.readPanel(cr); }
			OPanel back=loaded.getPanel("player");
			check(loaded.panelList.size()==card.panelList.size(),"every panel is saved");
			check(back!=null && back.id==player.id && "Hello".equals(back.getText()) && "100 pts".equals(back.getData("score")) && "Taro".equals(back.getData("name"))
				&& !back.getVisible() && back.getScriptText().contains("beep"),"panel XML round trip");
			player.setVisible(true); player.setScript("");
			//Panel Info > Data…: applied as one authoring edit, undone together
			player.setAllData(""); player.setText(""); player.setData("keep","1");
			java.util.List<String[]> rows=new ArrayList<String[]>();
			rows.add(new String[]{"a","1"}); rows.add(new String[]{" ",""}); rows.add(new String[]{"A","2"});
			AuthoringUndo.Snapshot beforeDialog=history.snapshot();
			PanelDataDialog.apply(player, rows);
			history.record(beforeDialog);
			check("a".equals(player.dataKeys()) && "2".equals(player.getData("a")),"data rows applied (empty key dropped, repeated key keeps its last value)");
			check(history.restore(false) && "keep".equals(player.dataKeys()),"panel data undo");
			check(history.restore(true) && "2".equals(player.getData("a")),"panel data redo");
			AuthoringUndo.Snapshot beforeDelete=history.snapshot();
			button.panelId=player.id;
			execute("delete panel \"Player\"");
			history.record(beforeDelete);
			check(card.getPanel("Player")==null && button.panelId==0,"delete panel takes the members out");
			check(history.restore(false) && card.getPanel("Player")==player && "2".equals(player.getData("a")),"delete panel undo");
			button.panelId=0;
			//Panel scripts: button → its panel → card → background
			execute("create panel \"Controls\"\nset the panel of button \"OK\" to \"Controls\"\nset the panel of field \"Label\" to \"Controls\"");
			execute("global log\nput empty into log");
			execute("set the script of panel \"Controls\" to \"on foo\" & return & \"end foo\"");
			check("on foo\nend foo".equals(execute("return the script of panel \"Controls\"").theResult),"set the script of panel");
			card.getPanel("Controls").setScript("on mouseUp\nglobal log\nput the short name of me & \",\" & the short name of the target & \";\" after log\npass mouseUp\nend mouseUp\nfunction double x\nreturn x*2\nend double");
			check(execute("return the script of panel \"Controls\"").theResult.startsWith("on mouseUp"),"the script of panel");
			card.setScript("on mouseUp\nglobal log\nput \"card;\" after log\nend mouseUp");
			execute("send \"mouseUp\" to button \"OK\"");
			check("Controls,OK;card;".equals(execute("global log\nreturn log").theResult),"button passes to its panel, the panel passes to the card: "+execute("global log\nreturn log").theResult);
			button.setScript("on mouseUp\nglobal log\nput \"button;\" after log\nend mouseUp");
			execute("global log\nput empty into log\nsend \"mouseUp\" to button \"OK\"");
			check("button;".equals(execute("global log\nreturn log").theResult),"a handled message stops at the button");
			button.setScript("on mouseUp\nglobal log\nput \"button;\" after log\npass mouseUp\nend mouseUp");
			execute("global log\nput empty into log\nsend \"mouseUp\" to button \"OK\"");
			check("button;Controls,OK;card;".equals(execute("global log\nreturn log").theResult),"pass from the button reaches the panel");
			button.setScript("");
			execute("global log\nput empty into log\nsend \"mouseUp\" to button id 3");
			check("card;".equals(execute("global log\nreturn log").theResult),"a part in no panel goes straight to the card");
			execute("global log\nput empty into log\nsend \"mouseUp\" to panel \"Controls\"");
			check("Controls,Controls;card;".equals(execute("global log\nreturn log").theResult),"send to panel");
			field.setScript("on test\nglobal log\nput double(21) into log\nend test");
			execute("send \"test\" to field \"Label\"");
			check("42".equals(execute("global log\nreturn log").theResult),"a member calls a function of its panel");
			card.getPanel("Controls").setScript(card.getPanel("Controls").getScriptText()+"\non beep\nglobal log\nput \"quiet\" into log\nend beep");
			field.setScript("on test\nbeep\nend test");
			execute("send \"test\" to field \"Label\"");
			check("quiet".equals(execute("global log\nreturn log").theResult),"a panel overrides a built-in command for its members");
			//background part → background panel → card → background
			bg.setScript("on mouseUp\nglobal log\nput \"bg;\" after log\nend mouseUp");
			bg.viewCard=card;
			card.parent=bg; bg.parent=stack; //as OCard does when the card is shown
			bgButton.name="Tool";
			bg.getPanel("Header").setScript("on mouseUp\nglobal log\nput \"tools;\" after log\npass mouseUp\nend mouseUp");
			card.setScript("on mouseUp\nglobal log\nput \"card;\" after log\npass mouseUp\nend mouseUp");
			execute("global log\nput empty into log\nsend \"mouseUp\" to bkgnd button \"Tool\"");
			check("tools;card;bg;".equals(execute("global log\nreturn log").theResult),"background panel between the part and the card: "+execute("global log\nreturn log").theResult);
			AuthoringUndo.Snapshot beforeScript=history.snapshot();
			card.getPanel("Controls").setScript("on mouseUp\nend mouseUp");
			history.record(beforeScript);
			check(history.restore(false) && execute("return the script of panel \"Controls\"").theResult.contains("function double"),"panel script undo reloads the handlers");
			execute("set the name of panel \"Controls\" to \"Pad\"");
			check(execute("return the script of panel \"Pad\"").theResult.contains("function double"),"rename keeps the script");
			check(ScriptEditor.scriptedObjects(stack).contains(card.getPanel("Pad")),"Find in Stack searches panel scripts");
			System.out.println("Panel tests passed.");
		}finally{ PCARD.pc=original; }
	}
}

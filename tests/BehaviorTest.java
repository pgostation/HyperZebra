import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;
import java.io.StringReader;
import java.io.StringWriter;

/** Shared behaviors (OBehavior): the message path, me / the target, script locals per object, the behavior property,
 *  rename / delete, undo, XML, a missing definition, the Script Editor's predicted path. */
public class BehaviorTest {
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
	private static String log(String statements) throws Exception {
		execute("global log\nput empty into log\n"+statements);
		return execute("global log\nreturn log").theResult;
	}
	private static boolean fails(String script){
		try{ execute(script); return false; }catch(Exception e){ return true; }
	}
	private static String logger(String handler, String text, boolean pass){
		return "on "+handler+"\nglobal log\nput "+text+" & \";\" after log\n"+(pass ? "pass "+handler+"\n" : "")+"end "+handler;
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
			bg.viewCard=card; card.parent=bg; bg.parent=stack;
			OButton ok=new OButton(card,1); ok.name="OK";
			OButton two=new OButton(card,2); two.name="Two";
			card.btnList.add(ok); card.btnList.add(two); card.partsList.add(ok); card.partsList.add(two);
			OPanel header=card.newPanel("Header");
			ok.panelId=header.id;
			AuthoringUndo history=stack.authoringUndo; history.context(card);

			//definitions: unique names ignoring case, stable ids
			OBehavior saveAction=OBehavior.create(stack, "SaveAction", logger("test","\"beh:\" & the short name of me & \"/\" & the short name of the target",true));
			OBehavior panelBeh=OBehavior.create(stack, "PanelBeh", logger("test","\"pbeh:\" & the short name of me & \"/\" & the short name of the target",true));
			check(saveAction.id==1 && panelBeh.id==2,"behavior ids");
			boolean dup=false;
			try{ OBehavior.create(stack, "saveaction", ""); }catch(xTalkException e){ dup=true; }
			check(dup && stack.behaviors.size()==2,"behavior names are unique ignoring case");


			//button → its behavior → panel → the panel's behavior → card → background
			ok.setScript(logger("test","\"btn\"",true));
			header.setScript(logger("test","\"panel\"",true));
			card.setScript(logger("test","\"card\"",true));
			bg.setScript(logger("test","\"bg\"",false));
			check(log("send \"test\" to button \"OK\"").equals("btn;panel;card;bg;"),"no behaviors: the path as before");
			execute("set the behavior of button \"OK\" to \"SaveAction\"\nset the behavior of panel \"Header\" to \"panelbeh\"");
			check(ok.behaviorId==saveAction.id && header.behaviorId==panelBeh.id,"set the behavior stores the id");
			check("SaveAction".equals(execute("return the behavior of button \"OK\"").theResult),"the behavior is the definition's name");
			check("".equals(execute("return the behavior of button \"Two\"").theResult),"no behavior: empty");
			check(log("send \"test\" to button \"OK\"").equals("btn;beh:OK/OK;panel;pbeh:Header/OK;card;bg;"),
				"the order of the stops: "+log("send \"test\" to button \"OK\""));
			//a handler that ends the message stops it there; one that is not there lets it go on
			ok.setScript(logger("test","\"btn\"",false));
			check(log("send \"test\" to button \"OK\"").equals("btn;"),"the object's own handler ends it before its behavior");
			ok.setScript("");
			check(log("send \"test\" to button \"OK\"").equals("beh:OK/OK;panel;pbeh:Header/OK;card;bg;"),"no own handler: the behavior next");
			saveAction.setScript(logger("test","\"beh\"",false));
			check(log("send \"test\" to button \"OK\"").equals("beh;"),"a behavior handler that ends the message stops it (an edit reaches it)");
			saveAction.setScript(logger("test","\"beh:\" & the short name of me & \"/\" & the short name of the target",true));
			header.setScript("");
			check(log("send \"test\" to button \"OK\"").equals("beh:OK/OK;pbeh:Header/OK;card;bg;"),"the panel's behavior: me the panel, the target the member");

			//a background part in a background panel, both with behaviors: as the panel path, and through the card
			HZ.editBackground=true;
			try{ execute("create panel \"Tools\""); }finally{ HZ.editBackground=false; }
			OButton tool=new OButton(bg,5); tool.name="Tool";
			bg.partsList.add(tool); bg.btnList.add(tool);
			tool.panelId=bg.getPanel("Tools").id;
			execute("set the behavior of bkgnd button \"Tool\" to \"SaveAction\"\nset the behavior of bkgnd panel \"Tools\" to \"PanelBeh\"");
			check(log("send \"test\" to bkgnd button \"Tool\"").equals("beh:Tool/Tool;pbeh:Tools/Tool;card;bg;"),
				"background part and panel: "+log("send \"test\" to bkgnd button \"Tool\""));

			//shared commands and functions run for each object; script locals belong to the object and the definition
			OBehavior counter=OBehavior.create(stack, "Counter",
				"local count\non bump\nadd 1 to count\nglobal log\nput the short name of me & \"=\" & count & \";\" after log\nend bump\n"
				+"function twice x\nreturn x*2 & the short name of me\nend twice");
			OBehavior.assign(two, counter);
			OBehavior.assign(ok, counter);
			ok.setScript("local count\non own\nadd 10 to count\nglobal log\nput \"own=\" & count & \";\" after log\nend own\n"
				+"on mouseUp\nglobal log\nput twice(3) & \";\" after log\nend mouseUp");
			check(log("send \"bump\" to button \"OK\"\nsend \"bump\" to button \"OK\"\nsend \"bump\" to button \"Two\"\nsend \"own\" to button \"OK\"\nsend \"bump\" to button \"OK\"")
				.equals("OK=1;OK=2;Two=1;own=10;OK=3;"),"script locals per object and apart from the object's own: "+log("send \"bump\" to button \"OK\""));
			check(log("send \"mouseUp\" to button \"OK\"").equals("6OK;"),"a function call from the object's script reaches its behavior");
			//its script set again: the locals start again, as an object's do
			counter.setScript(counter.getScriptText());
			check(log("send \"bump\" to button \"Two\"").equals("Two=1;"),"locals start again when the script is set");
			//unassigned: its state goes
			OBehavior.assign(two, null);
			check(two.behaviorCode==null && log("send \"bump\" to button \"Two\"").equals(""),"no behavior, no handler");

			//rename: assignments keep the id
			counter.rename("Tally");
			check("Tally".equals(execute("return the behavior of button \"OK\"").theResult),"renaming shows the new name");
			//delete: refused while used, with the users named; allowed once none has it
			boolean refused=false;
			try{ counter.delete(); }catch(xTalkException e){ refused=e.getMessage().contains("OK"); }
			check(refused && stack.behaviors.contains(counter),"a definition in use is not deleted");
			execute("set the behavior of button \"OK\" to empty");
			check(ok.behaviorId==0,"set the behavior to empty");
			counter.delete();
			check(!stack.behaviors.contains(counter),"delete once unused");
			check(fails("set the behavior of button \"OK\" to \"Tally\""),"a name that is no behavior is an error");
			check(fails("set the behavior of this card to \"SaveAction\"") && card.behaviorId==0,"cards have no behavior");

			//undo / redo of an assignment
			AuthoringUndo.Snapshot before=history.snapshot();
			execute("set the behavior of button \"Two\" to \"SaveAction\"");
			history.record(before);
			check(history.restore(false) && two.behaviorId==0,"assignment undo");
			check(history.restore(true) && two.behaviorId==saveAction.id,"assignment redo");
			check(log("send \"test\" to button \"Two\"").equals("beh:Two/Two;card;bg;"),"after redo the path has it");

			//XML: the definitions at the end of the stack, the assignments by id
			StringWriter text=new StringWriter();
			var w=StaxXml.out(text);
			w.writeStartElement("stack");
			OBehavior.writeAll(w, stack);
			w.writeEndElement();
			w.close();
			OStack read=new OStack(null);
			var r=StaxXml.in(new StringReader(text.toString()));
			while(r.hasNext()) if(r.next()==XmlIn.START_ELEMENT && r.getLocalName().equals("behaviors")){ OBehavior.readAll(r, read); break; }
			check(read.behaviors.size()==2 && read.behaviors.get(0).id==1 && "SaveAction".equals(read.behaviors.get(0).name)
				&& read.behaviors.get(0).getScriptText().equals(saveAction.getScriptText()) && read.lastBehaviorId==3,"behaviors XML round trip: "+text);
			StringWriter part=new StringWriter();
			var pw=StaxXml.out(part); two.writeXML(pw); pw.close();
			OButton copy=new OButton(card,9);
			copy.readXML(StaxXml.in(new StringReader(part.toString())));
			check(copy.behaviorId==saveAction.id,"button XML keeps the behavior id");
			StringWriter none=new StringWriter();
			var nw=StaxXml.out(none); nw.writeStartElement("stack"); OBehavior.writeAll(nw, new OStack(null)); nw.writeEndElement(); nw.close();
			check(!none.toString().contains("behaviors"),"a stack without behaviors writes nothing new");

			//a definition the stack does not have: the stage is passed through
			two.behaviorId=77;
			check(log("send \"test\" to button \"Two\"").equals("card;bg;"),"a missing definition passes the message on");
			check("".equals(execute("return the behavior of button \"Two\"").theResult),"a missing definition reads as empty");
			two.behaviorId=saveAction.id;

			//the Script Editor's predicted path shows the behavior right after the object, and the editor's object list has it
			ArrayList<ScriptIndex.Step> steps=ScriptIndex.pathSteps(ok);
			check(steps.get(0).object==ok && steps.get(1).object==header && steps.get(2).object==panelBeh && steps.get(2).self==header,"predicted path");
			check(ScriptEditor.scriptedObjects(stack).contains(saveAction),"the workspace lists the behaviors");
			check(TTalk.scriptOwner(two, TTalk.behaviorCode(two).scriptList)==saveAction,"errors and the debugger show the definition's script");

			//hot behavior code runs compiled (one compiled copy per object): the same values as the interpreter, me and the
			//script locals still each object's
			OBehavior hot=OBehavior.create(stack, "Hot", "local total\non spin n\nput 0 into s\nrepeat with i = 1 to n\nadd i to s\nadd 1 to total\nend repeat\n"
				+"global log\nput s & \",\" & total & \",\" & the short name of me & \";\" after log\nend spin");
			OBehavior.assign(ok, hot); OBehavior.assign(two, hot);
			int compiledBefore=TalkJit.compiled;
			StringBuilder spins=new StringBuilder();
			for(int k=1; k<=40; k++) spins.append("send \"spin 50\" to button \"OK\"\n");
			log(spins.toString());
			String last=log("send \"spin 50\" to button \"OK\"\nsend \"spin 50\" to button \"Two\"");
			check(last.equals("1275,2050,OK;1275,50,Two;"),"compiled behavior code: "+last);
			check(!TalkJit.enabled || TalkJit.compiled>compiledBefore,"the behavior's hot blocks were compiled");
			check(two.behaviorCode!=ok.behaviorCode && ((TTalk.BehaviorCode)ok.behaviorCode).jit!=((TTalk.BehaviorCode)two.behaviorCode).jit
				&& ok.behaviorCode.stringList==two.behaviorCode.stringList,"compiled code per object, words shared");
			OBehavior.assign(ok, null); OBehavior.assign(two, saveAction);

			//a command a behavior defines takes the built-in's place, as an object's own handler does
			OBehavior quiet=OBehavior.create(stack, "Quiet", "on beep\nglobal log\nput \"quiet\" into log\nend beep");
			OBehavior.assign(two, quiet);
			two.setScript("on test\nbeep\nend test");
			check(log("send \"test\" to button \"Two\"").equals("quiet"),"a behavior's handler overrides a built-in command");
			//the script editor's Lint knows the behaviors' handlers: a member's "step 1" handled by its panel's behavior is no typo
			OBehavior stepper=OBehavior.create(stack, "LintStepper", "on step delta\nend step\nfunction stepped\nreturn 1\nend stepped");
			ArrayList<String> unknown=new ArrayList<>();
			ScriptLint.check(new ArrayList<>(java.util.List.of("on mouseUp","step 1","get stepped()","stepx 1","end mouseUp")), ScriptLint.namesFor(two),
				(line,warning,message,lintArgs)->unknown.add((line+1)+":"+java.util.Arrays.toString(lintArgs)));
			check(unknown.size()==1 && unknown.get(0).startsWith("4:"),"Lint: behavior handlers are known, a real typo is still reported: "+unknown);
			stepper.delete();
			System.out.println("Behavior tests passed.");
		}finally{ PCARD.pc=original; }
	}
}

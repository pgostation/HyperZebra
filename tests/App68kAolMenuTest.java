import java.awt.Component;
import java.io.File;
import java.nio.file.Files;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;

/**
 * What the Menu Manager externals of the AOL HyperCard-forum collection (checked Oct 24 2026) need: MenuChoice and MenuDisable
 * after a choice (BagOtricks' HPopupMenu read its menu from there and always answered 0), an external's own menu before HyperCard's
 * of the same ID (HPopupMenu's submenu 2 took HyperCard's File menu out of the bar), HyperCard's menus with HyperCard 2.4's item
 * numbers and Command keys (GetMenuKey, PowerMenus' Properties on Objects items 10/11), a hierarchical item's mark not taken for a
 * check mark, an external's menu in HyperCard's bar with its submenus, styles, marks and icons (HyperCard Menus 1.0r's "Index"),
 * mark characters and styles of pop-up items (SimplePop, LimitedHyperMenu), and System 7's application and Help menus
 * (getApplicationMenuItems, getHelpMenuItems), and HyperZebra's Show Balloons for them. The externals' calls are made here trap by trap.
 */
public class App68kAolMenuTest {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-aolmenu").toFile().getCanonicalFile();
		PCARD saved=PCARD.pc;
		try{
			menuChoiceAfterMenuKey(App68kRinaldiXcmdTest.stackIn(new File(dir,"A"),"A"));
			popUpMarksAndStyles();
			PCARD.pc=new PCARD();
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"B"),"B");
			HZ.setStack(stack);
			HZ.setIntl(new International("English"));
			PCARD.pc.menu=new GMenu(PCARD.pc,0);
			PCARD.pc.setJMenuBar(new javax.swing.JMenuBar());
			GMenu.menuUpdate(PCARD.pc.menu.mb);
			balloonHelpMenu();
			hyperCardMenuNumbersAndKeys(stack);
			hierarchicalItemOnObjectsMenu(stack);
			ownMenuBeforeHyperCards(stack);
			externalMenuWithSubmenusStylesMarksIcons(stack);
			systemSevenApplicationAndHelpMenus(stack);
		}catch(Throwable e){e.printStackTrace();System.exit(1);} // the AWT threads would keep a failed run alive
		finally{PCARD.pc=saved;deleteTree(dir);}
		System.out.println("App68kAolMenuTest passed");
		System.exit(0);
	}

	/** MenuKey's choice is in MenuDisable ($B54) and MenuChoice answers it (the same as PopUpMenuSelect's, verified with HPopupMenu). */
	static void menuChoiceAfterMenuKey(OStack stack) throws Exception {
		Vm vm=new Vm(stack);
		int menu=vm.newMenu(230,"Pop");vm.append(menu,"Worms;Ants/K;Bees");vm.call(0xa935,0,L(menu),W(0)); // InsertMenu(menu, 0)
		int result=vm.call(0xa93e,4,W('k')); // MenuKey('k')
		check(result==(230<<16|2),"MenuKey finds Ants: $"+Integer.toHexString(result));
		check(vm.memory.readLong(0xb54)==result,"MenuDisable holds the choice: $"+Integer.toHexString(vm.memory.readLong(0xb54)));
		check(vm.call(0xaa66,4)==result,"MenuChoice answers it");
		vm.call(0xa93e,4,W('z'));
		check(vm.call(0xaa66,4)==0,"no choice: 0");
	}

	/** A pop-up item's mark is the character the Menu Manager decoded (√, not a bullet); a hierarchical item has none. */
	static void popUpMarksAndStyles(){
		ItemModel68k item=new ItemModel68k();item.text="I'm marked";item.mark=0xc3;item.markText="√";
		check(MacAppHost.markPrefix(item).equals("√ "),"√ mark: "+MacAppHost.markPrefix(item));
		item.markText=null;item.mark='#';
		check(MacAppHost.markPrefix(item).equals("# "),"ASCII mark");
		item.command=0x1b;item.mark=200;
		check(MacAppHost.markPrefix(item).isEmpty(),"a submenu's ID is no mark");
		JMenu sub=new JMenu("Icons");java.awt.Font plain=sub.getFont();
		MacAppHost.applyItemStyle(sub,1|2);
		check(sub.getFont()!=plain&&sub.getFont().getAttributes().get(java.awt.font.TextAttribute.WEIGHT)!=null,"a hierarchical item keeps its bold style");
	}

	/** HyperCard's menus as externals get them: HyperCard 2.4's items in its order with their Command keys (GetMenuKey), the items
	 *  HyperZebra lacks in their places (Quit HyperCard), HyperZebra's own items (Shape Info…, Redo) out of sight. */
	static void hyperCardMenuNumbersAndKeys(OStack stack) throws Exception {
		Vm vm=new Vm(stack);
		int file=vm.call(0xa949,4,W(2)),edit=vm.call(0xa949,4,W(3)),go=vm.call(0xa949,4,W(4)),objects=vm.call(0xa949,4,W(6));
		check(file!=0&&edit!=0&&go!=0&&objects!=0,"HyperCard's menus by their IDs");
		check(vm.count(file)==16&&vm.count(edit)==15&&vm.count(go)==14&&vm.count(objects)==12,"HyperCard 2.4's item counts: "+vm.count(file)+","+vm.count(edit)+","+vm.count(go)+","+vm.count(objects));
		check(vm.itemText(file,16).equals("Quit HyperCard")&&vm.itemCmd(file,16)=='Q',"File item 16: "+vm.itemText(file,16));
		check(vm.itemText(file,2).equals("Open Stack…")&&vm.itemCmd(file,2)=='O',"Open Stack… with Command-O");
		check(vm.itemCmd(edit,1)=='Z'&&vm.itemCmd(edit,3)=='X'&&vm.itemText(edit,3).equals("Cut"),"Edit: Undo Z, Cut X ("+vm.itemText(edit,3)+")");
		check(vm.itemCmd(go,2)=='H'&&vm.itemCmd(go,1)=='~',"Go: Back ~, Home H");
		check(vm.itemText(objects,10).equals("New Button")&&vm.itemText(objects,11).equals("New Field")&&vm.itemText(objects,4).equals("Background Info…"),"Objects 10, 11: "+vm.itemText(objects,10)+", "+vm.itemText(objects,11));
		// an external deletes an item: HyperZebra's own items it never saw stay
		vm.call(0xa952,0,L(edit),W(15)); // DeleteMenuItem(Edit, 15 Icon…)
		vm.call(0xa937,0);                 // DrawMenuBar
		JMenu hzEdit=SwingMenus.unwrap(TTalk.findMenu("Edit"));
		check(itemNamed(hzEdit,"Icon…")==null,"Icon… left HyperZebra's Edit menu");
		check(itemNamed(hzEdit,"Redo")!=null&&itemNamed(hzEdit,"Sound…")!=null,"HyperZebra's own Redo and Sound… stay");
		reset();
	}

	/** PowerMenus' Properties: SetItemCmd $1B + SetItemMark 200 on Objects item 10 (New Button) hangs submenu 200 there; nothing gets a check. */
	static void hierarchicalItemOnObjectsMenu(OStack stack) throws Exception {
		Vm vm=new Vm(stack);
		int objects=vm.call(0xa949,4,W(6));
		int styles=vm.newMenu(200,"ButtonStyles");vm.append(styles,"bTransparent;bShadow");vm.call(0xa935,0,L(styles),W(-1)); // InsertMenu(styles, -1)
		vm.call(0xa84f,0,L(objects),W(10),W(0x1b)); // SetItemCmd(objects, 10, $1B)
		vm.call(0xa944,0,L(objects),W(10),W(200));  // SetItemMark(objects, 10, 200)
		vm.call(0xa937,0);
		JMenu hzObjects=SwingMenus.unwrap(TTalk.findMenu("Objects"));
		Component newButton=itemNamed(hzObjects,"New Button");
		check(newButton instanceof JMenu&&((JMenu)newButton).getItemCount()==2&&((JMenu)newButton).getItem(1).getText().equals("bShadow"),"New Button has the styles submenu: "+newButton);
		check("ButtonStyles".equals(((JMenu)newButton).getClientProperty("hz.externalMenuTitle")),"its items send doMenu with the submenu's title");
		for(Component c:hzObjects.getMenuComponents())if(c instanceof JCheckBoxMenuItem)check(!((JCheckBoxMenuItem)c).isSelected(),"nothing checked: "+((JMenuItem)c).getText());
		vm.call(0xa84f,0,L(objects),W(10),W(0));vm.call(0xa944,0,L(objects),W(10),W(0)); // made plain again
		vm.call(0xa937,0);
		Component back=itemNamed(hzObjects,"New Button");
		check(back instanceof JMenuItem&&!(back instanceof JMenu),"New Button is an item again");
		reset();
	}

	/** HPopupMenu's submenu 2: GetMenuHandle(2) gives the external's own menu, so DeleteMenu/DisposeMenu leave HyperCard's File menu alone. */
	static void ownMenuBeforeHyperCards(OStack stack) throws Exception {
		Vm vm=new Vm(stack);
		int hcFile=vm.call(0xa949,4,W(2));
		int sub=vm.newMenu(2,"Cat");vm.append(sub,"Sylvester;Bill");vm.call(0xa935,0,L(sub),W(-1));
		check(vm.call(0xa949,4,W(2))==sub,"GetMenuHandle(2) is the external's submenu");
		vm.call(0xa936,0,W(2));vm.call(0xa932,0,L(sub)); // DeleteMenu(2); DisposeMenu
		vm.call(0xa937,0);
		check(TTalk.findMenu("File")!=null,"HyperCard's File menu stays in the bar");
		check(vm.call(0xa949,4,W(2))==hcFile,"and GetMenuHandle(2) finds it again");
	}

	/** HyperCard Menus 1.0r: its "Index" menu in HyperCard's bar keeps InsertSubMenu's submenus, SetMenuItemStyle, SetMenuItemMark and icons. */
	static void externalMenuWithSubmenusStylesMarksIcons(OStack stack) throws Exception {
		File icon=new File(stack.file.getParentFile(),"ICON_257.data");byte[] bits=new byte[128];bits[0]=(byte)0x80;Files.write(icon.toPath(),bits);
		stack.rsrc.addResource(257,"ICON","",icon.getName());
		Vm vm=new Vm(stack);
		int index=vm.newMenu(100,"Index"),create=vm.newMenu(106,"CreateIndex");
		vm.append(index,"Creating Menus;Licensing;Rooted;Pictured");vm.append(create,"CreateMenu;DisposeMenu");
		vm.call(0xa935,0,L(index),W(0));vm.call(0xa935,0,L(create),W(-1));
		vm.call(0xa84f,0,L(index),W(1),W(0x1b));vm.call(0xa944,0,L(index),W(1),W(106)); // InsertSubMenu index,1,106
		vm.call(0xa942,0,L(index),W(2),W(1|4));                                         // SetMenuItemStyle bold+underline
		vm.call(0xa944,0,L(index),W(2),W('#'));                                         // SetMenuItemMark "#"
		vm.call(0xa944,0,L(index),W(3),W(0xc3));                                        // a √ (Mac OS Roman $C3)
		vm.call(0xa940,0,L(index),W(4),W(1));                                           // SetItemIcon 1 = ICON 257
		vm.call(0xa937,0);
		JMenu hz=SwingMenus.unwrap(TTalk.findMenu("Index"));
		check(hz!=null,"the external's menu is in HyperCard's bar");
		Component parent=hz.getMenuComponent(0);
		check(parent instanceof JMenu&&((JMenu)parent).getItemCount()==2&&((JMenu)parent).getItem(0).getText().equals("CreateMenu"),"Creating Menus is a submenu");
		check("CreateIndex".equals(((JMenu)parent).getClientProperty("hz.externalMenuTitle")),"doMenu names the submenu");
		JMenuItem licensing=(JMenuItem)hz.getMenuComponent(1);
		check(Integer.valueOf(5).equals(licensing.getClientProperty("hzTextStyle")),"the textStyle a script reads: "+licensing.getClientProperty("hzTextStyle"));
		check(licensing instanceof JCheckBoxMenuItem&&licensing.isSelected()&&"#".equals(licensing.getClientProperty("hzMarkChar")),"marked with #");
		JMenuItem rooted=(JMenuItem)hz.getMenuComponent(2);
		check("√".equals(rooted.getClientProperty("hzMarkChar")),"marked with √: "+rooted.getClientProperty("hzMarkChar"));
		check(((JMenuItem)hz.getMenuComponent(3)).getIcon()!=null,"the icon item shows ICON 257");
		// the style changes back, the submenu goes
		vm.call(0xa942,0,L(index),W(2),W(0));vm.call(0xa84f,0,L(index),W(1),W(0));vm.call(0xa944,0,L(index),W(1),W(0));
		vm.call(0xa937,0);
		check(hz.getMenuComponent(1) instanceof JMenuItem&&((JMenuItem)hz.getMenuComponent(1)).getClientProperty("hzTextStyle")==null,"plain again");
		check(!(hz.getMenuComponent(0) instanceof JMenu),"no submenu any more");
		vm.call(0xa936,0,W(100));vm.call(0xa937,0);
		check(TTalk.findMenu("Index")==null,"DeleteMenu takes it out");
	}

	/** System 7.5.5 (HyperCard's externals): the application menu is GetMenuHandle(-16489), the Help menu starts with the balloon items. */
	static void systemSevenApplicationAndHelpMenus(OStack stack) throws Exception {
		Vm vm=new Vm(stack);
		int app=vm.call(0xa949,4,W(-16489));
		check(app!=0,"the application menu");
		check(vm.itemText(app,1).equals("Hide HyperCard")&&vm.count(app)>=6,"Hide HyperCard first: "+vm.itemText(app,1));
		boolean front=false;for(int i=5;i<=vm.count(app);i++)if(vm.itemText(app,i).equals("HyperCard"))front=vm.itemMark(app,i)==0x12;
		check(front,"HyperCard listed and checked");
		int out=vm.memory.allocate(4,2);
		vm.cpu.d[0]=0x0200;vm.call(0xa830,2,L(out)); // HMGetHelpMenuHandle(&menu)
		int help=vm.memory.readLong(out);
		check(help!=0&&vm.count(help)==3&&vm.itemText(help,1).equals("About Balloon Help…")&&vm.itemText(help,3).endsWith("Balloons"),"System 7's Help menu items");
		vm.call(0xa937,0);
		check(TTalk.findMenu("Help")==null,"no empty Help menu in HyperCard's bar");
	}

	/** HyperZebra's Help menu: HyperZebra Help, then Show Balloons (HyperCard on System 7: the Balloon Help menu), which turns
	 *  balloons on for every external; it is in the bar on the screen only, never in the menus scripts see. */
	static void balloonHelpMenu() throws Exception {
		javax.swing.JMenuBar bar=PCARD.pc.getJMenuBar();
		JMenu help=bar.getMenu(bar.getMenuCount()-1);
		check(help.getText().equals("Help")&&help.getItemCount()==3,"the Help menu at the end of the bar: "+help.getText()+", "+help.getItemCount()+" items");
		check(help.getItem(0)!=null&&"hyperZebraHelp".equals(help.getItem(0).getName())&&help.getItem(1)==null,"HyperZebra Help first, then a line");
		JCheckBoxMenuItem show=(JCheckBoxMenuItem)help.getItem(2);
		check(show.getText().equals("Show Balloons"),"Show Balloons");
		boolean was=HelpManager68k.hyperCardBalloons();
		try{
			HelpManager68k.setHyperCardBalloons(false);
			javax.swing.SwingUtilities.invokeAndWait(show::doClick);
			check(HelpManager68k.hyperCardBalloons(),"Show Balloons turns them on for the externals");
			HelpManager68k.setHyperCardBalloons(false);
			for(javax.swing.event.MenuListener l:help.getMenuListeners())l.menuSelected(new javax.swing.event.MenuEvent(help));
			check(!show.isSelected(),"the check follows an external's HMSetBalloons when the menu opens");
		}finally{HelpManager68k.setHyperCardBalloons(was);}
		check(TTalk.findMenu("Help")==null&&!TTalk.scriptMenuNames().contains("Help"),"scripts do not see it");
	}

	// ------------------------------------------------------------------ helpers

	/** HyperZebra's menus as they were (another test's external must not see what one did). */
	private static void reset(){
		PCARD.pc.menu=new GMenu(PCARD.pc,0);PCARD.pc.setJMenuBar(new javax.swing.JMenuBar());GMenu.menuUpdate(PCARD.pc.menu.mb);
	}
	private static Component itemNamed(JMenu m,String text){
		for(Component c:m.getMenuComponents())if(c instanceof JMenuItem&&PCARD.pc.intl.getEngText(((JMenuItem)c).getText()).equals(text))return c;
		return null;
	}
	private static long[] W(int v){return new long[]{2,v};}
	private static long[] L(int v){return new long[]{4,v};}
	/** An external's VM for a stack, its Toolbox set up by a first trap; Pascal-style calls of its traps. */
	private static final class Vm {
		final M68kMemory memory=new M68kMemory();final Mac68kApi api;final M68kCpu cpu;
		Vm(OStack stack) throws Exception {
			api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);
			cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount
		}
		/** Calls {@code trap} with the arguments pushed left to right after {@code result} bytes of function result; returns the result. */
		int call(int trap,int result,long[]... args) throws Exception {
			int size=0;for(long[] a:args)size+=(int)a[0];
			int sp=TOP-result-size,at=TOP-result;
			for(long[] a:args){at-=(int)a[0];if(a[0]==2)memory.writeWord(at,(int)a[1]);else memory.writeLong(at,(int)a[1]);}
			cpu.a[7]=sp;api.handle(cpu,trap,0x1000);
			return result==4?memory.readLong(TOP-4):result==2?(short)memory.readWord(TOP-2):0;
		}
		int pascal(String s) throws Exception {byte[] b=StackTextEncoding.ROMAN.encodeReplacing(s);int p=memory.allocate(b.length+2,2);memory.writeByte(p,b.length);memory.load(p+1,b);return p;}
		int newMenu(int id,String title) throws Exception {return call(0xa931,4,W(id),L(pascal(title)));}
		void append(int menu,String items) throws Exception {
			byte[] b=StackTextEncoding.ROMAN.encodeReplacing(items);int p=memory.allocate(b.length+2,2);memory.writeByte(p,b.length);memory.load(p+1,b);
			call(0xa933,0,L(menu),L(p));
		}
		int count(int menu) throws Exception {return call(0xa950,2,L(menu));}
		String itemText(int menu,int item) throws Exception {
			int p=memory.allocate(256,2);call(0xa946,0,L(menu),W(item),L(p));
			return StackTextEncoding.ROMAN.decode(memory.readBytes(p+1,memory.readByte(p)));
		}
		int itemCmd(int menu,int item) throws Exception {int p=memory.allocate(2,2);call(0xa84e,0,L(menu),W(item),L(p));return memory.readWord(p)&0xff;}
		int itemMark(int menu,int item) throws Exception {int p=memory.allocate(2,2);call(0xa943,0,L(menu),W(item),L(p));return memory.readWord(p)&0xff;}
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}

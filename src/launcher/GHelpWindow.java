import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

/**
 * HyperZebra Help: a window with the topics on the left and the explanation of the
 * chosen one on the right (the launcher's Help menu). The topics are plain English
 * text, kept in {@link #topics()} and shown translated by the catalog (msgctxt "help");
 * a new topic is one more entry there.
 */
final class GHelpWindow extends JFrame {
	private static final long serialVersionUID=1L;

	/** One explanation: an id the menus open it by, its title and body in English (translated when shown). */
	static final class Topic {
		final String id,titleEn,bodyEn;
		Topic(String id,String titleEn,String bodyEn){this.id=id;this.titleEn=titleEn;this.bodyEn=bodyEn;}
		String title(){return International.tc("help",titleEn);}
		String body(){return International.tc("help",bodyEn);}
		@Override public String toString(){return title();}
	}

	/** The first topic: making a stack, its parts, cards and a script, for someone new to HyperZebra (Go > Help opens it). */
	static final String TOPIC_FIRST_STACK="first-stack";
	static final String TOPIC_PAINT_USAGE="paint-usage",TOPIC_PAINT_FEATURES="paint-features";
	static final String TOPIC_APPLEDOUBLE="appledouble",TOPIC_FORKS="forks",TOPIC_TRANSFER="transfer";
	/** What HyperZebra adds to HyperCard and HyperTalk: the overview, then one topic for each addition. */
	static final String TOPIC_EXTENSIONS="extensions", TOPIC_PANELS="panels", TOPIC_SHAPES="shapes", TOPIC_FIELD_VIEWS="field-views", TOPIC_COLLECTIONS="collections-json", TOPIC_REGEX="regex", TOPIC_BINARY="binary-images", TOPIC_IMAGE_EFFECTS="image-effects";

	private static GHelpWindow instance;
	private final JList<Topic> list;
	private final JTextArea body;
	private final JLabel heading;

	/** Shows the help window (one for the session) on the given topic, or on the first topic without one. */
	static void show(final String topicId){
		SwingUtilities.invokeLater(new Runnable(){public void run(){
			if(instance==null||!instance.isDisplayable())instance=new GHelpWindow();
			instance.select(topicId);
			instance.setVisible(true);
			instance.list.ensureIndexIsVisible(instance.list.getSelectedIndex()); // (laid out only now)
			instance.toFront();
		}});
	}

	private GHelpWindow(){
		super(International.t("HyperZebra Help"));
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		list=new JList<Topic>(topics().toArray(new Topic[0]));
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setBorder(BorderFactory.createEmptyBorder(4,4,4,4));
		JScrollPane listScroll=new JScrollPane(list);
		listScroll.setMinimumSize(new Dimension(200,100));
		heading=new JLabel();
		heading.setFont(heading.getFont().deriveFont(Font.BOLD,16f));
		heading.setBorder(BorderFactory.createEmptyBorder(8,10,6,10));
		body=new JTextArea();
		body.setEditable(false);
		body.setLineWrap(true);
		body.setWrapStyleWord(true);
		body.setFont(new JLabel().getFont().deriveFont(13f));
		body.setBorder(BorderFactory.createEmptyBorder(0,10,10,10));
		javax.swing.JPanel right=new javax.swing.JPanel(new BorderLayout());
		right.add(heading,BorderLayout.NORTH);
		JScrollPane bodyScroll=new JScrollPane(body);
		bodyScroll.setBorder(BorderFactory.createEmptyBorder());
		right.add(bodyScroll,BorderLayout.CENTER);
		JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,listScroll,right);
		split.setDividerLocation(260);
		split.setBorder(BorderFactory.createEmptyBorder());
		getContentPane().add(split,BorderLayout.CENTER);
		list.addListSelectionListener(new ListSelectionListener(){public void valueChanged(ListSelectionEvent e){if(!e.getValueIsAdjusting())showSelected();}});
		setSize(840,540);
		setLocationRelativeTo(null);
	}

	private void select(String topicId){
		int index=0;
		if(topicId!=null)for(int i=0;i<list.getModel().getSize();i++)if(list.getModel().getElementAt(i).id.equals(topicId)){index=i;break;}
		list.setSelectedIndex(index);
		showSelected();
	}

	private void showSelected(){
		Topic topic=list.getSelectedValue();
		if(topic==null)return;
		heading.setText(topic.title());
		body.setText(topic.body());
		body.setCaretPosition(0);
	}

	/** Every topic, in the order of the list. */
	static List<Topic> topics(){
		List<Topic> topics=new ArrayList<Topic>();
		topics.add(new Topic(TOPIC_FIRST_STACK,
			"Making your first stack",
			"A stack is a set of cards. A card holds buttons, fields (text) and pictures, and scripts make them do things.\n"+
			"\n"+
			"Make the stack\n"+
			"  Choose File > New Stack…, type a name, choose the card size and click Save. The stack goes into Documents unless you choose another folder. It opens for editing: its cards on the left, the card in the middle, the settings of the selected object on the right.\n"+
			"\n"+
			"Add buttons and fields\n"+
			"  Choose Objects > New Button or New Field. Or choose the Button or Field tool at the top, pick a kind from the row beside it, then click the card (a part of the usual size) or drag (a part of your own size). Drag a part to move it. Its name, style and the rest are on the right; Content… there sets its text.\n"+
			"\n"+
			"Add cards\n"+
			"  Choose Edit > New Card, or right-click the list of cards on the left. The arrows above the card go to the card before and after.\n"+
			"\n"+
			"Write a script\n"+
			"  Select a button and click Script… on the right. An empty script shows an example:\n"+
			"    on mouseUp\n"+
			"      answer \"Hello!\"\n"+
			"    end mouseUp\n"+
			"  Option-Escape (Ctrl-Space on Windows and Linux) lists the messages and commands you can type there. The Card tab takes you back to the card.\n"+
			"\n"+
			"Try it\n"+
			"  Click Browse (the hand) at the top left, then click your button. Choose any other tool to go on editing. Tool > Edit Mode switches between this window and the card alone. Save Stack at the top right writes your work to disk. The next topics explain this window and the script editor."));
		topics.add(new Topic("launcher",
			"Using the launcher",
			"The launcher is the starting point for opening stacks and classic Mac applications.\n"+
			"\n"+
			"Opening files\n"+
			"Choose Open File… or drop a file onto the launcher. Recently opened applications, stacks and documents appear in the history. Use the history filters to narrow the list; double-click an entry (or select it and press Enter) to open it. A document opens with the application recorded for it. If a moved file is marked Not found, use Locate… in its context menu to select its new location.\n"+
			"Each stack you open runs in a window of its own beside the stacks already open. Opening a stack or application again brings its window forward. Archives (StuffIt, Compact Pro, BinHex, MacBinary, LHA and ZIP) are expanded, and HyperZebra itself shows text, pictures, sounds and movies that no Mac application opens.\n"+
			"\n"+
			"Using the dock\n"+
			"Right-click an application or stack in the history and choose Add to Dock to keep it available. Click a dock icon once to launch it or bring its window forward. A dot marks a running item. Drag icons to change their order. Dropping a file onto the launcher opens it; to keep an item in the dock, use Add to Dock. Sort the dock into tabs in Appearance gives the dock tabs that you can name and colour.\n"+
			"Drop a document onto an application's dock icon or history row to open it with that application. An application's dock context menu also provides Recent Documents, Application Settings…, Translation Settings…, Export as Application… and Quit; a stack's has Individual Stack Settings…, Translation Settings… and Export. Remove from Dock and Remove from History remove entries, not the original files.\n"+
			"The context menu of a running application or stack (dock or history) also has Force Quit…, which stops one that no longer responds without letting it save. The dock's square button (or View > Show the Dock in the Whole Window, Cmd-D) spreads the dock over the window for a while; the button again, Escape or any tab puts it back.\n"+
			"\n"+
			"Settings and returning to the launcher\n"+
			"The buttons under Open File… are tabs: History, Settings, Mac Application Settings, Translation, Appearance and About each show their page and stay selected (View > Cmd-1 to Cmd-6 and the arrow keys switch too).\n"+
			"Settings controls language, zoom, access confirmation, print resolution and how scripts run. Mac Application Settings controls the compatibility environment for 68K and PowerPC programs - speed (a 68040 Macintosh or a G3 iMac for PowerPC programs), screen colours and size; an application's own settings can override shared values. Translation sets the language and engine for programs (Resource Translation…) and stacks (File > Translation Settings…); a program or stack can have its own (Translation Settings…). Appearance changes the theme, list density and dock size/position.\n"+
			"Tools > Open Home Stack opens the HyperCard-compatible Home stack, Tools > Resource Editor… opens the resources of a chosen file, and Tools > Running Programs Info… shows each running program's CPU usage, speed, memory, screen size, colours and 24-bit mode. Open HyperZebra HD opens the folder used by the compatibility environment. Close Stack closes the stack. Quit (Cmd-Q) in a stack window also closes the stack and returns to the launcher; Quit in the launcher closes every stack and exits HyperZebra."));
		topics.add(new Topic("editing-window",
			"The editing window",
			"Choosing any tool but Browse shows the stack in the editing window, which keeps everything about the stack in one place. Tool > Edit Mode switches between it and the card window alone.\n"+
			"\n"+
			"The parts of the window\n"+
			"  Top: Browse, then the Button, Field, Shape, 3D, Tile and Paint tools with the kinds of the chosen one beside them, and Save Stack.\n"+
			"  Left: the cards of the stack and the parts of the card. Click one to show or select it; right-click it for its commands.\n"+
			"  Middle: the card. Scripts and resources (icons, sounds, cursors) open as tabs beside it.\n"+
			"  Right: the settings of the selected object. Changes apply at once, and Edit > Undo takes them back. While you paint, the colours and layers are here instead.\n"+
			"  Bottom: the message box, when you choose Go > Message (Command-M).\n"+
			"  File > IDE Size makes the text and buttons of the window smaller or larger.\n"+
			"\n"+
			"Trying the stack\n"+
			"  Browse plays the stack without leaving the window. The right side then shows Running Objects: the card's parts, sprites, models and global variables with the values they have now. You can change a value while the stack runs, and Pick finds the object you click on the card.\n"+
			"  Choose another tool to go on editing. Go > Game Monitor… shows how long each step of a game takes and which handlers take the time.\n"+
			"\n"+
			"Things to use again\n"+
			"  Objects > Panel Templates… keeps a panel with its parts and scripts, to put on other cards.\n"+
			"  Objects > Behaviors… makes shared scripts. An object that has a behavior runs its handlers after its own script, so many buttons can use one script."));
		topics.add(new Topic("script-editor",
			"Writing and debugging scripts",
			"Script… in an info window opens the script of an object. The script editor keeps each open script in a tab and lists all the scripts of the stack beside them.\n"+
			"\n"+
			"Writing\n"+
			"  Option-Escape (Ctrl-Space on Windows and Linux) lists what can come next where you type: commands, properties, and the names of the stack's objects, handlers and variables.\n"+
			"  Help > HyperZebraTalk Reference (Shift-Command-K) explains the commands, functions and properties. The words that HyperCard does not have are marked HZ.\n"+
			"  Mistakes are marked while you type, and so are words the editor does not know. Script > Check Syntax (Command-K) checks the whole script.\n"+
			"  Navigate > Jump to Definition goes to the handler named at the insertion point, and Back (Command-[) returns. Edit > Find in Stack… (Shift-Command-F) searches every script of the stack.\n"+
			"\n"+
			"Saving and going back\n"+
			"  File > Save (Command-S) puts the script into the object. File > Changes and History… shows the earlier versions of a script and brings one back. Text you had not saved is there again after a crash.\n"+
			"  File > Edit Scripts in Another Editor… writes the scripts to a folder for an editor such as VS Code. A file you save there goes into the open stack.\n"+
			"\n"+
			"Finding a mistake\n"+
			"  A script error offers Debug, which stops at the failing statement with the handler's variables still there.\n"+
			"  Script > Set Checkpoint (Command-D) stops a handler at a line. From there, Step, Step Into and Step Out in the Debug menu go on a statement at a time. The Variable Watcher shows the variables and lets you change them, and the Message Watcher shows the messages that are sent.\n"+
			"  With \"Mark likely mistakes while scripts run\" on in Settings, the editor marks the lines that did something doubtful as the stack ran, such as going to a card that does not exist."));
		topics.add(new Topic("mac-compatibility",
			"Classic Mac compatibility layer",
			"HyperZebra includes a compatibility layer that executes classic Macintosh 68K and PowerPC code and supplies Mac Toolbox services. It is used by 68K and PowerPC applications and by HyperCard XCMD/XFCN resources. Open an application from the launcher as you would a stack. A PowerPC application runs on an emulated PowerPC 601/603 with the Code Fragment Manager, Mixed Mode and the system libraries (InterfaceLib, MathLib, StdCLib and others). A fat application runs its PowerPC code unless its Application Settings… choose 68K.\n"+
			"\n"+
			"The layer provides windows, menus, dialogs, drawing, fonts, sound and file access. It also bridges text and pictures with the host clipboard. Supported text and picture file conversions allow classic applications to work with host files; Mac Application Settings controls UTF-8 text and PNG picture output.\n"+
			"\n"+
			"The virtual System Folder is inside HyperZebra HD. It contains Preferences, Extensions and Control Panels. Supported extensions placed in Extensions load when an application starts. Use Open HyperZebra HD in the launcher to inspect these files. Preserve resource forks when copying classic applications and extensions; see the resource-fork and file-transfer help topics.\n"+
			"\n"+
			"If an application displays incorrectly or runs at an unsuitable speed, try its Application Settings… (right-click the application in the dock or the history, or the Application Settings… button of Mac Application Settings; it need not be in the dock): screen colours, screen size, zoom, speed, processor, keys, game controller and fonts. Restart the application to check settings used at launch. On the Japanese System, Fix Garbled Text… in the application's Apple menu changes the font of the text you click.\n"+
			"\n"+
			"Compatibility is not complete. CarbonLib, Open Transport, QuickDraw 3D and OpenGL are available, but applications that rely on unimplemented calls or direct hardware access may fail or display incorrectly. An extension or XCMD can also require services that have not been implemented. HyperZebra decodes some movie formats itself; the next topic explains when FFmpeg or classic QuickTime can help."));
		topics.add(new Topic("movies",
			"Movie playback: built-in codecs, FFmpeg and QuickTime",
			"HyperZebra's built-in decoders play several classic QuickTime video and sound formats, as well as QuickTime Music, without extra software. This includes the QTMovie and Movie XCMDs used by stacks. FFmpeg on the host or classic 68K QuickTime in the compatibility environment can play additional formats. Available codecs depend on the playback method and movie format.\n"+
			"\n"+
			"Using FFmpeg\n"+
			"Install FFmpeg for your host OS and make the ffmpeg command available on the PATH inherited by HyperZebra, or put it into the folder Support Files/FFmpeg beside HyperZebra. Check with ffmpeg -version in a terminal, then restart HyperZebra. A desktop-launched application may have a different PATH from your terminal; if detection fails, check the environment used to launch HyperZebra.\n"+
			"For formats the built-in decoders cannot handle, FFmpeg extracts movie frames and audio for playback. The first opening may take time while conversion runs, and converted assets use disk space.\n"+
			"\n"+
			"Using classic QuickTime\n"+
			"Run a compatible 68K QuickTime installer in HyperZebra. QuickTime 4.0.3 for 68K is supported by this environment. Its installer places QuickTime(TM) and related files in the virtual System Folder's Extensions folder. Restart HyperZebra after installation. QuickTime 6 can be installed too; its additional codecs, such as Sorenson Video and QDesign Music, are for PowerPC applications.\n"+
			"This means QuickTime installed inside HyperZebra's virtual Mac environment. Merely having a QuickTime Player application on the host OS does not provide these extensions.\n"+
			"When installed, classic QuickTime is tried first for the stack's QTMovie/Movie XCMDs. If it cannot open a movie, HyperZebra tries its built-in decoders, then FFmpeg for unsupported formats.\n"+
			"\n"+
			"If playback fails\n"+
			"For formats that need them, check that FFmpeg is visible to HyperZebra or that the QuickTime extensions are in the virtual System Folder. Keep a movie's resource fork and any referenced media files together. Some codecs remain unsupported even with these components; for example, classic QuickTime has no 68K QDesign Music decoder. Missing video or sound does not necessarily mean the stack itself is broken."));
		topics.add(new Topic("hypercard",
			"HyperCard compatibility",
			"HyperZebra can import HyperCard stacks and run supported HyperTalk scripts. Cards, backgrounds, buttons, fields, pictures and resources form the basis of the converted stack; you can browse and edit it in HyperZebra.\n"+
			"\n"+
			"Opening a stack\n"+
			"Choose the original stack with Open File… or drop it onto the launcher. HyperZebra finds out by itself which text encoding the stack was written in (for example, Japanese or Mac OS Roman).\n"+
			"Import creates a .hzb stack file beside the original stack. It holds the converted stack and its resources in one file that you can double-click, copy or send like any other document. Open the .hzb file for subsequent work. Stacks saved as .hzb folders by earlier versions still open, and are saved as folders. Keep a backup of the original HyperCard stack as well.\n"+
			"\n"+
			"Scripts and external commands\n"+
			"HyperTalk commands, functions, properties and message handling are implemented in HyperZebra. Supported 68K XCMD/XFCN resources run through the Mac compatibility layer, and some external commands have built-in implementations. Compatibility varies with the commands, callbacks and Toolbox functions used. A stack opening successfully does not guarantee that every script or external command will work.\n"+
			"Movie XCMDs can use the built-in decoders, FFmpeg or classic QuickTime; see Movie playback. Missing sounds, icons or external commands may indicate a lost resource fork; see the file-transfer topics.\n"+
			"\n"+
			"Returning to HyperCard\n"+
			"Use File > Export > Export HyperCard Stack… to write a HyperCard-format stack. Check any warnings shown after export and test the result in the target HyperCard environment. Features and data do not necessarily make a lossless round trip; retain the original and the .hzb working copy.\n"+
			"\n"+
			"Beyond HyperCard\n"+
			"HyperZebra also adds shapes, panels with data and scripts, table and outline fields, sprites, timelines, 3D, dialogues, collections, JSON and regular expressions to HyperCard and HyperTalk. See \"Beyond HyperCard: overview\" and the topics after it."));
		topics.add(new Topic(TOPIC_EXTENSIONS,
			"Beyond HyperCard: overview",
			"HyperZebra runs HyperCard stacks as they are and adds things HyperCard and HyperTalk never had. The idea behind them: a few kinds of objects you can see and change at any time, rather than many special controls. Scripts that do not use the additions behave as in HyperCard.\n"+
			"\n"+
			"Objects\n"+
			"  Shapes: vector rectangles, ovals, polygons, curves and text with colours, gradients, filters and scripts, stacked together with buttons and fields. See \"Shapes\".\n"+
			"  Panels: groups of buttons, fields and shapes that move, show and hide together. A panel keeps its own text, named values (Panel Data) and a script that receives its members' messages. See \"Panels\".\n"+
			"  Table and outline fields: a field's text shown as a sortable table, or as an outline of JSON or tab-indented lines. See \"Table and outline fields\".\n"+
			"  Sprites, tile layers and particles: light moving pictures for games. See \"Sprites and games\".\n"+
			"  Timelines: motion, sounds and card changes at set times. See \"Timelines, animation and movies\".\n"+
			"  3D models, cameras and lights in the 3D space of a card. See \"3D\".\n"+
			"  Dialogues: talk with choices, written as a script block. See \"Dialogues, typed text and ruby\".\n"+
			"\n"+
			"HyperZebraTalk\n"+
			"  Collections: arrays [1, 2, 3] and dictionaries {name: \"Taro\"}.\n"+
			"  The web and JSON: get URL, put URL … into, JSONValue(it, \"weather.temperature\").\n"+
			"  See \"Collections, the web and JSON\".\n"+
			"  Regular expressions: matchText, matchChunk and replaceText. See \"Regular expressions\".\n"+
			"  Table chunks: cell 2,3 of t, row 3 of t and column 2 of t.\n"+
			"  Sounds that play together, each on a channel with a name. See \"Sound channels\".\n"+
			"  export card to file \"card.png\" saves the card, shapes included, as an image (also File > Export > Export Card Image…).\n"+
			"\n"+
			"Writing scripts\n"+
			"  A script error offers Debug: the debugger stops on the failing statement with the handler's local variables still there. The Variable Watcher shows the call stack and lets you change values while the script is paused. In the script editor, Edit > Find in Stack… (Shift-Command-F) searches every script of the stack, including shapes and panels.\n"+
			"  When you need a pattern or a JSON path, you can ask an AI assistant for just that piece and paste it into your own script: the functions here take the forms such assistants already know (LiveCode's regular-expression functions, dotted JSON paths).\n"+
			"\n"+
			"Painting\n"+
			"  Layers, full colour, anti-aliasing, gradients and selections that scale and rotate: see \"Using the paint tools\" and \"Paint feature list\".\n"+
			"\n"+
			"HyperCard itself\n"+
			"  HyperCard does not know these additions. A stack that relies on them works fully only in HyperZebra; File > Export > Export HyperCard Stack… keeps what HyperCard can hold (a table or outline field keeps its text, for example) and leaves the rest out. Keep the .hzb file as the working copy."));
		topics.add(new Topic(TOPIC_PANELS,
			"Panels",
			"A panel is an object of a card or background, like a button or a field. It holds buttons, fields and shapes of that card (or background) so they move, hide and show together, and it has a name, a number, an ID, contents, named values (data) and a script of its own.\n"+
			"\n"+
			"Making a panel\n"+
			"  Objects > New Panel makes a panel named \"New Panel\" on the card (on the background while you edit it). If a button, field or shape is selected, it goes into the new panel, and Panel Info opens. A script makes one with create panel; the panel gets the newPanel message.\n"+
			"    create panel \"Player\"\n"+
			"    set the panel of button \"Reset\" to \"Player\"\n"+
			"    set the panel of field \"Score\" to \"Player\"\n"+
			"  In Button Info, Field Info and Shape Info, the Panel pop-up chooses the panel a part belongs to (None takes it out). A part can only be in a panel of its own card or background. A panel stays, even with no members, until you delete it.\n"+
			"\n"+
			"Panel Info\n"+
			"  Objects > Panel Info… opens it for the panel of the selected part (or lets you choose one of the panels of the card and its background). It shows the name, number and ID and how many members the panel has, and has Visible, Script…, Content…, Data… and Delete Panel. As in the other info windows, changes apply at once, and Edit > Undo takes them back. Data… edits the named values as a Key/Value table. Delete Panel deletes the panel only: its members stay on the card.\n"+
			"  Panel Info lists the members of the panel. With the Shape tool, selecting a shape there selects it on the card. Double-click a member (or select it and click Info…) for its own info; Remove from Panel takes it out and leaves it on the card. Panel Info… beside the Panel pop-up in Button, Field and Shape Info goes back to the panel, and with the Shape tool, double-clicking a shape that is in a panel opens Panel Info.\n"+
			"\n"+
			"Referring to a panel\n"+
			"  As to a button: panel \"Player\", panel 2 (by number; \"2\" in quotes is a name), panel id 3, card panel \"Player\", background panel \"Player\", panel \"Player\" of card 5. A plain panel \"Player\" is the card's, else the background's.\n"+
			"    get the number of panels               -- also card panels, bkgnd panels\n"+
			"    get the name of panel 1                -- card panel \"Player\"\n"+
			"    get the id of panel \"Player\"\n"+
			"    get the panel of button \"Reset\"        -- Player\n"+
			"    set the name of panel \"Player\" to \"Hero\"   -- the members stay in it\n"+
			"    delete panel \"Hero\"\n"+
			"\n"+
			"Moving, showing and hiding\n"+
			"    set the loc of panel \"Player\" to 200,100\n"+
			"    hide panel \"Player\"\n"+
			"    show panel \"Player\"\n"+
			"  The rect, left, top, width and height of a panel are those of the rectangle around its members; setting its loc, topLeft, left, top, right or bottom moves them. Setting those of a member moves only that member. Dragging a member with a part tool, or moving it with the arrow keys, moves the whole panel; with Objects > Select Parts in Panels checked, only that member moves. A panel has its own visible: hiding it hides its members without changing theirs, so a member you hid on its own stays hidden when the panel is shown again.\n"+
			"\n"+
			"Contents and data\n"+
			"  A panel keeps contents, like a button, and named values that stay apart from the built-in properties:\n"+
			"    put \"Taro\" into panel \"Player\"\n"+
			"    put line 1 of panel \"Player\" into field \"Name\"\n"+
			"    set the data \"score\" of panel \"Player\" to 100\n"+
			"    put the data \"score\" of panel \"Player\" + 1 into x\n"+
			"    put \"Taro\" into the data[\"name\"] of panel \"Player\"\n"+
			"    put \" pts\" after the data \"score\" of panel \"Player\"\n"+
			"    get the dataKeys of panel \"Player\"          -- one key per line\n"+
			"    put the data of panel \"Player\" into d        -- a dictionary: d[\"score\"]\n"+
			"    repeat for each key in the data of panel \"Player\"\n"+
			"    set the data of panel \"Player\" to {score: 0, name: \"\"}\n"+
			"    set the data of panel \"Player\" to it        -- a JSON object also works\n"+
			"    set the data \"score\" of panel \"Player\" to empty   -- removes the key\n"+
			"  Keys ignore case. the data \"score\" is always the panel's value, and the width, the visible and the rest are always properties, so a reader can tell them apart. Everything is saved with the card or background.\n"+
			"\n"+
			"The panel's script\n"+
			"  Messages a member does not handle go to its panel before the card:\n"+
			"    button (field, shape) → panel → card → background → stack\n"+
			"  In the panel's handlers, me is the panel and the target is the member that got the message; pass goes on to the card. Functions, and handlers that replace built-in commands, also serve the members.\n"+
			"    on mouseUp\n"+
			"      if the short name of the target is \"Reset\" then\n"+
			"        set the data \"score\" of me to 0\n"+
			"        put 0 into field \"Score\"\n"+
			"      end if\n"+
			"      pass mouseUp\n"+
			"    end mouseUp\n"+
			"  Open the script with Script… in Panel Info or with edit script of panel \"Player\", or set it with set the script of panel. send \"reset\" to panel \"Player\" sends a message to the panel itself."));
		topics.add(new Topic(TOPIC_SHAPES,
			"Shapes",
			"Shapes are vector drawings that live on a card or background beside its buttons and fields: rectangles, lines, ovals, regular polygons, polygons, freehand curves, Bézier curves and text. Unlike the paint picture they stay editable.\n"+
			"\n"+
			"Drawing and editing\n"+
			"  Choose the Shape tool in the tool palette (or Tool > Shape). Double-click or right-click its icon to choose the kind. Objects > New Shape makes one; Command-drag (Ctrl-drag on Windows and Linux) draws one at the dragged size. Click to select, drag to move, drag a corner to resize (Shift keeps the proportions), drag the round handle above it to rotate (Shift: 15° steps). Arrow keys move it, Command/Ctrl-arrow resizes it, Delete removes it. Edit > Background puts shapes on the background.\n"+
			"  Double-click a shape for Shape Info: Shape (name, panel, position, size, rotation, opacity), Fill & Stroke (colour, linear or radial gradient, image), Effects (outlines; shadows with offset, width and blur), Filters (blur, glow, colour adjustments and more, applied top to bottom), Text, and Curve (Edit Points… to drag anchor and control points).\n"+
			"  A shape in a panel (as the shapes of an imported SVG are) shows the frame and name of its panel when selected. Double-click it for Panel Info, which lists all the parts in the panel; Option-double-click (Alt-double-click on Windows and Linux) opens the shape's own Shape Info.\n"+
			"  Shapes share one stacking order with buttons and fields: Objects > Bring Closer and Send Farther move them past parts of any kind.\n"+
			"\n"+
			"SVG and images\n"+
			"  File > Import SVG… turns paths, basic shapes, text, images, gradients and many filters into editable shapes grouped in one panel. File > Export > Export Card Image… (or export card to file \"card.png\") saves the card with its shapes as PNG. Animations in the SVG (SMIL animate, animateTransform, animateMotion and set, and CSS @keyframes) become a card timeline named after the panel that plays when the card opens: movement, rotation, scale, opacity, fill and stroke colours and showing or hiding come across; changes of shape do not.\n"+
			"\n"+
			"Scripts\n"+
			"  A shape has a script like a button (Script… in Shape Info, Shift-double-click with the Shape tool, Command-Option-click with the Browse tool, edit script of shape \"Logo\"). With the Browse tool it gets mouseDown, mouseStillDown, mouseUp, mouseDoubleClick, mouseEnter, mouseWithin and mouseLeave. Only what it draws takes clicks: its fill (even a transparent one), stroke and outlines; with no fill, clicks inside go through to the parts beneath.\n"+
			"    on mouseUp\n"+
			"      set the fill of me to \"#FFFF3366\"\n"+
			"    end mouseUp\n"+
			"\n"+
			"HyperZebraTalk\n"+
			"    set the fill of shape \"Logo\" to \"#FF3366CC\"      -- #AARRGGBB, a colour name or none\n"+
			"    set the stroke of shape \"Logo\" to \"black\"\n"+
			"    set the strokeWidth of shape \"Logo\" to 2\n"+
			"    set the opacity of shape \"Logo\" to 50            -- 0 to 100\n"+
			"    set the rotation of shape \"Logo\" to 30\n"+
			"    set the text of shape \"Headline\" to \"NEW\"        -- text shapes\n"+
			"    set the textFont of shape \"Headline\" to \"Osaka\"  -- also textSize, textStyle (bold or plain)\n"+
			"    set the outlineWidth of shape \"Headline\" to 6     -- the first outline; also outlineColor\n"+
			"    set the shadowWidth of shape \"Headline\" to 6      -- the first shadow; also shadowOffset (x,y), shadowBlur, shadowColor\n"+
			"    set the shadows of shape \"Headline\" to \"5,5,6,2,#A0000000\"  -- a line per shadow: x,y,width,blur,colour\n"+
			"    set the outlines of shape \"Headline\" to \"6,black\"          -- a line per outline: width,colour\n"+
			"    set the gradientType of shape \"Logo\" to radial    -- linear, radial or none; gradientStart, gradientEnd, gradientAngle, gradientPoints\n"+
			"    set the kind of shape \"Logo\" to ellipse          -- also sides, texture (Base64 PNG), stretchTexture, filter (SVG <filter>)\n"+
			"    set the loc of shape \"Logo\" to 100,100\n"+
			"    hide shape \"Logo\"\n"+
			"    get the number of shape \"Headline\"               -- follows the stacking order\n"+
			"    get the id of shape \"Headline\"                   -- never changes\n"+
			"    select shape \"Headline\"\n"+
			"  Shapes are addressed by name, number or id, as card shape … or background shape … when needed."));
		topics.add(new Topic(TOPIC_FIELD_VIEWS,
			"Table and outline fields",
			"A field's text can be shown as a table or as an outline instead of lines of text. The text stays the data: chunk expressions, put and saving work on it as before, and a script that changes the text changes the view. Choose Table or Outline view as the style in Field Info, or set the style of the field to table or outline in a script.\n"+
			"\n"+
			"Tables\n"+
			"  Each line is a row and each tab-delimited item a cell.\n"+
			"    set the style of field \"People\" to table\n"+
			"    set the columnNames of field \"People\" to \"Name,Score,City\"\n"+
			"    set the columnWidths of field \"People\" to \"120,80,200\"   -- empty items share the rest\n"+
			"    set the sortable of field \"People\" to true               -- click a header to sort\n"+
			"    set the gridLines of field \"People\" to false\n"+
			"    set the itemDelimiter to tab\n"+
			"    put \"Kyoto\" into item 3 of line 2 of field \"People\"\n"+
			"  Clicking a header sorts the rows (again: the other way round) and rewrites the text, then sends sortTable column, direction. While lockText is false the cells are typed into: typing replaces a selected cell, a double-click edits it, Return and Tab go on to the next cell, the empty row at the bottom takes a new line, a right-click (or Control-click) on a cell or a heading inserts or deletes a column, and closeField is sent after each change. Select rows by clicking (several with multipleLines) or with set the selectedLine of field \"People\" to \"2 to 4\"; the selectedColumn and the clickText (the clicked cell) are available too.\n"+
			"\n"+
			"Outlines\n"+
			"    set the style of field \"Data\" to outline\n"+
			"  JSON (an object or array, or a HyperZebraTalk collection) opens into its members, shown as \"city: Tokyo\", \"weather {2}\" (an object of two members) and \"days [2]\" (an array of two); it is read-only. Other text is an outline of lines indented with tabs: each line is a node under the nearest line above with fewer tabs. While lockText is false the outline is typed into: typing replaces the selected node's label (Return or F2 edits it), Return while typing adds a node below (Return on an empty one stops), Tab and Shift-Tab indent and outdent a node with its children, and Delete removes a node (its children stay); each change rewrites the lines and sends closeField.\n"+
			"    set the outlineLevel of field \"Data\" to 2    -- levels open at first (default 1, 0 closes all)\n"+
			"  Nodes you open stay open when a script changes the text.\n"+
			"  The selection belongs to the field:\n"+
			"    the selectedLine of field \"Data\"    -- indented text: \"line 4 of card field 1\"\n"+
			"    the selectedText of field \"Data\"    -- the label, or the JSON value\n"+
			"    the selectedPath of field \"Data\"    -- JSON: \"weather.days.2.name\" (array items from 1)\n"+
			"    set the selectedPath of field \"Data\" to \"weather.temp\"\n"+
			"  The selectedPath is the path JSONValue reads, so a click handler can fetch what was picked:\n"+
			"    on mouseUp\n"+
			"      put JSONValue(me, the selectedPath of me) into field \"Value\"\n"+
			"    end mouseUp\n"+
			"  Clicks send the usual mouse messages; the clickText is the clicked node's label (JSON: its value) and the clickLine its line.\n"+
			"\n"+
			"Example\n"+
			"    get URL \"https://example.com/weather.json\"\n"+
			"    put it into field \"Data\"\n"+
			"    set the style of field \"Data\" to outline"));
		topics.add(new Topic("games",
			"Sprites and games",
			"Sprites are light pictures that move on a card. Together with a handler that runs about 60 times a second, they make a game.\n"+
			"\n"+
			"Sprites\n"+
			"  Objects > New Sprite makes one, and Objects > Sprites… shows all of the card's, with its tile layers, picture layers and particles. A sprite shows an icon, an animation made of icons, or a plain colour, and has a script of its own. A template makes many alike while the game runs.\n"+
			"    create sprite \"Ship\" from icon \"ship\"\n"+
			"    set the loc of sprite \"Ship\" to 200,300\n"+
			"    create template2D \"Shot\" from sprite \"Bullet\"\n"+
			"\n"+
			"The game step\n"+
			"  A card with a stepRate gets stepFrame at every step. dt is the time since the step before, in seconds, and a velocity is in pixels a second.\n"+
			"    on openCard\n"+
			"      set the stepRate of this card to 60\n"+
			"    end openCard\n"+
			"\n"+
			"    on stepFrame dt\n"+
			"      put actionVector(\"move\") into v        -- x,y from -1 to 1\n"+
			"      set the velocity of sprite \"Ship\" to 200 * item 1 of v & \",\" & 200 * item 2 of v\n"+
			"      if actionPressed(\"ok\") then spawn sprite from template2D \"Shot\" at the loc of sprite \"Ship\"\n"+
			"    end stepFrame\n"+
			"\n"+
			"Keys, controllers and touch\n"+
			"  A script asks for actions, such as move, ok and cancel, instead of keys. Objects > Actions… says which keys, controller buttons and touch buttons belong to an action, and players can change them in File > Game Controls…. keyHeld(\"space\") asks for a key.\n"+
			"\n"+
			"Moving and meeting\n"+
			"    set the hitGroups of this card to \"player:enemy,shot:enemy\"\n"+
			"    tween the loc of sprite \"Ship\" to 320,200 in 0.5 seconds with easing \"easeOut\"\n"+
			"    walk2D sprite \"Cat\" to stageLoc(the clickLoc) at speed 120    -- walks round the walls\n"+
			"    set the physics of sprite \"Ball\" to dynamic                   -- falls and bounces\n"+
			"  The hitGroups are pairs of sprite groups. When two of them touch, each sprite gets spriteHit:\n"+
			"    on spriteHit other\n"+
			"      delete other\n"+
			"    end spriteHit\n"+
			"\n"+
			"The scene\n"+
			"  Tile layers draw the ground and the walls with the tiles of a tileset; the Tile tool of the editing window paints them. Picture layers pass at speeds of their own.\n"+
			"    set the spriteFollow of this card to \"Ship\"    -- the view follows the sprite\n"+
			"    shake camera 12 for 0.5 seconds\n"+
			"    spawn emitter2D from preset \"explosion\" at the loc of sprite \"Ship\"\n"+
			"  The particle presets are fire, smoke, explosion, sparkle, rain, snow, dust, confetti, trail, bubbles, magic and hit.\n"+
			"\n"+
			"States and saved games\n"+
			"    set the state of sprite \"Ship\" to \"landing\"    -- the sprite gets exitState, then enterState\n"+
			"    set the savedValue of \"best\" to 1200\n"+
			"    put the savedValue of \"best\" into field \"Best\"\n"+
			"  Saved values are kept apart from the stack, so a new version of the stack still finds them. File > Save Data… shows, exports and deletes them."));
		topics.add(new Topic("timelines",
			"Timelines, animation and movies",
			"A timeline moves parts, plays sounds and changes cards at the times you set, without a script.\n"+
			"\n"+
			"Making a timeline\n"+
			"  Timeline… in Card Info opens the timelines of the card. Timeline… in Stack Info opens those of the stack, which go on from card to card.\n"+
			"  Choose New…, then + Add: background music, a sound effect, a motion, a marker or, in a stack's timeline, a card switch. Put the playhead at a time and drag a part in the preview: it moves there by that time. Drag the bars and diamonds to change the times, then click Apply.\n"+
			"  In Settings… you choose when it starts (when the card or the stack opens, when a button is clicked, or from a script), whether it repeats and when it ends.\n"+
			"    animation play \"Opening\"\n"+
			"    animation pause \"Opening\"\n"+
			"    animation seek \"Opening\" to 1500          -- milliseconds\n"+
			"    animation play \"Theme\" of this stack\n"+
			"  At a marker the card gets a message:\n"+
			"    on animationMarker animationName, markerName\n"+
			"      if markerName is \"boom\" then beep\n"+
			"    end animationMarker\n"+
			"\n"+
			"Motion from a script\n"+
			"    tween the loc of button \"Title\" to 256,80 in 0.5 seconds with easing \"easeOut\"\n"+
			"    tween the opacity of shape \"Logo\" to 0 in 1 second\n"+
			"  The script goes on at once; tweenDone comes when the value is reached.\n"+
			"\n"+
			"GIF, MP4 and SVG\n"+
			"  GIF / MP4… in Button Info shows an animated GIF or an MP4 movie in a button.\n"+
			"    set the mediaState of button \"Actor\" to \"playing\"    -- or paused, stopped, rewind\n"+
			"  File > Import SVG… turns the animation of an SVG file into a timeline.\n"+
			"\n"+
			"Saving as a movie\n"+
			"  File > Export > Export MP4… and Export GIF… save a timeline as a movie, with the stack's scripts running if you like. MP4 needs FFmpeg with libx264; GIF needs nothing."));
		topics.add(new Topic("three-d",
			"3D",
			"Every card and background has a 3D space. It is empty until you put a model into it, and what is on the background shows on all its cards.\n"+
			"\n"+
			"Building\n"+
			"  Objects > New Model 3D, New Camera 3D and New Light 3D put one in front of you. Objects > 3D Presets… has skies, rooms, ground, buildings, vehicles, furniture, trees and people. Drop a model file (.glb, .gltf, .vrm, .obj, .fbx, .vox, .stl or .ply) onto the card to bring it in.\n"+
			"  Objects > Edit 3D Space shows the handles: W moves, E turns and R resizes the chosen object, F looks at it, and Escape ends. Drag with Option (Alt on Windows and Linux) to look from another side.\n"+
			"  Objects > 3D Look… changes the look of all the 3D of the stack, such as its brightness, colours and glow, and Objects > 3D Shaders… changes how the surface of a model looks.\n"+
			"  Objects > New 3D Scene makes a window on the card with a small 3D world of its own.\n"+
			"\n"+
			"Scripts\n"+
			"  Lengths are in metres, y is up, and angles are in degrees.\n"+
			"    create model3D \"Ball\"\n"+
			"    set the primitive of model3D \"Ball\" to \"sphere 0.5\"\n"+
			"    set the position of model3D \"Ball\" to \"0,1,0\"\n"+
			"    set the color of model3D \"Ball\" to \"#FF6633\"\n"+
			"    tween the position of model3D \"Ball\" to \"2,1,0\" in 1 second\n"+
			"    set the physics of model3D \"Ball\" to dynamic\n"+
			"    play animation \"Walk\" of model3D \"Hero\" looping\n"+
			"    set the walkable of model3D \"Ground\" to true      -- a floor to walk on\n"+
			"    walk3D model3D \"Hero\" to \"4,0,-2\" at speed 1.5    -- goes round what is in the way\n"+
			"    set the followTarget of camera3D \"View\" to \"Hero\"\n"+
			"  A model has a script like a button and gets mouseDown, mouseUp and the rest when it is clicked. A card with 3D gets stepFrame at every step (see \"Sprites and games\").\n"+
			"\n"+
			"Elsewhere\n"+
			"  File > Export > Export 3D as USDZ… saves the 3D for Apple devices. Export for Web… can offer the 3D on VR headsets and in AR."));
		topics.add(new Topic("dialogues",
			"Dialogues, typed text and ruby",
			"Talk between characters is written as a script block, one line for each thing said.\n"+
			"\n"+
			"A dialogue\n"+
			"  Objects > New Dialogue Window makes the panel the talk is shown in. Then write the dialogue beside the handlers of a script:\n"+
			"    on mouseUp\n"+
			"      start dialogue \"Guard\"\n"+
			"    end mouseUp\n"+
			"\n"+
			"    dialogue \"Guard\"\n"+
			"      Guard: Halt! Who goes there?\n"+
			"      choose\n"+
			"        - A friend\n"+
			"          Guard: Then pass, friend.\n"+
			"          ! set the savedValue of \"gate\" to \"open\"\n"+
			"        - Nobody\n"+
			"          : The guard looks at you for a long time.\n"+
			"          => Guard\n"+
			"      end choose\n"+
			"    end dialogue\n"+
			"  Name: starts what someone says and : a line without a speaker. & goes on with the line before, - is a choice, ! runs a HyperZebraTalk statement and => goes to another dialogue. {gold} in the words shows the value of gold. [if …] at the end of a line shows it only when that is true, and [once] only once.\n"+
			"  A name with a face, as in Guard (Smile):, shows that icon in the window. The game goes on during the talk. At its end the object gets dialogueDone.\n"+
			"  Objects > Dialogue Flow… draws the lines and choices of the dialogues as a chart.\n"+
			"\n"+
			"Typed text\n"+
			"    reveal field \"Message\" at 30 chars per second\n"+
			"  shows the text of a field letter by letter; revealDone comes at the end.\n"+
			"\n"+
			"Ruby\n"+
			"  Ruby is the small reading above Japanese or Chinese characters. Set it with Style > Ruby… while you edit a field, or in a script:\n"+
			"    set the rubyText of field \"Message\" to \"|東京《とうきょう》へ行く\""));
		topics.add(new Topic("sound-channels",
			"Sound channels",
			"play works as in HyperCard. With a channel's name, sounds play together: music on one channel, effects on another and voices on a third.\n"+
			"    play \"Cave\" on soundChannel \"Music\" looping with fade 2 seconds\n"+
			"    play \"Coin\" on soundChannel \"Effects\"\n"+
			"    play stop on soundChannel \"Music\" with fade 1 second\n"+
			"  The names are your own, and a channel is there as soon as you use it.\n"+
			"\n"+
			"Changing a channel\n"+
			"    set the volume of soundChannel \"Music\" to 60     -- 0 to 100\n"+
			"    set the muted of soundChannel \"Effects\" to true\n"+
			"    set the muffle of soundChannel \"Music\" to 80     -- as if through a wall\n"+
			"    set the reverb of soundChannel \"Voice\" to 40     -- also reverbSize\n"+
			"    tween the volume of soundChannel \"Music\" to 30 in 0.5 seconds\n"+
			"    wait until not the playing of soundChannel \"Voice\"\n"+
			"\n"+
			"Sounds of the stack\n"+
			"  Edit > Sound… lists the sounds in the stack and brings in new ones. Go > Game Monitor… shows the channels, how loud each is and what it plays.\n"+
			"  For music that keeps time with motion, use a timeline (see \"Timelines, animation and movies\")."));
		topics.add(new Topic(TOPIC_COLLECTIONS,
			"Collections, the web and JSON",
			"Collections\n"+
			"  HyperZebraTalk variables can hold arrays and dictionaries as well as text.\n"+
			"    put [10, 20, 30] into numbers                 -- indexes start at 1\n"+
			"    put {name: \"Taro\", age: 20} into person       -- keys: bare names or \"quoted\"\n"+
			"    put numbers[2] into x                         -- 20\n"+
			"    put item 2 of numbers into x                  -- the same\n"+
			"    put person[\"name\"] into y\n"+
			"    put the name of person into y                 -- the same\n"+
			"    put 40 after numbers                          -- adds an item\n"+
			"    put \"Jiro\" into person[\"name\"]\n"+
			"    set the age of person to 21\n"+
			"    delete item 1 of numbers\n"+
			"    delete key \"age\" of person\n"+
			"    repeat for each item in numbers               -- the value is in it\n"+
			"      add it to total\n"+
			"    end repeat\n"+
			"    repeat for each key in person                 -- the key is in key\n"+
			"      put key & \":\" && person[key] & return after field \"Info\"\n"+
			"    end repeat\n"+
			"  Literals can be nested and a dictionary literal can span several lines. put numbers shows a collection in the message box as [10, 20, 30].\n"+
			"\n"+
			"The web\n"+
			"    get URL \"https://example.com/data.json\"             -- the text into it\n"+
			"    put URL \"https://example.com/news.txt\" into field \"News\"\n"+
			"    put URL (\"https://example.com/?q=\" & w) into x         -- an address made of parts\n"+
			"    post {name: \"Taro\"} to URL \"https://example.com/users\" -- the answer into it\n"+
			"    start task \"fetchURL\" with \"https://example.com/news.txt\"\n"+
			"  The script waits for get, put and post, but goes on after start task; the text then comes with the message taskCompleted taskID, taskName, taskValue. HTTP and HTTPS only; up to five redirects are followed and responses over 16 MB are refused. HyperZebra asks before a stack uses the network (Settings: access confirmation). open URL \"https://…\" shows a page in your web browser instead.\n"+
			"\n"+
			"JSON\n"+
			"    get URL \"https://example.com/weather.json\"\n"+
			"    put JSONValue(it, \"city\") into field \"City\"\n"+
			"    put JSONValue(it, \"weather.temperature\") into field \"Temp\"   -- a path\n"+
			"    put JSONValue(it, \"days.2.name\") into field \"Tomorrow\"      -- arrays from 1\n"+
			"  JSONValue takes a key of the top-level object, or an index of a top-level array. A key the object does not have is read as a path through nested objects and arrays, separated by dots (a real key containing a dot wins). Missing keys and null give empty. An object or array comes back as a collection, which JSONValue also reads, so you can go step by step:\n"+
			"    put JSONValue(it, \"weather\") into w\n"+
			"    put JSONValue(w, \"temperature\") into t\n"+
			"  To look at a JSON reply, put it into a field whose style is outline; its selectedPath is the path to use with JSONValue (see \"Table and outline fields\").\n"+
			"\n"+
			"JSON both ways\n"+
			"    put JSONToArray(it) into weather                   -- the whole reply as a collection\n"+
			"    put weather[\"days\"][2][\"name\"] into field \"Tomorrow\"\n"+
			"    put {name: \"Taro\", scores: [90, 85]} into player\n"+
			"    put ArrayToJSON(player) into data                  -- {\"name\":\"Taro\",\"scores\":[90,85]}\n"+
			"    put ArrayToJSON(player, \"\", true) into field \"Save\" -- one member a line\n"+
			"    put the JSON of player into data                   -- the same as ArrayToJSON(player)\n"+
			"    put the prettified JSON of player into field \"Save\"\n"+
			"  JSONToArray and ArrayToJSON have LiveCode's names and arguments. Numbers, true and false are written without quotes, and a dictionary whose keys are 1 to n (as put … into a[1], a[2] makes) becomes a JSON array. ArrayToJSON(value, \"object\") or ArrayToJSON(value, \"array\") sets the outer kind. JSON null comes back as empty, and a mistake in the JSON is an error that try catches."));
		topics.add(new Topic(TOPIC_REGEX,
			"Regular expressions",
			"Three functions search and replace text with regular expressions. They have LiveCode's names and arguments, so examples written for LiveCode (or by an AI assistant asked for LiveCode-style code) work as they are. You do not need to learn the pattern language to use them: asking for \"a regular expression that finds a date like 2026-09-26\" is enough to get one.\n"+
			"\n"+
			"matchText(text, pattern)\n"+
			"  true when the pattern occurs somewhere in the text.\n"+
			"    if matchText(field \"Mail\", \"[0-9]{3}-[0-9]{4}\") then answer \"It has a postal code.\"\n"+
			"\n"+
			"matchText(text, pattern, var1, var2, …)\n"+
			"  Also puts the text of each parenthesised group into the variables, in order. The variables must be plain names. They become empty when nothing matches, and so does a group that took no part.\n"+
			"    if matchText(field \"Mail\", \"(\\d{4})-(\\d\\d)-(\\d\\d)\", y, m, d) then\n"+
			"      put y & \"年\" & m & \"月\" & d & \"日\" into field \"Date\"\n"+
			"    end if\n"+
			"    get matchText(line 1 of field \"Log\", \"name=([^;]+)\", who)\n"+
			"\n"+
			"matchChunk(text, pattern, start1, end1, …)\n"+
			"  Puts the character positions (start and end) of each group into pairs of variables, or of the whole match when the pattern has no groups. Use them with char … to … of:\n"+
			"    if matchChunk(field \"Text\", \"(?i)hypercard\", s, e) then\n"+
			"      select char s to e of field \"Text\"\n"+
			"    end if\n"+
			"\n"+
			"replaceText(text, pattern, replacement)\n"+
			"  Replaces every match. In the replacement, \\1 or $1 is group 1, ${name} a named group and \\\\ a backslash; a $ that is not followed by a group that exists stays as it is, so \"$5.00\" is safe.\n"+
			"    put replaceText(field \"Log\", \"\\s+\", space) into field \"Log\"\n"+
			"    put replaceText(\"2026-09-26\", \"(\\d+)-(\\d+)-(\\d+)\", \"\\3/\\2/\\1\") into d   -- 26/09/2026\n"+
			"\n"+
			"Patterns\n"+
			"  Java regular expressions, close to those of PCRE, Perl and JavaScript:\n"+
			"    .  any character          \\d  a digit          \\s  a space, tab or return\n"+
			"    *  0 or more   +  1 or more   ?  0 or 1   {3}  three times   {2,4}  2 to 4 times\n"+
			"    [abc]  one of these       [^;]  anything but ;   ( … )  a group\n"+
			"    ^ $  start and end of the text     a|b  a or b\n"+
			"    (?i)  at the start: ignore case    (?<year>\\d+)  a named group\n"+
			"  Japanese text works as it is. A pattern with a mistake stops the script with an error that says where. Command-period stops a match that takes too long."));
		topics.add(new Topic(TOPIC_BINARY,
			"Binary data and images",
			"Scripts can read and write any file byte by byte, and turn a picture into an array of pixels and back. The names and the syntax are LiveCode's, so examples written for LiveCode work as they are.\n"+
			"\n"+
			"Binary data\n"+
			"  Binary data is text with one character for each byte. byte n of data is char n of data, and byteToNum and numToByte give the number of a byte (0 to 255) and the byte of a number. Use them for binary data rather than charToNum and numToChar, which follow the stack's text encoding.\n"+
			"    put URL \"binfile:photo.png\" into data\n"+
			"    put the number of bytes in data into size\n"+
			"    put byteToNum(byte 1 of data) into first\n"+
			"    put data into URL \"binfile:copy.png\"\n"+
			"  A file name without a folder is in the stack's folder. URL \"file:notes.txt\" reads and writes text instead; put … after URL adds to the end of a file. HyperZebra asks before a stack reads or writes a file outside its own places (Settings: access confirmation).\n"+
			"\n"+
			"Files\n"+
			"    open file \"data.bin\" for binary read\n"+
			"    read from file \"data.bin\" for 4 bytes\n"+
			"    put it into header\n"+
			"    read from file \"data.bin\" until eof\n"+
			"    close file \"data.bin\"\n"+
			"  The modes are read (the file is only read), write (the file is emptied first), update (read and written, nothing is cut) and append (written at the end). Without binary the file is text, as before. open file without a mode works as in HyperCard.\n"+
			"\n"+
			"Numbers in binary data\n"+
			"    put binaryEncode(\"NnC\", 100000, 2, 255) into data\n"+
			"    get binaryDecode(\"NnC\", data, a, b, c)\n"+
			"  Each letter is a value: c C a byte (with or without a sign), s S i I 2 and 4 bytes with the low byte first (Intel order), n m N M 2 and 4 bytes with the high byte first (n N with a sign), f d floating-point numbers, a A text, H h hexadecimal, B b bits, x a zero byte that is skipped. A count after a letter takes that many values, * all the rest. binaryDecode puts the values into the variables and gives how many it converted.\n"+
			"    get binaryDecode(\"H*\", sha1Digest(data), hex)\n"+
			"  Also for binary data: base64Encode and base64Decode, compress and decompress (gzip), md5Digest, sha1Digest, messageDigest(data, \"SHA-256\"), and textEncode(text, \"UTF-8\") and textDecode(data, \"UTF-8\"), which turn text into the bytes of an encoding and back.\n"+
			"\n"+
			"Images as arrays of pixels\n"+
			"  imageToArray turns PNG, JPEG, GIF, BMP or PICT data into an array of rows. Each pixel is \"r,g,b,a\" (red, green, blue, opacity, from 0 to 255), so px[y][x] is the pixel x from the left in row y from the top, counting from 1. arrayToImage makes PNG data from such an array, or \"jpeg\", \"gif\" or \"bmp\". A pixel may also be \"r,g,b\" (opaque) or [r, g, b, a].\n"+
			"    put imageToArray(URL \"binfile:photo.png\") into px\n"+
			"    put the number of items of px into h\n"+
			"    put the number of items of px[1] into w\n"+
			"    repeat with y = 1 to h\n"+
			"      repeat with x = 1 to w\n"+
			"        put px[y][x] into c\n"+
			"        put 255 - item 1 of c & \",\" & 255 - item 2 of c & \",\" & 255 - item 3 of c & \",\" & item 4 of c into px[y][x]\n"+
			"      end repeat\n"+
			"    end repeat\n"+
			"    put arrayToImage(px) into URL \"binfile:negative.png\"\n"+
			"  Changing an array one element at a time is quick: a loop over every pixel of a 640 x 480 picture takes a fraction of a second."));
		topics.add(new Topic(TOPIC_IMAGE_EFFECTS,
			"Image effects",
			"Whole images can be changed at once, far faster than pixel by pixel in a repeat loop: to touch up a picture, or for effects in a game. An image is image data as URL \"binfile:…\" gives it (PNG, JPEG, GIF, BMP or PICT); the functions give PNG data.\n"+
			"\n"+
			"imageFilter(data, script)\n"+
			"  Runs a short script for every pixel. It is HyperZebraTalk on numbers: r, g, b and a hold the pixel's red, green, blue and opacity (0 to 255), x and y where it is (from 0 at the top left), w and h the size of the image. What r, g, b and a hold at the end is the new pixel.\n"+
			"    put \"put 255 - r into r; put 255 - g into g; put 255 - b into b\" into invert\n"+
			"    put imageFilter(URL \"binfile:photo.jpg\", invert) into URL \"binfile:negative.png\"\n"+
			"  Lines are separated by return or by ;. The script may use put, add, subtract, multiply, divide, if … then … else, repeat (with, times, while, until, exit repeat, next repeat), + - * / div mod ^, comparisons, and, or, not, and abs, min, max, sqrt, sin, cos, tan, atan, exp, ln, round, trunc, random and pi. Its own variables start at 0 for every pixel. red(x, y), green(x, y), blue(x, y), alpha(x, y) and lum(x, y) (brightness) read any pixel of the image, and get pixel x, y takes all of one; numbers between two pixels blend them. A script that runs too long stops with an error, and Command-period stops it too.\n"+
			"\n"+
			"Filters to copy\n"+
			"  These are pixel scripts: keep the ones you use in a field or a variable, as in imageFilter(img, field \"Sepia\"). Values can be put in with &: \"multiply a by\" && opacity.\n"+
			"  Grayscale:\n"+
			"    put r * 0.3 + g * 0.59 + b * 0.11 into v; put v into r; put v into g; put v into b\n"+
			"  Sepia:\n"+
			"    put r * 0.39 + g * 0.77 + b * 0.19 into nr; put r * 0.35 + g * 0.69 + b * 0.17 into ng\n"+
			"    put r * 0.27 + g * 0.53 + b * 0.13 into b; put nr into r; put ng into g\n"+
			"  Brightness and contrast (20 lighter, 1.4 times the contrast):\n"+
			"    put (r - 128) * 1.4 + 148 into r; put (g - 128) * 1.4 + 148 into g; put (b - 128) * 1.4 + 148 into b\n"+
			"  Black and white:\n"+
			"    if lum(x, y) > 128 then put 255 into v else put 0 into v\n"+
			"    put v into r; put v into g; put v into b\n"+
			"  A red flash, half way to red:\n"+
			"    put r + (255 - r) / 2 into r; multiply g by 0.5; multiply b by 0.5\n"+
			"  Green screen (that green becomes clear):\n"+
			"    if g > 150 and r < 120 and b < 120 then put 0 into a\n"+
			"  Blur (the average of 5 by 5 pixels):\n"+
			"    repeat with dy = -2 to 2\n"+
			"      repeat with dx = -2 to 2\n"+
			"        add red(x + dx, y + dy) to sr; add green(x + dx, y + dy) to sg; add blue(x + dx, y + dy) to sb\n"+
			"      end repeat\n"+
			"    end repeat\n"+
			"    put sr / 25 into r; put sg / 25 into g; put sb / 25 into b\n"+
			"  Outlines of what is drawn:\n"+
			"    put abs(lum(x + 1, y) - lum(x - 1, y)) + abs(lum(x, y + 1) - lum(x, y - 1)) into v\n"+
			"    put v into r; put v into g; put v into b\n"+
			"  Mosaic, mirror and wave:\n"+
			"    get pixel x - x mod 8, y - y mod 8\n"+
			"    get pixel w - 1 - x, y\n"+
			"    get pixel x + 6 * sin(y / 12), y\n"+
			"  Darker corners, scan lines and noise:\n"+
			"    put ((x - w / 2) ^ 2 + (y - h / 2) ^ 2) / ((w / 2) ^ 2 + (h / 2) ^ 2) * 0.8 into d\n"+
			"    multiply r by 1 - d; multiply g by 1 - d; multiply b by 1 - d\n"+
			"    put 1 - y mod 2 * 0.4 into k; multiply r by k; multiply g by k; multiply b by k\n"+
			"    put random(41) - 21 into n; add n to r; add n to g; add n to b\n"+
			"\n"+
			"Other sizes\n"+
			"  imageFilter(data, script, width, height) makes an image of that size: the script runs for each of its pixels (width and height hold its size) and takes the original's with get pixel.\n"+
			"    put imageFilter(img, \"get pixel x * w / width, y * h / height\", 320, 240) into small\n"+
			"    put imageFilter(img, \"get pixel y, h - 1 - x\", item 2 of imageSize(img), item 1 of imageSize(img)) into turned\n"+
			"\n"+
			"Combining and making images\n"+
			"    put imageCreate(200, 40, \"#00000080\") into bar\n"+
			"    put imageCombine(img, bar, 10, 300) into img\n"+
			"    put imageCombine(img, sprite, x, y, \"screen\", 70) into img\n"+
			"  imageCombine draws the second image on the first with its top left at x,y. The mode is normal, add, subtract, multiply, screen, darken, lighten, difference, hue, color, saturation or luminosity, and the opacity is from 0 to 100. imageSize gives width,height.\n"+
			"\n"+
			"Pictures of the stack\n"+
			"    export card to snap\n"+
			"    import paint from imageFilter(snap, field \"Sepia\")\n"+
			"  export paint, export card and export screen to a variable give the paint picture, the card with its buttons and fields, or the card window as it looks now. import paint from image data draws it on the card picture (on the background's while you edit the background).\n"+
			"\n"+
			"Screen effects\n"+
			"    import overlay from px at 24,144 size 576,432\n"+
			"  Shows a snapshot of an RGBA pixel array directly. The renderer scales and places the original-size integer pixels; no array text or PNG is made. On the desktop screenFilter also applies to it. Set screenOverlay to empty to clear it.\n"+
			"    set the screenFilter to field \"Grayscale\"\n"+
			"    set the screenFilter to empty\n"+
			"  The screenFilter shows the card window through a pixel script while the stack stays as it is: for a flashback, a pause screen or a dream. There x and y are pixels of the screen, and scale is how much it is magnified (2 when the card is shown at 200%). The screenOverlay is an image shown over the card from its top left, for a flash of colour or a status panel. Both end when the stack closes, and lock screen and visual effects show them as well.\n"+
			"    repeat with i = 1 to 10\n"+
			"      put 1 - i / 10 into k\n"+
			"      set the screenFilter to \"multiply r by\" && k & \"; multiply g by\" && k & \"; multiply b by\" && k\n"+
			"      wait 2 ticks\n"+
			"    end repeat\n"+
			"    set the screenOverlay to imageCreate(the width of this card, the height of this card, \"#FF000060\")\n"+
			"    wait 5 ticks\n"+
			"    set the screenOverlay to empty\n"+
			"  A colour script costs well under a millisecond each time the card is drawn; one that reads 25 pixels for each, like the blur, about 15."));
		topics.add(new Topic("extension-files",
			"Extensions",
			"Some features come as extensions. A stack says which ones it uses, so a stack that needs none stays small.\n"+
			"\n"+
			"Official extensions\n"+
			"  They are part of HyperZebra, and a stack that uses their words gets them by itself: 2D physics (box2d), timelines (timeline), pixel effects (pixels), and calls and play over the network (rtc).\n"+
			"    rtcJoin \"Room 1\", \"Taro\", \"192.168.1.5:8747\"\n"+
			"    rtcSend \"hello\", \"Good morning\"\n"+
			"    on rtcMessage id, name, data\n"+
			"      put data into field \"Chat\"\n"+
			"    end rtcMessage\n"+
			"  rtcHost opens a room on your own computer, and rtcInvite connects two people without a server.\n"+
			"\n"+
			"Extensions made by others\n"+
			"  File > Extensions… lists the extensions of the stack and those installed on this computer. Install a .hzext file there, or drop it onto the launcher or a card window. You see who made it and what it asks for before it is installed, and a stack's first use of it asks for your permission.\n"+
			"  Carry in the stack puts the extension into the stack file, so the stack also opens on a computer that does not have it."));
		topics.add(new Topic(TOPIC_PAINT_USAGE,
			"Using the paint tools",
			"Starting and finishing\n"+
			"Choose Tool > Show ToolBar (Option-Tab or Shift-Command-T; Shift-Ctrl-T on Windows and Linux), then click a paint tool. You can also choose a tool directly from the Tool menu. The editing window then shows the paint tools at the top and the colours and layers on the right. Choose Browse when you have finished painting. Paint changes are stored with the stack; use File > Export Paint… when you also want a separate image file.\n"+
			"\n"+
			"The card picture is edited by default. Choose Edit > Background (Command/Ctrl-B) to edit the shared background picture instead. Paint > Layers > Show Layers (Command/Ctrl-L) opens the layer palette and lets you choose the exact layer to edit.\n"+
			"\n"+
			"Colours and tool settings\n"+
			"The bottom of the tool palette (or the right side of the editing window) contains foreground and background colours, a pattern, a gradient or texture, and transparency. Click a colour swatch for a quick palette or Other Colors…. Click the pattern or gradient control to select its fill. The transparency control changes the opacity of drawing.\n"+
			"Right-click or double-click a tool button to open its available settings, such as brush size, hardness and spacing; line width; fill style; spray size; selection or bucket tolerance; and polygon sides. The Eraser is the exception: right-click it for its size, because double-clicking it clears the picture. Double-click Type to choose the font.\n"+
			"\n"+
			"Drawing\n"+
			"Drag on the card with Pencil, Brush, Eraser, Line, Spray, a shape, Smudge or Stamp. Shift constrains lines and shape proportions, and keeps freehand strokes horizontal or vertical. Several freehand and fill tools use Option/Alt as a temporary eyedropper. Brush and Spray use Command/Ctrl for the background colour, while shape tools use it to reverse the pattern. Command/Ctrl-click with Pencil toggles FatBits. For Stamp, Option/Alt-click first to set the source, then paint elsewhere. Click and drag with Type to make an input area, type the text, then click outside it to place the text.\n"+
			"Use Paint > Antialias for smooth edges. The Options menu provides grid snapping, centred or filled shapes, multiple drawing and symmetry. Paint > Zoom or FatBits enlarges pixels for detailed work; hold Space and drag to pan a zoomed picture.\n"+
			"\n"+
			"Selecting and moving a picture\n"+
			"Drag with Select for a rectangle, Lasso for a free outline, or Magic Wand for adjoining similar colours. Shift-drag outside an existing selection to add an area; Option/Alt-drag there to subtract one. Drag inside the floating selection to move it, or Option/Alt-drag to leave a copy. Drag the square handles to scale it and the round handle to rotate it; Shift preserves proportions or snaps rotation to 15-degree steps. Clicking outside the selection or choosing another tool commits it. Delete/Clear Selection removes it.\n"+
			"Cut, Copy and Paste Picture exchange the selection with the system clipboard. Paint menu commands can resize, rotate, flip, fill, filter and blend the floating selection. Use Undo Paint (Command/Ctrl-Z) and Redo Paint (Shift-Command/Ctrl-Z) whenever necessary."));
		topics.add(new Topic(TOPIC_PAINT_FEATURES,
			"Paint feature list",
			"Selection tools\n"+
			"  Select — selects a rectangular area.\n"+
			"  Lasso — selects an irregular object while excluding connected white space around it.\n"+
			"  Magic Wand — selects adjoining similar colours; Option/Alt selects matching colours across the picture.\n"+
			"\n"+
			"Drawing and text tools\n"+
			"  Pencil — draws one-pixel lines; clicking a foreground-coloured pixel draws with the background colour.\n"+
			"  Brush — paints soft or hard strokes with adjustable size, opacity, spacing and stabilisation; with a pen tablet, pressure can change its size and opacity, and the pen's eraser end erases.\n"+
			"  Eraser — erases to transparency or reveals the background picture.\n"+
			"  Line — draws a straight line; Shift constrains its angle.\n"+
			"  Spray — sprays foreground or background colour with an adjustable radius.\n"+
			"  Rectangle / Rounded Rectangle / Oval — draws outlined or filled geometric shapes.\n"+
			"  Curve — draws a freehand path, open or filled.\n"+
			"  Type — places styled, coloured text using the current font settings.\n"+
			"  Regular Polygon — draws a regular polygon with an adjustable number of sides.\n"+
			"  Free Polygon — places vertices one click at a time; double-click or click the first point to close it.\n"+
			"  Eyedropper — picks a colour from the picture.\n"+
			"  Smudge — drags and mixes existing pixels with adjustable size, strength, hardness and spacing.\n"+
			"  Stamp — clone-paints pixels from an Option/Alt-clicked source.\n"+
			"  Bucket — fills a connected colour area with a colour, pattern, gradient or texture.\n"+
			"\n"+
			"Colour and fill controls\n"+
			"  Foreground/background colours; reusable black-and-white patterns; linear and radial gradients; built-in or "+
			"imported textures; drawing transparency; antialiasing. Patterns and textures can also be made from a selection "+
			"or imported and exported.\n"+
			"\n"+
			"Selection and image editing\n"+
			"  Cut/copy/paste and clear; select all; add to or subtract from a selection; feather, grow, shrink, reverse and "+
			"expand; scale, rotate, slant, distort, stretch and perspective; horizontal/vertical flip; opaque/transparent "+
			"conversion; fill, invert, pickup, darken, lighten, tint and blend; colour conversion, filters and blending modes.\n"+
			"\n"+
			"Layers and drawing aids\n"+
			"  Card Paint and Background Paint are the base pictures. Additional layers can be created, duplicated, deleted, "+
			"renamed, reordered, merged and flattened. Each added layer supports visibility, opacity, alpha lock, blending "+
			"mode and clipping to the layer below.\n"+
			"  Zoom from 25% to 3200% (plus custom zoom), FatBits, grid snapping with adjustable spacing, drawing from the "+
			"centre, filled shapes, repeated drawing with adjustable spacing, vertical/horizontal/quadrant/radial symmetry "+
			"with an adjustable centre, multiple Undo/Redo steps, and optional HyperCard Power Keys."));
		topics.add(new Topic("exporting",
			"Exporting and importing",
			"The Export submenu of the File menu turns a stack into something others can open without HyperZebra. The launcher has the main ones too: right-click a stack and choose Export.\n"+
			"\n"+
			"Exporting a stack\n"+
			"  Export for Web… makes a folder to put on a web server. Try in Browser opens it at once on this computer. It can be made an app for phones that also works offline.\n"+
			"  Export for Apple Devices… makes an Xcode project for Apple Vision Pro, iPhone and iPad.\n"+
			"  Export for Godot… makes a project for the Godot game engine. After changes in Godot, open the project's folder with File > Open Stack… to bring them back.\n"+
			"  Export HyperCard Stack… writes a stack for HyperCard (see \"HyperCard compatibility\").\n"+
			"  Export Card Image…, Export MP4…, Export GIF… and Export 3D as USDZ… save the card as a picture, a movie or a 3D file.\n"+
			"\n"+
			"Exporting a Mac program\n"+
			"  Right-click a program in the launcher and choose Export as Application…. HyperZebra makes an application that starts the program with a double-click, with the System Folder items, disks and settings it needs. It can be made for this computer, for other computers or for the web.\n"+
			"\n"+
			"Importing\n"+
			"  File > Import Game Assets… takes pictures, sounds and models from an asset package: a .zip, a .unitypackage, or a Godot or Unity project. It shows the licence of each file and asks for the ones it cannot tell.\n"+
			"  File > Import SVG… makes shapes of a drawing.\n"+
			"  A 3D model can also be dropped onto the card, and so can pictures while Objects > Sprites… is open."));
		topics.add(new Topic("recording",
			"Recording and replaying a stack",
			"HyperZebra can record what happens in a stack and show it again: to explain something, to make a movie, or to find out how a mistake came about.\n"+
			"\n"+
			"Recording\n"+
			"  File > Record & Replay > Record Stack… opens a small window. Record there records the card window with its sounds from now on; Open and Record Stack… records a stack from its very start.\n"+
			"  Save Recording… keeps the recording in a file, and File > Record & Replay > Open Recording… opens it again.\n"+
			"\n"+
			"Replaying\n"+
			"  Move the slider to any moment. Resume Operations Here makes a copy of the stack as it was near that moment and goes on in it.\n"+
			"  Set Start Here and Set End Here choose a part, and Export MP4… and Export GIF… save it as a movie.\n"+
			"  With Record Messages, CPU and Memory on, the recording also keeps the messages and the handlers that got them, the script errors, and the use of processor and memory. Choose a message in the list to see the card as it was then."));
		topics.add(new Topic("settings-safety",
			"Stack settings and safety",
			"Settings for one stack\n"+
			"  File > Individual Stack Settings… (or a right-click on the stack in the launcher) sets things for this stack only: its zoom, a speed limit for old stacks that run too fast, its keys and game controller, less shaking and flashing, and what it may use outside its own folder. These settings stay on this computer and do not change the stack.\n"+
			"\n"+
			"What a stack or program may do\n"+
			"  HyperZebra asks before a stack or a Mac program reads or changes files outside its own folder, uses the network, starts another program or uses the microphone. You can allow it, refuse it, and let HyperZebra remember the answer for that stack or program. Settings has the rule for all, and the individual settings have the rule for one.\n"+
			"  It also asks before a stack changes the script of another stack or of the Home stack, and it looks for known HyperCard viruses when a stack opens. Changes to Mac programs and to the System Folder's extensions are watched in the same way.\n"+
			"  File > Protect Stack… sets a password, the user level and whether the stack can be changed.\n"+
			"\n"+
			"Getting something back\n"+
			"  Edit > Undo takes back changes to cards and parts, and Changes and History… in the script editor takes back changes to scripts.\n"+
			"  HyperZebra's own folder has two folders with copies: Stack Backups holds stacks as they were before a conversion or an AI assistant's changes, and Deleted Files holds the files that a stack or program deleted. After 60 days, the deleted files go to the Trash.\n"+
			"  File > Save a Copy… makes a copy of the stack at any time."));
		topics.add(new Topic("translation",
			"Translation",
			"HyperZebra can show Mac programs and stacks in another language. The program or the stack itself is not changed.\n"+
			"\n"+
			"Programs\n"+
			"  The Translation page of the launcher sets the language and the engine for all. Right-click a program and choose Translation Settings… for one of its own. Resource Translation… there translates the menus, dialogs and messages of the program in advance; the program shows them from its next start.\n"+
			"  On a Mac, the translation is made on this computer. With AI Chat… you copy the texts into an AI chat and paste its answer back, which works on every system.\n"+
			"\n"+
			"Stacks you open\n"+
			"  File > Translation Settings… does the same for a stack: its buttons, fields and messages. Text in pictures can be read and translated too if Tesseract is installed.\n"+
			"\n"+
			"Stacks you make\n"+
			"  A stack can carry its own translations: a file for each language in its Languages folder, such as ja.po or fr.po. The stack then appears in the language HyperZebra is set to. The files are in the usual gettext form, so translation editors and AI assistants can work on them."));
		topics.add(new Topic("command-line",
			"Command line, tests and AI assistants",
			"The hz command beside HyperZebra (hz.cmd on Windows) works on stacks without opening a window. In the examples below, hz is that file with its folder.\n"+
			"\n"+
			"Running and testing\n"+
			"    hz run Prices.hzb --function total --arg 3\n"+
			"    hz test tests/\n"+
			"    hz help\n"+
			"  A test is a handler whose name begins with test, in a file whose name ends in .test.hts:\n"+
			"    -- @stack ../Prices.hzb\n"+
			"    on testTotal\n"+
			"      assertEqual total(3), 360\n"+
			"    end testTotal\n"+
			"\n"+
			"Stacks in git\n"+
			"    hz unpack Prices.hzb src/Prices\n"+
			"    hz pack src/Prices Prices.hzb\n"+
			"  hz unpack writes a stack as a folder of text files, so that git can show and merge the changes. HyperZebra opens such a folder as a stack. hz check finds what a merge has broken.\n"+
			"  hz convert makes .hzb stacks from HyperCard stacks, and hz import takes a package of pictures, sounds and models into a stack.\n"+
			"\n"+
			"AI assistants\n"+
			"  hz mcp lets an AI assistant that speaks MCP, such as Claude Code, read, write, run and test stacks. To add it to Claude Code:\n"+
			"    claude mcp add hyperzebra -- /path/to/hz mcp\n"+
			"  The assistant works on a copy, and the stack changes only when it saves.\n"+
			"  To let it work on the stack you have open, turn on File > Allow AI Assistant Connections in the script editor. HyperZebra asks you before an assistant connects, and before it first changes the stack. Edit > Undo and the history of the script editor take its changes back."));
		topics.add(new Topic(TOPIC_FORKS,
			"Resource forks on Windows and Linux",
			"Classic Macintosh files have two parts: the data fork and the resource fork. Stacks, 68K programs, fonts, "+
			"sounds and XCMDs keep most of what matters in the resource fork, and the Finder keeps a file's type and "+
			"creator codes (its Finder info) beside it in the file system.\n\n"+
			"On Linux and for ordinary Windows files, HyperZebra looks for the resource fork and Finder info in an "+
			"AppleDouble sidecar: a file named \"._\" plus the file's own name, in the same folder "+
			"(for \"MyStack\" the sidecar is \"._MyStack\"). The sidecar holds the Finder info and the resource fork; "+
			"the data fork stays in the original file. Windows also reads and updates the AFP_Resource and AFP_AfpInfo "+
			"NTFS streams when a Mac copied the file to an SMB share with those streams.\n\n"+
			"HyperZebra also understands the two other ways a Mac file can carry its fork:\n"+
			"  - A \"__MACOSX\" folder, which the Finder's Compress command puts into a zip. Expanded by Windows Explorer "+
			"it sits beside the files; HyperZebra finds \"__MACOSX/._MyStack\" (and deeper mirrors) on its own, and a .zip "+
			"opened in HyperZebra is expanded with the sidecars put in place.\n"+
			"  - MacBinary (.bin) files, which pack both forks and the Finder info into one file.\n\n"+
			"New files HyperZebra writes on Windows and Linux - a saved stack, a document made by a 68K program with a resource "+
			"fork - get a sidecar automatically. Existing Windows files with AFP streams keep using those streams. On macOS "+
			"the file system's own fork is used instead, unless HyperZebra "+
			"is started with -Dhz.appledouble=true."));
		topics.add(new Topic(TOPIC_APPLEDOUBLE,
			"Convert to AppleDouble (Tools menu)",
			"Tools > Convert to AppleDouble… (macOS only) writes the \"._name\" sidecar for files that keep their resource "+
			"fork and Finder info in the Mac file system, so the files can be taken to Windows or Linux and still open in "+
			"HyperZebra there.\n\n"+
			"Choose one or more files or folders. A folder is walked completely, including its subfolders. For each file "+
			"with a resource fork or Finder info, a \"._name\" file is written in the same folder (an existing one is "+
			"replaced; one that is already up to date is left alone). A folder's own Finder info - a custom icon, a label - "+
			"gets a sidecar too. Files with neither are skipped: plain text, PNG, JPEG and other host files need nothing. "+
			"Existing \"._\" files, .DS_Store, __MACOSX folders and symbolic links are ignored. The original files are not "+
			"changed in any way. A summary is shown when the run is over.\n\n"+
			"The sidecar is a snapshot: edit the stack or program again on the Mac and the sidecar is stale. Run the "+
			"conversion right before the transfer.\n\n"+
			"Then copy the files together with their \"._\" companions. The Finder hides names starting with a dot: "+
			"press Cmd-Shift-. in a Finder window to see them, or copy the whole folder, which takes the sidecars along. "+
			"Zip made by the Finder's Compress command carries the forks as a __MACOSX folder anyway; the sidecars are "+
			"for everything else - scp, rsync, a web upload, a cloud drive, a USB stick formatted for Windows.\n\n"+
			"The same sidecars are also what HyperZebra itself writes on Windows and Linux, and what it reads back on "+
			"macOS when no native fork is present, so a folder can move back and forth."));
		topics.add(new Topic("disk-images",
			"Disk images (.img, .dsk, .smi, .image)",
			"Open or drop a classic Macintosh disk image and HyperZebra mounts it for Mac programs: Disk Copy 4.2 images (.image, .dc42), Disk Copy 6 images (.img), DART images, self-mounting images (.smi, also as .smi.bin) and bare HFS, HFS Plus or MFS volumes (.dsk, .hfv, an HFS CD saved as .toast or .iso), .dmg files (stored, zlib or bzip2 compressed) and ISO 9660 CDs (.iso, .cdr). HyperZebra detects the format from the image contents.\n"+
			"\n"+
			"Writable data disks open as working copies. CDs, locked volumes and read-only image formats open read-only. File > Disk Images lets you open a disk read-only or request a writable copy of an unlocked data volume. Export Mounted Disk to Folder… saves the current files. HyperZebra asks about changes before removing a working copy. Programs started afterwards see the disk among their volumes, and programs already running see it arrive as if a disk had been inserted. When the disk holds a single program (or a single stack), the dialog offers to launch it; Show Contents opens the folder that holds the disk's files.\n"+
			"\n"+
			"File > Disk Images lists the mounted disks. Unmount takes a disk away from programs launched from then on (the ones running keep it until they quit) and deletes the files HyperZebra extracted for it - at once, or when the last program using the disk quits. Quitting HyperZebra deletes them too, and Delete Extracted Disk Data… unmounts every disk and deletes all of them (it shows how much room they take); the image files themselves are never touched. Extract Disk Image to Folder… writes the contents of an image into a new folder beside it as ordinary files, with their resource forks and Finder info, which you can change.\n"+
			"\n"+
			"Not supported yet: .dmg files compressed with LZFSE or LZMA (made on Mac OS X 10.11 and later) and APFS volumes."));
		topics.add(new Topic(TOPIC_TRANSFER,
			"Taking files from a Mac to Windows or Linux",
			"1. On the Mac, open the launcher and choose Tools > Convert to AppleDouble…, then pick the stacks, programs "+
			"or the folder that holds them.\n"+
			"2. Copy the folder (or the files together with their \"._\" companions) to the other computer by any means.\n"+
			"3. On Windows or Linux, open the files in HyperZebra as usual. The sidecar beside each file supplies its "+
			"resource fork and its type and creator.\n\n"+
			"Checks when a file does not open:\n"+
			"  - Is the \"._name\" file in the same folder as the file, with exactly the same name after \"._\"? A file "+
			"renamed on the other side needs its sidecar renamed as well (HyperZebra renames both when it does the renaming).\n"+
			"  - Was the file zipped by the Finder? Then the forks are in the __MACOSX folder of the expanded zip - keep that "+
			"folder, or open the .zip itself in HyperZebra.\n"+
			"  - Files that came without a fork at all - from an old FTP transfer, say - cannot be repaired by the conversion; "+
			"the fork was lost on the way. A MacBinary (.bin) or a StuffIt archive of the original would still have it.\n\n"+
			"The other direction needs nothing: a file written by HyperZebra on Windows or Linux, with its sidecar, opens on "+
			"macOS as it is."));
		return topics;
	}
}

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The quick HyperTalk reference of the script editor (GScriptReference): one line per form of a
 * command, function, property, message, control structure, chunk, operator or constant, with a
 * one-line explanation. The entries are parsed from {@link #DATA}.
 *
 * <p>Data format: "## category" starts a section; each entry is
 * {@code key || syntax || English [|| extra categories]}. The explanations and the category titles
 * are translated with the catalogs (msgctxt "reference"). A key starting with "*" is a
 * HyperZebra extension (not in HyperCard). In the syntax, {@code [..]} is optional, {@code a|b}
 * chooses one (alternatives never contain spaces), {@code <x>} is a placeholder, {@code ¶} is a
 * line break, two spaces separate several forms of one entry (only the first is inserted) and a
 * backquote makes the next character literal ({@code `[} is a real bracket).
 *
 * <p>Lines after an entry may give its example, shown under its syntax when the entry is chosen:
 * {@code > <statement>} is a line of it, run by tests/ReferenceExamplesTest in an empty stack whose
 * card has a button "OK" and a field "Notes" (as a handler of that card);
 * {@code = <text>} is a line the statements before it put into the message box (the test wants
 * exactly those, in order; a bare {@code =} is an empty one). {@code >! <statement>} is shown but
 * not run (it needs a sound, a file, the network, a window or a stack of its own); an entry with one
 * such line is not run at all. Examples are code: they are not translated.
 */
final class HyperTalkReference {
	private HyperTalkReference(){}

	/** The catalogs' context (msgctxt) of the explanations and the category titles. */
	static final String CONTEXT="reference";

	/** A group of entries; "prop.button" is shown under "prop". */
	static final class Category {
		final String id,en;
		Category(String id,String en){this.id=id;this.en=en;}
		/** The title in the language in use. */
		String title(){return International.tc(CONTEXT,en);}
		boolean isSub(){return id.indexOf('.')>=0;}
	}

	static final class Entry {
		final String key,syntax,en;
		/** Not in HyperCard: added by HyperZebra */
		final boolean hz;
		/** Added by HyperZebra and written the same in OpenXTalk (hz is true as well) */
		final boolean oxt;
		final List<String> cats;
		final int order;
		Entry(String key,String syntax,String en,boolean hz,List<String> cats,int order){this(key,syntax,en,hz,false,cats,order);}
		Entry(String key,String syntax,String en,boolean hz,boolean oxt,List<String> cats,int order){
			this.key=key;this.syntax=syntax;this.en=en;this.hz=hz||oxt;this.oxt=oxt;this.cats=cats;this.order=order;
		}
		/** The explanation in the language in use. */
		String description(){return International.tc(CONTEXT,en);}
		/** The syntax as shown: escapes removed, line breaks as " … ", forms apart with " · ". */
		String display(){return displaySyntax(syntax);}
		/** The text inserted into a script: see {@link HyperTalkReference#template(String)}. */
		String template(){return HyperTalkReference.template(syntax);}
		boolean in(String categoryId){
			if(categoryId==null||categoryId.isEmpty())return true;
			for(String c:cats)if(c.equals(categoryId)||c.startsWith(categoryId+"."))return true;
			return false;
		}

		/** The example's lines as written in DATA ("> …", ">! …", "= …"); empty: none */
		final List<String> example=new ArrayList<String>();
		boolean hasExample(){return !example.isEmpty();}
		/** Whether the test runs the example: it has statements and none of them is shown only (">!") */
		boolean exampleRuns(){
			boolean any=false;
			for(String l:example){
				if(l.startsWith(">!"))return false;
				if(l.startsWith(">"))any=true;
			}
			return any;
		}
		/** The example's statements, one a line */
		String exampleScript(){
			StringBuilder b=new StringBuilder();
			for(String l:example)if(l.startsWith(">"))b.append(b.length()>0?"\n":"").append(exampleText(l));
			return b.toString();
		}
		/** What the example's statements put into the message box, a line each */
		List<String> exampleOutput(){
			List<String> out=new ArrayList<String>();
			for(String l:example)if(l.startsWith("="))out.add(exampleText(l));
			return out;
		}
		/** The example as shown: its statements, and "→ …" for what they put into the message box */
		String exampleDisplay(){
			StringBuilder b=new StringBuilder();
			for(String l:example){
				if(b.length()>0)b.append('\n');
				b.append(l.startsWith("=")?"  → "+exampleText(l):exampleText(l));
			}
			return b.toString();
		}
		private static String exampleText(String line){
			int i=line.startsWith(">!")?2:1;
			return i<line.length()&&line.charAt(i)==' '?line.substring(i+1):line.substring(i);
		}
	}

	/** A line of an entry's example (see the class comment): never an entry line, which has || */
	private static boolean exampleLine(String line){
		if(line.contains("||"))return false;
		return line.startsWith("> ")||line.startsWith(">! ")||line.startsWith("= ")||line.equals("=");
	}

	static final List<Category> CATEGORIES=List.of(
		new Category("cmd","Commands"),
		new Category("func","Functions"),
		new Category("ctrl","Control structures"),
		new Category("chunk","Chunks"),
		new Category("op","Operators"),
		new Category("const","Constants"),
		new Category("obj","Object references"),
		new Category("msg","Messages"),
		new Category("prop","Properties"),
		new Category("prop.effects","Appearance effects"),
		new Category("prop.button","Button"),
		new Category("prop.field","Field"),
		new Category("prop.shape","Shape"),
		new Category("prop.card","Card"),
		new Category("prop.bg","Background"),
		new Category("prop.stack","Stack"),
		new Category("prop.panel","Panel"),
		new Category("prop.window","Window & movie"),
		new Category("prop.menu","Menu"),
		new Category("prop.paint","Paint"),
		new Category("prop.global","HyperCard (global)"),
		new Category("coll","Collections, JSON, web"),
		new Category("bin","Binary data & images"),
		new Category("3d","3D space"),
		new Category("rtc","Calls and network play"),
		new Category("physics","Physics"));

	static Category category(String id){
		for(Category c:CATEGORIES)if(c.id.equals(id))return c;
		return null;
	}

	private static List<Entry> entries;

	static synchronized List<Entry> entries(){
		if(entries==null)entries=Collections.unmodifiableList(parse(DATA));
		return entries;
	}

	static List<Entry> parse(String data){
		List<Entry> list=new ArrayList<Entry>();
		String section=null;
		for(String raw:data.split("\n")){
			String line=raw.strip();
			if(line.isEmpty())continue;
			if(line.startsWith("##")){section=line.substring(2).strip();continue;}
			if(exampleLine(line)){
				if(list.isEmpty())throw new IllegalArgumentException("an example before any entry: "+line);
				//the expected text keeps its spaces (strip took the line's own indent and its trailing ones)
				list.get(list.size()-1).example.add(line.startsWith("=")?raw.stripLeading():line);
				continue;
			}
			String[] f=line.split("\\s*\\|\\|\\s*");
			if(f.length<3||section==null)throw new IllegalArgumentException("bad reference line: "+line);
			String key=f[0];
			boolean oxt=key.startsWith("@"); //HyperZebra's, and OpenXTalk's too ("OXT" mark)
			boolean hz=key.startsWith("*");
			if(hz||oxt)key=key.substring(1);
			List<String> cats=new ArrayList<String>();
			cats.add(section);
			if(f.length>3)for(String c:f[3].split("[, ]+"))if(!c.isEmpty()&&!cats.contains(c))cats.add(c);
			list.add(new Entry(key,f[1],f[2],hz,oxt,List.copyOf(cats),list.size()));
		}
		return list;
	}

	/** The syntax as shown in the list. */
	static String displaySyntax(String syntax){
		StringBuilder b=new StringBuilder();
		for(int i=0;i<syntax.length();i++){
			char c=syntax.charAt(i);
			if(c=='`'&&i+1<syntax.length()){b.append(syntax.charAt(++i));continue;}
			if(c==' '&&i+1<syntax.length()&&syntax.charAt(i+1)==' '){
				// two spaces separate the forms of one entry
				while(i+1<syntax.length()&&syntax.charAt(i+1)==' ')i++;
				b.append("  ·  ");
				continue;
			}
			if(c=='¶'){
				while(i+1<syntax.length()&&(syntax.charAt(i+1)=='¶'||syntax.charAt(i+1)==' '))i++;
				while(b.length()>0&&b.charAt(b.length()-1)==' ')b.setLength(b.length()-1);
				b.append(" … ");
				continue;
			}
			b.append(c);
		}
		return b.toString();
	}

	/**
	 * The text a script gets for a syntax: optional parts dropped, the first of each set of
	 * alternatives kept and ¶ as a line break. Placeholders stay for the writer to type over.
	 */
	static String template(String syntax){
		int forms=syntax.indexOf("  ");
		if(forms>0)syntax=syntax.substring(0,forms);
		StringBuilder b=new StringBuilder();
		int depth=0;
		boolean skipAlternative=false;
		for(int i=0;i<syntax.length();i++){
			char c=syntax.charAt(i);
			if(c=='`'&&i+1<syntax.length()){
				char next=syntax.charAt(++i);
				if(depth==0&&!skipAlternative)b.append(next);
				continue;
			}
			if(c=='['){depth++;continue;}
			if(c==']'&&depth>0){depth--;continue;}
			if(depth>0)continue;
			if(c=='|'){skipAlternative=true;continue;}
			if(skipAlternative){
				if(c==' '||c=='¶'||c==','||c==')'||c=='\''||c=='"')skipAlternative=false;
				else continue;
			}
			if(c=='¶'){
				while(b.length()>0&&b.charAt(b.length()-1)==' ')b.setLength(b.length()-1);
				b.append('\n');
				while(i+1<syntax.length()&&syntax.charAt(i+1)==' ')i++;
				continue;
			}
			b.append(c);
		}
		// dropping an optional part can leave two spaces or a space before a comma
		String s=b.toString().replaceAll(" {2,}"," ").replaceAll(" +\n","\n").replaceAll(" ([,)])","$1").strip();
		// a message becomes a whole handler
		if(s.startsWith("on ")&&s.indexOf('\n')<0){
			String name=s.substring(3).strip().split("\\s+")[0];
			s=s+"\n\nend "+name;
		}
		return s;
	}

	/** Where the first placeholder of a template is, as {start, end}, or null. */
	static int[] firstPlaceholder(String template){
		java.util.regex.Matcher m=java.util.regex.Pattern.compile("<[^<>\\s][^<>]*>").matcher(template);
		while(m.find())if(!isTag(template,m.start(),m.end()))return new int[]{m.start(),m.end()};
		return null;
	}

	/** Whether {@code <…>} from start to end is an SVG tag in the syntax (it touches another tag or closes one), not a placeholder. */
	static boolean isTag(String s,int start,int end){
		return s.charAt(start+1)=='/'||(start>0&&s.charAt(start-1)=='>')||(end<s.length()&&s.charAt(end)=='<');
	}

	/**
	 * Entries of a category (null or "" for all) whose key, syntax or explanation (in English or
	 * in the language in use) contains every word of the query, the best matches first: the key
	 * itself, then keys starting with the query, then syntax words, then the syntax anywhere, then
	 * the explanations.
	 */
	static List<Entry> search(String query,String categoryId,boolean hzOnly){
		String[] terms=query==null?new String[0]:query.strip().toLowerCase(Locale.ROOT).split("\\s+");
		if(terms.length==1&&terms[0].isEmpty())terms=new String[0];
		List<Entry> hits=new ArrayList<Entry>();
		final List<Integer> scores=new ArrayList<Integer>();
		for(Entry e:entries()){
			if(hzOnly&&!e.hz)continue;
			if(!e.in(categoryId))continue;
			int total=0;
			boolean all=true;
			for(int t=0;t<terms.length;t++){
				int s=score(e,terms[t]);
				if(s<0){all=false;break;}
				total+=t==0?s*10:s;
			}
			if(!all)continue;
			// several words: an entry whose key or syntax reads as the whole phrase comes first
			if(terms.length>1){
				String phrase=String.join(" ",terms);
				String key=e.key.toLowerCase(Locale.ROOT);
				if(key.equals(phrase))total-=1000;
				else if(key.startsWith(phrase))total-=500;
				else if(e.display().toLowerCase(Locale.ROOT).contains(phrase))total-=200;
			}
			hits.add(e);
			scores.add(total);
		}
		if(terms.length==0)return hits;
		Integer[] idx=new Integer[hits.size()];
		for(int i=0;i<idx.length;i++)idx[i]=i;
		java.util.Arrays.sort(idx,(a,b)->{
			int c=Integer.compare(scores.get(a),scores.get(b));
			return c!=0?c:Integer.compare(hits.get(a).order,hits.get(b).order);
		});
		List<Entry> sorted=new ArrayList<Entry>(idx.length);
		for(Integer i:idx)sorted.add(hits.get(i));
		return sorted;
	}

	/** How well one lower-case query word matches an entry (smaller is better), or -1. */
	static int score(Entry e,String term){
		String key=e.key.toLowerCase(Locale.ROOT);
		if(key.equals(term))return 0;
		if(key.startsWith(term))return 1;
		String syntax=e.display().toLowerCase(Locale.ROOT);
		int best=-1;
		for(String w:syntax.split("[^\\p{L}\\p{N}]+")){
			if(w.equals(term))return 2;
			if(w.startsWith(term))best=3;
		}
		if(best>0)return best;
		if(key.contains(term))return 4;
		if(syntax.contains(term))return 4;
		// the explanation in English and in the language in use
		if(e.en.toLowerCase(Locale.ROOT).contains(term)||e.description().toLowerCase(Locale.ROOT).contains(term))return 5;
		return -1;
	}

	private static final java.util.Set<String> STOP_WORDS=java.util.Set.of(
		"the","of","to","in","into","a","an","at","by","for","from","with");

	/** Whether a word from a script names something in the reference (for looking up the word at the caret). */
	static boolean knows(String word){
		if(word==null||word.isBlank())return false;
		String w=word.strip().toLowerCase(Locale.ROOT);
		// the glue of every statement would list half the reference
		if(STOP_WORDS.contains(w))return false;
		for(Entry e:entries()){
			if(e.key.toLowerCase(Locale.ROOT).equals(w))return true;
			for(String s:e.display().toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(s.equals(w))return true;
		}
		// other names ("also hilight") are only in the explanations
		if(w.length()>=4)for(Entry e:entries())
			for(String s:e.en.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(s.equals(w))return true;
		return false;
	}

	// the reference text (two texts: one constant string can hold at most 65535 bytes)
	private static final String DATA1="""
## cmd
*save game || save game  delete save slot <name>  copy save slot <name> to <name> || The save data written now (else a second after a change; the result says why not); a slot deleted or copied
*create folder || create folder <path> || Makes a folder (the result is empty, or why it failed)
*animation || animation play|pause|stop|reset|status|time|error <name>  animation seek <name> to <milliseconds> || Controls a named timeline of the current card. Status, time and error are returned in the result. Seek pauses at the specified time.
*animation of this card/stack || animation play|pause|stop|status|time|error <name> of this card|stack  animation seek <name> of this stack to <milliseconds>  animation play <name> of this stack without sound || Controls a timeline made in the Timeline editor: one of the current card, or one of the stack, which keeps playing across card changes. Stop goes back to the start and removes what the timeline showed.
*pause game || pause game  resume game || Stops or restarts the current card's game loop: stepFrame, physics and 3D clips. The card gets gamePaused or gameResumed
*create sprite || create [card|bkgnd] sprite [<name>] [from icon <icon>|from animation <animation>]  duplicate sprite <sprite> || Makes a sprite on the card or background, kept with it (or a copy of one, with a new id); it is the new sprite
*spawn || spawn sprite [<name>] [from template2D <template>|from icon <icon>] [at <x,y>] [in background]  spawn model3D [<name>] [from mesh|preset <recipe>|asset <asset>|template3D <template>] [at <x,y,z>|on <node>]  spawn camera3D|light3D [<name>] [at <x,y,z>|on <node>] || Makes a sprite or a model while playing: never saved, gone when the card is left, ids from 1000000. It gets spawned; it is the new one
*spawn part || spawn button|field|shape [<name>] from <part> [at <x,y>] || A copy of the part on this card while playing: not saved, gone when the card is left. It gets spawned; it is the copy
*walk3D || walk3D <model3D> to <x,y,z>|<node> [within <metres>] [at speed <m/s>]  stop walk3D <model3D> || Walks a model along the floor of the walkable models and round the obstacles (a physics character by its walk); walking to a node it follows it as it moves. It gets walkEnd3D at the end. The result is unreachable when it can only get near || 3d
*delete spawned || delete spawned  delete sprites of group <group> || Deletes everything spawned on this card, or the spawned sprites of a group (each gets despawned first)
*create template2D || create template2D [<name>] from sprite <sprite> || Makes a sprite template: the sprite's look and its script, which runs for every sprite made from it
*create tileset2D || create tileset2D [<name>] [from picture <icon>] [with size <w,h>]  create [card|bkgnd] tileLayer2D [<name>] [with tileset2D <tileset>] [size <columns,rows>]  spawn tileset2D [<name>] [from picture <icon>] [with size <w,h>]  spawn [card|bkgnd] tileLayer2D [<name>] [with tileset2D <tileset>] [size <columns,rows>] || Makes a tileset of the stack (a picture cut into tiles numbered from 1) or a tile layer of the card or background, drawn among its sprites; it is the new one
*create pictureLayer2D || create [card|bkgnd] pictureLayer2D [<name>] [from picture <picture>] || Makes a picture layer of the card or background: one picture drawn among its sprites by depth, repeated or not; it is the new one
*shake || shake camera|card [<strength>] [for <time> seconds] [with frequency <n>] [and rotation <degrees>]  stop shaking camera|card || Shakes the sprite layer and the card's 3D space (camera) or the whole card (card), from the strength (pixels, 8) down to 0 over the time (0.3 seconds). Only the drawing moves; the player can turn shakes off
*create emitter2D || create [card|bkgnd] emitter2D [<name>] [from preset <preset>]  spawn emitter2D [<name>] from preset <preset> [at <x,y>]  create [card|bkgnd] emitter3D [<name>] from preset <preset>  spawn emitter3D [<name>] from preset <preset> [at <x,y,z>] [on <node>] || Makes a particle emitter on the card or background, kept with it; spawn makes one while playing, gone when the card is left (or after its last particle with deleteWhenDone); it is the new one || 3d
*emit || emit <number> from <emitter> [at <x,y>]  emit <number> from emitter3D <emitter> [at <x,y,z>]  start|stop emitter2D|emitter3D <emitter>  stop emitter3D <emitter> now || Sends a number of particles out at once (at most maxParticles; the result is how many came); start and stop send them at the emitRate (the ones out live out their lifetime) || 3d
*reveal || reveal <field> [at <n> chars per second] [from <n>] || Shows the field's characters one after another, a typewriter (the revealSpeed when no speed is given), waiting after punctuation (revealPause); revealDone goes to the field when all show. The player can have text shown at once
*start dialogue || start dialogue <name> [with <value>, …] [in panel <panel>|in <field>] || Shows a dialogue written in a script (dialogue … end dialogue) in the card's panel "Dialogue", after the running handlers have ended. The script goes on: what comes next is written in the dialogue or in on dialogueDone
>! start dialogue "Gate" with the short name of me
*stop dialogue || stop dialogue || Ends the dialogue at once and hides its window; no dialogueDone is sent
*advance dialogue || advance dialogue [with choice <n>|<text>] || Does what the player's click does: shows the rest of the line, or goes on to the next; with choice, takes that choice of those shown (its number or its words)
*create dialogue window || create dialogue window ["<name>"] || Makes the panel a dialogue is shown in: the fields Text and Name, the mark Next, the buttons Choice 1 to Choice 4 and the button Face, which shows the icon named as the speaker, or speaker and face (Objects > New Dialogue Window); copy a button for Choice 5 to 8 || prop.panel
*tween || tween the <property> of <object> [from <value>] to|by <value> in <time> seconds|ticks|milliseconds [with easing <curve>] [after <time> seconds] [looping [<n> times]] [back and forth] [as <name>]  tween <name> from <value> to|by <value> in <time> seconds || Changes a property (numbers, a place, a colour, a 3D turn) from its value now to another over a time; the script goes on. The second form changes a value of its own, sent as tweenStep. At the end tweenDone goes to the object. A set of the property, another tween of it or leaving the card ends it. Curves: linear, ease, easeIn, easeOut, overshoot, bounce, elastic (ease when none is given)
> tween the loc of card button "OK" to 320,200 in 0.5 seconds with easing "easeOut"
*stop tween || stop tween <name>  stop tweens [of <object>]  stop tweens at end || Stops the tweens of that name, of an object, or all of the card where they are now; with at end, at the value they were going to. No tweenDone is sent
*walk2D || walk2D <sprite> to <x,y>|cell <column,row> [of <tileLayer2D>]|<sprite> [within <pixels>] [at speed <pixels a second>]  stop walk2D <sprite> || Walks a sprite round the walls to a point of the stage, a cell or another sprite, which it follows as it moves. The walls are the solid and platform tiles of the card's tile layers, tiles with a walkCost of 0 and sprites and parts with obstacle; with a walkable shape on the card it stays inside the walkable shapes. Its hit box goes through where it fits. It gets walkEnd2D at the end. The result is unreachable when it can only get near. Setting its place or velocity, a tween of its place or stop walk2D ends the walk
>! walk2D sprite "Cat" to stageLoc(the clickLoc) at speed 120
put || put <expr> [into|after|before <container>] || Puts a value into a container (the message box if omitted)
> put "Hello" into greeting
> put " world" after greeting
> put greeting
= Hello world
get || get <expr> || Puts a value into it
> get 3 * 4
> put it
= 12
set || set [the] <property> [of <object>] to <value> || Sets a property || prop
> set the itemDelimiter to "/"
> put item 2 of "2026/12/11"
= 12
add || add <number> to <container> || Adds to a container
> put 5 into total
> add 3 to total
> put total
= 8
subtract || subtract <number> from <container> || Subtracts from a container
> put 10 into n
> subtract 4 from n
> put n
= 6
multiply || multiply <container> by <number> || Multiplies a container
> put 6 into n
> multiply n by 7
> put n
= 42
divide || divide <container> by <number> || Divides a container
> put 7 into n
> divide n by 2
> put n
= 3.5
answer || answer <text> [with <button> [or <button> [or <button>]]] || Dialog with buttons; the clicked one goes into it
>! answer "Save changes?" with "Don't Save" or "Save"
>! if it is "Save" then save this stack
answer file || answer file <prompt> [of type <type>] || Asks for a file to open (its path into it)
answer folder || answer folder <prompt> || Asks for a folder (its path into it)
answer program || answer program <prompt> [of type <type>] || Picks a program to link to: HyperZebra has none, so it is empty and the result is Cancel
ask || ask <question> [with <default>] || Text entry dialog: the answer into it, Cancel into the result
>! ask "Your name?" with "Taro"
>! if it is not empty then put "Hello," && it
ask password || ask password <question> || Asks for a hidden entry
ask file || ask file <prompt> [with <defaultName>] || Asks for a file name to save to
beep || beep [<n>] || Beeps
>! beep 2
flash || flash [<n>] || Flashes the screen
go || go [to] card <n> || Goes to a card by number, name or id
> go to card "Nowhere"
> put the result
= No such card
go next || go [to] next|prev|first|last|any [marked] [card] || Goes to the next, previous, first, last or any card
go stack || go [to] stack <name> [in a new window] || Goes to a stack
go card of stack || go [to] card <n> of stack <name> || Goes to a card of another stack
go back || go back|forth|recent [card] || Goes back or forth in the history
push || push [this|recent] card || Remembers a card
pop || pop card [into|after|before <container>] || Returns to the pushed card (or puts its name)
find || find [whole|string|words|chars|normal] <text> [in <field>] || Finds text and goes to its card
>! find "zebra" in field "Notes"
>! if the result is empty then select the foundChunk
sort cards || sort [marked] cards [ascending|descending] [text|numeric|dateTime|international] by <expr> || Sorts cards
>! sort cards by field "Name"
sort lines || sort lines|items of <container> [ascending|descending] [text|numeric|dateTime] [by <expr>] || Sorts lines or items (each is the line in the by expression) || chunk
> put "pear,apple,fig" into fruit
> sort items of fruit
> put fruit
= apple,fig,pear
> put "10,9,100" into n
> sort items of n descending numeric
> put n
= 100,10,9
mark || mark <card>  mark all cards  mark cards where <condition> || Marks cards
mark by finding || mark cards by finding <text> [in <field>] || Marks the cards where the text is found
unmark || unmark <card>  unmark all cards  unmark cards where <condition> || Unmarks cards
show || show <object> [at <point>] || Shows an object || obj
show menuBar || show menuBar|msg|titleBar|groups || Shows the menu bar, message box, …
show cards || show [all|marked|<n>] cards || Flips through cards
hide || hide <object>|menuBar|msg|titleBar|groups || Hides || obj
show picture || hide|show [card|background] picture [of <card>] || Hides or shows the card or background picture
lock screen || lock screen || Freezes the screen
>! lock screen
>! go to next card
>! unlock screen with visual effect dissolve
unlock screen || unlock screen [with visual [effect] <effect>] || Updates the screen again (optionally with an effect)
lock messages || lock messages || Stops the open/close messages
unlock messages || unlock messages || Sends the messages again
lock recent || lock|unlock recent || Stops or resumes recording recent cards
visual || visual [effect] <effect> [very] [slow|fast] [to black|white|gray|inverse|card] || Visual effect for the next card change
>! visual effect dissolve slowly
>! go to next card
wait || wait [for] <n> [ticks|seconds|milliseconds] || Waits (ticks without a unit; milliseconds may be fractional)
> put the ticks into t0
> wait 2 ticks
> put the ticks - t0 >= 2
= true
wait until || wait until|while <condition> || Waits for a condition (checked about every millisecond)
send || send "<message>" [to <object>] || Sends a message || ctrl
>! send "mouseUp" to button "OK"
send program || send <expr> to program <app>  send <expr> to this program || Only this program works (the message goes to the current card); another program: the result is "No such program"
do || do <expr> || Runs text as a script || ctrl
> do "put 1 + 1"
= 2
doMenu || doMenu <item> [, <menu>] || Runs a menu item || prop.menu
click || click at <point> [with shiftKey|optionKey|commandKey] || Clicks
drag || drag from <point> to <point> [with shiftKey|optionKey|commandKey] || Drags
type || type <text> [with commandKey] || Types
choose || choose browse|button|field|brush|pencil|eraser|bucket|spray|line|rect|oval|curve|poly|lasso|select|text tool  choose round rect tool  choose reg poly tool || Chooses a tool
choose tool || choose tool <n> || Chooses a tool by number
*choose shape || choose shape tool || Chooses the Shape tool || prop.shape
*choose paint tool || choose magicWand|eyedropper|smudge|stamp tool || HyperZebra's paint tools: magic wand, eyedropper, smudge, clone stamp || prop.paint
select || select <button>|<field> || Selects an object
select text || select <chunk> of <field> || Selects text in a field || chunk
select after || select before|after text of <field> || Puts the insertion point
select empty || select empty || Deselects
*select shape || select shape <n> || Selects a shape || prop.shape
delete || delete <chunk> of <container> || Deletes part of a text || chunk
> put "a,b,c" into x
> delete item 2 of x
> put x
= a,c
delete object || delete <button>|<field>|<card> || Deletes an object or card
create menu || create menu <name> || Creates a menu || prop.menu
put menu || put <items> into|after|before menu <menu> [with menuMessages <messages>] || Adds items to a menu || prop.menu
delete menu || delete menu <menu> || Deletes a menu || prop.menu
delete menuItem || delete menuItem <n> of menu <menu> || Deletes a menu item || prop.menu
reset menuBar || reset menuBar || Restores the standard menu bar || prop.menu
enable || enable|disable <button> || Enables or disables (grays out) a button
enable menuItem || enable|disable menuItem <n> of menu <menu> || Enables or disables a menu item || prop.menu
enable menu || enable|disable menu <menu> || Enables or disables a whole menu || prop.menu
create stack || create stack <name> [with background <bg>] [in a new window] || Creates a stack
@create button || create [card|bkgnd] button|field|shape [<name>] [in panel <panel>] || Makes a part on the current card or background (it = its id, like card button id 5); a button or field gets newButton or newField || prop.button, prop.field, prop.shape
save || save [this] stack as <file> || Saves the stack as a new file
edit || edit [the] script of <object> || Opens a script in the editor
start using || start using stack <name> || Adds a stack to the message path
stop using || stop using stack <name> || Removes a stack from the message path
open file || open file <file> || Opens a file for reading and writing
read || read from file <file> [at <start>] until <char>|eof || Reads a file up to a character (into it)
read for || read from file <file> [at <start>] for <n> || Reads n characters from a file (into it)
write || write <expr> to file <file> [at <start>|eof|end] || Writes to a file
close file || close file <file> || Closes a file
open || open <application> || Opens an application
open with || open <document> with <application> || Opens a document with an application
open URL || open URL <url> || Opens a page in the web browser
>! open URL "https://example.com"
open movie || open movie <file> [, <style>, <loc>, <visible>] || Opens a movie window || prop.window
play movie || play|pause|rewind movie <n> || Plays, pauses or rewinds a movie || prop.window
open picture || open picture <file> || Opens a picture window (PICT, PNG, JPEG, GIF) || prop.window
close window || close window <name> || Closes a window || prop.window
close movie || close movie|picture <n> || Closes a movie or picture window || prop.window
palette || palette <name> [, <point>] || Opens a palette (PLTE resource) || prop.window
play || play <sound> [tempo <n>] [<notes>] || Plays a sound (notes make a tune)
>! play "boing"
>! play "harpsichord" tempo 200 "c4q d e f g"
play stop || play stop || Stops the sound
*play data || play <variable> || Plays sound data: the bytes of a WAV, AIFF or Ogg file in a variable (URL "binfile:…", binaryEncode)
*play looping || play <sound> looping || Plays a sound over and over beside the other sounds (music); a new one takes its place
*play stop looping || play stop looping || Stops only the looping sound
*play on soundChannel || play <sound> on soundChannel <name> [looping] [with fade <time> seconds|ticks|milliseconds]  play stop on soundChannel <name> [with fade <time> seconds]  play stop looping on soundChannel <name> || Plays at once on a channel of sounds with a name, over the ones playing there. looping: the channel's tune, in place of the one before; the same tune again just goes on. with fade: the new one comes in as the old one goes out, over that time
>! play "Coin" on soundChannel "Effects"
>! play "Cave" on soundChannel "Music" looping with fade 2 seconds
>! play stop on soundChannel "Music" with fade 1 second
speak || speak <text> [with [voice] <voice>] || Says the text with the computer's speech engine (empty text stops it)
>! speak "Hello"
print card || print card  print all|marked cards  print <n> cards || Prints cards
open printing || open printing [with dialog] ¶ close printing || Prints several cards as one job
reset paint || reset paint || Resets the paint settings || prop.paint
reset printing || reset printing || Resets the print settings
convert || convert <container> [from <format>] to seconds|dateItems|date|time || Converts dates and times (long date… too)
> put 86400 into t
> convert t to dateItems
> put t
= 1904,1,2,0,0,0,7
import paint || import paint from file <file> || Imports a picture file || prop.paint
export paint || export paint to file <file> || Exports the paint picture (PNG, JPEG) || prop.paint
*export card || export card to file <file> || Saves the card as it looks (with shapes) as PNG
*feather || feather|grow|shrink [the] selection [by] <pixels> || Feathers, grows or shrinks the paint selection || prop.paint
request || request <expr> from program <app> || Only this program works (the expression's value into it); another program: it is empty and the result is "No such program"
request appleEvent || request appleEvent class|id|sender|data || There is never a current Apple event: it is empty and the result is "No current Apple event"
reply || reply <expr> || There is no Apple event to reply to: the result is "No current Apple event"
dial || dial <number> || Plays a phone number's tones
debug checkpoint || debug checkpoint || Enters the debugger here || ctrl
help || help || Opens the help
copy template || copy template <name> to stack <stack> || Copies a report template (HyperZebra reports an error in the result)
arrowKey || arrowKey left|right|up|down || Acts as an arrow key || msg
tabKey || tabKey|returnKey|enterKey || Acts as Tab, Return or Enter || msg
*about || about this || Shows HyperZebra's name and version in a dialog
@replace || replace <text> with <text> in <container> || Replaces every occurrence of a text in a container (case matters)
> put "a-b-c" into x
> replace "-" with "+" in x
> put x
= a+b+c
@focus || focus [on] <field>  focus on nothing || Puts the insertion point at the end of the field's text; on nothing takes it away
@dispatch || dispatch [function] <message> [to <object>] [with <value>, …] || Sends a message, or calls a function, along an object's message path (this object's unless to is given); it is handled, passed or unhandled
> dispatch "noSuchMessage"
> put it
= unhandled
@send in || send "<message>" [to <object>] in <n> ticks|seconds|milliseconds  cancel <id>|all  the pendingMessages || Sends the message later, its id into the result; cancel drops it (all: every one); the pendingMessages are those still waiting, a line each: id, when (as the seconds), message, object || ctrl
> send "beep" to this card in 10 seconds
> put the result into tId
> put item 3 of the pendingMessages
= beep
> cancel tId
> put the number of lines of the pendingMessages
= 0
*lookAt || lookAt <node> toward <node>|<x,y,z> || Turns a model, camera or light to face a 3D object or a point (a figure turns its head and eyes) || 3d
*place3D || place3D <model3D> on|against|beside|inside <model3D> [at <x,z>] [side front|back|left|right] || Puts a model on another's top, with its back against a wall, beside another facing it, or on a free spot of a room's floor || 3d
*scatter3D || scatter3D <preset> count <n> on <model3D> [within <x1,z1,x2,z2>] [spacing <metres>] [seed <n>] || Puts copies of a preset on a model (a ground) without overlapping; their ids into it, a line each || 3d
*build3D || build3D <JSON plan> [replacing] || Builds the card's 3D space from a plan (sky, background, main, decor): the ids made into it, what could not be made into the result || 3d
*bake3D || bake3D <model3D> || Turns a model's recipe into a mesh of its own, whose vertices can be changed (the recipe is kept as its bakedFrom) || 3d
*merge3D || merge3D <model3D>, <model3D> [and <model3D>] [into <name>] || Puts models into one new model3D (its long id into it); bake3D then makes them one mesh || 3d
*attach3D || attach3D <node> to <model3D> at <bone>  attach3D <node> to none || A figure holds the node at a bone (rightHand, leftHand, head…; a hand closes on it); to none lets it go where it is || 3d
*importAssets3D || importAssets3D <file or folder> [into card|background] [with license <name>] [with baked maps] || Takes a package's models, pictures, sounds and Godot scenes into the card's 3D space and the stack (a report into it, a line a thing); the licence is for files that name none, baked maps draws Tiled and LDtk maps as card pictures || 3d
*push3D || push3D <node> with <x,y,z> [at <x,y,z>]  push3D <node> turning <x,y,z> || An impulse (N·s) to a model's 3D physics body, at a point of it when given; turning: one that turns it round the world axes || 3d, physics
*push2D || push2D <part> with <x,y> [at <x,y>]  push2D <part> turning <n> || An impulse (kg·px/s) to a part's 2D physics body, at a point when given; turning: one that turns it (clockwise positive) || physics
*grab2D || grab2D <part> [at <x,y>]  release2D || The part's 2D body follows the pointer, held at that point (else its centre), until release2D lets it go || physics
*blast2D || blast2D <x>, <y> [, <radius> [, <strength>]] || Pushes the 2D physics bodies away from a point (radius 150 pixels, strength 300 unless given) || physics
## func
*toLower || toLower(<text>) || The text in lower case
> put toLower("HyperZebra")
= hyperzebra
*toUpper || toUpper(<text>) || The text in upper case
> put toUpper("Zebra")
= ZEBRA
*platform || the platform || MacOS, Win32 or Linux
>! if the platform is "MacOS" then put "a Mac"
*specialFolderPath || specialFolderPath("temporary"|"home"|"documents"|"desktop"|"downloads") || The path of a special folder
>! put specialFolderPath("documents")
*walkPoint3D || walkPoint3D(<x>,<y>,<z> [,<radius>])  walkPath3D(<model name>,<x>,<y>,<z>) || The nearest point a walker can stand on; the points a walk there would turn at, one a line || 3d
*distance3D || distance3D(<a>,<b>) || How far apart two places are in metres: each a 3D object's name or x,y,z || 3d
*audioLevel || audioLevel([<track>]) || How loud the playing timeline's sound is now, 0 to 100 (one track's with its name): worked out from the mix, the same played, in a browser and in an exported movie
*audioBands || audioBands(<count> [,<track>]) || The playing timeline's sound now in count bands from low to high (1 to 32), each 0 to 100, separated by commas
*audioOnset || audioOnset([<track>]) || How sharply a sound starts now in the playing timeline, 0 to 100 (a drum, a new note); 0 when nothing starts
*beat || the beat of this stack|card || Where the playing timeline is in its tempo: bar,beat,part of the beat (1,1,0 at the first beat); empty without a tempo
*nodesNear3D || nodesNear3D(<a>,<radius> [,<name start>]) || The long ids of the models within radius metres of a (a 3D object, left out, or x,y,z), nearest first, one a line; only those whose name starts so when given || 3d
the date || the [long|short|abbrev] date || Today's date
>! put the long date
the time || the [long] time || The current time
>! put the time
the seconds || the seconds|secs || Seconds since 1 January 1904
>! put the seconds
the ticks || the ticks || Ticks (1/60 s) since start-up
>! put the ticks
*the milliseconds || the milliseconds || Milliseconds since start-up (3 decimals); a finer clock than the ticks
>! put the milliseconds into t0
>! wait 10 ticks
>! put the milliseconds - t0
random || random(<n>) || A random number from 1 to n
>! put random(6)
round || round(<n>) || Rounds to an integer
> put round(2.6)
= 3
> put round(-1.4)
= -1
trunc || trunc(<n>) || Drops the fraction
> put trunc(7.9)
= 7
> put trunc(-7.9)
= -7
abs || abs(<n>) || Absolute value
> put abs(-5)
= 5
sqrt || sqrt(<n>) || Square root
> put sqrt(16)
= 4
max || max(<list>) || Largest value (comma-separated)
> put max(3, 9, 4)
= 9
min || min(<list>) || Smallest value
> put min(3, 9, 4)
= 3
sum || sum(<list>) || Sum
> put sum(1, 2, 3)
= 6
average || average(<list>) || Average
> put average(2, 4, 9)
= 5
sin || sin(<n>)  cos(<n>)  tan(<n>)  atan(<n>) || Trigonometry (radians)
> put sin(pi / 2)
= 1
> put atan(1) * 4
= 3.141593
exp || exp(<n>)  exp1(<n>)  exp2(<n>) || Exponentials
> put exp(0)
= 1
> put exp2(10)
= 1024
ln || ln(<n>)  ln1(<n>)  log2(<n>) || Logarithms
> put ln(1)
= 0
> put log2(8)
= 3
annuity || annuity(<rate>, <periods>) || Annuity
> put annuity(0.1, 2)
= 1.735537
compound || compound(<rate>, <periods>) || Compound interest
> put compound(0.1, 2)
= 1.21
length || the length of <expr> || Number of characters || chunk
> put the length of "zebra"
= 5
offset || offset(<find>, <text>) || Position of a text (0 if none) || chunk
> put offset("bra", "zebra")
= 3
> put offset("x", "zebra")
= 0
charToNum || charToNum(<char>) || Character code
> put charToNum("A")
= 65
numToChar || numToChar(<n>) || Character of a code
> put numToChar(66)
= B
value || value(<expr>) || Evaluates text as an expression
> put value("3 + 4")
= 7
param || param(<n>) || The nth parameter (0 = message name) || ctrl
paramCount || the paramCount || Number of parameters || ctrl
params || the params || The whole message with its parameters || ctrl
the result || the result || Result or error of the last command || ctrl
> go to card "Nowhere"
> if the result is not empty then put "not there"
= not there
the target || the target || The object the message was first sent to || obj
the mouse || the mouse || The mouse button (up or down)
mouseClick || the mouseClick || Whether the mouse was clicked
selectedButton || the selectedButton of [card|bg] family <n> || The highlighted button of a radio family
mouseLoc || the mouseLoc || The mouse location (h,v)
mouseH || the mouseH|mouseV || The mouse's horizontal or vertical position
clickLoc || the clickLoc || Where the last click was
clickH || the clickH|clickV || The last click's horizontal or vertical position
clickText || the clickText || The clicked word (locked field) || chunk
clickLine || the clickLine|clickChunk || The clicked line or chunk || chunk
shiftKey || the shiftKey|optionKey|commandKey|cmdKey|controlKey || A modifier key (up or down); commandKey is also cmdKey
*keysDown || the keysDown || Held keys' codes (LiveCode): arrows 65361-65364, space 32, letters 97-122
*keyHeld || keyHeld(<key>)  keyPressed(<key>)  keyReleased(<key>) || In a game step: whether the key is held, or was pressed or released since the step before. A key is a letter, a digit, a name (left, space, return, escape…) or its code
*mouseHeld || mouseHeld()  mousePressed()  mouseReleased()  the frameMouseLoc || In a game step: the mouse button and the pointer, taken once at the start of the step
*actionHeld || actionHeld(<action>)  actionPressed(<action>)  actionReleased(<action>) || Whether an action name (jump, ok, cancel, left…) is held, or was pressed or released in this game step, by any key, controller button or touch control bound to it (the actions of the stack)
*actionAxis || actionAxis(<action>)  actionVector(<action>) || An axis action (move x; look x and look y: the right stick) from -1 to 1, and two of them (move x and move y) as x,y no longer than 1
*touches || the touches  touchLoc(<finger>) || The fingers on the card, a line each: number,h,v (on the desktop the mouse while it is held is finger 1); one finger's place
*savedValue || the savedValue of <name>  set the savedValue of <name> to <value> || A value of the save data's slot in use, kept apart from the stack (new versions of the stack, its place, a new web export keep it); an array is kept too
*saveData || the saveData  the saveSlot  the saveSlots || The slot's values as an array; the slot in use (1 unless set: set the saveSlot to <name>); the slots there are, a line each: name,saved (as the seconds gives a time),version
*actionDevice || the actionDevice || The kind of input used last: keyboard, pad, mouse or touch
*padHeld || padHeld(<button>)  padPressed(<button>)  padReleased(<button>)  padAxis(<axis>) || In a game step: a game controller's button (1-32, or up, down, left, right of its hat) held, pressed or released, and an axis (x, y, z, rx, ry, rz, lt, rt) from -1 to 1
*currentDialogue || the currentDialogue || The name of the dialogue going on, or empty
*dialogueAuto || the dialogueAuto  set the dialogueAuto to <seconds>|empty || A dialogue goes on by itself so many seconds after a line is all out and its voice has ended; it waits at choices. Empty: the player goes on
> set the dialogueAuto to 2
*dialogueSkip || the dialogueSkip  set the dialogueSkip to true|false || While true, a dialogue goes quickly over the lines read before (in any save slot). It turns false at a line not read yet, at choices, and when the player presses ok
> set the dialogueSkip to false
*dialogueLog || the dialogueLog  set the rubyText of <field> to the dialogueLog || The lines the dialogues have shown, the last 200, a line each: name: words, in ruby notation; set it to empty to start anew
> put the number of lines in the dialogueLog
= 0
*tweens || the tweens  the number of lines in the tweens || The tweens going on, a line each: name,property,object
*frameCount || the frameCount|gameTime|gamePaused || The game steps on this card so far, their time in seconds, and whether pause game stopped them
*spritesAt || spritesAt(<h>, <v> [, <group>])  spritesIn(<left>, <top>, <right>, <bottom> [, <group>])  spritesOf(<group>)  nearestSprite(<h>, <v>, <group> [, <most>]) || The sprites at a point, in a rectangle, of a group, or the nearest of a group: their long ids, the front one first, one a line. spritesAt takes a point of the card (as the clickLoc) and finds sprites that are not pickable too; spritesIn and nearestSprite take points of the stage (stageLoc)
*number of sprites || the number of [card|bkgnd] sprites || The sprites of the card and its background together, or of one of them; sprite <n> counts the card's first, then the background's || func
*hitShape || the hitShape of <sprite> || box, or circle: the biggest circle in its hit box is what touches (spriteHit, spriteHits, spritesTouch)
*region || the region|tint of <sprite> || The part of its picture drawn (left,top,right,bottom in the picture's pixels; empty: all of it), as one frame of a sprite sheet, and a colour the picture is multiplied by (r,g,b or a name; empty: none)
*keyColor || the keyColor|keyTolerance|keyFeather of <sprite> || Colours taken out of its picture (r,g,b or a name, one a line, up to 8), as a sheet's plain or checked background; a pixel as near as keyTolerance (0-255) to one goes, and comes back over keyFeather (0-255) more
*tileCollide || the tileCollide|tileContacts of <sprite> || solid: the game loop stops the sprite at solid tiles and lands it on platform tiles from above; tileContacts is the sides it touched (left, right, top, bottom)
*walkWays || the walkSpeed|walkWays|walking|walkDirection|obstacle of <sprite> || For walk2D: pixels a second (100); free (any angle), 8 or 4 (from the middle of a cell to the next, with walkStep2D at each); whether it walks now (false stops it); the way it faces: up, down, left or right, kept when it stands; whether others walk round it (a door, a rock)
*walkable of shape || the walkable of <shape>  the obstacle of <button>|<field>|<shape> || For walk2D: sprites stay inside the walkable shapes of the card and its background (a floor drawn over a picture; hidden ones count too); they go round the parts with obstacle while those are shown
*walkAnimation of sprite || the walkAnimation|idleAnimation of <sprite> || For walk2D: the animations a sprite shows while it walks and when it stands; a * in the name is the way it faces, as hero-walk-* for hero-walk-left (a way there is no animation for shows the side it went to last). With no idleAnimation it stands on the first frame. They are set when it sets off, turns and stops
*spriteHits || spriteHits(<sprite> [, <group>])  spritesTouch(<sprite>, <sprite>)  the clickSprite || The sprites whose hit box meets the sprite's now, or whether two meet (name a sprite by its long id); the sprite the last click went to
*tileAt || tileAt(<h>, <v> [, <layer>])  tileTypeAt(<h>, <v>)  solidAt(<h>, <v>) || The tile number at a stage point (0: none), the type of the front tile there that has one, and whether a solid tile is there
*cellAt || cellAt(<h>, <v> [, <layer>])  cellRect(<column>, <row> [, <layer>]) || The cell of a tile layer at a stage point (column,row from 0), and a cell's stage rectangle
*tileMapFromText || tileMapFromText(<text>, <key>) || A text map as a tile layer's cells: a character a cell, the key (#=1,-=2) says which tile each one is (others 0)
*walkPath2D || walkPath2D(<sprite>, <x>, <y>)  walkPoint2D(<x>, <y> [, <width>, <height>]) || Where walk2D would turn on the way to a point, a line each from where the sprite is (empty: it cannot get there; name the sprite by its long id), and the point nearest to one where a box so big can stand
*cellPath || cellPath(<map>, <column>, <row>, <to column>, <to row> [, <walls> [, 4|8]])  cellReach(<map>, <column>, <row>, <steps> [, <walls> [, 4|8]]) || A way with the fewest steps on a map of characters (a line a row, a character a cell, numbered from 0): its cells, a line each, the first included (empty: there is none); and the cells within so many steps, column,row,steps each. The walls are the characters given (#); steps go 4 ways or 8, not round a wall's corner
> put cellPath("..#" & return & "...", 0, 0, 2, 1)
= 0,0
= 0,1
= 1,1
= 2,1
*stageLoc || stageLoc(<h>, <v>)  cardLoc(<x>, <y> [, <parallax>]) || Where a point of the card is on the stage (the scroll and zoom undone), and where a stage point shows on the card (for a layer with a parallax, give it)
foundText || the foundText|foundLine|foundChunk|foundField || What find found and where || chunk
selectedText || the selectedText [of <field>] || The selected text || prop.field, chunk
selectedLine || the selectedLine|selectedChunk|selectedField [of <field>] || The selected line, chunk or field || prop.field, chunk
selection || the selection || The selected text (a container) || chunk
selectedLoc || the selectedLoc || Location of the selection
the number || the number of <things> || How many (chunks, objects) || chunk, obj
> put the number of items in "a,b,c"
= 3
> put the number of cards
= 1
the tool || the tool || The current tool
the sound || the sound || The sound playing (done when none)
the speech || the speech || "speaking" while speak is still talking, otherwise "done"
the voices || the voices || The speech engine's voices, one per line (empty when there is none)
screenRect || the screenRect || The screen rectangle
the stacks || the stacks || Paths of the open stacks
the destination || the destination || Path of the stack being gone to (during closeStack…); otherwise this stack
the windows || the windows || The windows
the menus || the menus || The menus || prop.menu
programs || the programs || The running programs
the clipboard || the clipboard || The text on the clipboard (empty when it holds no text)
>! put the clipboard into field "Paste"
FontExists || FontExists(<font> [, <size>]) || Whether a font is installed (the Home stack's XFCN)
>! if FontExists("Osaka") then set the textFont of field 1 to "Osaka"
systemVersion || the systemVersion || The system version
diskSpace || the diskSpace [of disk <name>] || Free disk space
heapSpace || the heapSpace|stackSpace || Free memory (for compatibility)
*systemName || the systemName || The operating system's name
*interpreter || the [name of the] interpreter  the version of the interpreter  the xionName|xionVersion || What runs the script: "HyperZebra", and its version. Other xTalks answer their own name (LibreXTalk: "libreXTalk"), so a script shared with them can tell where it runs
> put the interpreter
= HyperZebra
> put the name of the interpreter
= HyperZebra
> put the version of the interpreter is the version
= true
*displayLanguage || the displayLanguage || HyperZebra's display language as a tag (ja, en, pt-BR…): the language localizedText and the stack's Languages/<tag>.po use
*javaVersion || the javaVersion|javaVMVersion || The Java version
*matchText || matchText(<text>, <pattern> [, <var>, …]) || Whether a Java regular expression matches ((?i) ignores case); each group's text into a variable || chunk
> if matchText("2026-12-11", "(\\d+)-(\\d+)", y, m) then put y & "/" & m
= 2026/12
*matchChunk || matchChunk(<text>, <pattern> [, <start>, <end>, …]) || Whether a Java regular expression matches; the first and last character of each group (of the whole match without groups) into variables, counting from 1 || chunk
> get matchChunk("abc123", "([0-9]+)", s, e)
> put s & "," & e
= 4,6
*replaceText || replaceText(<text>, <pattern>, <replacement>) || Replaces every match of a Java regular expression; in the replacement \\1 or $1 is a group, ${name} a named group, \\\\ a backslash || chunk
> put replaceText("a-b-c", "-", "+")
= a+b+c
*localizedText || localizedText(<text> [, <value1>, …]) || The text in HyperZebra's language from the stack's Languages/<tag>.po (itself when there is no translation); {1}, {2}… are replaced by the values || chunk
> put localizedText("Hello")
= Hello
*JSONValue || JSONValue(<json>, <key>|<path>) || Reads a JSON value: a key, or a path "a.b.2" (arrays count from 1; a real key with dots comes first); missing or null gives empty || coll
> put "{" & quote & "a" & quote & ":[10,20]}" into j
> put JSONValue(j, "a.2")
= 20
@JSONToArray || JSONToArray(<json>) || Turns JSON text into a value: objects become dictionaries, arrays arrays, numbers their digits as written, null empty; empty text gives empty, a mistake in the JSON is an error try catches || coll
> put JSONToArray("[10,20,30]") into a
> put a[3]
= 30
@ArrayToJSON || ArrayToJSON(<value> [, "object"|"array" [, true]]) || Writes a value as JSON. A dictionary whose keys are 1 to n becomes a JSON array; numbers, true and false are written without quotes. "object" or "array" sets the outer kind; true puts each member on a line of its own || coll
> put ArrayToJSON({name: "Taro", scores: [90, 85]})
= {"name":"Taro","scores":[90,85]}
*JSON of || the [minified|prettified] JSON of <var> || ArrayToJSON of a variable: on one line, or prettified with two spaces a level. A key named json is read as <var>["json"] || coll
> put [1, 2] into a
> put the JSON of a
= [1,2]
@asin || asin(<n>)  acos(<n>) || Arc sine and arc cosine (radians)
> put asin(1) * 2
= 3.141593
> put acos(1)
= 0
@lineOffset || lineOffset(<find>, <text> [, <skip>])  itemOffset(…)  wordOffset(…) || The number of the line, item or word where a text first appears, ignoring case (0 if none); skip passes over that many first and counts from the one after them || chunk
> put lineOffset("pear", "apple" & return & "pear")
= 2
> put itemOffset("c", "a,b,c")
= 3
> put wordOffset("two", "one two three")
= 2
> put lineOffset("b", "a" & return & "b" & return & "b", 2)
= 1
@numToCodepoint || numToCodepoint(<n>)  codepointToNum(<char>) || The character of a Unicode code point, and the code point of a text's first character
> put numToCodepoint(65) & codepointToNum("a")
= A97
@baseConvert || baseConvert(<number>, <from base>, <to base>) || A whole number written in another base (2 to 36; letters in capitals)
> put baseConvert(255, 10, 16)
= FF
> put baseConvert("ff", 16, 2)
= 11111111
@format || format(<format>, <value>, …) || Text made from a printf format: %d %x %o %f %e %g %s %c (with flags, width and precision) take the values in turn; %% is %
> put format("%05.1f|%x|%s", 3.14159, 255, "hi")
= 003.1|ff|hi
@urlEncode || urlEncode(<text>)  urlDecode(<text>) || Text made safe for a URL (UTF-8; a space is +), and back
> put urlEncode("a b&c=d")
= a+b%26c%3Dd
> put urlDecode("a+b%26c%3Dd")
= a b&c=d
@monthNames || the monthNames|abbrevMonthNames|weekdayNames|abbrevWeekdayNames || The months' or the weekdays' names in English (the week from Sunday), a line each; abbrev: the short ones (Jan, Sun)
> put line 1 of the abbrevMonthNames && line 12 of the monthNames
= Jan December
> put line 1 of the weekdayNames
= Sunday
@fontNames || the fontNames || The font families on the computer, a line each
@screenRects || the screenRects|workingScreenRects  the workingScreenRect  the screenLoc || Each screen's rectangle, a line each (working: without the menu bar and the Dock); the main screen's working rectangle; the centre of the screenRect
@defaultFolder || the files|folders|detailedFiles  the defaultFolder  set the defaultFolder to <folder> || The names of the files or the folders in the defaultFolder, a line each (hidden ones left out; detailedFiles gives the names too); the defaultFolder is the stack's own folder until set || prop.global
@openStacks || the openStacks  the defaultStack || The name of the stack on show (HyperZebra shows one at a time); the stack scripts talk to (setting another is an error) || prop.global
*clickNode3D || the clickNode3D|clickPoint3D|clickNormal3D || What the last click on 3D hit: the node's long id, the world point (x,y,z) and the face's normal there; empty when it hit nothing || 3d
*cameraVector3D || cameraVector3D(<x>,<y> [,<speed>] [,<scene>]) || A way on the card (x right, y down, as actionVector gives it) as a way along the ground as the camera sees it (x,0,z), times the speed (1) || 3d
>! set the walk of model3D "Hero" to cameraVector3D(actionVector("move"), 4)
*screenLoc3D || screenLoc3D(<x>,<y>,<z> [,<scene>])  ray3D(<h>,<v> [,<scene>]) || Where a world point shows on the card (h,v; empty behind the camera), and the ray through a card point (ox,oy,oz,dx,dy,dz); scene: a scene3D's name or number, else the card's 3D space || 3d
*rayCast3D || rayCast3D(<ox>,<oy>,<oz>,<dx>,<dy>,<dz> [,<scene>]) || What a ray hits first: x,y,z,distance,long id of the node (empty: nothing); only pickable nodes count || 3d
*rayCastBody3D || rayCastBody3D(<ox>,<oy>,<oz>,<dx>,<dy>,<dz> [,<scene> [,<groups>]])  sphereCastBody3D(<radius>,<ox>,<oy>,<oz>,<dx>,<dy>,<dz> [,<scene> [,<groups>]]) || The first 3D physics body a line, or a ball moving along it, touches (dx,dy,dz is how far too): x,y,z,distance,nx,ny,nz,long id (empty: none); groups: only bodies in those collision groups || 3d, physics
*bodiesNear3D || bodiesNear3D(<x>,<y>,<z>,<radius> [,<scene> [,<groups>]])  bodiesIn3D(<x1>,<y1>,<z1>,<x2>,<y2>,<z2> [,<scene> [,<groups>]]) || The long ids of the 3D physics bodies a ball, or a box between two corners, touches, a line each || 3d, physics
*rayCastBody2D || rayCastBody2D(<x1>,<y1>,<x2>,<y2>) || The first 2D physics body a line meets: x,y,distance,nx,ny,long id of its part (empty: none; the card's walls do not count) || physics
*bodiesNear2D || bodiesNear2D(<x>,<y>,<radius> [,<groups>])  bodiesIn2D(<left>,<top>,<right>,<bottom> [,<groups>])  bodies2D() || The long ids of the parts whose 2D physics bodies overlap a circle or a rectangle (only those collision groups when given), or all of the card's, a line each || physics
*presets3D || presets3D([<layer or category>]) || The ids of the 3D shape presets, a line each; only a layer's or a category's when given (material, texture or sky: those presets) || 3d
*height3D || height3D(<x>,<z> [,<model>])  bounds3D(<node>)  rooms3D(<model>) || The ground's height under a world point (empty: no ground there); a node's world box with what is in it (x1,y1,z1,x2,y2,z2); a dungeon model's rooms, the middle of each floor (x,y,z), a line each || 3d
*shaders3D || the shaders3D || The 3D shaders: the built-in ones, then the stack's own, a line each || 3d
> put line 1 of the shaders3D
= standard
*textureFromImageData3D || textureFromImageData3D(<data>, <width>, <height>) || PNG data made from imageData bytes (four a pixel: unused, red, green, blue), for a 3D texture || 3d
> put imageSize(textureFromImageData3D(numToByte(0) & numToByte(255) & numToByte(0) & numToByte(0), 1, 1))
= 1,1
## ctrl
on || on <message> [<param>, …] ¶ ¶ end <message> || Message handler
function || function <name> [<param>, …] ¶ return <value> ¶ end <name> || Function handler (called as name(…))
*dialogue || dialogue "<name>" [<param>, …] ¶ <speaker>: <words> ¶ end dialogue || A dialogue, written beside the handlers. Its lines: name: words, name (face): words, : words without a speaker, & more of the line, choose with choices - words and end choose, ! a statement, => another dialogue. {…} in the words is worked out; [if …] at the end shows a line or a choice only then, [enabled if …] greys a choice, [once] shows a line once, or a choice until it was taken (the save data keeps it), [cancel] makes a choice the one the cancel key takes, [voice "name"] plays a sound with the line
>! dialogue "Gate" who
>!   Guard (Worried): Halt. Who are you, {who}?
>!   choose
>!     - Show the key [if gKeys > 0]
>!       ! subtract 1 from gKeys
>!       Guard: You may pass.
>!       Guard: Go on. [voice "guard-2"]
>!     - Who are you? [once]
>!       Guard: The guard.
>!   end choose
>! end dialogue
if || if <condition> then <statement> [else <statement>] || One-line if
> if 3 > 2 then put "yes" else put "no"
= yes
if block || if <condition> then ¶ ¶ else ¶ ¶ end if || Multi-line if / else
> put 15 into n
> if n > 10 then
>   put "big"
> else
>   put "small"
> end if
= big
else if || else if <condition> then || Another condition
> put 0 into n
> if n > 0 then
>   put "positive"
> else if n < 0 then
>   put "negative"
> else
>   put "zero"
> end if
= zero
repeat || repeat [forever] ¶ ¶ end repeat || Loops forever (leave with exit repeat)
> put 0 into n
> repeat
>   add 1 to n
>   if n = 3 then exit repeat
> end repeat
> put n
= 3
repeat times || repeat [for] <n> [times] ¶ ¶ end repeat || Repeats n times
> repeat 3 times
>   put "x" after s
> end repeat
> put s
= xxx
repeat with || repeat with <var> = <start> to <end> ¶ ¶ end repeat || Counts up with a variable
> repeat with i = 1 to 3
>   put i after s
> end repeat
> put s
= 123
repeat down || repeat with <var> = <start> down to <end> ¶ ¶ end repeat || Counts down with a variable
> repeat with i = 3 down to 1
>   put i after s
> end repeat
> put s
= 321
repeat while || repeat while <condition> ¶ ¶ end repeat || Repeats while a condition is true
> put 1 into n
> repeat while n < 100
>   multiply n by 2
> end repeat
> put n
= 128
repeat until || repeat until <condition> ¶ ¶ end repeat || Repeats until a condition is true
> put 1 into n
> repeat until n > 50
>   add n to n
> end repeat
> put n
= 64
*repeat for each chunk || repeat for each line|word|item|char <var> in <text> ¶ ¶ end repeat || For each line, word, item (itemDelimiter) or character of a text, in a variable of its own; a trailing delimiter adds no empty chunk
> repeat for each word w in "red green blue"
>   put char 1 of w after s
> end repeat
> put s
= rgb
*repeat for each || repeat for each item|key in <collection> ¶ ¶ end repeat || For each array value (it) or dictionary key (key) || coll
> put [10, 20, 30] into a
> put 0 into total
> repeat for each item in a
>   add it to total
> end repeat
> put total
= 60
*switch || switch [<expression>] ¶ case <value> ¶ ¶ break ¶ default ¶ ¶ end switch || Compares the expression (read once, as text; none: with true) with each case and runs from the first match on until break
> put "b" into k
> switch k
> case "a"
>   put "first"
>   break
> case "b"
>   put "second"
>   break
> default
>   put "other"
> end switch
= second
*break || break || Leaves the switch
@try || try ¶ ¶ catch <var> ¶ ¶ end try || Runs the lines; an error in them, or in a handler they call, runs the lines after catch with its text in the variable instead of showing it. Lines after finally (before end try) run in either case
> try
>   get fld "Nowhere"
>   put "not reached"
> catch e
>   put "no such field"
> finally
>   put "done"
> end try
= no such field
= done
@throw || throw <text> || Makes a script error of your own with this text: the catch of the nearest try, here or in a handler that called this one, gets it; without a try it is shown as any script error
> try
>   throw "Choose a file first."
> catch e
>   put e
> end try
= Choose a file first.
*command || command <name> [<param>, …] ¶ ¶ end <name> || Command handler (the same as on)
*private || private command|function <name> [<param>, …] ¶ ¶ end <name> || A handler for this script (HyperZebra does not restrict who can call it)
*local || local <var> [= <value>] [, <var>] || In a handler: variables of its own. Before the first handler: variables shared by this script's handlers
*constant || constant <name> = <value> [, <name> = <value>] || A name with a fixed value, in the handler or the whole script
> constant kMax = 10
> put kMax * 2
= 20
*create closure || create closure [<param>, …] [capturing <var>, …] into <var> ¶ return <value> ¶ end closure || Makes a closure: lines to run later, with the values the captured variables have now; its lines use only its parameters, the captured names and its own locals
> create closure n into double
>   return n * 2
> end closure
> invoke closure double with 21 into x
> put x
= 42
*invoke closure || invoke closure <var> [with <value>, …] [into <var>] || Runs the closure in the variable with these arguments: its return value into the variable (or it); each call starts from the captured values
next repeat || next repeat || Goes to the next iteration
> repeat with i = 1 to 5
>   if i mod 2 = 0 then next repeat
>   put i after s
> end repeat
> put s
= 135
exit repeat || exit repeat || Leaves the loop
> repeat with i = 1 to 10
>   if i > 3 then exit repeat
>   put i after s
> end repeat
> put s
= 123
exit || exit <handler> || Leaves the handler
exit to HyperCard || exit to HyperCard || Stops all running handlers
pass || pass <message> || Passes the message on
return || return <value> || Returns a value (a command's goes to the result)
global || global <var> [, <var>] || Declares global variables
> global gCount
> put 5 into gCount
> put gCount
= 5
it || it || Variable that get, ask, answer, read… fill
> get "zebra"
> put it
= zebra
comment || -- <comment> || Comment to the end of the line
> put 1 + 1 -- two
= 2
continuation || ¬ || Continues on the next line (Option-Return)
> put "Hyper" & ¬
>   "Zebra"
= HyperZebra
## chunk
char || char <n> of <expr> || The nth character
> put char 2 of "zebra"
= e
word || word <n> of <expr> || The nth word (space-separated)
> put word 2 of "the quick fox"
= quick
item || item <n> of <expr> || The nth item (itemDelimiter, comma by default)
> put item 3 of "a,b,c,d"
= c
line || line <n> of <expr> || The nth line
> put line 2 of ("one" & return & "two")
= two
range || char|word|item|line <n> to <m> of <expr> || A range
> put char 2 to 4 of "zebra"
= ebr
ordinal || first|second|third|last|middle|any char|word|item|line of <expr> || By ordinal (up to tenth)
> put the last word of "the quick fox"
= fox
> put the second item of "a,b,c"
= b
nested || char <n> of word <n> of line <n> of <expr> || Nested chunks
> put char 1 of word 2 of "big zebra"
= z
number of chunks || the number of chars|words|items|lines in <expr> || How many chunks
> put the number of words in "the quick fox"
= 3
put chunk || put <expr> into|before|after <chunk> of <container> || Replaces or extends a chunk
> put "a,b,c" into x
> put "B" into item 2 of x
> put x
= a,B,c
chunk of field || line <n> of [card|bg] field <n> || A chunk of a field
itemDelimiter || the itemDelimiter|itemDel  set the itemDelimiter|itemDel to <char> || The item delimiter || prop.global
> set the itemDel to "/"
> put item 2 of "a/b/c" && the itemDelimiter
= b /
> set the itemDelimiter to comma
@cell || cell <column>,<row> of <table>  cell <n> of <row> || A cell of a table: rows are lines, and the columnDelimiter (a tab unless set) separates a row's cells; put into or after a cell past the end adds the rows and cells before it
> put "Ann" & tab & "34" & return & "Bob" & tab & "27" into t
> put cell 2,2 of t && cell 1 of line 1 of t
= 27 Ann
@column || column|col <n> [to <m>] of <table> || The nth cell of every row, a line for each row; put into, before or after a column puts the value's line k in row k (a longer value adds rows), delete column takes the cells out
> put "a" & tab & "b" & return & "c" & tab & "d" into t
> put "X" & return & "Y" into column 2 of t
> put column 2 of t
= X
= Y
@row || row <n> [to <m>] of <table> || A row of a table: the same as a line
> put row 2 of ("a" & tab & "b" & return & "c" & tab & "d") into r
> put cell 2 of r
= d
@number of columns || the number of columns|cols|rows|cells of <table> || How many columns (the cells of its widest row), rows (lines) or cells (of one row)
> put the number of columns of ("a" & tab & "b" & tab & "c" & return & "d")
= 3
@columnDelimiter || the columnDelimiter|columnDel  set the columnDelimiter|columnDel to <text> || What separates the cells of a row: a tab, until it is set (several characters too; empty sets the tab back); a tab again when all handlers have ended || prop.global
> set the columnDel to "|"
> put cell 2 of "a|b|c"
= b
> set the columnDelimiter to tab
@rowDelimiter || the rowDelimiter|rowDel  set the rowDelimiter|rowDel to <text> || What split and combine by row and by column take as the end of a row: a return, until it is set; row and column chunks always use lines || prop.global
> set the rowDelimiter to ";"
> put "1;2;3" into x
> split x by row
> put x[3]
= 3
> set the rowDelimiter to return
@split || split <var> by|with <delimiter> [and <delimiter>]  split <var> by row|column || Turns the text in a variable into an array numbered from 1: a piece between delimiters each (with a second delimiter each piece is split again); by row the rows, by column the columns (a line for each row) || cmd, coll
> put "a,b,c" into x
> split x by comma
> put x[2]
= b
@combine || combine <var> using|by|with <delimiter> [and <delimiter>]  combine <var> by row|column || Joins the elements of an array back into text, in key order; by row or by column puts a table back together from its rows or columns (numbered keys only) || cmd, coll
> put "1" & tab & "2" & return & "3" & tab & "4" into t
> split t by column
> put "a" & return & "b" into t[2]
> combine t by column
> put cell 2,2 of t
= b
@filter || filter <var> with|without <pattern> [into <var>] || Keeps the lines that match the pattern (with) or those that do not (without): * stands for any text, ? for one character, case is ignored || cmd
> put "apple" & return & "banana" & return & "avocado" into x
> filter x with "a*o"
> put x
= avocado
## op
+ || <a> + <b>  <a> - <b>  <a> * <b>  <a> / <b> || Arithmetic
> put 2 + 3 * 4
= 14
div || <a> div <b>  <a> mod <b> || Integer quotient and remainder
> put 17 div 5 && 17 mod 5
= 3 2
^ || <a> ^ <b> || Power
> put 2 ^ 10
= 1024
& || <a> & <b>  <a> && <b> || Joins text (&& adds a space)
> put "Hyper" & "Zebra" && "Talk"
= HyperZebra Talk
= || <a> = <b>  <a> is <b>  <a> <> <b>  <a> is not <b> || Equal, not equal (≠ too)
> put "ABC" = "abc"
= true
> put 2 <> 3
= true
< || <a> < <b>  <a> > <b>  <a> <= <b>  <a> >= <b> || Comparison (≤ ≥ too)
> put 10 > 9
= true
> put 3 <= 2
= false
and || <a> and <b>  <a> or <b>  not <a> || Logic
> put true and not false
= true
contains || <text> contains <part> || Whether a text contains another
> put "zebra" contains "bra"
= true
is in || <part> is [not] in <text> || Whether a text is in another
> put "bra" is in "zebra"
= true
is within || <point> is [not] within <rect> || Whether a point is inside a rectangle
> put "5,5" is within "0,0,10,10"
= true
is a || <value> is [not] a|an number|integer|point|rect|date|logical || Checks a value's type
> put 3.5 is a number
= true
> put "x" is an integer
= false
there is a || there is [not] a|an <object>  exists(<object>) || Whether an object or file exists || obj
> put there is a button "OK"
= true
> put exists(the long name of button "OK")
= true
> put there is a button "Cancel"
= false
( || (<expr>) || Groups an expression
> put (2 + 3) * 4
= 20
## const
empty || empty || The empty string
> put empty into x
> put the length of x
= 0
true || true|false || True and false
> put not true
= false
return || return|cr|lineFeed|formFeed || Return (CR), linefeed, form feed
> put "a" & return & "b"
= a
= b
tab || tab|space|quote|comma|colon|semicolon|slash|backslash || Tab, space, quote, comma, colon, semicolon, slash, backslash
> put quote & "hi" & quote & comma
= "hi",
pi || pi || Pi
> put pi
= 3.14159265358979323846
> put pi * 2
= 6.283185
zero || zero|one|two|three|four|five|six|seven|eight|nine|ten || Number names
> put three + four
= 7
up || up|down || Mouse and key states
effects || dissolve|cut|plain|checkerboard  venetian blinds  barn door open|close  iris open|close  zoom open|close|in|out || Visual effect names
effects dir || wipe|scroll left|right|up|down  shrink to top|bottom|center  stretch from top|bottom|center || Visual effects with a direction
*effects more || fade  mosaic  blur  block dissolve  radial wipe  circle open|close  cross zoom  page turn [left|right] || HyperZebra's extra visual effects (fade, mosaic, blur, page turn …)
## obj
button || [card] button <n> || A card button (btn) by number, "name" or id <n>
> put the number of buttons
= 1
bg button || background button <n> || A background button (bg btn)
field || field <n> || A background field (fld; bg may be omitted)
> put "Hi" into field "Notes"
> put field "Notes"
= Hi
card field || card field <n> || A card field (cd fld)
*shape || [card|background] shape <n> || A shape (number, name or id) || prop.shape
*panel || [card|background] panel <n> || A panel (number, "name" or id <n>) || prop.panel
*sprite || [card|bkgnd] sprite <n>  the velocity|depth|icon|animation|frame|group|hitBox|flipH|opacity of <sprite> || A sprite (number, "name" or id <n>): a light picture of the card or background, not a part. velocity moves it at every game step (pixels a second), depth puts it in front
*animationRate || the animationRate|looping|flipV|fill|hitTest|smooth|offscreen|offscreenMargin|spawned|template of <sprite> || More of a sprite: frames a second of its animation (empty: its own) and whether it loops, flipped upside down, its colour with no picture, hits by box or pixels, smooth scaling, kept or deleted off the card (and how far, 64), made by spawn, its template
*tileLayer2D || [card|bkgnd] tileLayer2D <n>  the tile of cell <column,row> of <layer>  the tile of cells <column,row> to <column,row> of <layer>  the cells of <layer>  the locked|cellSize|tileCount of <layer> || A tile layer: a grid of a tileset's tiles drawn among the sprites by depth. Cells count from 0; cells is the whole grid as CSV; a locked layer is not painted by the IDE's Tile tool
*pictureLayer2D || [card|bkgnd] pictureLayer2D <n>  the picture|repeat|origin|depth|opacity|scrollSpeed|size of <layer> || A picture layer: a stack picture drawn among the sprites by depth, repeated none, x, y or xy from its origin; scrollSpeed flows it by itself (pixels a second)
*emitter2D || [card|bkgnd] emitter2D <n>  the emitRate|duration|cycle|warmUp|lifetime|speed|direction|spread|gravity|drag|size|color|opacity|spin|angle|particle|tint|blend|emitShape|attachTo|offset|space|maxParticles|seed|emitting|preset|particleCount|properties of <emitter> || A particle emitter (number, "name" or id <n>) from a preset: fire, smoke, explosion, sparkle, rain, snow, dust, confetti, trail, bubbles, magic or hit. Two numbers are min,max or start,end; size, opacity and color take up to 8 values (colours r,g,b) spread evenly over a particle's life; angle is the turn they come out at; tint colours a picture particle; cycle starts its duration again every so many seconds (bursts); warmUp is the seconds it has already run when the card opens; blend is normal or add; particleCount is how many are out; properties are lines of name: value
*parallax || the parallax of <tile layer>|<picture layer> || How much a layer moves with the scroll: 0 stands still (a sky), 0.5 far, 1 with the sprites, 1.5 near; one number or x,y
*tileset2D || tileset2D <n>  the solid|platform|type|frames|rate of tile <n> of <tileset>  the terrains of <tileset>  the picture|tileSize|spacing|margin|tileCount|columns of <tileset> || A tileset of the stack: tiles numbered from 1, each with solid, platform, type (told by spriteHitTile), frames and rate (an animated tile) and the author's own properties; terrains lists its autotile terrains, a line each: name|16 or 47|tiles
*walkCost || the walkCost of tile <n> of <tileset> || How dear the tile is for walk2D: 1 as usual, 3 as three times as far, 0 not to be walked on (water, a hole; it is no wall, shots fly over it)
part || part <n> || Buttons and fields numbered together
card || card <n> || A card (cd) by number, name or id
this card || this|next|prev|first|last|any card || Cards by position
> put the number of this card
= 1
marked card || marked card <n> || A marked card
background || background <n> || A background (bg, bkgnd)
stack || stack "<name>" || A stack (this stack)
of || button <n> of card <n> [of stack "<name>"] || Parts of other cards or stacks
me || me || The object that owns this script
message box || the message box || The message box (msg)
window || window "<name>"  card window || A window || prop.window
menu || menu "<name>"  menuItem <n> of menu "<name>" || A menu or menu item || prop.menu
movie || movie <n>|"<name>" || A movie window || prop.window
number of objects || the number of [card|bg] buttons|fields|shapes|cards|backgrounds || How many objects
""";
	private static final String DATA2="""
## msg
*animationMarker || on animationMarker <animation>, <marker>, <milliseconds> ¶ ¶ end animationMarker || Sent to the card when a playing timeline crosses a marker. The time is relative to the cycle.
*animationBeat || on animationBeat <animation>, <bar>, <beat> ¶ ¶ end animationBeat || Sent on each beat of a playing timeline with a tempo (to the stack for a stack timeline, else the card), only when a handler is there
mouseUp || on mouseUp || When the mouse button is released
mouseDown || on mouseDown || When the mouse button is pressed
mouseStillDown || on mouseStillDown || While the button is held
mouseDoubleClick || on mouseDoubleClick || Double-click
mouseEnter || on mouseEnter|mouseWithin|mouseLeave || Pointer enters, stays or leaves
openCard || on openCard|closeCard || A card opens or closes
openBackground || on openBackground|closeBackground || A background opens or closes
openStack || on openStack|closeStack || A stack opens or closes
*taskCompleted || on taskCompleted taskID, taskName, taskValue ¶ ¶ end taskCompleted || A task ended: taskValue is what it got (fetchURL: the response body as text)
*dialogueLine || on dialogueLine speaker, face, words ¶ ¶ end dialogueLine || A dialogue is about to show a line: who speaks, the face written in ( ) after the name, and the words. Sent to the object whose script has the dialogue
*dialogueChoice || on dialogueChoice n, words ¶ ¶ end dialogueChoice || The player took a choice of a dialogue: its number among those shown and its words
*dialogueDone || on dialogueDone dialogueName ¶ ¶ end dialogueDone || A dialogue came to its end (also by exit dialogue)
*revealDone || on revealDone ¶ ¶ end revealDone || Sent to a field when reveal has shown all its characters (also when its shownChars is set to -1 while it reveals)
*tweenDone || on tweenDone tweenName, whichProperty ¶ ¶ end tweenDone || A tween reached its end: sent to the object it changed (a value of its own: to the object whose script started it), once all the values of that moment are set. The name is empty without as
*tweenStep || on tweenStep tweenName, tweenValue ¶ ¶ end tweenStep || The value of tween <name> from … to … now, at each step and at its end: sent to the object whose script started it
*walkEnd2D || on walkEnd2D reached ¶ ¶ end walkEnd2D || A walk2D ended (reached is false when it could only get near, or the sprite it followed is gone); sent to the sprite that walked
*walkStep2D || on walkStep2D column, row ¶ ¶ end walkStep2D || A sprite whose walkWays is 8 or 4 came to the middle of the next cell; sent to it
*taskFailed || on taskFailed taskID, taskName, errorCode, errorText, errorBody ¶ ¶ end taskFailed || A task failed: errorCode is httpError, networkError, timeout, permissionDenied, responseTooLarge or decodeError
*taskCancelled || on taskCancelled taskID, taskName ¶ ¶ end taskCancelled || A task was stopped with cancel task
*rtcJoined || on rtcJoined room|rtcLeft reason|rtcFailed code, text ¶ ¶ end rtcJoined || This stack is in the room; it left it (reason: left or closed); or it did not get in, or lost it: code is noServer, noRoom, roomFull, noConnection, connectionLost, permissionDenied, microphoneRefused, noMicrophone, badCode… || rtc
*rtcPeerJoined || on rtcPeerJoined id, name|rtcPeerLeft id, name ¶ ¶ end rtcPeerJoined || Someone came into the room (their values are there already), or left it || rtc
*rtcMessage || on rtcMessage id, name, data ¶ ¶ end rtcMessage || What someone sent with rtcSend or rtcSendFast: from whom, its name, its data || rtc
*rtcChanged || on rtcChanged id, key, value ¶ ¶ end rtcChanged || Someone changed one of their values (rtcSet); the key "microphone" is on, mute or off || rtc
*rtcInvitation || on rtcInvitation code|rtcReply code ¶ ¶ end rtcInvitation || The code to give to the other person: rtcInvite's, and the one rtcAccept made to send back || rtc
suspendStack || on suspendStack|resumeStack || Leaving a stack that stays open in its window, and coming back to it
startUp || on startUp || At start-up
idle || on idle || Repeatedly while idle
*stepFrame || on stepFrame dt ¶ ¶ end stepFrame || A game step: at the stepRate (60 a second) on a card with 3D or a stepRate of its own; dt is its time in seconds. The screen is locked during it
*gamePaused || on gamePaused|gameResumed || pause game stopped the card's game loop, or resume game started it again
*spawned || on spawned|despawned || A sprite or model was just made by spawn, or is about to be deleted
*enterState || on enterState newState, oldState ¶ ¶ end enterState || The object's state was just set (also to the one it had): sent to it, and on along the message path (the target is the object). The state is the new one already. A state set in this handler, or in exitState, follows once this change is done; a spawned copy gets enterState with its state after spawned
*exitState || on exitState oldState, newState ¶ ¶ end exitState || The object is about to leave its state (newState empty: it will have none): sent to it before the state changes. Nothing is sent under lock messages, nor for a change made in an info window
*walkEnd3D || on walkEnd3D reached ¶ ¶ end walkEnd3D || A walk ended (reached is false when it could only get near); sent to the model that walked || 3d
*collide3D || on collide3D <other>|endCollide3D <other> || Two 3D bodies began or stopped touching; other is the other's long name; sent to both || 3d, physics
*enterTrigger3D || on enterTrigger3D <other>|exitTrigger3D <other> || A model or camera came into or left a trigger model; other is the other's long id; sent to both || 3d, physics
*animationEnd3D || on animationEnd3D <clip> || A model's clip played once has reached its end; sent to the model || 3d
*breakJoint3D || on breakJoint3D || A node's joint broke under more than its jointBreak; sent to the node || 3d, physics
*emitterDone3D || on emitterDone3D || A 3D emitter with a duration has sent its last particle and the last one is gone; then it is deleted if deleteWhenDone || 3d
*collide2D || on collide2D <other>|endCollide2D <other>  on enterTrigger2D <other>|exitTrigger2D <other> || Two 2D bodies began or stopped touching, or one came into or left a trigger; other is its long id (empty: the card's walls); sent to both || physics
*cooldownEnd || on cooldownEnd ¶ ¶ end cooldownEnd || A button's wait after a press is over: it takes clicks again
*spaceStyleChanged3D || on spaceStyleChanged3D style ¶ ¶ end spaceStyleChanged3D || The Apple app shows the stack another way now (the viewer's buttons or set the spaceStyle3D); sent to the card
*touchStart || on touchStart <finger>|touchMove <finger>|touchEnd <finger> || A finger touched the card, moved or was lifted (the web player on a touch screen); sent to the part or sprite it started on, else the card
*saveDataUpgrade || on saveDataUpgrade <version> || The stack opened a save slot of an older saveVersion: bring its values up to date (sent to the stack)
*spriteHit || on spriteHit <other>|spriteHitEnd <other> || Two sprites of the card's hitGroups began or stopped touching; other is the other's long id
*spriteHitTile || on spriteHitTile <kind>, <column>, <row>, <layer> ¶ ¶ end spriteHitTile || A sprite whose tileCollide is solid came onto a tile that has a type (once, until it leaves the tile)
closeField || on closeField || Editing of a field ended with changes || prop.field
openField || on openField|exitField || Editing of a field begins, or ends with no change || prop.field
keyDown || on keyDown <char> || A key is pressed
returnKey || on returnKey|enterKey|tabKey || The Return, Enter or Tab key
returnInField || on returnInField|enterInField || Return or Enter in a field || prop.field
arrowKey msg || on arrowKey <direction> || An arrow key
functionKey || on functionKey <n> || A function key
commandKeyDown || on commandKeyDown <char> || A Command-key combination
controlKey || on controlKey <n> || A Control-key combination
doMenu msg || on doMenu <item>, <menu> || A menu item is chosen || prop.menu
help msg || on help || Help is chosen
errorDialog || on errorDialog <message> || A script error while lockErrorDialogs is true (sent instead of the error dialog)
newCard || on newCard|deleteCard || A card is created or deleted
newButton || on newButton|deleteButton|newField|deleteField || A button or field is created or deleted
newBackground || on newBackground|deleteBackground|newStack || A background or stack is created
*newPanel || on newPanel|deletePanel || A panel was made by create panel, or is about to be deleted || prop.panel
openPalette || on openPalette|closePalette || A palette opens or closes || prop.window
openMovie || on openMovie|closeMovie || A movie opens or closes || prop.window
mouseDownInMovie || on mouseDownInMovie|mouseUpInMovie || A movie is clicked || prop.window
mouseUpInPicture || on mouseDownInPicture|mouseUpInPicture || A picture window is clicked || prop.window
openPicture || on openPicture <name>|closePicture <name> || A picture window opened or closed (sent to the current card) || prop.window
moveWindow || on moveWindow || The card window was moved (sent to the current card) || prop.window
*sortTable || on sortTable <column>, <direction> || A table field was sorted by clicking a heading (column number from 1; ascending or descending) || prop.field
## prop.button
name || the [long|short|abbrev] name of <object> || Name (long includes the owner) || prop.field, prop.shape, prop.card, prop.bg, prop.stack, prop.panel, prop.window
> put the short name of button "OK"
= OK
> put the name of field "Notes"
= card field "Notes"
id || the id of <object> || ID (never changes) || prop.field, prop.shape, prop.card, prop.bg, prop.panel
number || the number of <object> || Its number (order) || prop.field, prop.shape, prop.card, prop.bg, prop.panel
> put the number of field "Notes"
= 1
script || the script of <object> || The script's text || prop.field, prop.shape, prop.card, prop.bg, prop.stack, prop.panel
> set the script of button "OK" to "on mouseUp" & return & "beep" & return & "end mouseUp"
> put the script of button "OK"
= on mouseUp
=   beep
= end mouseUp
visible || the visible of <object> || Whether it is shown || prop.field, prop.shape, prop.panel, prop.window
> hide button "OK"
> put the visible of button "OK"
= false
rect || the rect|rectangle of <object> || Rectangle (left,top,right,bottom); also rectangle || prop.field, prop.shape, prop.panel, prop.window, prop.card
> set the rect of button "OK" to 10,20,110,50
> put the rect of button "OK"
= 10,20,110,50
loc || the loc|location of <object> || Centre (h,v); also location || prop.field, prop.shape, prop.panel, prop.window
> set the rect of button "OK" to 10,20,110,50
> put the loc of button "OK"
= 60,35
left || the left|top|right|bottom of <object> || An edge's position || prop.field, prop.shape, prop.window
> set the rect of button "OK" to 10,20,110,50
> put the left of button "OK" && the bottom of button "OK"
= 10 50
width || the width|height of <object> || Width or height || prop.field, prop.shape, prop.window, prop.card
> set the rect of button "OK" to 10,20,110,50
> put the width of button "OK" && the height of button "OK"
= 100 30
topLeft || the topLeft|bottomRight|botRight of <object> || Top-left or bottom-right point (also botRight) || prop.field, prop.shape, prop.window
> set the topLeft of button "OK" to 30,40
> put the topLeft of button "OK"
= 30,40
style || the style of <button> || Style: transparent, opaque, rectangle, roundRect, shadow, checkBox, radioButton, standard, default, oval, popup
> set the style of button "OK" to checkBox
> put the style of button "OK"
= checkBox
hilite || the hilite|highlite|hilight|highlight of <button> || Whether it is highlighted (checked); also hilight, highlight
> set the hilite of button "OK" to true
> put the hilite of button "OK"
= true
autoHilite || the autoHilite of <button> || Highlights on click
sharedHilite || the sharedHilite of <button> || Shares the highlight on all cards (bg button)
family || the family of <button> || Radio group number (0–15)
> set the family of button "OK" to 1
> put the family of button "OK"
= 1
icon || the icon of <button> || Icon ID or name
showName || the showName of <button> || Whether the name is shown
titleWidth || the titleWidth of <button> || Pop-up title width
contents || put <text> into <button> || Button contents (pop-up items…)
> put "Red" & return & "Green" into button "OK"
> put line 2 of button "OK"
= Green
selectedLine btn || the selectedLine|selectedText of <button> || The chosen pop-up item
enabled || the enabled of <button> || Whether it is enabled || prop.menu
textFont || the textFont|textSize|textStyle of <object> || Text font, size and style || prop.field, prop.shape
> set the textSize of field "Notes" to 18
> put the textSize of field "Notes"
= 18
textAlign || the textAlign of <object> || Alignment: left, center, right || prop.field
> set the textAlign of field "Notes" to center
> put the textAlign of field "Notes"
= center
partNumber || the partNumber of <object> || Number among all parts || prop.field
owner || the owner of <object> || Owner (card or background) || prop.field, prop.card
*blendingMode || the blendingMode of <button>|<shape>|<sprite> || Blending: copy, blend (translucent), or over the card: add, screen, multiply, darken, lighten or difference; the blendingLevel is how much. A shape or a sprite: copy or a mode over what is under it (not blend), its opacity how much
*blendingLevel || the blendingLevel|blendLevel of <button> || Translucency (0–100)
*cooldown || the cooldown of <button> || Seconds the button waits after each press (0 unless set): clicks meanwhile send nothing, a shadow over it clears clockwise, cooldownEnd at the end; on the game clock (still while paused)
*cooldownLeft || the cooldownLeft of <button> || Seconds left of its wait (0: ready); set it to 0 to make it ready at once, or more to start a wait
*mediaState || set the mediaState of <button> to "playing"|"paused"|"stopped"|"rewind" || GIF/MP4 playback; stopped holds the current frame, rewind pauses at the start. MP4 can also report loading, buffering, blocked or unavailable. Does not change saved settings.
*mediaTime || set the mediaTime of <button> to <milliseconds> || Seeks GIF/MP4; reading gives total elapsed media time across repeats. MP4 time starts at the configured in point. Does not change saved settings.
*mediaVolume || set the mediaVolume of <button> to <0..100> || MP4 playback volume; runtime only, does not change saved settings.
*mediaMuted || set the mediaMuted of <button> to true|false || MP4 audio mute; runtime only, does not change saved settings.
*mediaDuration || the mediaDuration of <button> || Duration of one GIF/MP4 cycle in milliseconds; MP4 uses the configured start/end range (read-only).
*mediaError || the mediaError of <button> || Empty when the assigned GIF/MP4 is readable; otherwise its load, decode or audio output error (read-only).
*animationDuration || set the animationDuration of <button> to <milliseconds> || Duration of subsequent presentation moves and fades; 0 changes immediately. Runtime only.
*animationLoc || set the animationLoc of <button> to <x,y> || Animates the displayed center without changing saved coordinates; uses animationDuration and holds the final position.
*animationOpacity || set the animationOpacity of <button> to <0–100> || Fades the whole displayed button using animationDuration. Runtime only.
*animationReset || set the animationReset of <button> to true || Clears the runtime position and opacity, returning to editing values.
*color || the color|foregroundColor|foreColor|backColor|backgroundColor of <object> || Text or back colour (r,g,b, 0–255 each) || prop.field
> set the color of field "Notes" to "255,0,0"
> put the color of field "Notes"
= 255,0,0
*hiliteColor || the hiliteColor of <button> || Fill colour while hilited (r,g,b; empty inverts)
*panel prop || the panel of <object> || The panel it is in (empty takes it out) || prop.field, prop.shape, prop.panel
*behavior || set the behavior of <object> to <name>  the behavior of <object> || The shared behavior (Objects > Behaviors…) whose handlers run after its own, with me as the object; empty: none || prop.field, prop.shape, prop.panel
@label || the label of <button> || The caption shown in place of its name (empty: the name)
> set the label of button "OK" to "Go"
> put the label of button "OK" && the short name of button "OK"
= Go OK
## prop.field
lockText || the lockText of <field> || Not editable (clicks give clickText)
> set the lockText of field "Notes" to true
> put the lockText of field "Notes"
= true
dontWrap || the dontWrap of <field> || No word wrap
autoTab || the autoTab of <field> || Return on the last line goes to the next field
autoSelect || the autoSelect of <field> || A list that selects whole lines
multipleLines || the multipleLines of <field> || A list allowing several lines
wideMargins || the wideMargins of <field> || Wide margins
fixedLineHeight || the fixedLineHeight of <field> || Fixed line height
showLines || the showLines of <field> || Shows ruled lines
textHeight || the textHeight of <field> || Line height
field style || the style of <field> || Style: transparent, opaque, rectangle, shadow, scrolling, table, outline
> set the style of field "Notes" to scrolling
> put the style of field "Notes"
= scrolling
scroll || the scroll of <field> || Scroll position (pixels)
sharedText || the sharedText of <field> || Same text on all cards (bg field)
dontSearch || the dontSearch of <object> || Skipped by find || prop.card, prop.bg
chunk style || set the textStyle of <chunk> of <field> to bold|italic|underline|plain|… || Styles part of the text || chunk
> put "Hello world" into field "Notes"
> set the textStyle of word 2 of field "Notes" to bold
> put the textStyle of word 2 of field "Notes"
= bold
*text || the text of <object> || Text (field, shape, panel) || prop.shape, prop.panel
> set the text of field "Notes" to "Hi"
> put field "Notes"
= Hi
*tableStyle || the tableStyle of <field> || Shows the text as a table, like the style table: each line a row, each tab-separated item a cell (typed into while unlocked)
*columnNames || the columnNames of <field> || Table column headings, separated by tabs, returns or commas
*columnWidths || the columnWidths of <field> || Table column widths in pixels, "120,80,200"; an empty item shares what is left
*sortable || the sortable of <field> || Sorts by clicking a heading
*gridLines || the gridLines of <field> || Table grid lines
*selectedColumn || the selectedColumn of <field> || The selected table column (number from 1; empty for none)
*selectedLines || the selectedLines of <field> || The selected table rows, "2,5,7"; set also "3", "2 to 4" or empty (selectedLine too)
*outlineStyle || the outlineStyle of <field> || Shows the text as an outline, like the style outline: JSON (read-only) or lines indented with tabs (typed into while unlocked)
*outlineLevel || the outlineLevel of <field> || Levels open at first (default 1; 0 closes all)
*selectedPath || the selectedPath of <field> || Path of the selected JSON node, "weather.days.2.name" (arrays count from 1), as JSONValue reads it || coll
*textRuby || set the textRuby of <chunk> of <field> to <reading> || A ruby over characters of a field: the reading drawn small above them (empty takes it off; "mixed" when the chunk has several). The htmlText reads and writes <ruby>…<rt>…</rt></ruby> || chunk
*rubyText || the rubyText of <field> || The text with its rubies in the Aozora notation, |東京《とうきょう》 (a base of kanji alone needs no |, |《 is a plain 《); set it to put text and rubies in at once
*tweening || the tweening of <object> || Whether a tween is changing a property of the object, or waits to
*shownChars || the shownChars of <field>  the revealing of <field> || How many characters of the field show (-1: all; not saved), and whether reveal is still showing more
*revealSpeed || the revealSpeed|revealPause|revealSound of <field> || The typewriter's settings: characters a second when reveal gives no speed (30), the waits after characters ("、=0.1,。=0.3,!=0.3,?=0.3,…=0.3"; a line break waits as 。; empty: none), a sound for each character
*textOutlineWidth || the textOutlineWidth of <field> || An outline round the letters of its text: card pixels past their edge (0, the default: none; up to 100), drawn under them in the textOutlineColor
*textOutlineColor || the textOutlineColor of <field> || Colour of the outline round its letters, "r,g,b" (black by default; set also a colour name or #RRGGBB)
@formattedHeight || the formattedHeight|formattedWidth of <field>  the formattedTop of <chunk> of <field> || The height and width its text takes in pixels (wrapped to its width unless dontWrap); how far below the field's top the line holding the chunk starts
## prop.shape
*fill || the fill of <shape> || Fill colour "#AARRGGBB"; set also #RGB, #RRGGBB, black, white, red, green, blue, yellow, gray or transparent; none = no fill (removes a gradient)
*stroke || the stroke of <shape> || Stroke colour (as fill; none = no stroke)
*strokeWidth || the strokeWidth of <shape> || Stroke width
*opacity || the opacity of <shape> || Opacity (0–100)
*rotation || the rotation of <shape> || Rotation (degrees)
*path || the path of <shape> || Outline (SVG path)
*kind || the kind of <shape> || Kind: rectangle, line, ellipse, regularPolygon, polygon, freehand, bezier or text (cannot be set to text)
*sides || the sides of <shape> || Sides of a regular polygon (3–100; also polySides)
*outlines || the outlines of <shape> || Outlines, a line each: width,colour (the outline… properties change the first, adding it when there is none)
*outlineWidth || the outlineWidth of <shape> || Width of the first outline
*outlineColor || the outlineColor of <shape> || Colour of the first outline
*shadows || the shadows of <shape> || Shadows, a line each: x,y,width,blur,colour (the shadow… properties change the first, adding it when there is none)
*shadowOffset || the shadowOffset of <shape> || Offset of the first shadow (x,y)
*shadowWidth || the shadowWidth of <shape> || Width of the first shadow
*shadowBlur || the shadowBlur of <shape> || Blur of the first shadow
*shadowColor || the shadowColor of <shape> || Colour of the first shadow
*gradientType || the gradientType of <shape> || Gradient (linear, radial, none)
*gradientStart || the gradientStart of <shape> || Gradient start colour
*gradientEnd || the gradientEnd of <shape> || Gradient end colour
*gradientAngle || the gradientAngle of <shape> || Linear gradient angle
*gradientPoints || the gradientPoints of <shape> || Gradient points (x1,y1,x2,y2 from 0 to 1)
*texture || the texture of <shape> || Fill image (Base64 PNG)
*stretchTexture || the stretchTexture of <shape> || Whether the image is stretched
*shape textStyle || the textStyle of <shape> || A text shape's style: bold or plain only
*filter || the filter of <shape> || Filter as SVG <filter> markup (get gives it back); empty or none removes it; unsupported primitives are dropped || prop.effects
*filter example || set the filter of <shape> to "<filter><feGaussianBlur stdDeviation='4'/></filter>" || Sets a filter (attribute values in single quotes inside the HyperZebraTalk string) || prop.effects
*filter inputs || in='SourceGraphic|SourceAlpha|<name>'  in2='<name>'  result='<name>' || A primitive takes the previous one's output; in and in2 name SourceGraphic, SourceAlpha or an earlier result || prop.effects
*filter steps || feGaussianBlur  feDropShadow  feColorMatrix  feComponentTransfer  feMorphology || What Shape Info's filter steps write: Blur = feGaussianBlur; Drop shadow, Glow = feDropShadow; Saturation, Grayscale, Sepia, Hue = feColorMatrix; Brightness, Contrast, Invert, Opacity = feComponentTransfer; Thicken, Thin = feMorphology || prop.effects
*feGaussianBlur || <feGaussianBlur stdDeviation='<n>'/> || SVG filter: blur (one number, or x and y; up to 32) || prop.effects
*feDropShadow || <feDropShadow dx='<n>' dy='<n>' stdDeviation='<n>' flood-color='<colour>' flood-opacity='<n>'/> || SVG filter: drop shadow (defaults 2, 2, 2, black, 1) || prop.effects
*feOffset || <feOffset dx='<n>' dy='<n>'/> || SVG filter: moves the image || prop.effects
*feFlood || <feFlood flood-color='<colour>' flood-opacity='<n>'/> || SVG filter: fills with a colour (opacity 0–1) || prop.effects
*feComposite || <feComposite in2='<name>' operator='over|in|out|atop|xor'/>  <feComposite in2='<name>' operator='arithmetic' k1='<n>' k2='<n>' k3='<n>' k4='<n>'/> || SVG filter: combines in with in2 (arithmetic: k1·in·in2 + k2·in + k3·in2 + k4) || prop.effects
*feMerge || <feMerge><feMergeNode in='<name>'/><feMergeNode in='<name>'/></feMerge> || SVG filter: stacks its feMergeNode inputs (the last on top) || prop.effects
*feColorMatrix || <feColorMatrix type='saturate|hueRotate' values='<n>'/>  <feColorMatrix type='matrix' values='<matrix>'/>  <feColorMatrix type='luminanceToAlpha'/> || SVG filter: colour matrix (saturate: 0 grey, 1 unchanged; hueRotate: degrees; matrix: 20 numbers) || prop.effects
*feComponentTransfer || <feComponentTransfer><feFuncR|feFuncG|feFuncB|feFuncA type='linear' slope='<n>' intercept='<n>'/></feComponentTransfer>  type='gamma' amplitude='<n>' exponent='<n>' offset='<n>'  type='table|discrete' tableValues='<list>' || SVG filter: changes each channel (feFuncR/G/B/A; type identity, linear, gamma, table or discrete) || prop.effects
*feMorphology || <feMorphology operator='erode|dilate' radius='<n>'/> || SVG filter: thins (erode) or thickens (dilate) || prop.effects
*feBlend || <feBlend in2='<name>' mode='normal|multiply|screen|darken|lighten'/> || SVG filter: blends in over in2 || prop.effects
@roundRadius || the roundRadius of <shape> || Corner radius of a rectangle shape in pixels (0: square corners)
@alphaData || the imageData|alphaData of <shape> || Its picture's pixels as bytes: imageData four a pixel (0, red, green, blue), alphaData one a pixel (its opacity); setting one makes the picture (the shape's size when it has none)
@fillGradient || the fillGradient of <shape> || Its gradient as an array: type (linear or radial), ramp (lines of position,red,green,blue[,alpha]), from and to (card points); empty or none: no gradient
## prop.card
marked || the marked of <card> || Whether it is marked
> set the marked of this card to true
> put the marked of this card
= true
cantDelete || the cantDelete of <card>|<background>|<stack> || Cannot be deleted || prop.bg, prop.stack
showPict || the showPict of <card>|<background> || Whether the picture is shown || prop.bg
*stepRate || the stepRate of <card>|<background> || Game steps a second (0: none): set it to run stepFrame on a card without 3D || prop.bg
*spriteLayer || the spriteLayer|spriteScroll of <card>|<background> || How many of the card's parts lie under its sprites (0: all of them), and how far the sprite layer is scrolled || prop.bg
*spriteZoom || the spriteZoom|spriteFollow|spriteBounds of <card> || The 2D camera: the sprite layer's zoom, the sprite the view follows at every game step, kept in the middle of the card or of its spriteFollowRect (empty: none), and the stage rectangle it keeps to while following || prop.bg
*spriteFollowLag || the spriteFollowLag|spriteDeadzone|spriteLookAhead|spritePixelSnap|cameraShake of <card> || How the view follows: lag 0 to 0.99 (0: at once), a deadzone w,h in the middle where it does not move, a look-ahead x,y in seconds of velocity, whether the scroll is drawn at whole pixels; cameraShake is the shake's offset now || prop.bg
*walkCell || the walkCell of <card>|<background> || On a card without tile layers walk2D looks for its way in squares so big (2 to 1000 pixels; 16, with a walkable shape 8) || prop.bg
*spriteFollowRect || the spriteFollowRect of <card> || The part of the card the following view is seen in (left,top,right,bottom; empty: the whole card): spriteFollow keeps the sprite in its middle, the spriteDeadzone is there, and spriteBounds keep it inside || prop.bg
*touchControls || the touchControls of <card>|<stack> || The touch controls shown on a touch screen: auto (the touch actions the scripts read), none, or action names (the directions make one stick); a card's empty: its stack's || prop.stack
*hitGroups || the hitGroups of <card>|<background> || Which groups' sprites get spriteHit when they touch: pairs like bullet:enemy,player:enemyShot || prop.bg
*skyColor || the skyColor|pixelsPerMeter of <card>|<background> || The card's 3D space: the sky's colour (r,g,b; empty: none, the card's pictures show behind) and how many pixels of a 2D part make a metre there (100) || prop.bg, 3d
> put the pixelsPerMeter of this card
= 100
*state || set the state of <object> to <name>  the state|previousState|stateTime of <object> || What an object is doing now, as a name (any object: a sprite, a model, a part, a card, a stack; empty: none). Setting it sends exitState, then enterState, to the object, also when the name is the same; previousState is the one before. stateTime: the seconds it has been in it on the game clock (not under pause game, while the card is edited or while its card is not shown); set it to count on from there. The state is kept with the stack, the time is not || prop.button, prop.field, prop.shape, prop.bg, prop.stack, prop.panel, 3d
> set the state of card button "OK" to "walk"
> set the state of card button "OK" to "rest"
> put the state of card button "OK" && the previousState of card button "OK"
= rest walk
*states || the states of <object> || The names of the states the object may take, a line each, or in one line as items (sleep,walk,rest); empty: any name. With them, setting a state not among them is an error. Spawned copies take the state and the states of what they are made from || prop.button, prop.field, prop.shape, prop.bg, prop.stack, prop.panel, 3d
> set the states of card button "OK" to "sleep,walk,rest"
> put the number of lines of the states of card button "OK"
= 3
*stateSpeed || the stateSpeed of <object> || How fast its stateTime goes: 1 unless set, 0 stands it still (while the game holds a moment of its own: a hit stop, a map over the game), 0.5 half as fast. It is the object's, not a state's: setting a state keeps it. It is not kept with the stack, and a copy (a spawned one) starts at 1 || prop.button, prop.field, prop.shape, prop.bg, prop.stack, prop.panel, 3d
> set the stateSpeed of card button "OK" to 0.5
> put the stateSpeed of card button "OK"
= 0.5
*stateTimeout || the stateTimeout of <object> || Seconds and a state ("0.5,slash"): once its stateTime comes to the seconds, the engine sets its state to that one, as a script does (exitState, enterState). A change of state takes it away, so enterState sets the next state's; the stateSpeed, pause game and another card hold it with the time. Empty: none. Saved with the state; spawned copies take it || prop.button, prop.field, prop.shape, prop.bg, prop.stack, prop.panel, 3d
> set the stateTimeout of card button "OK" to "0.5,rest"
> put the stateTimeout of card button "OK"
= 0.5,rest
## prop.stack
*saveId || the saveId of <stack> || The name its save data is kept under (made from the stack's name when first used, kept in the stack; set it to keep the saves of another stack)
*saveVersion || the saveVersion of <stack> || The version of its save data's form (1 unless set): a slot of an older one sends saveDataUpgrade
*showStats || the showStats of <stack> || Draws the frame rate, the time of a frame and the numbers of sprites, sounds and other things at the card's top right (false unless set to true; the Game Monitor can show it too)
*keepChanges || the keepChanges of <stack> || What playing changes is written to the stack (true unless set to false: then only the author's edits and save stack are; save data is kept apart)
*playerActions || the playerActions of <stack> || The player's own bindings for the stack's actions (lines name: bindings), kept outside the stack: in its Individual Stack Settings, in the browser's storage for a web export
*orientation || the orientation of <stack> || How its web export holds a phone's screen: any, landscape or portrait (the manifest; a turn-it screen when held the other way)
*webDisplay || the webDisplay of <stack> || How its web export opens from a home screen: fullscreen or standalone
*touchFeedback || the touchFeedback of <stack> || The touch controls' buttons vibrate a little when pressed (true unless set to false)
cantModify || the cantModify of <stack> || Cannot be changed
*actions || the actions of <stack> || The stack's action names, a line each: name: bindings (space, z, left right, pad 1, pad x, mouse, touch, "Label"); the standard ones (left, right, up, down, move x, move y, ok, cancel, start) unless a line names them again
*spawnLimit || the spawnLimit of <stack> || The most things spawn may make on one card (20000 unless set; 1 to 1000000)
*assetCredits || the assetCredits of <stack> || The credit lines the stack's assets from packages ask for, one a line (read-only)
*spaceStyles3D || the spaceStyles3D of <stack> || How it may be shown on Apple devices: a comma list of window, volume, mixed (AR), progressive, full (VR); window unless set. In a browser full and progressive are the VR button, mixed the AR button
*defaultSpaceStyle3D || the defaultSpaceStyle3D of <stack> || The style it starts in on Apple devices (the first of its spaceStyles3D unless set)
*volumeSize3D || the volumeSize3D of <stack> || The volume's width, height and depth in metres (1,1,1 unless set; one number: a cube)
*expression || set the expression of model3D <name> to "aa 0.8, blink 1"  the expressions of model3D <name> || A made figure's or a model file's expression, each 0 to 1 (glTF shape keys, VRM 0.x A, I, U, E, O, Blink …, VRM 1.0 aa, ih, ou, ee, oh, blink …): open, aa, A and jawOpen stand for each other, blink for both eyes', まばたき, 口, あ … too. A timeline's Expression tracks add to it || 3d
*bloom3D || the bloom3D of <stack> || Bright parts of the 3D glow: strength (0 to 4), threshold (0 to 1), radius in card pixels (empty unless set: none; 0.7 and 12 unless given) || 3d
*paper3D || the paper3D of <stack> || The 3D picture laid on paper: strength (0 to 1), washi, watercolor or canvas (empty unless set: none; washi unless given) || 3d
*pauseWhenInactive || the pauseWhenInactive of <stack> || The game loop stops while the card window is in the back (true unless set to false); it goes on behind the window of another stack that runs beside it
*track volume || the volume|pan of track <name> of animation <name> of this stack|card || A sound track's level in a timeline: volume 0 to 100, pan -100 (left) to 100 (right); 100 and 0 until set, kept while the stack is open, on top of each sound's own
cantAbort || the cantAbort of <stack> || Command-period cannot stop scripts
cantPeek || the cantPeek of <stack> || Cannot peek at buttons and fields
size || the size|freeSize of <stack> || File size and free space
stack version || the version of <stack> || HyperCard version of the stack
reportTemplates || the reportTemplates of <stack> || The report templates
scriptingLanguage || the scriptingLanguage of <object> || Language of the script || prop.global
*look3D || the look3D|exposure3D|toneMap3D|contrast3D|saturation3D|warmth3D|tint3D|vignette3D of <stack> || The look of the stack's 3D: a preset (standard, natural, film, picturebook, watercolor, retro, dusk, night, mono, hypercard; custom once a value differs), exposure (-3 to 3 stops), toneMap (none or filmic), contrast (0.5 to 2), saturation (0 to 2), warmth (-1 to 1), tint (r,g,b), vignette (0 to 1) || 3d
> put the look3D of this stack
= standard
> set the exposure3D of this stack to 0.5
> put the look3D of this stack && the exposure3D of this stack
= custom 0.5
*skyLight3D || the skyLight3D|groundLight3D|defaultShader3D|defaultShaderParams3D|defaultShaderColor3D of <stack> || The ambient light from above and from below (r,g,b; white unless set), and the shader of the nodes that choose none (standard, toon, rim, gradient, watercolor, matcap, triplanar, pixelate, cel) with its parameters (name=value, comma separated) and colour || 3d
> set the defaultShader3D of this stack to "toon"
> put the defaultShaderParams3D of this stack
= steps=3,softness=0.08,highlight=0.05,rim=0.35,outline=0.008
*dither3D || the dither3D|ditherSize3D|ditherInk3D|ditherPaper3D of <stack> || The finished 3D picture as dots of two colours: none, atkinson or ordered, a dot's size in card pixels (1 to 8), and the two colours (r,g,b; black and white unless set) || 3d
> set the look3D of this stack to "hypercard"
> put the dither3D of this stack && the ditherSize3D of this stack
= atkinson 1
*shader || the shader|shaderParams|shaderColor of <model3D>|<material3D>  the shaderParam <name> of <model3D>|<material3D> || A model's or material's 3D shader (empty: none chosen; a material then uses its model's, a model the stack's defaultShader3D), its parameters (name=value, comma separated; set also numbers in order), its colour (r,g,b), and one parameter by name || 3d
@fileName || the [effective] fileName of <stack> || The path of the stack's file: a single-file .hzb itself, or a folder stack's _stack.xml
## prop.panel
*panel data || the data "<key>" of <panel> || A panel value (by key) || coll
*dataKeys || the dataKeys of <panel> || The value keys (one per line) || coll
*data || the data of <panel> || All values (a dictionary) || coll
*hide panel || hide|show panel <panel> || Hides or shows the panel with its members || cmd
*create panel || create panel ["<name>"] || Makes a panel (it gets newPanel) || cmd
*delete panel || delete panel <panel> || Deletes a panel; its members stay || cmd
*insert panel template || insert panel template "<template>" into <card> [as "<name>"] || A new panel from a template of the stack (Panel Info > Save as Template…); it = its long id || cmd
*put panel || put <text> into panel "<name>" || Sets the panel's text || cmd
@hilitedButtonName || the hilitedButton|hilitedButtonName|hilitedButtonId of <panel> || The highlighted one of the panel's buttons: its number among them, its name or its id (0 or empty: none); setting it highlights that button and no other
## prop.window
zoomed || the zoomed of <window> || Whether it is zoomed
currTime || the currTime of <movie> || Playback position
duration || the duration|timeScale of <movie> || Length and time scale
rate || the rate of <movie> || Playback rate (0 = stopped)
loop || the loop|loopIsPalindrome of <movie> || Loops
soundVolume || the soundVolume of <movie> || Volume
startTime || the startTime|endTime of <movie> || Playback range
movie prop || the movie of <movie> || The movie file
movie window || the windowStyle|timeFormat|scale|audioLevel of <movie> || Movie window style, time format, scale, audio level
palette props || the hilitedButton|commands|buttonCount of window <palette> || A palette's highlighted button, commands and button count
globalLoc || the globalLoc|globalRect of <window> || A picture window's location or rectangle in screen coordinates
dithering || the dithering of <window> || A picture window's dithering (kept; HyperZebra shows the picture in full colour)
hBarLoc || the hBarLoc|vBarLoc of window "Variable Watcher" || Where the Variable Watcher's dividers are: the height of its list and the width of its name column
## prop.menu
checkMark || the checkMark of menuItem <n> of menu <menu> || Check mark
markChar || the markChar of menuItem <n> of menu <menu> || Mark character
commandChar || the commandChar|cmdChar of menuItem <n> of menu <menu> || Keyboard shortcut (also cmdChar)
menuMessage || the menuMessage|menuMsg of menuItem <n> of menu <menu> || Message sent when chosen (also menuMsg)
## prop.paint
brush || the brush || Brush shape (1–32)
pattern || the pattern || Fill pattern (1–40)
*brushPattern || the brushPattern|penPattern|fillPattern || Same as pattern (other names)
*imageData || the imageData of pattern <n> || Pixel data of a (colour) pattern
lineSize || the lineSize || Line width (1,2,3,4,6,8)
filled || the filled || Fills shapes
centered || the centered || Draws from the centre
multiple || the multiple|multiSpace || Draws repeated shapes and their spacing (1–9)
grid || the grid || Snaps to the grid
polySides || the polySides || Regular polygon sides (3–50)
powerKeys || the powerKeys || Paint shortcut keys
*brushColor || the brushColor|penColor|brushBackColor|penBackColor || Paint colours as r,g,b (0–255 each); the back colour can be none
*brushSize || the brushSize|brushHardness|brushOpacity|brushSpacing || Brush size (1–256), hardness (0–100), opacity (1–100) and spacing (1–200)
*brushStabilizer || the brushStabilizer|brushStabilization || Stroke smoothing (0–98)
*brushPressure || the brushPressure || What pen tablet pressure changes for the brush: size, opacity, both or none
*penPressure || the penPressure || The pen tablet's pressure now (0–100; empty when no pen is in use)
*zoom || the zoom|zoomOrigin || Zoom (25–3200 %) and the card point at the top-left (x,y)
*gradient || the gradient|gradientAngle || Paint fill (off, linear, radial or texture) and the gradient's angle in degrees
*fillTexture || the fillTexture|fillTolerance || Texture fill (Wood, Marble, Clouds, Sand, Granite, Brick, Canvas, Water, an image file or none) and bucket tolerance (0–100)
*gridSize || the gridSize || Drawing grid size (1–256)
*paintLayer || the paintLayer|paintLayerCount || Current layer (number from 1 = the card or background paint; set also by name) and layer count
*layerOpacity || the layerName|layerOpacity|layerBlend|layerVisible|layerAlphaLock|layerClip || The current layer's name, opacity (0–100), blend mode, visibility, alpha lock and clipping to the layer below
*layerBlend || the layerBlend || Blend modes: Normal, Blend, Add, Subtract, Multiply, Screen, Darken, Lighten, Difference, Hue, Color, Saturation, Luminosity
*symmetry || the symmetry|symmetryAxes|symmetryCenter || Symmetry: none, vertical, horizontal, quadrant or radial [n]; axes 2–16; centre x,y
*smudgeStrength || the smudgeStrength|stampSource || Smudge strength (1–100) and the clone stamp's source x,y (empty clears it)
## prop.global
userLevel || the userLevel || User level (1–5)
userModify || the userModify || Temporary changes in locked stacks
lockScreen || the lockScreen || Whether the screen is locked
> lock screen
> put the lockScreen
= true
lockMessages || the lockMessages || Whether messages are locked
*spaceStyle3D || set the spaceStyle3D to window|volume|mixed|progressive|full || How the stack is shown now (window except in the Apple app); setting a style the stack or the device does not allow is no error: the result says why
lockRecent || the lockRecent || Recent cards are not recorded
lockErrorDialogs || the lockErrorDialogs || No error dialogs (errorDialog is sent)
cursor || set the cursor to <name>|<id> || Cursor (watch, busy, hand…)
numberFormat || the numberFormat || Number format ("0.00"…)
> set the numberFormat to "0.00"
> put 1 / 3
= 0.33
blindTyping || the blindTyping || Typing into a hidden message box
textArrows || the textArrows || Arrow keys move in text
dragSpeed || the dragSpeed || Speed of drag
*playLoudness || the playLoudness || How loud the sounds play starts from now on are, 0 to 100
editBkgnd || the editBkgnd || Editing the background
language || the language || Script language
traceDelay || the traceDelay || Trace delay
messageWatcher || the messageWatcher|variableWatcher || Watcher windows
scriptEditor || the scriptEditor|debugger || Script editor and debugger names
scriptTextFont || the scriptTextFont|scriptTextSize || Script text font and size
stacksInUse || the stacksInUse || Stacks in use
suspended || the suspended || Whether HyperCard is in the background
version || the [long] version [of <software>] || Version of HyperCard, Mac OS, QuickTime…
>! put the version
address || the address || HyperCard's AppleEvent address
environment || the environment || development or player
longWindowTitles || the longWindowTitles || Full paths as window titles
soundChannel || the soundChannel || The channel play uses: a number, or a name (HyperZebra), where the sounds play over each other
*volume of soundChannel || the volume|muted of soundChannel <name>  the playing|playingSounds of soundChannel <name> || A sound channel's loudness (0 to 100, for what already plays too; tween changes it bit by bit) and whether it is silent; whether anything plays on it, and the names of its sounds, a line each
> set the volume of soundChannel "Music" to 40
> put the volume of soundChannel "Music"
= 40
> put the playing of soundChannel "Music"
= false
*muffle of soundChannel || the muffle|reverb|reverbSize of soundChannel <name> || What a sound channel does to its sounds, each 0 to 100: muffle, as through a wall or under water (0: nothing); reverb, how much of them echoes; reverbSize, in how large a room (0 a small one, 50 a hall, 100 a cathedral). tween changes muffle and reverb bit by bit
> set the muffle of soundChannel "Music" to 80
> put the muffle of soundChannel "Music"
= 80
> set the reverb of soundChannel "Music" to 40
> put the reverbSize of soundChannel "Music"
= 50
*soundChannels || the soundChannels || The names of the sound channels used so far, a line each
printMargins || the printMargins|printTextFont|printTextSize|printTextStyle|printTextAlign|printTextHeight || Print margins and text
dialingTime || the dialingTime|dialingVolume || Dial settings
*systemLang || the systemLang || The system's language
@randomSeed || the randomSeed  set the randomSeed to <n> || random() and any go by this seed from now on: the same seed gives the same numbers again
> set the randomSeed to 7
> put random(1000) into a
> set the randomSeed to 7
> put random(1000) = a
= true
## prop.effects
*effects || set the effects of <object> to "blur 4; grayscale 70" || Persistent appearance effects on a stack (whole visible card), card/background (own picture and parts), panel, button, field, shape or card picture. Also accepts SVG filter markup. || prop.button, prop.field, prop.shape, prop.card, prop.bg, prop.stack, prop.panel
*effectStrength || set the effectStrength of <object> to 50  the effectStrength of <object> || Overall effect strength, 0–100 percent (default 100). Zero disables the effect while keeping its definition. Changing effects preserves this value; each step has its own amount. || prop.button, prop.field, prop.shape, prop.card, prop.bg, prop.stack, prop.panel
*pictureEffects || set the pictureEffects of this card to "blur 3" || Affect only the card/background picture and paint layers; parts stay separate. pictureEffectStrength is 0–100 percent. || prop.card, prop.bg
*pictureEffectStrength || set the pictureEffectStrength of this card to 40  the pictureEffectStrength of this card || Strength of pictureEffects, 0–100 percent (default 100), independent of the card/background effectStrength. Also read or set effectStrength of card picture or background picture. || prop.card, prop.bg
*effects amounts || set the effects of <object> to "blur 4; grayscale 70; brightness 120" || Amounts: blur 0–32 card pixels; grayscale, sepia, invert, opacity 0–100; brightness, contrast, saturate 0–400 (100 unchanged); hue -360–360 degrees (0 unchanged). Omitted amount: blur 4, others 100. Steps run in order, separated by semicolons or newlines.
*effects screen || set the effects of this card to "glitch 40; rgbShift 6; vignette 60" || Screen effects: rgbShift 0–50 card pixels, glitch, scanlines, vignette, grain, glow, zoomBlur 0–100, pixelate 1–64 card pixels, mirror horizontal|vertical|kaleidoscope. Glitch and grain change with the timeline's clock (the same in a browser and in an exported movie); a timeline can move each amount
*effects clear || set the effects of <object> to empty  set the effectStrength of <object> to 0 || Empty or none removes the effect definition. A strength of zero only suspends it. Settings persist in the stack, including after changing cards.
*effects order || set the effects of panel "Dialog" to "grayscale 100" || Applied in order: part, panel, card/background, stack. A card effect excludes the background. Panels preserve stacking order and filter adjacent members together. A shape's SVG filter runs before its effects.
*effects SVG || set the effects of <object> to "<filter><feGaussianBlur stdDeviation='4'/></filter>" || effects also accepts SVG filter markup. Desktop and Wasm use the same supported primitives; unsupported steps are ignored. The filter property remains available for a shape. See the SVG entries in this category.
*effects Info || the effects of <object> || Choose Appearance Effects in Button, Field, Card, Background or Panel Info. In Shape Info use the Effects tab. Set stack and picture-only effects in scripts.
*pixel filter || set the effects of <object> to "pixel <name>, 0.5, 20" || Uses a named HyperZebraTalk pixel filter saved in Stack Info → Pixel Effects. Scripts can read time in seconds, strength from 0 to 1, and numeric arguments with param(1), param(2), etc. || prop.button, prop.field, prop.shape, prop.card, prop.bg, prop.stack, prop.panel
*pixel transition || visual effect pixel <name> [slowly] [with <parameters>]  unlock screen with visual effect pixel <name> || Uses a two-image HyperZebraTalk pixel effect saved in Stack Info → Pixel Effects. Scripts read progress from 0 to 1 and the incoming image with get next pixel x,y or nextRed(x,y), nextGreen, nextBlue and nextAlpha. || cmd
## coll
*array || put `[1, 2, 3`] into <var> || Creates an array (counts from 1)
> put [1, 2, 3] into a
> put a[2]
= 2
*dictionary || put {name: "Taro", age: 20} into <var> || Creates a dictionary
> put {name: "Taro", age: 20} into d
> put d["name"] && d["age"]
= Taro 20
*index || <var>`[<n>`] || The nth array element
> put ["red", "green"] into colours
> put colours[1]
= red
*key || <var>`["<key>"`] || A dictionary value
> put {name: "Taro"} into d
> put d["name"]
= Taro
*of dictionary || the <key> of <var> || A dictionary value (as a property)
> put {name: "Taro"} into d
> put the name of d
= Taro
*put after array || put <value> after <array> || Appends to an array
> put [1, 2] into a
> put 3 after a
> put the number of items of a
= 3
*delete key || delete key "<key>" of <var> || Removes a dictionary key || cmd
> put {a: 1, b: 2} into d
> delete key "a" of d
> put the keys of d
= b
*delete item || delete item <n> of <array> || Removes an array element
> put [10, 20, 30] into a
> delete item 1 of a
> put a[1]
= 20
*get URL || get URL <url> || Fetches a web page's text (into it) || cmd
>! get URL "https://example.com/"
*get URL with headers || get URL <url> with headers <headers> || Fetches a page with headers of your own (a key an API asks for): lines "Name: value", or a dictionary. Always asks the server, never load URL's copy. In a browser the server must allow the page (CORS) || cmd
>! get URL "https://api.example.com/me" with headers "Authorization: Bearer " & gKey
@post || post <data> to URL <url> [with headers <headers>] || Sends data to a web address and waits for the answer, which goes into it. The result is empty, or says why it failed; it is then what the server answered. A dictionary or an array goes as JSON, other text as it is, as a form unless it is JSON or a Content-Type header says otherwise. The headers are lines "Name: value" or a dictionary. In a browser the server must allow the page (CORS) || cmd
>! post "name=Taro&age=20" to URL "https://example.com/form"
>! post {name: "Taro", age: 20} to URL "https://api.example.com/users" with headers "Authorization: Bearer " & gKey
>! if the result is not empty then answer the result & return & it
*start task || start task "fetchURL" with <url> [notifying <object>] [for this card] || Fetches a URL in the background while the stack goes on: the task's id into it; taskCompleted, taskFailed or taskCancelled comes once after the handler ends || cmd
>! start task "fetchURL" with "https://example.com/data.json" notifying me
>! put it into tRequest
*start task sending || start task "fetchURL" with <url> [sending <data>] [using "GET"|"POST"|"PUT"|"PATCH"|"DELETE"] [with headers <headers>] [notifying <object>] [for this card] || Sends data in the background, also in a browser (where the server must allow the page: CORS): POST when there is data, or the method named. Data and headers are as in post. When the server answers with an error, taskFailed's fifth parameter is what it answered || cmd
>! start task "fetchURL" with "https://api.example.com/users" sending {name: "Taro"} with headers "Authorization: Bearer " & gKey notifying me
>! start task "fetchURL" with "https://api.example.com/users/7" using "DELETE"
*start task function || start task function <name> with <list> [notifying <object>] [for this card] || Runs a function of this script on a copy of a list of numbers in the background (put, add, subtract, + - *, if comparisons, repeat with, return): its number comes as taskCompleted, an error as computationError || cmd
@load URL || load [URL] <url> [with message <message>] || Fetches a URL into a cache that URL reads use, while the stack goes on; then sends the message with the URL and its URLStatus || cmd
@unload URL || unload [URL] <url> || Removes a URL from the cache, or stops its loading (the result is "can't find url" when neither) || cmd
@URLStatus || the URLStatus of <url>  URLStatus(<url>) || What load URL has done with a URL: loading, cached, error, timeout or empty || func
@cachedURLs || the cachedURLs || The URLs load URL has cached, one a line || func
@libURLErrorData || libURLErrorData(<url>) || Why load URL could not fetch a URL || func
*cancel task || cancel task <taskID> || Stops a task this stack started: it is true when it was still going (taskCancelled follows), false for one that ended or an unknown id || cmd
*put URL || put URL <url> into <container> || Fetches web text into a container || cmd
>! put URL "https://example.com/" into field "Page"
>! put URL ("https://example.com/?q=" & it) into field "Page"
*number of elements || the number of items|elements of <array> || How many elements an array or a dictionary has
> put {a: 1, b: 2, c: 3} into d
> put the number of elements of d
= 3
## bin
*open file for || open file <file> for [binary] read|write|update|append || Opens a file read-only, emptied for writing, for reading and writing, or to add to its end; binary reads and writes the bytes as they are || cmd
>! open file "data.bin" for binary write
>! write binaryEncode("N", 1) to file "data.bin"
>! close file "data.bin"
*read for bytes || read from file <file> [at <start>] for <n> bytes || Reads n bytes (into it); in a binary file each byte is one character || cmd
*URL binfile || URL "binfile:<file>" || A file's bytes as a value; put <data> into|after URL "binfile:<file>" writes them, "file:" is for text || cmd
>! put URL "binfile:picture.png" into data
>! put URL ("binfile:" & it) into data
>! put imageSize(data)
*byte || byte <n> [to <m>] of <data> || The nth byte of binary data (the same as char) || chunk
> put byte 1 of "AB"
= A
*number of bytes || the number of bytes in <data> || How many bytes || chunk
> put the number of bytes in textEncode("é", "UTF-8")
= 2
*byteToNum || byteToNum(<byte>) || The number of a byte (0-255) || func
> put byteToNum(numToByte(200))
= 200
*numToByte || numToByte(<n>) || The byte of a number (0-255); numToChar is for text || func
> put byteToNum(numToByte(65))
= 65
*binaryEncode || binaryEncode(<format>, <value>, …) || Binary data from values: c C 1 byte, s S i I 2/4 bytes low byte first, n m N M 2/4 bytes high byte first, f d floating point, a A text, H h hexadecimal, B b bits, x a zero byte; a count or * after a letter || func
> put binaryDecode("H*", binaryEncode("n", 258), hex)
= 1
> put hex
= 0102
*binaryEncode array || binaryEncode(<format>, <array>) || An array as values, its elements one after another: binaryEncode("s*", tSamples) || func
> put binaryEncode("C*", [1, 2, 3]) into d
> put the number of bytes in d
= 3
*binaryDecode || binaryDecode(<format>, <data>, <var>, …) || Puts the values in binary data into variables (the letters of binaryEncode); gives how many it converted || func
> get binaryDecode("CC", binaryEncode("CC", 7, 9), a, b)
> put a + b
= 16
*base64Encode || base64Encode(<data>)  base64Decode(<text>) || Base 64 text of data (lines of 72 characters), and the data back || func
> put base64Encode("Hi")
= SGk=
> put base64Decode("SGk=")
= Hi
*compress || compress(<data>)  decompress(<data>) || gzip compression || func
> put decompress(compress("zebra"))
= zebra
*messageDigest || messageDigest(<data>, "SHA-256")  md5Digest(<data>)  sha1Digest(<data>) || The hash of data as bytes (binaryDecode("H*", …) gives hexadecimal) || func
> get binaryDecode("H*", md5Digest("abc"), hex)
> put hex
= 900150983cd24fb0d6963f7d28e17f72
*textEncode || textEncode(<text>, "UTF-8"|"Shift_JIS"|"MacRoman"|"native") || Text as the bytes of an encoding (return is CR in Mac encodings, LF in others) || func
> put the number of bytes in textEncode("日本", "UTF-8")
= 6
*textDecode || textDecode(<data>, "UTF-8"|"Shift_JIS"|"MacRoman"|"native") || Text from the bytes of an encoding (every line end becomes return) || func
> put textDecode(textEncode("Zebra", "UTF-8"), "UTF-8")
= Zebra
*byteOffset || byteOffset(<find>, <data> [, <skip>]) || Where bytes are in data (0 when they are not) || func
> put byteOffset("c", "abcd")
= 3
*imageToArray || imageToArray(<data>) || The pixels of PNG, JPEG, GIF, BMP or PICT data as rows of "r,g,b,a" (0-255), so px[y][x] counts from 1 at the top left || func
> put imageToArray(imageCreate(3, 2, "white")) into px
> put the number of elements of px && the number of elements of px[1]
= 2 3
*arrayToImage || arrayToImage(<pixels> [, "png"|"jpeg"|"gif"|"bmp"]) || Image file data from rows of "r,g,b" or "r,g,b,a" pixels || func
> put [["255,0,0", "0,0,255"]] into px
> put imageSize(arrayToImage(px))
= 2,1
*imageFilter || imageFilter(<data>, <script> [, <width>, <height>]) || Runs a pixel script (HyperZebraTalk on numbers) for every pixel: r, g, b, a are the pixel, x, y where it is, w, h the image's size; what r, g, b, a hold at the end is the new pixel || func
> put imageFilter(imageCreate(1, 1, "red"), "put 255 - r into r") into img
> put imageToArray(img) into px
> put px[1][1]
= 0,0,0,255
*pixel script || put 255 - r into r  get pixel <x>, <y>  red|green|blue|alpha|lum(<x>, <y>) || In imageFilter and the screenFilter: put, add, subtract, multiply, divide, if and repeat on numbers; get pixel takes another pixel, red(x, y) and the like read one || func
*imageCombine || imageCombine(<base>, <top> [, <x>, <y> [, "<mode>" [, <opacity>]]]) || Draws top on base with its top left at x,y; modes normal, add, subtract, multiply, screen, darken, lighten, difference, hue, color, saturation, luminosity; opacity 0-100 || func
*imageCreate || imageCreate(<width>, <height> [, "<colour>"]) || A new image, clear or of one colour (a name, #RRGGBB, #RRGGBBAA or r,g,b) || func
> put imageToArray(imageCreate(2, 2, "#0000FF")) into px
> put px[1][2]
= 0,0,255,255
*imageSize || imageSize(<data>) || The width and height of image data (width,height) || func
> put imageSize(imageCreate(4, 3, "red"))
= 4,3
*screenFilter || set the screenFilter to <script> || The card window is shown through a pixel script (as imageFilter's) until it is set to empty; the stack does not change || prop.global
*screenOverlay || set the screenOverlay to <data> || An image shown over the card window from its top left; empty removes it || prop.global
*export to variable || export paint|card|screen to <var> || The paint picture, the card with its parts, or the card window as it looks, as PNG data || cmd
*import paint data || import paint from <data> || Draws image data, or an array of pixels as imageToArray gives (the quickest way to show each frame of an animation), on the card picture (the background's while editing it) || cmd
*import overlay || import overlay from <pixelVariable> [at <x,y>] [size <width,height>] || Shows a snapshot of rectangular RGBA pixels without text or PNG conversion. Placement and bilinear scaling happen when drawing. Replaces the screenOverlay; set it to empty to clear. On the desktop the screenFilter also applies to this overlay. || cmd
""";
	private static final String DATA3="""
## 3d
*model3D || [card|bkgnd] model3D <n>  camera3D <n>  light3D <n>  node3D <n> || A node of the 3D space by number, "name" or id <n>: a model, camera or light (node3D: any kind) || obj
*scene3D || [card|bkgnd] scene3D <n>  create [card|bkgnd] scene3D [<name>]  the nodes of <scene3D>|<card> || A 3D space shown in a shape of the card (create makes one; it = its id); nodes: the names of its nodes, one a line || obj, cmd
*create model3D || create [card|bkgnd] model3D|camera3D|light3D [<name>] [in <scene3D>]  create model3D [<name>] from file <path>  create model3D [<name>] from asset|template3D <name>  create model3D [<name>] from preset <recipe> [with <params>]  create model3D [<name>] from mesh  create model3D [<name>] from obj <text> [with mtl <text>]  create model3D [<name>] from lathe|extrude|heightmap of <shape> || Adds a node to the 3D space, kept with the card (it = its id): a model from a glTF file, an asset, a template, a preset, OBJ text, a shape turned, pushed out or raised, or an empty mesh for scripts || cmd
*create template3D || create template3D [<name>] from model3D <model>  template3D <n> || A model's look and script kept by the stack: models made from it (create or spawn … from template3D) share its handlers; it = its id || cmd, obj
*create shader3D || create shader3D [<name>] with <text> || Makes a 3D shader of the stack from its text (it = its name); models use it through their shader || cmd
*duplicate model3D || duplicate model3D|camera3D|light3D|node3D <node>  delete <node> || Copies a node with what hangs from it (it = the copy's long id), or deletes one || cmd
*play animation || play animation [<clip>] of model3D <model> [looping]  stop animation [<clip>] of model3D <model> || Plays a model's animation clip from its start, once (then animationEnd3D) or looping, or stops it || cmd
*play at || play <sound> at <node> [looping]  play stop at <node>  the soundVolume|soundRange|sound3D of <node> || Plays a sound from a node in the 3D space, heard from the camera: the node's soundVolume (0 to 100) and soundRange (metres, 20) say how loud and how far, sound3D what it plays (done: nothing) || cmd
*export scene3D || export scene3D to file <path> || Writes the card's 3D space as a USDZ file (it lists what could not go in) || cmd
*camera || the camera|ambientColor|ambientIntensity|fog|antialias|gravity of <card>|<background> || The card's 3D space: its main camera's name, the ambient light (r,g,b and strength), fog (r,g,b,near,far or sky,near,far; none), smoothing of edges (1 to 4) and the gravity of its physics (x,y,z; 0,-9.81,0). A tween of the camera changes it at once and takes the picture from what it showed to what the new camera sees (both go on moving meanwhile) || prop.card, prop.bg
>! tween the camera of this card to "Shop" in 1.5 seconds
*sky3D || the sky3D|sunLight3D of <card>|<background> || The 3D sky: color r,g,b, gradient (three colours), day (sunHeight, sunAngle, haze, clouds, seed), night (stars, moon, milkyWay), space (stars, nebula), image (an asset) or cube (six pictures); sunLight3D: the directional light that follows the day sky's sun || prop.card, prop.bg
*position || the position|rotation|scale|quaternion|transform of <node>  the worldPosition|worldRotation of <node> || Where a node is (x,y,z metres from its parent), its turn (degrees about x,y,z, or a quaternion), its size (1 or x,y,z), position and quaternion together; world: in the whole space
*parent || the parent|children|nodeType|visible|pickable|attachBone|behavior of <node> || A node's parent (empty: the space itself) and children (one a line), what it is (model, camera, light, emitter), whether it is shown and can be clicked, the bone it is held at, its behavior
*sharedProperties || the sharedProperties|cardValues of <node> || A background node: which of position, rotation, scale and visible each card keeps its own of, and this card's own values (set to empty: the background's again) || prop.bg
*walkable || the walkable|obstacle|walking|walkSpeed|turnSpeed|walkRadius|walkStride|walkAnimation|idleAnimation|animationBlend of <model3D> || For walk3D: floors to walk on, things to go round, whether it walks now, speed (m/s, 1.4), turn (°/s, 540), radius (m, 0.3), stride (m), the clips while walking and standing, seconds to blend one clip into the next
*animations || the animations|animation|animationTime|animationSpeed|animationLooping|animationPlaying|animationDuration of <model3D> || A model's clips (one a line), the one set, its time and length in seconds, speed, whether it loops and whether it plays
*bones || the bones|handPose|gaze of <model3D> || A model's skeleton bones (one a line), a figure's hands (open, relaxed, grip, point, peace or thumbsup, with left or right) and where its eyes look (empty: ahead; lookAt sets it)
*primitive || the primitive|asset|file|recipe|seed|presetPart|open|spin|path3D of <model3D> || What a model is made of: a primitive (box, plane, sphere, cylinder or capsule and sizes), an asset or file, a preset's recipe and seed, the preset part it is, how open a door is (0 to 1), turns a second (wheels), a path's points (x,y,z lines)
*vertices || the vertices|triangles|normals|uvs of <model3D> || A mesh's data, a line each: vertices x,y,z, triangles a,b,c[,slot] of vertex numbers (from 1), normals x,y,z, uvs u,v
*metallic || the color|alpha|metallic|roughness|emissive|unlit|doubleSided|flat|toonSteps|outline|specular|castsShadow of <model3D> || How a model looks: colour (r,g,b), opacity (0 to 1), metal and roughness (0 to 1), glow (r,g,b), no lighting, both sides drawn, flat faces, toon steps (0 to 8), an outline (metres [, colour]), shine, and whether it casts a shadow
*normalTexture || the texture|normalTexture|occlusionTexture|emissiveTexture|roughnessTexture|cutout|textureSmooth|textureRepeat|mapping|mappingSize|textureFlow of <model3D> || Pictures laid on a model, alpha cutting holes instead of blending (cutout), smooth or sharp pixels, repeats (u,v), uv or triplanar mapping and its size (m), and a flow (u,v a second, as water)
*material3D || material3D <n>|"<name>" of <model3D>  the materials of <model3D> || A material slot of a model (materials: their names); its color, alpha, metallic, roughness, emissive, textures, cutout and shader go before the model's (empty: the model's again) || obj
*fieldOfView || the projection|fieldOfView|near|far|height|rect|layer of <camera3D> || A camera: perspective or orthographic, its view angle (degrees), the nearest and farthest it sees (m), the height it sees when orthographic, the part of the card it draws in (empty: all) and its drawing order (lower first)
*followTarget || the followTarget|following|followDistance|followPitch|followYaw|followOffset|followBehind|followLag|followTurnLag|followLookAhead|followDeadzone|followBounds of <camera3D> || A camera that follows a 3D object or a point x,y,z (empty: it stays), or several, one a line: it looks at the middle of them and goes as far back as it must to show them all (a second distance: no further). following: false sets it aside where it is (a script that places it does too), true takes it up again. Then the distance (m, 5), the angle down (°, 20) and round it (°, 0: from +Z), the point it looks at off the object (right,up,away; 0,1,0), going behind it (none, moving or front), the lag (0 to 0.99, 0.9; two: across, up), the turn lag (0.96), seconds to look ahead, a deadzone (m) and a box the point stays in (x1,y1,z1,x2,y2,z2)
>! set the followTarget of camera3D "Eye" to "Hero"
>! set the followBehind of camera3D "Eye" to "moving"
>! tween the followYaw of camera3D "Eye" by 90 in 0.4 seconds
*followAvoid || the followAvoid|followControl|followTurnSpeed of <camera3D> || A following camera that comes in before walls at once and goes back out slowly (false), and one the player turns round what it follows with the right stick (look x, look y) or a drag on the 3D space (false; no mouseUp after a drag) at these degrees a second round and up (150,100; below 0: the other way). With followBehind it goes behind again 2 seconds after
>! set the followAvoid of camera3D "Eye" to true
>! set the followControl of camera3D "Eye" to true
*view || the view|viewOffset of <camera3D> || A camera's place, turn and view angle at once: x,y,z,pitch,yaw,roll,fieldOfView (setting it sets a following camera aside; a tween goes the near way round). viewOffset: the same seven added to the picture only, the camera left where it is (a sway, a bob, a kick; not kept with the stack)
>! tween the view of camera3D "Eye" to "0,1.6,8,-10,0,0,40" in 2 seconds
>! set the viewOffset of camera3D "Eye" to "0,0,0,0,0,4,0"
*blocksCamera || the blocksCamera of <model3D> || Whether a following camera with followAvoid comes in before the model: auto (when it stands still, is not see-through and is 1 m or more), true or false. What the camera follows never counts
*lightType || the lightType|color|intensity|range|innerConeAngle|outerConeAngle|shadows|direction of <light3D> || A light: directional, point or spot, its colour and strength, how far it reaches (m), a spot's inner and outer cone (degrees), whether it casts shadows, and which way it points (read-only)
*emitter3D || [card|bkgnd] emitter3D <n>  the emitRate|duration|deleteWhenDone|emitShape|lifetime|speed|direction|spread|gravity|drag|wind|turbulence|size|color|opacity|spin|particle|particleFrames|facing|stretch|blend|lit|space|maxParticles|seed|nearFade|prewarm|collide|subEmitter|emitting|preset|particleCount|properties of <emitter> || A 3D particle emitter: how many a second and for how long, the shape they come from, their life, speed, way, spread, gravity, drag, wind and swirl, size, colour, opacity, spin, look (circle, spark, puff… or a picture), facing, blend, light, collisions and a sub-emitter || obj
*space3D || the space3D|position3D|rotation3D|scale3D|billboard|lit3D|castsShadow of <part> || A button, field or shape put in the 3D space (world; screen: on the card as usual): where it is (x,y,z), turned and sized, always facing the camera, lit, casting a shadow || prop.button, prop.field, prop.shape
## physics
*physics || the physics|mass|friction|bounce|damping|collider of <part>|<model3D> || A body: none, static, dynamic, kinematic or character (3D also cloth or soft), mass (kg), friction (0.5), bounce (0 to 1), slowing, and its collision shape (auto, box, circle, sphere, capsule, hull…); a part's (2D, the box2d extension) is not saved: set it in openCard || 3d
*angularVelocity || the velocity|angularVelocity|awake|force|torque of <part>|<model3D> || A body's speed (2D x,y px/s; 3D x,y,z m/s), its turning speed (2D degrees a second, clockwise), whether it is awake, and a push and a twist kept on at every step (empty: none) || 3d
*collisionGroup || the collisionGroup|collidesWith|trigger|occupants of <part>|<model3D> || The group a body is in (1 to 32) and the groups it hits (all, none or a list); a trigger lets things through and sends enterTrigger2D/3D and exitTrigger2D/3D; occupants: what is in a 3D trigger now || 3d
*turnToWalk || the turnToWalk of <model3D> || A character body turns its +Z the way its walk goes, at its turnSpeed (false: it keeps the way it faces) || 3d
*walk || the walk|grounded|keepUpright|stepHeight|maxSlope of <part>|<model3D> || A character body: its walking speed (2D px/s; 3D x,y,z m/s), whether it stands on something, kept from turning (2D), the step it climbs (m) and the steepest slope it walks up (degrees) || 3d
*joint || the joint|jointTo|jointPoint|jointAxis|jointLimits|jointMotor|jointSpring|jointBreak|jointValue of <part>|<model3D> || Ties a body to another (jointTo; empty: the world): fixed, hinge, slider, distance, ball (3D) or wheel (2D), at a point, along an axis, within limits, driven by a motor (speed,strength), springy (Hz[,damping]); 3D: the force that breaks it; 2D: its angle or travel now || 3d
*pinned || the pinned|stiffness|bendStiffness|pressure|thickness|wind of <model3D> || A cloth or soft body: what is held still (none, sides, corners or vertex numbers), stiffness and bending (0 to 1), a soft body's pressure (0 to 10), thickness (m) and the wind on it (x,y,z) || 3d
*gravity2D || the gravity2D|walls2D of <card> || The card's 2D physics: gravity (x,y px/s², 0,980) and walls round the card's four sides (true or false) || prop.card
## rtc
*rtcJoin || rtcJoin "<room>" [, "<my name>" [, "<server>"]] || Joins a room of other HyperZebras and web pages at a signaling server ("192.168.1.5:8747", "wss://example.com/rtc"; a web page finds its own): then each is connected directly with each. rtcJoined or rtcFailed follows || cmd
>! rtcJoin "Lobby", "Hanako", "192.168.1.5:8747"
*rtcHost || rtcHost "<room>" [, "<my name>" [, <port>]] || Opens a room on this computer (port 8747) and joins it; the others use rtcJoin with one of rtcAddress() || cmd
>! rtcHost "Lobby", "Taro"
>! put line 1 of rtcAddress() into field "Address"
*rtcInvite || rtcInvite ["<my name>"]  rtcAccept <code> [, "<my name>"] || A room without a server: rtcInvitation brings a code to send to one person, who answers with rtcAccept; rtcReply's code comes back into rtcAccept here || cmd
>! rtcInvite "Taro"
*rtcLeave || rtcLeave || Leaves the room (closing the stack does too) || cmd
>! rtcLeave
*rtcSend || rtcSend "<name>" [, <data> [, <to>]] || Sends data to everyone in the room, or to these ids: rtcMessage there, all of them and in order; up to 16 MB || cmd
>! rtcSend "chat", "Hello"
>! rtcSend "deal", "7,12,31", rtcHostID()
*rtcSendFast || rtcSendFast "<name>" [, <data> [, <to>]] || Sends without waiting for what was lost: for positions and the like sent many times a second (one may never come); up to 16000 bytes || cmd
>! rtcSendFast "pos", the loc of button "Ship"
*rtcSet || rtcSet "<key>", <value> || Sets a value of mine that everyone in the room sees, those who come later too: rtcChanged there, rtcGet reads it || cmd
>! rtcSet "color", "255,0,0"
*rtcMicrophone || rtcMicrophone "on"|"mute"|"off" [, "headphones"] || Talks to the room: the microphone on, silent or given back; "headphones" when no loudspeaker is heard by it (no echo suppression) || cmd
>! rtcMicrophone "on"
*rtcVolume || rtcVolume [<id>,] <0 to 100> || How loud someone's voice is, or all voices || cmd
>! rtcVolume 2, 50
*rtcPeers || rtcPeers() || The ids of the others in the room, a line each (an id is the number one joined with: 1, 2, 3…; the smallest is the host) || func
>! repeat for each line tID in rtcPeers()
>! put rtcName(tID) & return after field "Players"
>! end repeat
*rtcMe || rtcMe()  rtcHostID() || My own id, and the host's (who was in the room first; when they leave, the next): let the host decide what must be decided once || func
>! if rtcMe() = rtcHostID() then rtcSet "ball", "100,80"
*rtcName || rtcName(<id>) || Someone's name; an id may also be "me" or "host" || func
*rtcGet || rtcGet(<id>, "<key>") || A value someone set with rtcSet (empty: none) || func
>! put rtcGet("host", "ball") into tBall
*rtcState || rtcState()  rtcAddress() || Where the room stands: empty, joining, joined or reconnecting; and the addresses others use for this computer's rtcHost, a line each || func
*rtcLevel || rtcLevel([<id>]) || How loud someone's voice is now, 0 to 100; my own microphone's without an id || func
>! set the thumbPos of scroll bar "Voice" to rtcLevel(2)
*rtcPing || rtcPing(<id>)  rtcWaiting([<id>]) || The time to someone and back in milliseconds (empty: not known yet), and the bytes that still wait to be sent || func
## cmd
*export panorama3D || export panorama3D to file <path> [at <width>] [stereo] || A 360° picture of the 3D space from its main camera as a PNG file (2048 wide unless given; stereo: both eyes, the left over the right)
""";
	static final String DATA=String.join("", DATA1, DATA2, DATA3);
}

import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Beginner wording for script errors and Script Editor problems: what happened (one short sentence in the words of the
 * script, no grammar terms) and how to fix it (one concrete step, with a rewritten line where it helps). Where it is
 * shown is the caller's part (the error dialog names the object, handler and line; the editor marks the line).
 *
 * Keyed by the English template of the error (xTalkException.template(), ScriptLint's message), so that a translated
 * message or an inserted name never changes which help is found. Errors without an entry keep their own message.
 * The texts are translated with the contexts "error" (what) and "fix"; the Japanese catalog lists them (I18nTool finds
 * them there, since they are not passed to International.tc as literals).
 *
 * Writing rules for new entries: say what is missing or not found, never "invalid"/"illegal"; quote the script's own
 * word ({0}) rather than a grammar term (container, operator, argument, handler, XCMD, boolean); keep "what" to one
 * sentence of about 40 Japanese characters; give "fix" as an example line when one fits.
 */
final class ErrorHelp {
	private ErrorHelp(){}

	/** One error explained. fix may be null (none to give). */
	static final class Help {
		final String what;
		final String fix;
		Help(String what, String fix){ this.what = what; this.fix = fix; }
		/** "what" and "fix" on one line, for tooltips and status texts */
		String oneLine(){ return fix==null ? what : what+" "+fix; }
	}

	/** template → { what, fix, fix when a near name was found ({1} is that name) or null } */
	private static final Map<String,String[]> ENTRIES = new HashMap<String,String[]>();

	private static void add(String what, String fix, String fixWithSuggestion, String... templates){
		for(String t : templates) ENTRIES.put(t, new String[]{ what, fix, fixWithSuggestion });
	}

	static {
		//1. 数が必要(実行時)
		add("This needs a number, but the value is not one.",
			"Check what the value really is: answer it on the line before (for example answer x). Text in quotes is not a number.", null,
			"A number is required here");
		add("“{0}” is not a number, so it cannot be used here.",
			"Check what the value really is: answer it on the line before (for example answer x). Text in quotes is not a number.", null,
			"A number is required here: {0}");
		//2. 部品・カードが見つからない(実行時)
		add("There is no button named “{0}” here.",
			"Check the spelling of the name and that the button is on this card. For one on another card, add of card \"name\".", null,
			"No button named \"{0}\"");
		add("There is no field named “{0}” here.",
			"Check the spelling of the name and that the field is on this card. For a card field, write card field \"name\".", null,
			"No field named \"{0}\"");
		add("There is no button with ID {0} here.",
			"The button may have been deleted. Use its name instead: button \"name\".", null,
			"No button with id {0}");
		add("There is no field with ID {0} here.",
			"The field may have been deleted. Use its name instead: field \"name\".", null,
			"No field with id {0}");
		add("There is no card named “{0}” in this stack.",
			"Check the spelling of the card name (Card Info shows it), or go to it by number: go to card 2.", null,
			"No card named {0}");
		add("There is no card with ID {0} in this stack.",
			"The card may have been deleted. Use its name instead: go to card \"name\".", null,
			"No card with id {0}");
		add("Cannot find {0}.",
			"Check the spelling of the name and that it is on this card. For one on another card, add of card \"name\".", null,
			"Cannot identify object {0}");
		//3. 分からない言葉(実行時)
		add("HyperZebra does not know what “{0}” means here.",
			"If it is a command, check its spelling. If it is a variable, put a value into it first: put 0 into {0}.",
			"Did you mean “{1}”? If it is your own command, write on {0} … end {0} in this stack.",
			"Cannot interpret {0}");
		//4. 自分を呼び続けた(実行時)
		add("“{0}” kept calling itself and was stopped.",
			"Look inside on {0} for a line that leads back to {0} (directly or through send), and make it stop with an if.", null,
			"Too much handler recursion: {0} [{1}]");
		//5. put の値がない(編集中)
		add("There is nothing to put between put and into.",
			"Write the value after put: put \"Hello\" into field 1", null, "put needs a value before into.");
		add("There is nothing to put between put and after.",
			"Write the value after put: put \"Hello\" after field 1", null, "put needs a value before after.");
		add("There is nothing to put between put and before.",
			"Write the value after put: put \"Hello\" before field 1", null, "put needs a value before before.");
		//6. put の入れ先がない(編集中)
		add("Nothing comes after {0}, so there is no place to put it.",
			"Write a variable or a field after {0}: put 1 {0} total, or put 1 {0} field 1", null,
			"put … {0} needs a container.");
		//7. set の形(編集中)
		add("set needs to before the new value.",
			"For example: set the visible of button 1 to false", null,
			"set needs to: set [the] property [of object] to value.");
		add("set does not say what to change.",
			"Write what to change after set the: set the name of button 1 to \"OK\"", null,
			"set needs a property name.");
		add("Nothing comes after to, so there is no new value.",
			"Write the new value after to: set the textSize of field 1 to 18", null,
			"set … to needs a value.");
		//8. 記号の前後に何もない(編集中)
		add("Nothing comes before {0}.",
			"Write a value before {0}, or remove {0}.", null,
			"Operator {0} has no value before it.");
		add("Nothing comes after {0}.",
			"Write what comes after {0}, or remove {0}. A line that ends with {0} has nothing to join.", null,
			"Operator {0} has no value after it.");
		//9. pass の名前(編集中)
		add("The name after pass is not the name of this on.",
			"Write the name of the on it is in: pass {0}", null,
			"pass must name this handler: pass {0}.");
		//10. 見つからない命令・関数(編集中)
		add("“{0}” is not a command of this stack or of HyperZebraTalk.",
			"Check its spelling. If it is your own command, write on {0} … end {0}.",
			"Did you mean “{1}”?",
			"No handler, XCMD or built-in command named \"{0}\" was found (typo?).");
		add("“{0}()” is not a function of this stack or of HyperZebraTalk.",
			"Check its spelling. If it is your own function, write function {0} … end {0}.",
			"Did you mean “{1}”?",
			"No function handler, XFCN or built-in function named \"{0}\" was found (typo?).");
		//11. if の組み合わせ(編集中)
		add("This if has no end if.",
			"Add end if after the last line that belongs to this if.", null,
			"Multi-line if statement is not closed with end if.");
		add("This end if has no if before it.",
			"Remove it, or check that the if above ends with then.", null,
			"end if has no matching if.");
		add("This else has no if before it.",
			"Put else after an if \u2026 then. Check the if above, or remove an extra end if before else.", null,
			"else has no matching if.");
		add("This then has no if before it.",
			"Write then on the if line or on the line right after it: if x > 1 then", null,
			"then has no matching if.");
		//12. repeat の組み合わせ(編集中)
		add("This repeat has no end repeat.",
			"Add end repeat after the last line to repeat.", null,
			"repeat is not closed with end repeat.");
		add("This end repeat has no repeat before it.",
			"Remove it, or check the repeat line above.", null,
			"end repeat has no matching repeat.");
		add("repeat with needs a variable, a start and an end.",
			"For example: repeat with i = 1 to 10", null,
			"repeat with requires 'variable = start to end'.");
		//13. on … end(編集中)
		add("on {0} has no end {0}.",
			"Add end {0} as its last line.", null,
			"Handler \"{0}\" is not closed with end {0}.");
		add("This end does not say end {0}.",
			"Use the same name as the on it closes: end {0}", null,
			"Expected end {0}.");
		//14. " と () の閉じ忘れ(編集中)
		add("A text started with \" is not closed on this line.",
			"Write \" at the end of the text too: put \"Hello\" into x", null,
			"String literal is not closed.");
		add("This ( has no ) after it.",
			"Write ) where it ends: put round(x) into y", null,
			"Opening parenthesis is not closed.");
		add("This ) has no ( before it.",
			"Remove the extra ), or write ( where it starts.", null,
			"Closing parenthesis has no matching opening parenthesis.");
		//15. if の形(編集中)
		add("if needs then after what it checks.",
			"For example: if x > 10 then", null,
			"if statement requires then.");
		add("There is nothing to check between if and then.",
			"Write what to check: if the hilite of button 1 then", null,
			"if statement requires a condition.");
		//16. 命令の後が空(編集中)
		add("{0} alone does not say what to do.",
			"Write after {0} what it works on. The HyperZebraTalk reference has examples of {0}.", null,
			"{0} needs more words.");
		//17. 続く言葉が足りない(実行時)
		add("This command needs more words after it.",
			"Write after the command what it works on. The HyperZebraTalk reference shows how to write it.", null,
			"An argument is required");
		//18. ないプロパティ(実行時)
		add("{0} has no property named \u201C{1}\u201D.",
			"Check the spelling of {1}. Common ones are name, visible, location and textSize.",
			"Did you mean \u201C{2}\u201D?",
			"Cannot understand property {1} of {0}");
		//19. ないメニュー(実行時)
		add("There is no menu named \u201C{0}\u201D.",
			"Check that the name is the same as in the menu bar. For your own menu, make it first: create menu \"{0}\"", null,
			"No such menu: {0}");
		add("There is no menu item named \u201C{0}\u201D.",
			"Write it exactly as it appears in the menu. Keep any \u2026 at the end: doMenu \"Open Stack\u2026\"", null,
			"No such menu item: {0}");
		//20. 値の数が合わない(実行時)
		add("{0} got a different number of values than it needs.",
			"Write it in this form: {1}", null,
			"Wrong number of arguments for {0}: {1}");
		//21. 位置(2つの数)が必要(実行時)
		add("This needs a place on the card: two numbers, across and down.",
			"Write two numbers with a comma between them: set the loc of button 1 to 100,200", null,
			"Coordinates are required here");
		//22. 視覚効果の名前(実行時)
		add("HyperZebraTalk does not know this visual effect.",
			"Check the spelling. For example: visual effect dissolve, visual effect wipe left, visual effect barn door open", null,
			"Cannot understand the visual effect");
		//23. 色の書き方(実行時)
		add("A color needs three numbers: red, green and blue.",
			"Write three numbers from 0 to 255 with commas: 255,0,0 is red.", null,
			"Color must be specified as r,g,b");
		add("A number of this color is too small or too big.",
			"Each of the three numbers goes from 0 to 255: 255,0,0 is red.", null,
			"Color components must be between 0 and 255");
		//24. ないスタック(実行時)
		add("There is no stack named \u201C{0}\u201D.",
			"Check the stack's name and that its file is in the same folder as this stack.", null,
			"No such stack: {0}");
		//25. ない背景・ウインドウ・部品(実行時)
		add("That background is not in this stack.",
			"Check its name (Background Info shows it), or use its number: go to bg 1", null,
			"No such background");
		add("There is no window named \u201C{0}\u201D.",
			"Check the name in the window's title bar. A window must be open before you use it.", null,
			"No such window: {0}");
		add("There is no part {0} on this card.",
			"Check the number or name. Part numbers count buttons and fields together, starting at 1.", null,
			"No such part: {0}");
		//26. 比べる値がない(実行時)
		add("Nothing comes before {0}.",
			"Write the value to compare before {0}: if x {0} 10 then", null,
			"Missing value to the left of {0}");
		add("Nothing comes after the comparison.",
			"Write the value to compare after it: if x < 10 then", null,
			"Invalid comparison operator");
		//27. exit と next(編集中)
		add("exit does not say what to leave.",
			"Write one of these: exit repeat / exit {0} / exit to HyperCard", null,
			"exit must be followed by repeat, {0} or to HyperCard.");
		add("next only works as next repeat.",
			"To go on to the next turn of a repeat, write next repeat.", null,
			"next must be next repeat.");
		add("{0} repeat is not inside a repeat.",
			"Move it between repeat and end repeat, or remove it.", null,
			"{0} repeat is outside a repeat block.");
		//28. repeat の形(編集中)
		add("repeat does not say how many times.",
			"Write the number of times: repeat 5 times", null,
			"repeat needs a count.");
		add("Nothing comes after to in repeat with.",
			"Write where to stop: repeat with i = 1 to 10", null,
			"repeat with has no end value after to.");
		add("Nothing comes after repeat {0}.",
			"Write what to check: repeat {0} x < 10", null,
			"repeat {0} requires a condition.");
		add("There are other words before repeat on this line.",
			"Put repeat at the start of a new line.", null,
			"repeat must start its own line.");
		//29. send の形(編集中)
		add("send does not say what message to send.",
			"Write the message in quotes: send \"mouseUp\" to button 1", null,
			"send needs a message.");
		add("Nothing comes after to, so send has nowhere to send it.",
			"Write the button, field or card to send it to: send \"mouseUp\" to button 1", null,
			"send \u2026 to needs an object.");
		//30. 値だけの行と空の ( )(編集中)
		add("This line is only a value, so nothing is done with it.",
			"Start the line with a command: put x + 1 into x", null,
			"A statement must start with a command; this line is only a value.");
		add("There is nothing inside ( ).",
			"Write a value inside, or remove the ( ).", null,
			"Empty parentheses.");
		//31. どの部品か分からない(実行時)
		add("This does not say clearly which part or card it means.",
			"Write the kind and then the name or number: button \"OK\", field 2, card \"Menu\"", null,
			"Cannot understand an object");
		add("set does not say which part to change.",
			"Write of and the part after the property: set the name of button 1 to \"OK\"", null,
			"Cannot identify the object to change with set");
		//32. カードか背景が必要(実行時)
		add("This needs a card or a background.",
			"Write card or bg before its name or number: go to card \"Menu\", the name of bg 1", null,
			"A card or background is required here", "A card or a background is required here");
		//33. set と the の後(実行時)
		add("set is missing words.",
			"Write it this way: set the visible of button 1 to false", null,
			"Cannot understand set");
		add("Nothing comes after the.",
			"Write what to read after the: the name of button 1", null,
			"Missing property name after the");
		//34. go の行き先(実行時)
		add("go does not say where to go.",
			"For example: go to next card, go to card \"Menu\", go to stack \"Home\"", null,
			"Cannot understand go");
		//35. and / or / not には true か false(実行時)
		add("and works only with true or false.",
			"Put a comparison on each side: if x > 1 and y < 5 then", null,
			"and requires boolean values (true/false)");
		add("or works only with true or false.",
			"Put a comparison on each side: if x < 1 or x > 9 then", null,
			"or requires boolean values (true/false)");
		add("not works only with true or false.",
			"Write a comparison after not: if not (x > 1) then", null,
			"not requires a boolean value (true/false)");
		//36. ファイルが開けない(実行時)
		add("HyperZebra was not allowed to open the file {0}.",
			"Allow access when HyperZebra asks, or use a file in this stack's folder.", null,
			"File access was denied: {0}");
		add("The file could not be read ({0}).",
			"Check that the file is still there and is not open in another program.", null,
			"Could not read file: {0}");
		//37. スタックが開けない(実行時)
		add("The stack \u201C{0}\u201D could not be opened.",
			"Check that the file is a stack. Open it from the File menu to see why it does not open.", null,
			"Cannot open stack: {0}");
		//38. 足し算・引き算・掛け算・割り算の形(編集中)
		add("add needs to and a place to add into.",
			"For example: add 1 to total", null,
			"add needs the form: add value to container.");
		add("subtract needs from and a place to subtract from.",
			"For example: subtract 1 from total", null,
			"subtract needs the form: subtract value from container.");
		add("multiply needs by and the number to multiply by.",
			"For example: multiply total by 2", null,
			"multiply needs the form: multiply container by value.");
		add("divide needs by and the number to divide by.",
			"For example: divide total by 2", null,
			"divide needs the form: divide container by value.");
		//39. on の名前・余分な end・if の形(編集中)
		add("There is no name after on.",
			"Write the name of the message after on: on mouseUp", null,
			"Handler name is missing.");
		add("This end does not close any on.",
			"HyperCard skips this line, so you can remove it.", null,
			"end has no matching handler.");
		add("This if is not written in a form HyperZebraTalk knows.",
			"Write if \u2026 then and the command on one line, or if \u2026 then, the lines below it, and end if.", null,
			"Invalid if structure.");
		//40. global と wait の形(編集中)
		add("The names after global need commas between them.",
			"For example: global score, lives", null,
			"global expects variable names separated by commas.");
		add("Nothing comes after wait {0}.",
			"Write what to wait for: wait {0} the mouseClick", null,
			"wait {0} needs a condition.");
		//41. 印のついたカード・選択がない(実行時)
		add("No cards are marked.",
			"Mark cards first, for example: mark card 1, or mark all cards", null,
			"No marked cards");
		add("Nothing is selected.",
			"Select something first, for example: select line 1 of field 1", null,
			"No selection");
		//42. URL が取れない(実行時)
		add("The page could not be fetched ({0}).",
			"Check the address and the network connection. Try the same address in a web browser.", null,
			"Could not fetch URL: {0}");
		//43. 画像ではない(実行時)
		add("{0} was not given a picture.",
			"Give it PNG, JPEG, GIF, BMP or PICT data, for example: URL \"binfile:picture.png\"", null,
			"{0}: not image data (PNG, JPEG, GIF, BMP or PICT)");
		add("This file is not a picture HyperZebra can read.",
			"Use a PNG, JPEG, GIF, BMP or PICT file.", null,
			"Could not read the file as an image");
		//44. import paint / export paint の形(実行時)
		add("import paint needs from file.",
			"For example: import paint from file \"picture.png\"", null,
			"import paint requires from file");
		add("export paint needs to file.",
			"For example: export paint to file \"picture.png\"", null,
			"export paint requires to file");
		add("Nothing comes after from file.",
			"Write the file name in quotes: import paint from file \"picture.png\"", null,
			"Cannot understand import paint from file");
		add("import does not say what to import.",
			"For example: import paint from file \"picture.png\"", null,
			"Cannot understand import");
		//45. 四角(4つの数)が必要(実行時)
		add("This needs a rectangle: four numbers for left, top, right and bottom.",
			"Write four numbers with commas: set the rect of button 1 to 10,10,110,40", null,
			"A rectangle is required here");
		//46. 配列が必要(実行時)
		add("This needs an array (values stored under keys), not a single value.",
			"Put values into it under keys first: put 10 into score[\"Tom\"]", null,
			"An array or a dictionary is required");
		//47. is among と計算の記号(実行時)
		add("is among does not say what to look among.",
			"For example: if \"b\" is among the items of \"a,b,c\" then", null,
			"Invalid among operator");
		add("Nothing comes after {0}.",
			"Write the value after {0}. For example: put x * 2 into y, or if x begins with \"a\" then", null,
			"Invalid {0} operator");
		//48. スタイルと模様(実行時)
		add("HyperZebraTalk does not know this style name.",
			"Check the spelling. For buttons, for example: opaque, rectangle, roundRect, checkBox, radioButton", null,
			"Cannot understand this style");
		add("There is no pattern with that number.",
			"Patterns are numbered 1 to 40: set the pattern to 12", null,
			"No such pattern");
		//49. パネル(実行時)
		add("There is no panel named \u201C{0}\u201D.",
			"Check the panel's name, or make it first: create panel \"{0}\"", null,
			"There is no panel named {0}");
		add("A panel template can only go into a card or a background.",
			"Name a card or a background as the place it goes, such as this card or bg 1.", null,
			"A panel template is inserted into a card or a background");
		//会話(DIALOGUE-SPEC-ja.md)
		add("There is no dialogue named “{0}”.",
			"Check the name, or write it outside on … end: dialogue \"{0}\" … end dialogue. It is looked for in this script, then on the card, the background and the stack.", null,
			"There is no dialogue named {0}", "There is no dialogue named \"{0}\" in this stack");
		add("This card has no window for the dialogue: a panel named “{0}”.",
			"Make one with Objects > New Dialogue Window. One on the background serves all its cards.", null,
			"There is no panel {0} for the dialogue on this card. Make one with Objects > New Dialogue Window");
		add("This line of the dialogue cannot be read.",
			"Start a line of talk with the speaker and a colon: Guard: Halt. One without a speaker starts with a colon, a statement with !", null,
			"This line of the dialogue cannot be read. A line is name: text, : text, & text, - a choice, ! HyperZebraTalk, => a dialogue, choose or end choose");
		add("A script cannot wait for a dialogue.",
			"The dialogue goes on only after the running script has ended. Write what comes next in the dialogue, or in on dialogueDone.", null,
			"A handler cannot wait for a dialogue, which goes on only after it. Write what comes next in the dialogue, or in on dialogueDone");
		//50. close とメニュー名(実行時)
		add("close does not say what to close.",
			"For example: close window \"Tools\", or close file \"notes.txt\"", null,
			"Cannot understand close");
		add("The name of the menu is missing.",
			"Write the menu's name after menu: disable menu \"Edit\"", null,
			"Missing menu name");
		//51. 実行時の end if 忘れ
		add("This if has no end if.",
			"Add end if after the last line that belongs to this if.", null,
			"Cannot find end if");
		//52. 関数の書き方(実行時)
		add("HyperZebraTalk cannot read this function call.",
			"Write the name with ( ) after it, or with the in front: round(x), the date", null,
			"Cannot understand this function");
		//53. ないファイル(実行時)
		add("There is no file at {0}.",
			"Check the file name and the folder. A name without a folder means this stack's folder.", null,
			"No such file: {0}");
		//54. repeat の数(実行時)
		add("repeat with needs whole numbers for the start and the end.",
			"For example: repeat with i = 1 to 10. Check what the values really are with answer.", null,
			"repeat with requires integer bounds");
		add("The repeat count \u201C{0}\u201D is not a number.",
			"Write a number, or a variable that holds one: repeat 5 times", null,
			"The repeat count is not a number: {0}");
		//55. set の to と of の後(実行時)
		add("set needs to before the new value.",
			"For example: set the visible of button 1 to false", null,
			"set requires to");
		add("Nothing comes after of.",
			"Write the part after of: the name of button 1", null,
			"Missing object name after of");
		//56. 点・整数・1文字(実行時)
		add("This needs a point: two numbers with a comma between them.",
			"For example: click at 100,200", null,
			"A point is required here");
		add("This needs a whole number.",
			"Use a number without a decimal point, or round it first: round(x)", null,
			"An integer is required here");
		add("\u201C{0}\u201D is not a single character.",
			"Write just one character: set the itemDelimiter to \";\"", null,
			"A single character is required here: {0}");
		//57. click と drag の位置(実行時)
		add("Nothing comes after click at.",
			"Write where to click: click at 100,200", null,
			"Missing coordinates for click at");
		add("click does not say where to click.",
			"Write where to click: click at 100,200", null,
			"Cannot understand click");
		add("Nothing comes after drag from.",
			"Write where to start and where to stop: drag from 10,10 to 100,100", null,
			"Missing coordinates for drag from");
		add("drag needs from and where to start.",
			"Write where to start and where to stop: drag from 10,10 to 100,100", null,
			"Missing from");
		add("Nothing comes after to in drag.",
			"Write where to start and where to stop: drag from 10,10 to 100,100", null,
			"Missing coordinates for drag to");
		add("drag needs to and where to stop.",
			"Write where to start and where to stop: drag from 10,10 to 100,100", null,
			"Missing to");
		//58. choose tool(実行時)
		add("choose does not say which tool.",
			"For example: choose browse tool, or choose pencil tool", null,
			"Cannot understand choose");
		add("The tool number must be from 1 to 18.",
			"For example: choose tool 1 is the browse tool.", null,
			"choose tool requires an integer from 1 to 18");
		add("There is no tool named \u201C{0}\u201D.",
			"Check the spelling. For example: choose browse tool, or choose pencil tool", null,
			"No such tool: \"{0}\"");
		//59. and / or の片側が空(実行時)
		add("Something is missing on one side of or.",
			"Put a comparison on each side: if x < 1 or x > 9 then", null,
			"Invalid or operator");
		add("Something is missing on one side of and.",
			"Put a comparison on each side: if x > 1 and y < 5 then", null,
			"Invalid and operator");
		//60. lock・unlock・ask・select・read・beep の形(実行時)
		add("lock does not say what to lock.",
			"For example: lock screen", null,
			"Cannot understand lock");
		add("unlock does not say what to unlock.",
			"For example: unlock screen, or unlock screen with visual effect dissolve", null,
			"Cannot understand unlock");
		add("ask does not say what to ask.",
			"Write the question in quotes: ask \"What is your name?\"", null,
			"Cannot understand ask");
		add("select does not say what to select.",
			"For example: select line 1 of field 1, or select button 1", null,
			"Cannot understand select");
		add("read needs from file.",
			"For example: read from file \"notes.txt\" until eof", null,
			"Cannot understand read");
		add("beep needs a whole number of beeps.",
			"For example: beep 3", null,
			"beep requires an integer");
		//61. 変数の名前(実行時)
		add("The variable name \u201C{0}\u201D has characters other than letters and digits.",
			"Use only letters and digits: myScore, total2", null,
			"Variable name must contain only letters and digits: {0}");
		add("The variable name \u201C{0}\u201D does not start with a letter.",
			"Put a letter first: score1 instead of 1score", null,
			"Variable name must start with a letter: {0}");
		add("The variable name is missing.",
			"Write a name made of letters: put 0 into score", null,
			"Missing variable name");
		//62. send・push・mark の相手(実行時)
		add("send cannot find where to send the message.",
			"Check the name of the part or card after to: send \"mouseUp\" to button \"OK\"", null,
			"Cannot identify the object to send the message to");
		add("push cannot find that card.",
			"For example: push this card, or push card \"Menu\"", null,
			"Cannot identify the card to push");
		add("{0} does not say which card.",
			"Write a card after {0}: {0} this card, or {0} card 3", null,
			"Cannot identify the card for {0}");
		//63. sort の形(実行時)
		add("sort cannot read \u201C{0}\u201D.",
			"For example: sort lines of field 1, or sort cards by field \"Name\"", null,
			"Cannot understand sort: {0}");
		//64. start using / stop using(実行時)
		add("start needs using and a stack.",
			"For example: start using stack \"Tools\"", null,
			"Cannot understand start");
		add("stop needs using and a stack.",
			"For example: stop using stack \"Tools\"", null,
			"Cannot understand stop");
		//65. カードのコピー・ペースト(実行時)
		add("The card could not be pasted ({0}).",
			"Copy the card again, then paste it into a stack that is open.", null,
			"Cannot paste card: {0}");
		add("The card could not be copied ({0}).",
			"Go to the card you want to copy, then try again.", null,
			"Cannot copy card: {0}");
		//66. 部品とフィールド(実行時)
		add("delete cannot find that part.",
			"Check its name or number: delete button \"OK\"", null,
			"Cannot identify the part to delete");
		add("part does not say which one.",
			"Write its number or name after part: part 3", null,
			"Cannot understand part");
		add("This does not say clearly which field it means.",
			"Write the name or number after field: field \"Name\", or card field 2", null,
			"Cannot understand a field");
		add("This field does not scroll.",
			"Make it a scrolling field first: set the style of field 1 to scrolling", null,
			"Not a scrolling field.");
		add("{0} can only be set on a field.",
			"Use a field: set the {0} of field 1 to \u2026", null,
			"{0} can only be set on fields");
		//67. 値の数と種類(実行時)
		add("This needs two values.",
			"Write two values with a comma between them: max(3, 5)", null,
			"Two arguments are required");
		add("{0} needs a number.",
			"Write a number such as 10, or a variable that holds one.", null,
			"{0} requires a number");
		add("{0} needs a whole number of 1 or more.",
			"Write a whole number such as 3.", null,
			"{0} requires a positive integer");
		//68. is within と is a(実行時)
		add("The point for is within is not two numbers ({0}).",
			"Write a point and a rectangle: if the mouseLoc is within the rect of button 1 then", null,
			"Invalid point for the within operator: {0}");
		add("The rectangle for is within is not four numbers ({0}).",
			"Write a point and a rectangle: if the mouseLoc is within the rect of button 1 then", null,
			"Invalid rectangle for the within operator: {0}");
		add("is a cannot check for \u201C{0}\u201D.",
			"Use number, integer, point, rect, date or logical: if x is a number then", null,
			"Cannot use {0} with the is not a operator");
		//69. メニュー項目(実行時)
		add("menuItem needs of menu.",
			"For example: disable menuItem 1 of menu \"Edit\"", null,
			"menuItem requires of menu");
		add("There is no such menu item.",
			"Write it exactly as it appears in the menu. Keep any \u2026 at the end: doMenu \"Open Stack\u2026\"", null,
			"No such menu item");
		//70. スクリプトを開く edit(実行時)
		add("edit does not say what to edit.",
			"For example: edit the script of button 1", null,
			"Cannot understand edit");
		add("edit the script needs of and a part.",
			"For example: edit the script of button 1", null,
			"edit requires of");
		add("Nothing comes after of.",
			"For example: edit the script of button 1", null,
			"Cannot understand edit of");
		add("edit cannot find that part.",
			"Check the name or number: edit the script of button \"OK\"", null,
			"Cannot identify the object to edit");
		add("This stack's scripts are protected and cannot be opened.",
			"Whoever made the stack turned this off in Protect Stack. If it is your stack, turn it back on there.", null,
			"This stack's scripts cannot be viewed (cantPeek)");
		//71. カード・背景・スタックに値は入らない(実行時)
		add("A card cannot hold a value the way a field or a variable does.",
			"Put it into a field or a variable instead: put x into field 1 of card 2", null,
			"A card cannot be used as a container");
		add("A background cannot hold a value the way a field or a variable does.",
			"Put it into a field or a variable instead: put x into field 1 of card 2", null,
			"A background cannot be used as a container");
		add("A stack cannot hold a value the way a field or a variable does.",
			"Put it into a field or a variable instead: put x into field 1 of card 2", null,
			"A stack cannot be used as a container");
		//72. 位置・大きさを変えられないもの(実行時)
		add("loc cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set loc on this object?");
		add("left cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set left on this object?");
		add("top cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set top on this object?");
		add("topleft cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set topleft on this object?");
		add("rect cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set rect on this object?");
		add("visible cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set visible on this object?");
		//73. answer・get・show・hide・find・type・wait の後が空(実行時)
		add("answer does not say what to do.",
			"For example: answer \"Hello\" with \"OK\"", null,
			"Cannot understand answer");
		add("get does not say what to do.",
			"For example: get the name of button 1", null,
			"Cannot understand get");
		add("show does not say what to do.",
			"For example: show button 1", null,
			"Cannot understand show");
		add("hide does not say what to do.",
			"For example: hide field 1", null,
			"Cannot understand hide");
		add("find does not say what to do.",
			"For example: find \"apple\"", null,
			"Cannot understand find");
		add("type does not say what to do.",
			"For example: type \"Hello\"", null,
			"Cannot understand type");
		add("wait does not say what to do.",
			"For example: wait 2 seconds", null,
			"Cannot understand wait");
		//74. enable・disable・create・send・do の後が空(実行時)
		add("enable does not say what to do.",
			"For example: enable button 1", null,
			"Cannot understand enable");
		add("disable does not say what to do.",
			"For example: disable menuItem 1 of menu \"Edit\"", null,
			"Cannot understand disable");
		add("create does not say what to do.",
			"For example: create menu \"Tools\"", null,
			"Cannot understand create");
		add("send does not say what to do.",
			"For example: send \"mouseUp\" to button 1", null,
			"Cannot understand send");
		add("do does not say what to do.",
			"For example: do \"beep\"", null,
			"Cannot understand do");
		//75. 足し算などの形(実行時、編集中と同じ文)
		add("add needs to and a place to add into.",
			"For example: add 1 to total", null,
			"Cannot understand add");
		add("subtract needs from and a place to subtract from.",
			"For example: subtract 1 from total", null,
			"Cannot understand subtract");
		add("multiply needs by and the number to multiply by.",
			"For example: multiply total by 2", null,
			"Cannot understand multiply");
		add("divide needs by and the number to divide by.",
			"For example: divide total by 2", null,
			"Cannot understand divide");
		//76. ファイルの読み書き(実行時)
		add("read from file does not say which file.",
			"Write the file name in quotes: read from file \"notes.txt\" until eof", null,
			"Missing filename in read from file");
		add("read does not say how much to read.",
			"Add until or for: read from file \"notes.txt\" until eof, or read from file \"notes.txt\" for 10", null,
			"read requires until or for");
		add("write needs to file.",
			"For example: write \"Hello\" to file \"notes.txt\"", null,
			"write requires to file");
		add("write does not say what to write.",
			"For example: write \"Hello\" to file \"notes.txt\"", null,
			"Cannot understand write");
		add("The file could not be read ({0}).",
			"Open the file first: open file \"notes.txt\". Check that the file is not locked.", null,
			"Error reading from file: {0}");
		add("The file could not be written ({0}).",
			"Open the file first: open file \"notes.txt\". Check that the file is not locked.", null,
			"Error writing to file: {0}");
		add("The file could not be closed ({0}).",
			"Check that the file was opened with open file and is still there.", null,
			"Cannot close file: {0}");
		//77. スタックの保存(実行時)
		add("save does not say which stack.",
			"For example: save this stack, or save this stack as \"Copy.hzb\"", null,
			"Cannot identify the stack to save");
		add("Another stack can only be saved with as and a file name.",
			"For example: save stack \"Tools\" as \"Tools copy.hzb\"", null,
			"save requires as <filename>");
		add("This stack cannot be saved where it is.",
			"Save a copy somewhere else: save this stack as \"Copy.hzb\"", null,
			"This stack cannot be saved");
		add("Nothing comes after save as.",
			"Write the new file name in quotes: save this stack as \"Copy.hzb\"", null,
			"Missing destination for save as");
		add("A file cannot be made there, because a folder has that name.",
			"Use a different file name: put x into URL \"file:notes.txt\"", null,
			"Can't create that file.");
		//78. repeat・exit・next・pass・end(実行時、編集中と同じ文)
		add("This repeat has no end repeat.",
			"Add end repeat after the last line to repeat.", null,
			"Cannot find end repeat");
		add("repeat with needs a variable, a start and an end.",
			"For example: repeat with i = 1 to 10", null,
			"repeat with requires a start value and to");
		add("repeat with needs a variable, a start and an end.",
			"For example: repeat with i = 1 to 10", null,
			"Cannot understand the arguments to repeat with");
		add("Nothing comes after to in repeat with.",
			"Write where to stop: repeat with i = 1 to 10", null,
			"repeat with requires an end value");
		add("next only works as next repeat.",
			"To go on to the next turn of a repeat, write next repeat.", null,
			"Cannot understand next");
		add("if needs then after what it checks.",
			"For example: if x > 10 then", null,
			"An if statement requires then");
		add("exit does not say what to leave.",
			"Write exit repeat, exit to HyperCard, or exit and the name of this on.", null,
			"Cannot understand exit");
		add("The name after pass is not the name of this on.",
			"Write pass and the name of the on it is in: pass mouseUp", null,
			"Cannot understand pass");
		add("This end is in the wrong place.",
			"Check that each if, repeat and on has its own end, in the right order.", null,
			"Misplaced end");
		//79. 式の書き方(実行時)
		add("Nothing comes after -.",
			"Write a number after -: put x - 1 into x", null,
			"Missing value after -");
		add("Nothing comes after not.",
			"Write what to turn around after not: if not (x > 1) then", null,
			"Missing value after not");
		add("This ( has no ) after it.",
			"Write ) where it ends: put round(x) into y", null,
			"Missing matching parenthesis");
		add("This ( has no ) after it.",
			"Write ) where it ends: put round(x) into y", null,
			"Invalid (");
		add("\u201C{0}\u201D and \u201C{1}\u201D cannot be compared as numbers.",
			"Compare numbers with < and >, or text with = and is: if x = \"abc\" then", null,
			"Cannot compare nonnumeric values: {0} and {1}");
		add("\u201C{0}\u201D is a HyperZebraTalk word, so it cannot be a variable name.",
			"Use another name, such as my{0} or the{0}Value.", null,
			"A reserved word cannot be used as a variable name: {0}");
		//80. 見つからない・もうある(実行時)
		add("There is no such card.",
			"Check the spelling of the card name (Card Info shows it), or go to it by number: go to card 2.", null,
			"No such card");
		add("There is no such menu.",
			"Check that the name is the same as in the menu bar.", null,
			"No such menu");
		add("There is no stack named \u201C{0}\u201D.",
			"Check the stack's name and that its file is in the same folder as this stack.", null,
			"Stack does not exist: {0}");
		add("There is no window named \u201C{0}\u201D.",
			"Check the name in the window's title bar. A window must be open before you use it.", null,
			"Window does not exist: {0}");
		add("There is no movie named \u201C{0}\u201D.",
			"Check the name, and play the movie before you control it: play movie \"intro\"", null,
			"Movie does not exist: {0}");
		add("There is already a menu named \u201C{0}\u201D.",
			"Use another name, or add items to the menu that is there: put \"Item\" after menu \"{0}\"", null,
			"Menu already exists: {0}");
		//81. 部品の種類に合わない設定(実行時)
		add("autoSelect can only be set on a field.",
			"Use a field: set the autoSelect of field 1 to \u2026", null,
			"autoSelect can only be set on fields");
		add("autoTab can only be set on a field.",
			"Use a field: set the autoTab of field 1 to \u2026", null,
			"autoTab can only be set on fields");
		add("dontWrap can only be set on a field.",
			"Use a field: set the dontWrap of field 1 to \u2026", null,
			"dontWrap can only be set on fields");
		add("fixedLineHeight can only be set on a field.",
			"Use a field: set the fixedLineHeight of field 1 to \u2026", null,
			"fixedLineHeight can only be set on fields");
		add("multipleLines can only be set on a field.",
			"Use a field: set the multipleLines of field 1 to \u2026", null,
			"multipleLines can only be set on fields");
		add("showLines can only be set on a field.",
			"Use a field: set the showLines of field 1 to \u2026", null,
			"showLines can only be set on fields");
		add("wideMargins can only be set on a field.",
			"Use a field: set the wideMargins of field 1 to \u2026", null,
			"wideMargins can only be set on fields");
		add("lockText can only be set on a field.",
			"Use a field: set the lockText of field 1 to \u2026", null,
			"lockText can only be set on fields");
		add("columnWidths can only be set on a field.",
			"Use a field: set the columnWidths of field 1 to \u2026", null,
			"columnWidths can only be set on fields");
		add("columnNames can only be set on a field.",
			"Use a field: set the columnNames of field 1 to \u2026", null,
			"columnNames can only be set on fields");
		add("outlineLevel can only be set on a field.",
			"Use a field: set the outlineLevel of field 1 to \u2026", null,
			"outlineLevel can only be set on fields");
		add("autoHilite can only be set on a button.",
			"Use a button: set the autoHilite of button 1 to \u2026", null,
			"autoHilite can only be set on buttons");
		add("showName can only be set on a button.",
			"Use a button: set the showName of button 1 to \u2026", null,
			"showName can only be set on buttons");
		add("titleWidth can only be set on a button.",
			"Use a button: set the titleWidth of button 1 to \u2026", null,
			"titleWidth can only be set on buttons");
		add("textAlign can only be set on a button or a field.",
			"Use a button or a field: set the textAlign of field 1 to \u2026", null,
			"textAlign can only be set on buttons or fields");
		add("textFont can only be set on a button or a field.",
			"Use a button or a field: set the textFont of field 1 to \u2026", null,
			"textFont can only be set on buttons or fields");
		add("textHeight can only be set on a button or a field.",
			"Use a button or a field: set the textHeight of field 1 to \u2026", null,
			"textHeight can only be set on buttons or fields");
		add("textSize can only be set on a button or a field.",
			"Use a button or a field: set the textSize of field 1 to \u2026", null,
			"textSize can only be set on buttons or fields");
		add("textStyle can only be set on a button or a field.",
			"Use a button or a field: set the textStyle of field 1 to \u2026", null,
			"textStyle can only be set on buttons or fields");
		//82. これには変えられない設定(実行時)
		add("left cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set left on this object");
		add("top cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set top on this object");
		add("right cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set right on this object");
		add("bottom cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set bottom on this object");
		add("topleft cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set topleft on this object");
		add("loc cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set loc on this object");
		add("rect cannot be changed on this.",
			"Use a part on the card, such as a button or a field: set the loc of button 1 to 100,100", null,
			"Cannot set rect on this object");
		add("visible cannot be changed on this.",
			"Use it on a button or a field: set the visible of button 1 to \u2026", null,
			"Cannot set visible on this object");
		add("hilite cannot be changed on this.",
			"Use it on a button or a field: set the hilite of button 1 to \u2026", null,
			"Cannot set hilite on this object");
		add("style cannot be changed on this.",
			"Use it on a button or a field: set the style of button 1 to \u2026", null,
			"Cannot set style on this object");
		add("enabled cannot be changed on this.",
			"Use it on a button or a menu item: set the enabled of button 1 to false", null,
			"Cannot set enabled on this object");
		//83. URL とファイル(実行時)
		add("This is not a web address HyperZebra can use.",
			"Write the whole address, starting with https://: put URL \"https://example.com\" into x", null,
			"Invalid URL");
		add("HyperZebra was not allowed to open {0}.",
			"Allow network access when HyperZebra asks, or in this stack's settings.", null,
			"URL access was denied: {0}");
		add("The page took too long to answer ({0} ms).",
			"Check the network connection and try again later.", null,
			"Fetching URL took too long ({0} ms)");
		add("The file could not be read ({0}).",
			"Check that the file is still there and is not open in another program.", null,
			"Cannot read the file: {0}");
		add("The file could not be written ({0}).",
			"Check that the folder exists and that the file is not locked.", null,
			"Cannot write the file: {0}");
		add("The file {0} is too large to read at once.",
			"Read it in parts: read from file \"big.txt\" for 10000", null,
			"The file is too large: {0}");
		add("put into URL can only write to a file on this computer.",
			"Use file: or binfile: in the address: put x into URL \"file:notes.txt\"", null,
			"put into URL writes only file: and binfile: URLs");
		//84. to がない(実行時、既出の文)
		add("set needs to before the new value.",
			"For example: set the visible of button 1 to false", null,
			"set without to");
		add("Nothing comes after to, so send has nowhere to send it.",
			"Write the button, field or card to send it to: send \"mouseUp\" to button 1", null,
			"Cannot understand send to");
		//85. 値の種類(実行時)
		add("This needs true or false.",
			"Write true or false, or a comparison: set the visible of button 1 to true", null,
			"A boolean is required here");
		add("{0} needs true or false.",
			"For example: set the {0} to true", null,
			"{0} requires true or false");
		add("{0} needs a number.",
			"Write a number such as 10, or a variable that holds one.", null,
			"Specify a number for {0}");
		add("\u201C{0}\u201D is less than 0, but this needs 0 or more.",
			"Use a number of 0 or more, such as 10.", null,
			"A nonnegative number is required here: {0}");
		add("textAlign must be left, center or right.",
			"For example: set the textAlign of field 1 to center", null,
			"textAlign requires left, center or right");
		add("userLevel must be a whole number from 1 to 5.",
			"For example: set the userLevel to 5", null,
			"userLevel requires an integer from 1 to 5");
		add("itemDelimiter must be one character.",
			"Write just one character: set the itemDelimiter to \";\"", null,
			"itemDelimiter requires a single character");
		//86. 背景とスタック(実行時)
		add("There is no background named \u201C{0}\u201D.",
			"Check its name (Background Info shows it), or use its number: go to bg 1", null,
			"No background named {0}");
		add("There is no background with ID {0}.",
			"The background may have been deleted. Use its name instead: go to bg \"name\"", null,
			"No background with id {0}");
		add("That background has no cards.",
			"Make a card with it first: go to a card of that background and choose New Card.", null,
			"No cards in that background");
		add("This needs a background or a stack.",
			"Write bg or stack before its name: the name of bg 1, the name of this stack", null,
			"A background or stack is required here");
		add("go stack does not say which stack.",
			"Write the stack's name in quotes: go to stack \"Home\"", null,
			"Missing stack name in go stack");
		//87. sort・find・type の後が空(実行時)
		add("sort does not say what to do.",
			"For example: sort lines of field 1", null,
			"Cannot understand sort");
		add("sort does not say what to sort.",
			"For example: sort lines of field 1", null,
			"Missing container to sort");
		add("Nothing comes after sort by.",
			"Write what to sort by: sort cards by field \"Name\"", null,
			"Missing expression after sort by");
		add("find does not say what to look for.",
			"Write the text in quotes: find \"apple\"", null,
			"Missing search text for find");
		add("type does not say what to type.",
			"Write the text in quotes: type \"Hello\"", null,
			"Missing text to type");
		//88. start using / stop using(実行時、既出の文)
		add("start needs using and a stack.",
			"For example: start using stack \"Tools\"", null,
			"Cannot understand start using");
		add("start needs using and a stack.",
			"For example: start using stack \"Tools\"", null,
			"start using requires a stack");
		add("start needs using and a stack.",
			"For example: start using stack \"Tools\"", null,
			"Cannot understand start using stack");
		add("stop needs using and a stack.",
			"For example: stop using stack \"Tools\"", null,
			"Cannot understand stop using");
		add("stop needs using and a stack.",
			"For example: stop using stack \"Tools\"", null,
			"stop using requires a stack");
		add("stop needs using and a stack.",
			"For example: stop using stack \"Tools\"", null,
			"Cannot understand stop using stack");
		//89. select(実行時)
		add("select text needs a field.",
			"For example: select text of field 1", null,
			"select text requires a field");
		add("Text can only be selected in a field or a pop-up button.",
			"For example: select line 2 of field 1", null,
			"Text can only be selected in fields and pop-up buttons");
		add("The field does not have that many lines.",
			"Check how many lines the field has: the number of lines of field 1", null,
			"The line to select is outside the field");
		add("The part to select is past the end of the field's text.",
			"Check how many lines the field has: the number of lines of field 1", null,
			"The chunk to select is outside the field");
		add("Line numbers start at 1.",
			"For example: select line 1 of field 1", null,
			"The line to select must be at least 1");
		//90. pop・visual・doMenu・play・close の後が空(実行時)
		add("pop does not say what to do.",
			"For example: pop card", null,
			"Cannot understand pop");
		add("visual does not say what to do.",
			"For example: visual effect dissolve", null,
			"Cannot understand visual");
		add("domenu does not say what to do.",
			"For example: doMenu \"Next\"", null,
			"Cannot understand domenu");
		add("play does not say what to do.",
			"For example: play \"boing\"", null,
			"Cannot understand play");
		add("close file does not say what to do.",
			"For example: close file \"notes.txt\"", null,
			"Cannot understand close file");
		add("close window does not say what to do.",
			"For example: close window \"Tools\"", null,
			"Cannot understand close window");
		add("push only works with a card, a background or a stack.",
			"For example: push this card", null,
			"push supports only cards, backgrounds and stacks");
		//91. read from file / write to file(実行時)
		add("read needs from file.",
			"For example: read from file \"notes.txt\" until eof", null,
			"Cannot understand read from");
		add("read from file does not say which file.",
			"Write the file name in quotes: read from file \"notes.txt\" until eof", null,
			"Cannot understand read from file");
		add("read does not say how much to read.",
			"Add until or for: read from file \"notes.txt\" until eof, or read from file \"notes.txt\" for 10", null,
			"Cannot understand read from file until");
		add("read does not say how much to read.",
			"Add until or for: read from file \"notes.txt\" until eof, or read from file \"notes.txt\" for 10", null,
			"Cannot understand read from file for");
		add("Nothing comes after at.",
			"Write the position to start at: read from file \"notes.txt\" at 10 for 5", null,
			"Cannot understand read from file at");
		add("write does not say what to write.",
			"For example: write \"Hello\" to file \"notes.txt\"", null,
			"Cannot understand write to file");
		add("Nothing comes after at.",
			"Write the position to start at: write \"x\" to file \"notes.txt\" at 10", null,
			"Cannot understand write to file at");
		add("The place in the file could not be found.",
			"Open the file first: open file \"notes.txt\". Check that the file is not locked.", null,
			"Cannot get the file position");
		//92. convert(実行時)
		add("convert does not say what to do.",
			"For example: convert the date to seconds", null,
			"Cannot understand convert");
		add("convert needs to and a format.",
			"For example: convert the date to seconds", null,
			"Missing to in convert");
		add("convert does not say what to convert.",
			"For example: convert the date to seconds", null,
			"Missing value to convert");
		add("convert cannot change it to \u201C{0}\u201D.",
			"Use a format such as seconds, dateItems, short date, long date or abbreviated time.", null,
			"Cannot understand conversion in convert to: {0}");
		add("convert does not know that format.",
			"Use a format such as seconds, dateItems, short date, long date or abbreviated time.", null,
			"Cannot understand conversion in convert to");
		add("convert does not know the format \u201C{0}\u201D.",
			"Use a format such as seconds, dateItems, short date, long date or abbreviated time.", null,
			"Cannot understand the format in convert from: {0}");
		add("convert can take at most two formats, such as a date and a time.",
			"For example: convert x to long date and long time", null,
			"convert to supports at most two formats");
		add("convert can take at most two formats, such as a date and a time.",
			"For example: convert x to long date and long time", null,
			"convert from supports at most two formats");
		//93. arrowKey・functionKey・controlKey(実行時)
		add("arrowKey needs left, right, up or down.",
			"For example: arrowKey left", null,
			"Cannot understand arrowKey");
		add("arrowKey needs left, right, up or down.",
			"For example: arrowKey left", null,
			"arrowKey requires left, right, up or down");
		add("functionKey needs a key number.",
			"For example: functionKey 1", null,
			"Missing functionKey number");
		add("functionKey needs a key number.",
			"For example: functionKey 1", null,
			"functionKey requires an integer");
		add("There is no function key {0}; use 1 to 15.",
			"For example: functionKey 1", null,
			"functionKey must be between 1 and 15: {0}");
		add("The function key number must be from 1 to 24.",
			"For example: functionKey 1", null,
			"functionKey must be between 1 and 24");
		add("controlKey needs a character code.",
			"For example: controlKey 65", null,
			"Missing controlKey character code");
		add("controlKey needs a character code.",
			"For example: controlKey 65", null,
			"controlKey requires a valid character code");
		//94. mark cards(実行時)
		add("mark cards by needs finding.",
			"For example: mark cards by finding \"apple\" in field 1", null,
			"mark cards by must be followed by finding");
		add("Nothing comes after finding.",
			"For example: mark cards by finding \"apple\" in field 1", null,
			"Missing search text in mark cards by finding");
		add("in needs a field after it.",
			"For example: mark cards by finding \"apple\" in field 1", null,
			"mark cards by finding \u2026 in requires a field");
		add("Nothing comes after where.",
			"Write what to check: mark cards where field 1 is empty", null,
			"Missing expression in mark cards where");
		add("There is no marked card number {0}.",
			"Count the marked cards first: the number of marked cards", null,
			"No marked card at position {0}");
		add("A marked card is chosen by its number.",
			"For example: go to marked card 2", null,
			"A marked card must be specified by number");
		//95. sort cards(実行時)
		add("sort cards does not say which stack or background.",
			"For example: sort cards of this stack by field \"Name\"", null,
			"Cannot identify the stack/background to sort");
		add("sort cards does not say which stack or background.",
			"For example: sort cards of this stack by field \"Name\"", null,
			"sort cards requires a stack or background");
		add("sort cards needs by and what to sort by.",
			"Write what to sort by: sort cards by field \"Name\"", null,
			"sort cards requires by <expression>");
		//96. [ ] と { } の値(実行時)
		add("A [ or { is not closed.",
			"Close it with ] or }: put [1, 2, 3] into x", null,
			"Missing closing bracket in collection");
		add("There is an empty place between two commas.",
			"Remove the extra comma: put [1, 2, 3] into x", null,
			"Collection contains an empty element");
		add("Each item in { } needs a key and a value.",
			"For example: put {name: \"Tom\", score: 10} into p", null,
			"A dictionary requires key: value");
		add("[ ] only works on an array.",
			"Put values into it under keys first: put 10 into score[\"Tom\"]", null,
			"Index access requires an array or a dictionary");
		add("\u201C{0}\u201D cannot be a position in a list; use 1 or more.",
			"For example: put x[1] into y", null,
			"Array index must be an integer of at least 1: {0}");
		add("The position in the list is too large.",
			"Use a smaller number, or use a key instead: x[\"name\"]", null,
			"Array index is too large");
		add("This value is not an array HyperZebra can read.",
			"Make it again with [ ] or { }: put [1, 2, 3] into x", null,
			"Invalid collection data");
		//97. is in・contains・is a・^ と比べる式(実行時)
		add("Nothing comes after is in.",
			"Write the text to look in: if \"a\" is in \"cat\" then", null,
			"Invalid is in operator");
		add("Nothing comes after is not in.",
			"Write the text to look in: if \"a\" is in \"cat\" then", null,
			"Invalid is not in operator");
		add("Nothing comes after contains.",
			"Write the text to look for: if x contains \"a\" then", null,
			"Invalid contains operator");
		add("Nothing comes after is a.",
			"Use number, integer, point, rect, date or logical: if x is a number then", null,
			"Invalid is a operator");
		add("Nothing comes after is not a.",
			"Use number, integer, point, rect, date or logical: if x is a number then", null,
			"Invalid is not a operator");
		add("is a cannot check for \u201C{0}\u201D.",
			"Use number, integer, point, rect, date or logical: if x is a number then", null,
			"Cannot use {0} with the is a operator");
		add("Nothing comes after ^.",
			"Write the power after ^: put 2 ^ 3 into x", null,
			"Invalid ^ operator");
		add("Nothing comes before is not.",
			"Write the value to check before is not: if x is not empty then", null,
			"Missing value to the left of is not");
		add("Something is missing on one side of this comparison.",
			"Write a value on each side: if x = 5 then", null,
			"Invalid comparison expression");
		//98. create とメニュー(実行時)
		add("create menu does not say which name.",
			"For example: create menu \"Tools\"", null,
			"Cannot understand create menu");
		add("create stack does not say which name.",
			"For example: create stack \"My Stack\"", null,
			"Cannot understand create stack");
		add("create folder does not say which name.",
			"For example: create folder \"Pictures\"", null,
			"Cannot understand create folder");
		add("with background needs a background.",
			"For example: create stack \"New\" with background 1", null,
			"with background requires a background");
		add("create can make a menu, a stack, a button or a field.",
			"For example: create menu \"Tools\"", null,
			"create supports menu and stack (HyperZebra extensions: button/field)");
		add("delete menuItem needs of menu.",
			"For example: delete menuItem 1 of menu \"Tools\"", null,
			"delete menuItem requires of menu");
		add("with needs menuMessages after it.",
			"For example: put \"Hello\" after menu \"Tools\" with menuMessages \"sayHello\"", null,
			"with must be followed by menuMessages");
		add("There are {1} menu items but {0} menuMessages.",
			"Give one message for each item, separated by commas.", null,
			"The number of menuMessages ({0}) differs from the number of menu items ({1})");
		//99. 数と時間(実行時)
		add("print does not say what to print.",
			"For example: print this card", null,
			"Missing object to print");
		add("print card from needs to.",
			"For example: print card from 0,0 to 200,100", null,
			"print card from requires to");
		add("The place after print card from is not two numbers.",
			"For example: print card from 0,0 to 200,100", null,
			"Cannot understand the coordinates in print card from");
		add("The card count \u201C{0}\u201D is not a number.",
			"Write a number: show 5 cards", null,
			"The card count for print \u2026 cards is not a number: {0}");
		add("The card count \u201C{0}\u201D is not a number.",
			"Write a number: show 5 cards", null,
			"The card count for show \u2026 cards is not a number: {0}");
		add("The card count must be 1 or more.",
			"Write a number: show 5 cards", null,
			"The card count for print \u2026 cards must be at least 1: {0}");
		add("The card count must be 1 or more.",
			"Write a number: show 5 cards", null,
			"The card count for show \u2026 cards must be at least 1: {0}");
		add("The wait time \u201C{0}\u201D is not a number.",
			"For example: wait 2 seconds", null,
			"The wait duration is not a number: {0}");
		add("The move time \u201C{0}\u201D is not a number.",
			"Write a number, such as 2.", null,
			"The move duration is not a number: {0}");
		add("The delay for send is not a number.",
			"For example: send \"tick\" to me in 60 ticks", null,
			"The delay of send is not a number");
		add("The number of beeps must be 0 or more.",
			"For example: beep 3", null,
			"The beep count must be at least 0");
		//100. 関数の値・hide/move・answer・URL(実行時)
		add("{0} needs a value after it.",
			"Write what it works on after of: the {0} of field 1", null,
			"Missing argument for {0}");
		add("Nothing comes after the.",
			"Write what to read after the: the name of button 1", null,
			"Missing function name after the");
		add("The values given to {0} cannot be read.",
			"Put the values in ( ) with commas: {0}(1, 2)", null,
			"Cannot understand the arguments of {0}");
		add("From the third value on, {0} needs variable names.",
			"Write variable names there: {0}(text, pattern, a, b)", null,
			"Arguments from the third onward to {0} must be variable names");
		add("\u201C{0}\u201D is not a part or card HyperZebraTalk can find.",
			"Write the kind and then the name or number: button \"OK\", field 2, card \"Menu\"", null,
			"Cannot understand object {0}");
		add("hide cannot find that part.",
			"Check the name or number: hide button \"OK\"", null,
			"Cannot identify the object to hide");
		add("move cannot find that part.",
			"Check the name or number: move button 1 to 100,100", null,
			"Cannot identify the object to move");
		add("move needs to and a place.",
			"Check the name or number: move button 1 to 100,100", null,
			"Use move <object> to <point>");
		add("answer can show at most three buttons.",
			"For example: answer \"Save?\" with \"Yes\" or \"No\" or \"Cancel\"", null,
			"answer supports at most three buttons");
		add("get URL does not say which address.",
			"For example: get URL \"https://example.com\"", null,
			"get URL requires a URL");
		add("put URL needs into and where to put it.",
			"For example: put URL \"https://example.com\" into x", null,
			"put URL requires into and a destination");
		//101. 表・アウトラインのフィールド(実行時)
		add("selectedPath can only be set on an outline field.",
			"For example: set the selectedPath of field 1 to \"1,2\"", null,
			"selectedPath can only be set on outline (outlineStyle) fields");
		add("selectedPath is only for outlines made from JSON.",
			"For an outline made with indents, use selectedLine: set the selectedLine of field 1 to 3", null,
			"selectedPath is for JSON outlines (use selectedLine for indented outlines)");
		add("{0} can only be set on a table or outline field.",
			"Make the field a table first: set the tableStyle of field 1 to true", null,
			"{0} can only be set on table (tableStyle) or outline (outlineStyle) fields");
		add("selectedColumn can only be set on a table field.",
			"Make the field a table first: set the tableStyle of field 1 to true", null,
			"selectedColumn can only be set on table (tableStyle) fields");
		add("Column numbers start at 1.",
			"For example: set the selectedColumn of field 1 to 2", null,
			"selectedColumn requires a column number of at least 1");
		add("outlineLevel must be 0 or more.",
			"For example: set the outlineLevel of line 2 of field 1 to 1", null,
			"outlineLevel must be at least 0");
		add("There is no item \u201C{0}\u201D.",
			"Check the item's number or name. Items are counted from 1.", null,
			"No such item: {0}");
		//102. その種類にしかない設定(実行時)
		add("sharedText can only be set on a background field.",
			"For example: set the sharedText of bg field 1 to true", null,
			"sharedText can only be set on background fields");
		add("sharedHilite can only be set on a background button.",
			"For example: set the sharedHilite of bg button 1 to false", null,
			"sharedHilite can only be set on background buttons");
		add("partNumber can only be set on a button or a field.",
			"For example: set the partNumber of button 1 to 3", null,
			"partNumber can only be set on buttons and fields");
		add("dontSearch can only be set on a card, a background or a field.",
			"For example: set the dontSearch of field 1 to true", null,
			"dontSearch can only be set on cards, backgrounds or fields");
		add("marked can only be set on a card.",
			"For example: set the marked of this card to true", null,
			"marked can only be set on cards");
		add("cantPeek can only be set on a stack.",
			"For example: set the cantPeek of this stack to true", null,
			"cantpeek can only be set on stacks");
		add("cantAbort can only be set on a stack.",
			"For example: set the cantAbort of this stack to true", null,
			"cantabort can only be set on stacks");
		add("cantDelete can only be set on a stack, a card or a background.",
			"For example: set the cantDelete of this card to true", null,
			"cantDelete can only be set on stacks, cards and backgrounds");
		add("cantModify can only be set on a stack, a card or a background.",
			"For example: set the cantModify of this stack to true", null,
			"cantModify can only be set on stacks, cards and backgrounds");
		add("showPict can only be set on a card or a background.",
			"For example: set the showPict of this card to false", null,
			"showPict can only be set on cards and backgrounds");
		add("An icon can only be set on a button.",
			"For example: set the icon of button 1 to 1000", null,
			"Icons can only be set on buttons");
		add("There is no icon with that number or name.",
			"Check the number in the button's Icon dialog: set the icon of button 1 to 1000", null,
			"No such icon");
		add("A part's number cannot be set directly.",
			"Use partNumber instead: set the partNumber of button 1 to 3", null,
			"Cannot change number (use partNumber)");
		//103. 読み取り先の種類(実行時)
		add("Fields have no enabled.",
			"To lock the text, use lockText: set the lockText of field 1 to true", null,
			"Fields have no enabled property (use lockText)");
		add("Fields have no enabled.",
			"To lock the text, use lockText: set the lockText of field 1 to true", null,
			"Cannot set enabled on a field (use lockText)");
		add("lockText can only be read from a field.",
			"For example: the lockText of field 1", null,
			"lockText can only be read from fields");
		add("showPict can only be read from a card or a background.",
			"For example: the showPict of this card", null,
			"showPict can only be read from cards and backgrounds");
		add("owner can only be read from a card or a window.",
			"For example: the owner of this card", null,
			"owner is available only for cards and windows");
		add("selectedText can only be read from a field or a pop-up button.",
			"For example: the selectedText of field 1", null,
			"selectedText/selectedLine requires a field or pop-up button");
		add("Text can only be kept in a button or a field.",
			"For example: put \"Hello\" into field 1", null,
			"Text can only be stored in buttons and fields");
		add("The {0} of part of a text can only be changed in a field.",
			"For example: the textStyle of word 2 of field 1", null,
			"A chunk's {0} can only be changed in a field");
		add("The {0} of part of a text can only be read from a field.",
			"For example: the textStyle of word 2 of field 1", null,
			"A chunk's {0} can only be read from a field");
		add("It does not say which field to read {0} from.",
			"Add of and the field: the {0} of line 1 of field 1", null,
			"Cannot identify the field to get {0} from");
		//104. 設定の書き方(実行時)
		add("numberFormat needs a format.",
			"For example: set the numberFormat to \"0.00\"", null,
			"numberFormat requires a format");
		add("This numberFormat is not made of 0, # and a point.",
			"For example: set the numberFormat to \"0.00\"", null,
			"Invalid numberFormat");
		add("printMargins needs four whole numbers: left, top, right and bottom.",
			"For example: set the printMargins to 36,36,36,36", null,
			"printMargins requires four integers (left,top,right,bottom)");
		add("printMargins numbers must be 0 or more.",
			"For example: set the printMargins to 36,36,36,36", null,
			"printMargins requires nonnegative integers");
		add("bottomRight needs a point: two numbers.",
			"For example: set the bottomRight of button 1 to 200,100", null,
			"bottomRight requires coordinates");
		add("rect needs four numbers: left, top, right and bottom.",
			"Write four numbers with commas: set the rect of button 1 to 10,10,110,40", null,
			"rect requires four coordinates");
		add("{0} needs three numbers: red, green and blue.",
			"Write three numbers from 0 to 255 with commas: 255,0,0 is red.", null,
			"{0} must be specified as r,g,b");
		add("textFont needs a font name.",
			"For example: set the textFont of field 1 to \"Helvetica\"", null,
			"textFont requires a font name");
		add("textSize must be 1 or more.",
			"For example: set the textSize of field 1 to 14", null,
			"textSize must be at least 1");
		add("{0} needs {1} numbers.",
			"Write the numbers with commas between them.", null,
			"{0} requires {1} numbers");
		//105. ビヘイビア(実行時)
		add("A behavior needs a name.",
			"For example: create behavior \"Draggable\"", null,
			"A behavior needs a name");
		add("A behavior's name cannot contain \" or a new line.",
			"Use letters and digits: create behavior \"Draggable\"", null,
			"Behavior names cannot contain quotes or returns");
		add("There is already a behavior named \u201C{0}\u201D.",
			"Use another name, or use the behavior that is there.", null,
			"There is already a behavior named {0}");
		add("The behavior \u201C{0}\u201D is still used by {1}.",
			"Remove it from those parts first: set the behavior of button 1 to empty", null,
			"Behavior {0} is still used by {1}");
		add("There is no behavior named \u201C{0}\u201D.",
			"Check the name, or make it first: create behavior \"{0}\"", null,
			"No such behavior: {0}");
		//106. JSON と変換の関数(実行時)
		add("The JSON text has a mistake near character {0} ({1}).",
			"Check the JSON text. Keys need quotes, and commas go between items: {\"name\": \"Tom\"}", null,
			"Invalid JSON (position {0}): {1}");
		add("This needs a JSON object, written with { }.",
			"For example: {\"name\": \"Tom\", \"score\": 10}", null,
			"A JSON object is required");
		add("JSONValue needs JSON with { } or [ ] as its first value.",
			"For example: JSONValue(\"{\\\"name\\\": \\\"Tom\\\"}\", \"name\")", null,
			"The first argument to JSONValue must be an object or array");
		add("JSONValue needs two values: the JSON text and a key.",
			"For example: JSONValue(\"{\\\"name\\\": \\\"Tom\\\"}\", \"name\")", null,
			"JSONValue requires two arguments: a JSON string and a key");
		add("{0} can make the outside of the JSON an object or an array, but not “{1}”.",
			"Write \"object\", \"array\" or empty: ArrayToJSON(tData, \"array\")", null,
			"{0} requires object, array or empty: {1}");
		add("The JSON text is too large.",
			"Split it into smaller pieces.", null,
			"JSON is too large");
		add("base64Decode was not given base 64 text.",
			"Give it text made by base64Encode: base64Decode(base64Encode(\"Hello\"))", null,
			"base64Decode: not base 64 data");
		add("decompress was not given compressed data.",
			"Give it data made by compress: decompress(compress(x))", null,
			"decompress: not compressed data");
		add("messageDigest does not know \u201C{0}\u201D.",
			"Use md5, sha1 or sha256: messageDigest(x, \"sha256\")", null,
			"messageDigest: unknown digest {0}");
		add("This text is not URL-encoded.",
			"Give it text made by urlEncode: urlDecode(urlEncode(\"a b\"))", null,
			"That is not a URL-encoded text");
		add("baseConvert was given a number that does not fit its base.",
			"For example: baseConvert(\"FF\", 16, 10)", null,
			"Invalid number for baseConvert");
		//107. 関数の値と正規表現(実行時)
		add("replaceText needs three values: the text, a pattern and the new text.",
			"For example: replaceText(\"a-b-c\", \"-\", \"+\")", null,
			"replaceText requires three arguments: a string, a regular expression and replacement text");
		add("localizedText needs a text, and may take values to fill in.",
			"For example: localizedText(\"Good morning\")", null,
			"localizedText requires a text and optional values for {1}, {2}\u2026");
		add("{0} needs a web address.",
			"For example: {0}(\"https://example.com\")", null,
			"{0} requires a URL");
		add("There is no disk named \u201C{0}\u201D.",
			"Check the disk's name, or that it is still connected.", null,
			"No such disk: {0}");
		add("{0} needs a number here, but got \u201C{1}\u201D.",
			"Check what the value really is: answer it on the line before (for example answer x). Text in quotes is not a number.", null,
			"{0}: a number is required here: {1}");
		add("The search pattern is too complicated.",
			"Make the pattern simpler, or shorten the text it searches.", null,
			"Regular expression is too complex");
		add("The pattern search took too long and was stopped.",
			"Make the pattern simpler, or shorten the text it searches.", null,
			"Regular expression matching was interrupted");
		//108. データとカードのコピー(実行時)
		add("the data needs a dictionary of keys and values.",
			"Use a dictionary: set the data of this card to {score: 100}", null,
			"the data requires a dictionary");
		add("the data needs a dictionary of keys and values.",
			"Use a dictionary: set the data of this card to {score: 100}", null,
			"the data requires a dictionary (such as {score: 100}), a JSON object, or empty");
		add("That card has no data yet.",
			"Data is kept only after something is stored: set the data of this card to {score: 100}", null,
			"No data file for the card with that id");
		add("That background has no data yet.",
			"Data is kept only after something is stored: set the data of this card to {score: 100}", null,
			"No data file for the background with that id");
		add("There is no card to copy.",
			"Go to the card you want to copy, then try again.", null,
			"No card to copy");
		add("There is no copied card to paste.",
			"Copy a card first: doMenu \"Copy Card\"", null,
			"No card to paste");
		add("There is no open stack to paste into.",
			"Open a stack first, then paste.", null,
			"No destination to paste into");
		//109. URL の取得(実行時)
		add("The web server answered with error {0}.",
			"Check the address and the network connection. Try the same address in a web browser.", null,
			"Could not fetch URL (HTTP {0})");
		add("The page sent HyperZebra on to other pages too many times.",
			"Check the address and the network connection. Try the same address in a web browser.", null,
			"Too many redirects");
		add("The page is larger than 16 MB.",
			"Fetch a smaller file, or download it in a web browser.", null,
			"URL content is too large (16 MB limit)");
		add("The page is larger than {0} bytes.",
			"Fetch a smaller file, or download it in a web browser.", null,
			"URL content is too large ({0} bytes at most)");
		add("The page's text uses an encoding HyperZebra does not know ({0}).",
			"Read it as data instead: put URL \"binfile:picture.png\" into x", null,
			"Unknown character encoding: {0}");
		add("The page is not text.",
			"Read it as data instead: put URL \"binfile:picture.png\" into x", null,
			"Cannot read URL content as text");
		add("Fetching the page was stopped.",
			"Try again. If you pressed Command-period, that stops it too.", null,
			"Fetching URL was interrupted");
		add("The address {0} cannot be opened here.",
			"Use put URL to read it into a variable: put URL \"https://example.com\" into x", null,
			"Cannot open URL: {0}");
		//110. そのほかの命令(実行時)
		add("cancel does not say what to do.",
			"For example: cancel 1", null,
			"Cannot understand cancel");
		add("replace does not say what to do.",
			"For example: replace \"a\" with \"b\" in field 1", null,
			"Cannot understand replace");
		add("reset does not say what to do.",
			"For example: reset paint", null,
			"Cannot understand reset");
		add("request does not say what to do.",
			"For example: request \"x\" from program \"Finder\"", null,
			"Cannot understand request");
		add("reply does not say what to do.",
			"For example: reply \"OK\"", null,
			"Cannot understand reply");
		add("request needs from program.",
			"For example: request \"x\" from program \"Finder\"", null,
			"request requires from program");
		add("with message does not say which message.",
			"For example: load URL \"https://example.com\" with message \"loaded\"", null,
			"load \u2026 with message needs a message name");
		add("HyperZebra cannot run scripts in \u201C{0}\u201D.",
			"Use HyperTalk or AppleScript: do x as AppleScript", null,
			"Unsupported script language \"{0}\" (HyperTalk / AppleScript)");
		add("ask file cannot be used here.",
			"Use answer file to choose a file to open.", null,
			"ask file is not supported");
		add("{0} does not say which key.",
			"For example: commandKeyDown \"s\"", null,
			"Missing key to press for {0}");
		add("{0} needs one character, but got \u201C{1}\u201D.",
			"For example: commandKeyDown \"s\"", null,
			"{0} requires a single character: {1}");
		add("\u201C{0}\u201D is not a modifier key.",
			"Use shiftKey, optionKey, commandKey or controlKey: type \"a\" with commandKey", null,
			"with requires shiftKey/optionKey/commandKey/controlKey: {0}");
		add("The key press could not be made ({0}).",
			"Allow HyperZebra to control the computer in System Settings, then try again.", null,
			"Cannot simulate key input: {0}");
		add("A card of another stack cannot be used here ({0}).",
			"Go to that stack first, or use a card of this stack.", null,
			"Cannot refer to a card in another stack: {0}");
		add("Nothing comes after tempo.",
			"For example: play \"harpsichord\" tempo 200 \"c d e\"", null,
			"Missing tempo value");
		add("The tempo \u201C{0}\u201D is not a whole number of 1 or more.",
			"For example: play \"harpsichord\" tempo 200 \"c d e\"", null,
			"tempo requires a positive integer: {0}");
		add("play cannot read the note \u201C{0}\u201D.",
			"Write notes as letters, with # or b and a length if needed: play \"harpsichord\" \"c d# eq\"", null,
			"Cannot understand {0} in play");
	}

	/** The templates that have help (tests check each one in every language). */
	static java.util.Set<String> templates(){ return java.util.Collections.unmodifiableSet(ENTRIES.keySet()); }

	/** Whether the error has beginner help (the others keep their own message). */
	static boolean has(String template){ return template!=null && ENTRIES.containsKey(template); }

	/**
	 * The help for an error, in the current language, or null when it has none.
	 * args: the error's own arguments; a near name the user may have meant may follow them, as the next argument
	 * (ScriptLint, and runtimeHelp for unknown words and properties); the help text names it {n} for the n-th argument.
	 */
	static Help of(String template, Object... args){
		if(template==null) return null;
		String[] e = ENTRIES.get(template);
		if(e==null) return null;
		int own = placeholders(template);
		Object suggestion = args!=null && args.length>own ? args[own] : null;
		Object[] a = new Object[Math.max(own+1, args==null ? 0 : args.length)];
		if(args!=null) System.arraycopy(args, 0, a, 0, Math.min(args.length, a.length));
		String what = International.tc("error", e[0], a);
		String fixText = suggestion!=null && e[2]!=null ? e[2] : e[1];
		String fix = fixText==null ? null : International.tc("fix", fixText, a);
		return new Help(what, fix);
	}

	/** The help for an error thrown while a script ran: a near built-in command is suggested for an unknown word. */
	static Help runtimeHelp(xTalkException e){
		if(e==null) return null;
		String template = e.template();
		if(!has(template)) return null;
		Object[] args = e.templateArgs();
		if("Cannot interpret {0}".equals(template) && args.length==1 && args[0]!=null){
			String near = closest(String.valueOf(args[0]), TTalk.commandSet);
			if(near!=null) args = new Object[]{ args[0], near };
		}
		if("Cannot understand property {1} of {0}".equals(template) && args.length==2 && args[1]!=null){
			String near = closest(String.valueOf(args[1]), TTalk.propertySet);
			if(near!=null) args = new Object[]{ args[0], args[1], near };
		}
		return of(template, args);
	}

	/** How many of {0}, {1}… a template uses (the arguments after them are extra, such as a suggestion). */
	private static int placeholders(String template){
		int n = 0;
		while(template.contains("{"+n+"}")) n++;
		return n;
	}

	/**
	 * The name among the candidates the word was most likely meant to be (a typing slip: at most one change for a short
	 * word, two for a long one; the same letters swapped count as one), or null. Case is ignored.
	 */
	static String closest(String word, Collection<String> candidates){
		if(word==null || candidates==null || word.length()<2) return null;
		String w = word.toLowerCase(Locale.ROOT);
		int limit = w.length()<=4 ? 1 : 2;
		String best = null;
		int bestDistance = limit+1;
		for(String c : candidates){
			if(c==null || c.isEmpty()) continue;
			String cl = c.toLowerCase(Locale.ROOT);
			if(cl.equals(w) || Math.abs(cl.length()-w.length())>limit) continue;
			int d = distance(w, cl, bestDistance);
			if(d<bestDistance || (d==bestDistance && best!=null && cl.compareTo(best)<0)){
				best = cl;
				bestDistance = d;
			}
		}
		return bestDistance<=limit ? best : null;
	}

	/** Optimal string alignment distance (insert, delete, change, swap of neighbours); stops early past max. */
	private static int distance(String a, String b, int max){
		int n = a.length(), m = b.length();
		int[] prev2 = new int[m+1], prev = new int[m+1], cur = new int[m+1];
		for(int j=0; j<=m; j++) prev[j] = j;
		for(int i=1; i<=n; i++){
			cur[0] = i;
			int rowMin = cur[0];
			for(int j=1; j<=m; j++){
				int cost = a.charAt(i-1)==b.charAt(j-1) ? 0 : 1;
				int v = Math.min(Math.min(prev[j]+1, cur[j-1]+1), prev[j-1]+cost);
				if(i>1 && j>1 && a.charAt(i-1)==b.charAt(j-2) && a.charAt(i-2)==b.charAt(j-1)) v = Math.min(v, prev2[j-2]+1);
				cur[j] = v;
				if(v<rowMin) rowMin = v;
			}
			if(rowMin>max) return max+1;
			int[] t = prev2; prev2 = prev; prev = cur; cur = t;
		}
		return prev[m];
	}
}

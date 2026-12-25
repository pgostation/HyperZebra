import java.util.ArrayList;

/**
 * HyperTalk's print commands: print card [from p1 to p2], print all / marked / n cards, print field / button / expression,
 * open printing [with dialog] … close printing. What a page looks like and where it goes is the host's (UiHost.printCardPage,
 * printTextPage, printPages): the desktop's printer (Printing), the web player's page, whose browser prints it.
 * Between open printing and close printing the pages are one job; without it each print is a job of its own.
 */
final class PrintCommands {
	private PrintCommands() {}

	/** open printing … close printing */
	static boolean open;
	/** open printing with dialog */
	static boolean withDialog;

	static String printCommand(TTalk self, ArrayList<String> stringList, TTalk.wordType[] typeAry, MemoryData memData, OObject object, OObject target) throws xTalkException {
		int next = 1;
		if(next>=stringList.size()) throw new xTalkException("Missing object to print");
		int last = stringList.size()-1;
		String w = stringList.get(next);
		boolean quoted = typeAry[next]==TTalk.wordType.STRING && !w.matches("[0-9.]+"); //素の数値もSTRING型
		//print <file> with <application>
		int withPos = -1;
		for(int k=next+1; k<=last; k++){
			if(typeAry[k]!=TTalk.wordType.STRING && stringList.get(k).equalsIgnoreCase("with") &&
				!(k+1<=last && stringList.get(k+1).equalsIgnoreCase("dialog"))){ withPos = k; break; }
		}
		if(withPos>=0 && !(self.isCardWord(w) && !quoted)){
			String doc = self.Evalution(stringList, typeAry, next, withPos-1, memData, object, target);
			String app = self.Evalution(stringList, typeAry, withPos+1, last, memData, object, target);
			String r = self.openApplication(app, doc);
			return r.isEmpty() ? "" : "Couldn't open that application.";
		}
		//print all|marked|<n> cards
		if(!quoted && (stringList.get(last).equalsIgnoreCase("cards") || stringList.get(last).equalsIgnoreCase("cds")) && last>next){
			OStack st = HZ.stack();
			boolean markedOnly = w.equalsIgnoreCase("marked");
			int count;
			if(w.equalsIgnoreCase("all") && last==next+1) count = st.cardIdList.size();
			else if(markedOnly && last==next+1) count = st.markedCardCount();
			else{
				String n = self.Evalution(stringList, typeAry, next, last-1, memData, object, target);
				int v = self.ordinalChunkNumber(n);
				if(v<=0){
					try{ v = (int)Math.floor(Double.parseDouble(n.trim())); }
					catch(NumberFormatException e){ throw new xTalkException("The card count for print … cards is not a number: {0}", n); }
				}
				if(v<1) throw new xTalkException("The card count for print … cards must be at least 1: {0}", n);
				count = Math.min(v, markedOnly ? st.markedCardCount() : st.cardIdList.size());
			}
			if(count<=0) return "";
			boolean wasOpen = open;
			open = true;
			int startId = st.curCard!=null ? st.curCard.id : -1;
			boolean saveLock = self.lockMessages;
			self.lockMessages = true;
			try{
				if(!HZ.lockedScreen){ UiHost.get().vEffectSetOldOff(); HZ.lockedScreen = true; }
				for(int i=0; i<count; i++){
					if(i>0) self.doScriptLine(markedOnly ? "go next marked card" : "go next card", object, target, memData, 0);
					else if(markedOnly && (st.curCard==null || !st.curCard.marked)) self.doScriptLine("go next marked card", object, target, memData, 0);
					UiHost.get().printCardPage(null);
				}
				if(startId>=0 && st.curCard!=null && st.curCard.id!=startId) self.doScriptLine("go card id "+startId, object, target, memData, 0);
			}finally{
				self.lockMessages = saveLock;
				open = wasOpen;
			}
			return wasOpen ? "" : UiHost.get().printPages(withDialog);
		}
		//print card [from p1 to p2] / print <card expr> [from p1 to p2]
		int fromPos = -1;
		for(int k=next; k<=last; k++){
			if(typeAry[k]!=TTalk.wordType.STRING && stringList.get(k).equalsIgnoreCase("from")){ fromPos = k; break; }
		}
		boolean cardRef = !quoted && (self.isCardWord(w) || w.equalsIgnoreCase("this") || w.equalsIgnoreCase("first") || w.equalsIgnoreCase("last") ||
			w.equalsIgnoreCase("next") || w.equalsIgnoreCase("prev") || w.equalsIgnoreCase("previous") || w.equalsIgnoreCase("marked") ||
			w.equalsIgnoreCase("middle") || w.equalsIgnoreCase("any") || self.ordinalChunkNumber(w)>0 || w.equalsIgnoreCase("recent"));
		if(cardRef && (last==next+0 && self.isCardWord(w) || (fromPos>=0 || self.isCardWord(w) || last>next))){
			int refEnd = (fromPos>=0 ? fromPos : last+1) - 1;
			OObject cd;
			if(refEnd==next && self.isCardWord(w)) cd = HZ.stack().curCard;
			else{
				try{ cd = self.getObject(new ArrayList<String>(stringList), typeAry.clone(), next, refEnd, memData, object, target); }
				catch(xTalkException e){ cd = null; }
			}
			if(!(cd instanceof OCard)){
				if(cd instanceof OField) return printField((OField)cd);
				if(cd instanceof OButton) return printText(((OButton)cd).getText());
				if(fromPos<0 && !(refEnd==next && self.isCardWord(w))){
					//カードでなければ式として印刷する
					try{ return printText(self.Evalution(stringList, typeAry, next, last, memData, object, target)); }
					catch(xTalkException e){ return "No such card."; }
				}
				return "No such card.";
			}
			java.awt.Rectangle rect = null;
			if(fromPos>=0){
				int toPos = -1;
				for(int k=fromPos+1; k<=last; k++){ if(typeAry[k]!=TTalk.wordType.STRING && stringList.get(k).equalsIgnoreCase("to")){ toPos = k; break; } }
				if(toPos<0) throw new xTalkException("print card from requires to");
				String p1 = self.evaluateCommaList(stringList, typeAry, fromPos+1, toPos-1, memData, object, target);
				String p2 = self.evaluateCommaList(stringList, typeAry, toPos+1, last, memData, object, target);
				String[] a = p1.split(","), b = p2.split(",");
				if(a.length!=2 || b.length!=2) throw new xTalkException("Cannot understand the coordinates in print card from");
				try{
					int x1 = Integer.parseInt(a[0].trim()), y1 = Integer.parseInt(a[1].trim()), x2 = Integer.parseInt(b[0].trim()), y2 = Integer.parseInt(b[1].trim());
					rect = new java.awt.Rectangle(Math.min(x1,x2), Math.min(y1,y2), Math.abs(x2-x1), Math.abs(y2-y1));
				}catch(NumberFormatException e){ throw new xTalkException("Cannot understand the coordinates in print card from"); }
			}
			OStack st = HZ.stack();
			int startId = st.curCard!=null ? st.curCard.id : -1;
			boolean saveLock = self.lockMessages;
			self.lockMessages = true;
			boolean drawn;
			try{
				if(st.curCard==null || cd.id!=st.curCard.id){
					if(!HZ.lockedScreen){ UiHost.get().vEffectSetOldOff(); HZ.lockedScreen = true; }
					self.doScriptLine("go card id "+cd.id, object, target, memData, 0);
				}
				drawn = UiHost.get().printCardPage(rect);
				if(startId>=0 && st.curCard!=null && st.curCard.id!=startId) self.doScriptLine("go card id "+startId, object, target, memData, 0);
			}finally{
				self.lockMessages = saveLock;
			}
			if(!drawn) return "Couldn't print.";
			return open ? "" : UiHost.get().printPages(withDialog);
		}
		//print <field|button>: そのフィールドの書体で印刷。それ以外は式として printText* プロパティで印刷
		OObject obj = null;
		if(!quoted){
			try{ obj = self.getObject(new ArrayList<String>(stringList), typeAry.clone(), next, last, memData, object, target); }catch(xTalkException e){ obj = null; }
		}
		if(obj instanceof OField){
			OField f = (OField)obj;
			return printField(f);
		}
		if(obj instanceof OButton){
			return printText(((OButton)obj).getText());
		}
		return printText(self.Evalution(stringList, typeAry, next, last, memData, object, target));
	}

	/** print field: in the field's font */
	static String printField(OField f) {
		return page(f.getText(), f.textFont, f.textStyle & 0x03, f.textSize, (int)Math.round(f.textSize*1.33));
	}
	/** An expression's text, as printTextFont, printTextSize, printTextStyle and printTextHeight say */
	private static String printText(String text) {
		int style = 0;
		String st = TUtil.compatibilityProperty("printTextStyle").toLowerCase(java.util.Locale.ROOT);
		if(st.contains("bold")) style |= 1;
		if(st.contains("italic")) style |= 2;
		return page(text, TUtil.compatibilityProperty("printTextFont"), style, Integer.parseInt(TUtil.compatibilityProperty("printTextSize")),
			Integer.parseInt(TUtil.compatibilityProperty("printTextHeight")));
	}
	private static String page(String text, String font, int style, int size, int height) {
		int align = 0;
		String a = TUtil.compatibilityProperty("printTextAlign");
		if(a.equalsIgnoreCase("center")) align = 1; else if(a.equalsIgnoreCase("right")) align = 2;
		int[] margins = new int[]{0,0,0,0};
		String[] m = TUtil.compatibilityProperty("printMargins").split(",");
		for(int i=0; i<4 && i<m.length; i++){ try{ margins[i] = Integer.parseInt(m[i].trim()); }catch(NumberFormatException e){} }
		UiHost.get().printTextPage(text, font, style, size, height, align, margins);
		return open ? "" : UiHost.get().printPages(withDialog);
	}

	/** open printing [with dialog]: a new job */
	static void openPrinting(ArrayList<String> stringList) {
		open = true;
		withDialog = stringList.size()>=4 && stringList.get(2).equalsIgnoreCase("with") && stringList.get(3).equalsIgnoreCase("dialog");
		UiHost.get().printNothing();
	}
	/** close printing: the job goes to the printer */
	static String closePrinting() {
		open = false;
		return UiHost.get().printPages(withDialog);
	}
}

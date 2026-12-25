/**
 * The Scrap Manager of the browser's classic player: the desk scrap's text is the page's clipboard, both ways. What a program
 * copies goes to the page ({@link Board#copied}); what the user copied elsewhere comes with the page's paste event, just before
 * the Command-V that brings it. Pictures stay in the program.
 */
final class ScrapManager68kPage extends ScrapManager68k {
	/** The text both sides have, and how often it changed (ClassicPlayer's: it outlives the program) */
	static final class Board {
		private final PlayerHost host;
		/** null: nothing copied yet, or a picture */
		String text;int count;
		Board(PlayerHost host){this.host=host;}
		/** A program copied this (null: something that is no text) */
		void copied(String s){
			if(java.util.Objects.equals(s,text))return;
			text=s;count++;
			if(s!=null&&!s.isEmpty())host.post("copy",s);
		}
		/** The page's clipboard held this when the user pasted */
		void pasted(String s){text=s;count++;}
	}
	private final Board board;
	private int seen;
	ScrapManager68kPage(M68kMemory memory,Mac68kApi macApi,Board board){super(memory,macApi);this.board=board;}

	@Override void pullFromHost() throws M68kCpuException {
		if(board.count==seen)return;
		seen=board.count;
		Toolbox68k tb=macApi.application();if(tb==null||board.text==null)return;
		flavors.clear();flavors.add(new Flavor(TEXT,tb.encoding.encodeReplacing(board.text.replace("\r\n","\r").replace('\n','\r'))));
		inMemory=true;scrapCount=(short)(scrapCount+1);syncScrap();adoptions++;
	}
	@Override void pushToHost(){
		Toolbox68k tb=macApi.application();if(tb==null)return;
		String text=null;
		for(Flavor flavor:flavors)if(flavor.type==TEXT&&text==null)try{text=tb.encoding.decode(flavor.data).replace('\r','\n');}catch(Exception e){return;}
		board.copied(text);seen=board.count;
	}
}

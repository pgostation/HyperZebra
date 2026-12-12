/** The message box's size as HyperCard 2.2 draws it (GMsg, and a 68K external that draws in it: CardViews68k, CardWindow68k). */
final class MessageBoxSize {
	private MessageBoxSize(){}
	//実機は幅475・タイトルバー9px・本体35px
	static final int WIDTH = 480;
	/** the palette title bar (GWindoidBar.HEIGHT) */
	static final int BAR_HEIGHT = 20;
	static final int BODY_HEIGHT = 36;
	static final int HEIGHT = BAR_HEIGHT+BODY_HEIGHT;
	static final int TEXT_MARGIN = 12; //実機は左13ドット
}

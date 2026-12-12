/**
 * The print resolution of the Preferences (printDpi, the preferences node PCARD used): HyperTalk's print card draws the card
 * at it (Printing), and 68K programs see a printer that offers 72 dpi up to it through PrGeneral (PrintManager68k).
 */
final class PrintSettings {
	private PrintSettings(){}
	private static final java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userNodeForPackage(PrintSettings.class);
	//印刷の解像度(dpi)。HyperTalk の print card はカードをこの解像度で描いて紙に置き、68Kアプリには PrGeneral で
	//72dpi からこの解像度までを選べるプリンタとして見せる(選ばないアプリは従来どおり 72dpi)。すぐ反映される。
	static final int[] PRINT_DPI_CHOICES = {72, 144, 216, 288};
	static final int DEFAULT_PRINT_DPI = 288;
	static volatile int printDpi = parsePrintDpi(prefs.get("printDpi", null), DEFAULT_PRINT_DPI);
	static int parsePrintDpi(String text, int fallback){
		if(text==null) return fallback;
		try{ int dpi = Integer.parseInt(text.trim()); for(int c : PRINT_DPI_CHOICES) if(c==dpi) return dpi; }catch(NumberFormatException e){}
		return fallback;
	}
	static void setPrintDpi(int dpi){
		printDpi = parsePrintDpi(Integer.toString(dpi), DEFAULT_PRINT_DPI);
		prefs.put("printDpi", Integer.toString(printDpi));
	}
}

/** Pixels of hosted 68K window buffers as packed RGB, whatever depth the hosted screen has (32-bit, or 16-bit/indexed on wide screens). */
final class TestPixels {
	/** {@code x,y} are local to the window's port: a buffer that covers a frame drawn around the content (custom WDEFs, the native
	 *  dialog frames) starts left of and above the content. */
	static int rgb(MacApp68k p,int record,int x,int y) throws Exception {
		int[] bounds=p.api.quickDraw().colorPortPixels(record);if(bounds!=null){x-=bounds[5];y-=bounds[4];}
		int[] px=p.api.quickDraw().windowPortPixels(record);int depth=px[4];int[] row=new int[px[2]];
		int[] clut=depth<=8?MacAppHost.of(p).devicePalette(depth):null;
		MacAppHost.readPixels(p.memory.raw(),px[0]+y*px[1],depth,clut,px[2],row);return row[x];
	}
	static boolean dark(int rgb){return (rgb>>>16&255)<128;}
}

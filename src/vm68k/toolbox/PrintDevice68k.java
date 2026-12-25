import java.awt.image.BufferedImage;
import java.util.List;

/**
 * The printer behind the Printing Manager (PrintManager68k): its paper, its two dialogs and where a document's pages go. The
 * desktop's is the host's printers (PrintDeviceHost68k); this one is the web player's: a page of the reader's country, dialogs
 * taken as confirmed - the browser shows its own print dialog, with the paper, copies and page range, once the pages are there -
 * and the pages handed to the page (UiHost.printPicturePage, as HyperTalk's print commands do).
 */
class PrintDevice68k {
	/** A sheet in points: its size, the imageable area on it and the way it lies. */
	static class Paper {
		final double width,height,x,y,imageWidth,imageHeight;final boolean portrait;
		Paper(double width,double height,double x,double y,double imageWidth,double imageHeight,boolean portrait){this.width=width;this.height=height;this.x=x;this.y=y;this.imageWidth=imageWidth;this.imageHeight=imageHeight;this.portrait=portrait;}
	}
	/** What one TPrint Handle carries on the host side: its paper, its dialogs' results and its resolution. */
	static class Job {
		Paper paper;int copies=1,firstPage=1,lastPage=9999;
		int xDpi=72,yDpi=72;   // the resolution PrGeneral setRsl chose (rPage and the page image are in these dots)
		Object attributes;     // the host's own print settings (the desktop's PrintRequestAttributeSet)
	}

	/** Whether pages can be printed here at all (a desktop without a display: no; they are only kept). */
	boolean available(){return true;}
	/** US Letter where the reader's language is (American) English, A4 elsewhere, with quarter-inch margins. */
	Paper defaultPaper(){
		String lang=International.language();boolean letter=lang==null||lang.isEmpty()||lang.equals("en")||lang.equals("en-US");
		double w=letter?612:595,h=letter?792:842;return new Paper(w,h,18,18,w-36,h-36,true);
	}
	/** The highest resolution offered to programs; 144 here, a page's picture goes through the page's memory several times. */
	int maxDpi(){return 144;}
	/** PrStlDialog: the paper chosen goes into the job; false when cancelled. */
	boolean pageSetup(Job job){return true;}
	/** PrJobDialog: copies, page range; false when cancelled. */
	boolean jobDialog(Job job){allPages(job);return true;}
	/** No dialog shown: as a confirmed one with no range - all pages (PrintReport calls PrJobDialog on a fresh record and
	 *  prints while iLstPage >= the page: the record's uninitialised 0 ended the report after its first row) */
	static void allPages(Job job){job.firstPage=1;job.lastPage=9999;job.copies=Math.max(1,job.copies);}
	/** The pages of a document about to be printed (the desktop's debugging option keeps them) */
	void snapshot(List<BufferedImage> pages){}
	/** Prints a document's pages (each the imageable area at the job's resolution); false when the printer failed. */
	boolean print(List<BufferedImage> pages,Job job){
		UiHost ui=UiHost.get();
		for(BufferedImage page:pages){int w=page.getWidth(),h=page.getHeight();int[] argb=page.getRGB(0,0,w,h,null,0,w);
			ui.printPicturePage(new HzImage(w,h,argb),w*72.0/job.xDpi,h*72.0/job.yDpi);}
		ui.printPages(false);return true;
	}
}

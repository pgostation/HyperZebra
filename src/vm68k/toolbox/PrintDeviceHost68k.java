import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.Printable;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.util.List;

import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.PrintRequestAttributeSet;
import javax.print.attribute.standard.Copies;
import javax.print.attribute.standard.PageRanges;

/** The Printing Manager's printer on the desktop: the host's page setup and print dialogs and a PrinterJob (PrintDevice68k). */
final class PrintDeviceHost68k extends PrintDevice68k {
	/** The host's page format with its measures */
	private static final class HostPaper extends Paper {
		final PageFormat format;
		HostPaper(PageFormat f){super(f.getWidth(),f.getHeight(),f.getImageableX(),f.getImageableY(),f.getImageableWidth(),f.getImageableHeight(),f.getOrientation()==PageFormat.PORTRAIT);format=f;}
	}
	private PrinterJob job;private int snapshotPages;
	private PrinterJob job(){if(job==null)job=PrinterJob.getPrinterJob();return job;}
	private static PageFormat format(Job j){return ((HostPaper)j.paper).format;}

	@Override boolean available(){return !java.awt.GraphicsEnvironment.isHeadless();}
	@Override Paper defaultPaper(){PageFormat f;try{f=job().defaultPage();}catch(RuntimeException e){f=new PageFormat();}return new HostPaper(f);}
	/** The print resolution preference (72 dpi keeps the classic single resolution). */
	@Override int maxDpi(){return Math.max(72,PrintSettings.printDpi);}
	@Override boolean pageSetup(Job j){
		PageFormat now=format(j),chosen;try{chosen=job().pageDialog(now);}catch(RuntimeException e){chosen=now;}
		if(chosen==now)return false; // cancelled: the same object comes back
		j.paper=new HostPaper(chosen);return true;
	}
	@Override boolean jobDialog(Job j){
		PrintRequestAttributeSet attributes=new HashPrintRequestAttributeSet();j.attributes=attributes;attributes.add(new Copies(j.copies));
		boolean ok;try{ok=job().printDialog(attributes);}catch(RuntimeException e){ok=false;}
		if(!ok)return false;
		Copies copies=(Copies)attributes.get(Copies.class);j.copies=copies==null?1:Math.max(1,copies.getValue());
		PageRanges ranges=(PageRanges)attributes.get(PageRanges.class);
		if(ranges!=null&&ranges.getMembers().length>0){int[][] m=ranges.getMembers();j.firstPage=m[0][0];j.lastPage=m[m.length-1][1];}else{j.firstPage=1;j.lastPage=9999;}
		return true;
	}
	/** Sends the pages to the printer chosen in the job dialog (or the default one), each scaled to the imageable area. */
	@Override boolean print(final List<BufferedImage> pages,Job s){
		PrinterJob j=job();
		j.setPrintable(new Printable(){@Override public int print(java.awt.Graphics g,PageFormat pf,int index){
			if(index>=pages.size())return NO_SUCH_PAGE;BufferedImage page=pages.get(index);Graphics2D g2=(Graphics2D)g;
			double sx=pf.getImageableWidth()/page.getWidth(),sy=pf.getImageableHeight()/page.getHeight(),scale=Math.min(sx,sy);
			g2.translate(pf.getImageableX(),pf.getImageableY());g2.scale(scale,scale);
			g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g2.drawImage(page,0,0,null);return PAGE_EXISTS;}},format(s));
		try{j.setCopies(s.copies);j.print(s.attributes==null?new HashPrintRequestAttributeSet():(PrintRequestAttributeSet)s.attributes);return true;}
		catch(PrinterException e){System.err.println("[68K] printing failed: "+e.getMessage());return false;}
		catch(RuntimeException e){System.err.println("[68K] printing failed: "+e);return false;}
	}
	/** -Dhz68k.snapshot=dir: the pages as PNGs (debug) */
	@Override void snapshot(List<BufferedImage> pages){
		String snapshot=System.getProperty("hz68k.snapshot");if(snapshot==null)return;
		try{java.io.File dir=new java.io.File(snapshot);dir.mkdirs();for(int i=0;i<pages.size();i++)javax.imageio.ImageIO.write(pages.get(i),"png",new java.io.File(dir,"printed-"+(++snapshotPages)+".png"));}catch(java.io.IOException ignored){}
	}
}

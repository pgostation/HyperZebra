package hzexpand;

import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The expander run on its own: from the command line ({@code java -jar Peeler.jar [options] archive...}), or, opened with no
 * arguments (a double-click on the jar), as a small window that expands the archives dropped on it beside themselves.
 */
public final class ExpanderMain {
	/** What one expander does: its name, and the entries of an archive (its data fork and, where there is one, resource fork). */
	public interface Expander {
		String name();
		String formats();
		List<MacEntry> expand(byte[] data,byte[] rsrc,int type,int creator) throws IOException;
	}

	private ExpanderMain(){}

	public static void run(Expander expander,String[] args){
		if(args.length==0&&!GraphicsEnvironment.isHeadless()){window(expander);return;}
		File out=null;boolean list=false;HostWriter.Forks forks=HostWriter.defaultForks();
		List<File> files=new ArrayList<File>();
		for(int i=0;i<args.length;i++){
			String a=args[i];
			if(a.equals("-d")&&i+1<args.length)out=new File(args[++i]);
			else if(a.equals("-l"))list=true;
			else if(a.equals("--appledouble"))forks=HostWriter.Forks.APPLEDOUBLE;
			else if(a.equals("-h")||a.equals("--help")){usage(expander);return;}
			else files.add(new File(a));
		}
		if(files.isEmpty()){usage(expander);System.exit(2);}
		int failed=0;
		for(File f:files){
			try{
				List<MacEntry> entries=read(expander,f);
				if(list){listing(entries,f);continue;}
				HostWriter.Result r=new HostWriter(forks).write(entries,f,out!=null?out:f.getAbsoluteFile().getParentFile());
				System.out.println(f.getName()+": "+r.files+" file(s) -> "+r.shown.getPath());
			}catch(IOException|RuntimeException e){
				failed++;
				System.err.println(f.getName()+": "+(e.getMessage()==null?e.toString():e.getMessage()));
			}
		}
		if(failed>0)System.exit(1);
	}
	private static void usage(Expander expander){
		System.out.println(expander.name()+" - expands "+expander.formats()+"\n"
			+"usage: java -jar "+expander.name()+".jar [-l] [-d folder] [--appledouble] archive...\n"
			+"  -l             list the contents instead of expanding\n"
			+"  -d folder      expand into this folder (default: beside the archive)\n"
			+"  --appledouble  write resource forks and Finder info as \"._name\" files (the default off macOS)\n"
			+"With no arguments a window opens; drop archives on it.");
	}

	/** The archive's forks and Finder info as the host keeps them: the native fork on macOS, else a "._name" sidecar. */
	public static List<MacEntry> read(Expander expander,File f) throws IOException {
		byte[] data=Files.readAllBytes(f.toPath()),rsrc=new byte[0];int type=0,creator=0;
		File nativeFork=new File(f.getPath()+"/..namedfork/rsrc");
		if(HostWriter.isMac()&&nativeFork.isFile()&&nativeFork.length()>0)rsrc=Files.readAllBytes(nativeFork.toPath());
		File sidecar=new File(f.getAbsoluteFile().getParentFile(),"._"+f.getName());
		if(rsrc.length==0&&sidecar.isFile()){
			byte[][] ad=AppleDouble.read(Files.readAllBytes(sidecar.toPath()));
			if(ad!=null){if(ad[0]!=null)rsrc=ad[0];if(ad[1]!=null&&ad[1].length>=8){type=be32(ad[1],0);creator=be32(ad[1],4);}}
		}
		return expander.expand(data,rsrc,type,creator);
	}
	private static int be32(byte[] b,int o){return (b[o]&0xff)<<24|(b[o+1]&0xff)<<16|(b[o+2]&0xff)<<8|(b[o+3]&0xff);}

	private static void listing(List<MacEntry> entries,File f){
		HostWriter names=new HostWriter(HostWriter.Forks.APPLEDOUBLE);
		System.out.println(f.getName()+":");
		for(MacEntry e:entries){
			StringBuilder p=new StringBuilder();for(byte[] c:e.path){if(p.length()>0)p.append('/');p.append(names.decode(c));}
			if(e.folder)System.out.println("  "+p+"/");
			else System.out.println(String.format("  %s  %s/%s  data %d  rsrc %d",p,MacEntry.fourcc(e.type),MacEntry.fourcc(e.creator),e.data.length,e.rsrc.length));
		}
	}

	/** Small AppleDouble reader: {resource fork, Finder info}, or null. */
	static final class AppleDouble {
		static byte[][] read(byte[] b){
			if(b.length<26||be32(b,0)!=0x00051607)return null;
			int n=(b[24]&0xff)<<8|(b[25]&0xff);byte[][] r=new byte[2][];
			for(int i=0;i<n&&26+12*i+12<=b.length;i++){
				int id=be32(b,26+12*i),off=be32(b,30+12*i),len=be32(b,34+12*i);
				if(off<0||len<0||off+len>b.length)continue;
				byte[] v=java.util.Arrays.copyOfRange(b,off,off+len);
				if(id==2)r[0]=v;else if(id==9)r[1]=v;
			}
			return r;
		}
	}

	// ------------------------------------------------------------------ the window

	private static void window(final Expander expander){
		javax.swing.SwingUtilities.invokeLater(()->{
			final javax.swing.JFrame frame=new javax.swing.JFrame(expander.name());
			final javax.swing.JTextArea log=new javax.swing.JTextArea(14,52);
			log.setEditable(false);log.setLineWrap(true);log.setWrapStyleWord(true);
			log.setFont(log.getFont().deriveFont(Font.PLAIN,13f));
			log.setText("Drop "+expander.formats()+" here.\nThey are expanded beside themselves.\n");
			javax.swing.TransferHandler drop=new javax.swing.TransferHandler(){
				@Override public boolean canImport(TransferSupport s){return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);}
				@Override public boolean importData(TransferSupport s){
					try{
						@SuppressWarnings("unchecked") final List<File> files=(List<File>)s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
						new Thread(()->{for(File f:files)expandInWindow(expander,f,log);},"expand").start();
						return true;
					}catch(Exception e){return false;}
				}
			};
			log.setTransferHandler(drop);
			frame.getContentPane().add(new javax.swing.JScrollPane(log),BorderLayout.CENTER);
			frame.setDefaultCloseOperation(javax.swing.JFrame.EXIT_ON_CLOSE);
			frame.pack();frame.setLocationByPlatform(true);frame.setVisible(true);
		});
	}
	private static void expandInWindow(Expander expander,File f,javax.swing.JTextArea log){
		String line;
		try{
			HostWriter.Result r=new HostWriter(HostWriter.defaultForks()).write(read(expander,f),f,f.getAbsoluteFile().getParentFile());
			line=f.getName()+": "+r.files+" file(s) -> "+r.shown.getName();
		}catch(IOException|RuntimeException e){line=f.getName()+": "+(e.getMessage()==null?e.toString():e.getMessage());}
		final String text=line+"\n";
		javax.swing.SwingUtilities.invokeLater(()->log.append(text));
	}
}

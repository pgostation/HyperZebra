// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

import hzexpand.ExpanderMain;
import hzexpand.MacEntry;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Peeler: unpacks the classic Macintosh archive formats - StuffIt (.sit, .sea), Compact Pro (.cpt), BinHex 4.0 (.hqx) and
 * MacBinary (.bin) - layer by layer (a .sit.hqx is decoded, then expanded). A Java port of the C library by pappadf, with
 * folders, dates and the forks of a wrapped file that is no archive (a BinHex'd program) kept.
 *
 * <p>Runs on its own ({@code java -jar Peeler.jar}, see {@link ExpanderMain}); HyperZebra loads it from its jar and calls
 * {@link #expand} by reflection, reading the entries as maps ({@link MacEntry#toMaps}).
 */
public final class Peeler implements ExpanderMain.Expander {
	public static final String VERSION="1.0";
	private static final int MAX_DEPTH=16;

	public static void main(String[] args){ExpanderMain.run(new Peeler(),args);}
	public String name(){return "Peeler";}
	public String formats(){return "StuffIt (.sit, .sea), Compact Pro (.cpt), BinHex (.hqx) and MacBinary (.bin) files";}
	public List<MacEntry> expand(byte[] data,byte[] rsrc,int type,int creator) throws IOException {return peel(data,rsrc,type,creator);}

	/** For HyperZebra: the entries as maps (see {@link MacEntry#toMaps}). */
	public static List<Map<String,Object>> expandForHost(byte[] data,byte[] rsrc,int type,int creator) throws IOException {
		return MacEntry.toMaps(peel(data,rsrc,type,creator));
	}
	/** Whether the file is one Peeler reads (a format it knows at the outermost layer). */
	public static boolean accepts(byte[] data,byte[] rsrc,int type,int creator){
		return BinHex.detect(data)||MacBinary.detect(data)||StuffIt.detect(data)||CompactPro.detect(data)||seaInResources(rsrc,type,creator);
	}

	/** Every file and folder in the archive given as its forks and file type. */
	public static List<MacEntry> peel(byte[] data,byte[] rsrc,int type,int creator) throws PeelException {
		if(data==null)data=new byte[0];
		if(rsrc==null)rsrc=new byte[0];
		MacEntry outer=new MacEntry();outer.data=data;outer.rsrc=rsrc;outer.type=type;outer.creator=creator;
		List<MacEntry> r=layers(outer,0,true);
		if(r==null)throw new PeelException("Not a StuffIt, Compact Pro, BinHex or MacBinary file");
		if(r.isEmpty())throw new PeelException("The archive is empty.");
		return r;
	}

	private static final int SIT=0x53495421,SITD=0x53495444,SIT5=0x53495435,SIT2=0x53495432,PACT=0x50414354,
		APPL=0x4150504c,BINA=0x42494e41,UNKNOWN=0x3f3f3f3f,AUST=0x61757374,EXTR=0x45585452;

	/**
	 * The entries one layer gives: a wrapper's file (expanded further when it is an archive), an archive's items; null when the
	 * outermost file is in no format Peeler knows.
	 */
	private static List<MacEntry> layers(MacEntry f,int depth,boolean outermost) throws PeelException {
		byte[] d=f.data;
		if(depth>MAX_DEPTH)return Collections.singletonList(f);
		MacEntry wrapped=null;
		if(BinHex.detect(d))wrapped=BinHex.decode(d);
		else if(MacBinary.detect(d))wrapped=MacBinary.decode(d);
		if(wrapped!=null){
			if(!holdsArchive(wrapped))return Collections.singletonList(wrapped);
			try{List<MacEntry> inner=layers(wrapped,depth+1,false);return inner!=null?inner:Collections.singletonList(wrapped);}
			catch(EncryptedException e){throw e;}
			catch(PeelException e){
				if(isArchiveType(wrapped.type))throw e; // a .sit.hqx whose archive is damaged: say so
				return Collections.singletonList(wrapped); // a program that only looked like an archive
			}
		}
		if(outermost?StuffIt.detect(d):StuffIt.detectAtStart(d)||isArchiveType(f.type)&&StuffIt.detect(d))return StuffIt.extract(d);
		if(CompactPro.detect(d))return CompactPro.extract(d);
		if(seaInResources(f.rsrc,f.type,f.creator))return StuffIt.extract(f.rsrc);
		return outermost?null:Collections.singletonList(f);
	}
	/** Whether a wrapper's file is itself an archive (or another wrapper) to expand rather than keep. */
	private static boolean holdsArchive(MacEntry f){
		byte[] d=f.data;
		boolean sea=isSelfExtracting(f.type,f.creator);
		if(f.type==APPL&&!sea)return false; // a program (an installer carries an archive of its own): kept as it is
		if(BinHex.detect(d)&&(f.rsrc.length==0||isArchiveType(f.type)))return true;
		if(MacBinary.detect(d)&&f.rsrc.length==0)return true;
		if(StuffIt.detectAtStart(d)||CompactPro.detect(d)&&(f.rsrc.length==0||isArchiveType(f.type)||sea))return true;
		if(StuffIt.detect(d)&&(isArchiveType(f.type)||sea))return true;
		return seaInResources(f.rsrc,f.type,f.creator);
	}
	private static boolean isArchiveType(int t){return t==SIT||t==SITD||t==SIT5||t==SIT2||t==PACT||t==BINA||t==UNKNOWN||t==0;}
	private static boolean isSelfExtracting(int type,int creator){return type==APPL&&(creator==AUST||creator==EXTR);}
	/** A StuffIt self-extracting archive that keeps its archive in the resource fork. */
	private static boolean seaInResources(byte[] rsrc,int type,int creator){
		return rsrc!=null&&rsrc.length>0&&isSelfExtracting(type,creator)&&StuffIt.detect(rsrc);
	}

	/** The entries' files (folders left out), for tests. */
	static List<MacEntry> files(List<MacEntry> entries){
		List<MacEntry> r=new ArrayList<MacEntry>();for(MacEntry e:entries)if(!e.folder)r.add(e);return r;
	}
}

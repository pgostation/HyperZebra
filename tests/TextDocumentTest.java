import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;

/**
 * Classic Mac text documents for HyperZebra's text viewer (TextDocument): the encoding is guessed from the bytes -
 * Shift-JIS, EUC-JP, ISO-2022-JP, UTF-8 (with and without a mark), UTF-16 with its mark, Mac OS Roman - Mac line ends
 * become LF, a SimpleText 'styl' scrap gives the style runs, and only files that are text documents by type or by name
 * and content count (a stack, a binary file or a file of another type do not). Headless.
 */
public class TextDocumentTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	static final String JAPANESE="ソフト名：テスト\r遊び方は、ゲームを起動してください。\r";
	static byte[] bytes(String s,String charset){return s.getBytes(Charset.forName(charset));}

	public static void main(String[] args) throws Exception {
		PCARD.language="en";
		check(TextDocument.detect(bytes(JAPANESE,"Shift_JIS"))==TextDocument.SHIFT_JIS,"Shift-JIS text");
		check(TextDocument.detect(bytes(JAPANESE,"EUC-JP"))==TextDocument.EUC_JP,"EUC-JP text");
		check(TextDocument.detect(bytes(JAPANESE,"ISO-2022-JP"))==TextDocument.ISO_2022_JP,"ISO-2022-JP (JIS) text");
		check(TextDocument.detect(bytes(JAPANESE,"UTF-8"))==TextDocument.UTF_8,"UTF-8 text");
		byte[] marked=bytes("﻿"+JAPANESE,"UTF-8");
		check(TextDocument.detect(marked)==TextDocument.UTF_8,"UTF-8 with a byte order mark");
		check(TextDocument.detect(bytes(JAPANESE,"UTF-16"))==TextDocument.UTF_16,"UTF-16 with its mark");
		String roman="Read Me — Battle Chess® 1.0.2\r“To install it, just drag the folder.”\r© 1994 café • naïve\r";
		check(TextDocument.detect(bytes(roman,"x-MacRoman"))==TextDocument.ROMAN,"Mac OS Roman text");
		check(TextDocument.detect(bytes("Plain ASCII\rtext\r","US-ASCII"))==TextDocument.ROMAN,"plain ASCII reads as Mac OS Roman");

		File dir=Files.createTempDirectory("hz-text").toFile();
		File sjis=new File(dir,"お読みください");Files.write(sjis.toPath(),bytes(JAPANESE,"Shift_JIS"));
		check(TextDocument.isTextDocument(sjis,FinderInfo68k.type(sjis)),"a Japanese ReadMe without a type or extension is a text document");
		TextDocument d=TextDocument.read(sjis);
		check(d.text(d.detected).equals(JAPANESE.replace('\r','\n')),"its text, with LF line ends: "+d.text(d.detected));
		File typed=new File(dir,"notes");Files.write(typed.toPath(),bytes(roman,"x-MacRoman"));
		byte[] info=new byte[16];System.arraycopy("ttrottxt".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(typed,info);
		check(TextDocument.isTextDocument(typed,FinderInfo68k.type(typed)),"a SimpleText read-only document ('ttro')");
		File txt=new File(dir,"letter.txt");Files.write(txt.toPath(),bytes("Dear user,\r\n","US-ASCII"));
		check(TextDocument.isTextDocument(txt,FinderInfo68k.type(txt)),"a .txt file");
		File binary=new File(dir,"Read Me data");Files.write(binary.toPath(),new byte[]{1,2,0,4,5,6,0,0,9});
		check(!TextDocument.isTextDocument(binary,FinderInfo68k.type(binary)),"a binary file named like a ReadMe is not text");
		File other=new File(dir,"picture.png");Files.write(other.toPath(),bytes("not really a picture","US-ASCII"));
		check(!TextDocument.isTextDocument(other,FinderInfo68k.type(other)),"a file with another extension is not text");
		File appType=new File(dir,"Read Me app");Files.write(appType.toPath(),bytes("text","US-ASCII"));
		System.arraycopy("APPL????".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(appType,info);
		check(!TextDocument.isTextDocument(appType,FinderInfo68k.type(appType)),"a file of another Mac type is not text");

		//StScrpRec: 2 runs - Osaka 12 plain black from 0, Geneva 18 bold red from byte 10
		byte[] styl=new byte[2+40];styl[1]=2;
		run(styl,0,0,16384,0,12,0,0,0);
		run(styl,1,10,3,1,18,0xFFFF,0,0);
		List<TextDocument.Run> runs=TextDocument.runs(styl,100);
		check(runs.size()==2&&runs.get(0).font==16384&&runs.get(0).size==12&&runs.get(1).start==10&&runs.get(1).font==3&&runs.get(1).face==1&&runs.get(1).size==18&&runs.get(1).color.getRed()==255&&runs.get(1).color.getGreen()==0,"the runs of a 'styl' scrap");
		check(TextDocument.runs(styl,5).get(1).start==5,"a run past the end of the text starts at its end");

		//a text clipping: empty data fork, the text in 'TEXT' 256 with 'styl' 256 (one run of Osaka 12)
		File clip=new File(dir,"はじめにお読み下さい");Files.write(clip.toPath(),new byte[0]);
		System.arraycopy("clptdrag".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(clip,info);
		byte[] clipStyl=new byte[2+20];clipStyl[1]=1;run(clipStyl,0,0,16384,0,12,0,0,0);
		ResourceFile68k rf=new ResourceFile68k(clip);
		rf.add(new ResourceFile68k.Resource(TextDocument.TEXT,256,null,0,bytes(JAPANESE,"Shift_JIS")));
		rf.add(new ResourceFile68k.Resource(TextDocument.STYL,256,null,0,clipStyl));
		rf.write();
		check(TextDocument.isTextDocument(clip,FinderInfo68k.type(clip)),"a text clipping ('clpt') is a text document");
		d=TextDocument.read(clip);
		check(d.detected==TextDocument.SHIFT_JIS&&d.text(d.detected).equals(JAPANESE.replace('\r','\n')),"its text from 'TEXT' 256: "+d.text(d.detected));
		check(d.runs.size()==1&&d.runs.get(0).font==16384,"its runs from 'styl' 256");
		byte[] kana=bytes("き,(`_')","Shift_JIS");
		check(TextDocument.detect(kana)!=TextDocument.SHIFT_JIS&&TextDocument.detect(kana," き,(`_')")==TextDocument.SHIFT_JIS&&TextDocument.detect(kana,"face")!=TextDocument.SHIFT_JIS,"a few Shift-JIS characters: the Japanese file name tells");
		File uclip=new File(dir,"unicode clipping");Files.write(uclip.toPath(),new byte[0]);FinderInfo68k.write(uclip,info);
		rf=new ResourceFile68k(uclip);
		rf.add(new ResourceFile68k.Resource(TextDocument.UTXT,256,null,0,bytes(JAPANESE,"UTF-16BE")));
		rf.write();
		d=TextDocument.read(uclip);
		check(TextDocument.isTextDocument(uclip,FinderInfo68k.type(uclip))&&d.text(d.detected).equals(JAPANESE.replace('\r','\n')),"a Mac OS X clipping's 'utxt' 256 (UTF-16)");
		File pclip=new File(dir,"picture clipping");Files.write(pclip.toPath(),new byte[0]);FinderInfo68k.write(pclip,info);
		rf=new ResourceFile68k(pclip);
		rf.add(new ResourceFile68k.Resource(TextDocument.PICT,256,null,0,new byte[16]));
		rf.write();
		check(!TextDocument.isTextDocument(pclip,FinderInfo68k.type(pclip)),"a text clipping without text is not a text document");
		System.arraycopy("clppdrag".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(pclip,info);
		d=TextDocument.read(pclip);
		check(TextDocument.isTextDocument(pclip,FinderInfo68k.type(pclip))&&d.pictureOnly()&&d.pictures.size()==1,"a picture clipping ('clpp') is shown with its 'PICT' 256 alone");
		check(!TextDocument.read(clip).pictureOnly(),"a text clipping is no picture clipping");

		//Internet location files: the URL in 'url ' 256, else 'TEXT' 256; URL Clerk's 'clpT'
		File web=new File(dir,"My web site");Files.write(web.toPath(),new byte[0]);
		System.arraycopy("ilhtdrag".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(web,info);
		rf=new ResourceFile68k(web);
		rf.add(new ResourceFile68k.Resource(TextDocument.TEXT,256,null,0,bytes("http://example.com/text","US-ASCII")));
		rf.add(new ResourceFile68k.Resource(InternetLocation.URL,256,null,0,bytes("http://example.com/","US-ASCII")));
		rf.write();
		check("http://example.com/".equals(InternetLocation.url(web,FinderInfo68k.type(web))),"an 'ilht' file's 'url ' 256");
		File mail=new File(dir,"My e-mail");Files.write(mail.toPath(),new byte[0]);
		System.arraycopy("ilmadrag".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(mail,info);
		rf=new ResourceFile68k(mail);
		rf.add(new ResourceFile68k.Resource(TextDocument.TEXT,256,null,0,bytes("mailto:someone@example.com\r","US-ASCII")));
		rf.write();
		check("mailto:someone@example.com".equals(InternetLocation.url(mail,FinderInfo68k.type(mail))),"an 'ilma' file's 'TEXT' 256");
		File clerk=new File(dir,"tidBits");Files.write(clerk.toPath(),new byte[0]);
		System.arraycopy("clpTdrNe".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(clerk,info);
		rf=new ResourceFile68k(clerk);
		rf.add(new ResourceFile68k.Resource(TextDocument.TEXT,256,null,0,bytes("http://www.tidbits.com/","US-ASCII")));
		rf.write();
		check("http://www.tidbits.com/".equals(InternetLocation.url(clerk,FinderInfo68k.type(clerk))),"URL Clerk's 'clpT' clipping");
		check(InternetLocation.url(clip,FinderInfo68k.type(clip))==null,"a text clipping is no Internet location");
		check(InternetLocation.url(bytes("Just some words","US-ASCII"))==null&&InternetLocation.url(bytes("<URL:ftp://ftp.example.com/>","US-ASCII")).equals("ftp://ftp.example.com/"),"what counts as a URL");

		for(File f:dir.listFiles())f.delete();dir.delete();
		if(failures>0)throw new AssertionError(failures+" failure(s)");
		System.out.println("TextDocumentTest: all passed");
	}
	static void run(byte[] styl,int i,int start,int font,int face,int size,int r,int g,int b){
		int at=2+i*20;
		styl[at]=(byte)(start>>24);styl[at+1]=(byte)(start>>16);styl[at+2]=(byte)(start>>8);styl[at+3]=(byte)start;
		styl[at+4]=0;styl[at+5]=16;styl[at+6]=0;styl[at+7]=12; // line height, ascent
		styl[at+8]=(byte)(font>>8);styl[at+9]=(byte)font;styl[at+10]=(byte)face;
		styl[at+12]=(byte)(size>>8);styl[at+13]=(byte)size;
		styl[at+14]=(byte)(r>>8);styl[at+15]=(byte)r;styl[at+16]=(byte)(g>>8);styl[at+17]=(byte)g;styl[at+18]=(byte)(b>>8);styl[at+19]=(byte)b;
	}
}

/** File ▸ Export 3D as USDZ… (SHADER-SPEC-ja.md §9): the dialogs round Scene3DUsdz */
final class Scene3DUsdzExport {
	private Scene3DUsdzExport(){}

	/** File ▸ Export 3D as USDZ… (desktop only): the card's 3D to a file chosen in the stack's folder, then what was left out */
	static void fromMenu(){
		OStack stack=PCARD.pc==null?null:PCARD.pc.stack;
		if(stack==null)return;
		International intl=PCARD.pc.intl;
		Scene3DPart part=Scene3DPanorama.shown(stack.curCard);
		if(part==null){ new GDialog(PCARD.pc,intl.getDialogText("There is no 3D on this card"),null,"OK",null,null); return; }
		UsdzScene3D.Made m=Scene3DUsdz.of(part);
		if(m.notes.contains(UsdzScene3D.NOTE_EMPTY)){ new GDialog(PCARD.pc,intl.getDialogText(UsdzScene3D.NOTE_EMPTY),null,"OK",null,null); return; }
		String name=stack.name==null||stack.name.isBlank()?"Untitled":stack.name.trim().replace('/','_').replace(':','_');
		javax.swing.JFileChooser chooser=new javax.swing.JFileChooser();
		java.io.File dir=stack.file==null?null:GMenuBrowse.stackChooserDirectory(stack.file);
		if(dir!=null)chooser.setCurrentDirectory(dir);
		chooser.setSelectedFile(new java.io.File(name+".usdz"));
		chooser.setDialogType(javax.swing.JFileChooser.SAVE_DIALOG);
		if(PCARD.showFileChooser(chooser,PCARD.pc,true)!=javax.swing.JFileChooser.APPROVE_OPTION)return;
		java.io.File out=chooser.getSelectedFile();
		if(out==null)return;
		if(!out.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".usdz"))out=new java.io.File(out.getParentFile(),out.getName()+".usdz");
		try{ java.nio.file.Files.write(out.toPath(),m.bytes); }
		catch(java.io.IOException e){ new GDialog(PCARD.pc,International.tc("error","The file could not be written ({0}).",String.valueOf(e.getMessage()))+"\r"+out.getPath(),null,"OK",null,null); return; }
		StringBuilder text=new StringBuilder(intl.getDialogText("The 3D was exported as a USDZ file.")).append('\r').append(out.getPath());
		for(String note:m.notes)text.append("\r• ").append(intl.getDialogText(note));
		new GDialog(PCARD.pc,text.toString(),null,"OK",null,null);
	}
}

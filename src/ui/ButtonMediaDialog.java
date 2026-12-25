import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.List;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/** GIF/MP4 inspector. Draft settings are applied explicitly; transport affects only session state. */
final class ButtonMediaDialog extends JDialog {
    private final IconTypeEditor icons;
    private final OButton button;
    private final OStack stack;
    private final JTextField path=new JTextField(32);
    // Two-way choices are radio buttons and check boxes, shown at once (a pop-up hides its choices until it is opened);
    // the media's kind (GIF or MP4) comes from the file itself.
    private final JRadioButton embed=new JRadioButton(International.t("Embed in stack")),link=new JRadioButton(International.t("Link to file"));
    // the display as a button's icon (Button Info's "Scale Icon" and "Preserve Icon Aspect")
    private final JCheckBox scale=new JCheckBox(International.t("Scale to button")),aspect=new JCheckBox(International.t("Preserve aspect ratio"));
    private final JRadioButton autoStart=new JRadioButton(International.t("Start automatically")),scriptStart=new JRadioButton(International.t("Start by script"));
    private final ButtonGroup starts=new ButtonGroup();
    private final JCheckBox repeat=new JCheckBox(International.t("Repeat")),controller=new JCheckBox(International.t("Show controller"));
    private final JLabel kind=new JLabel(" ");
    private final JLabel status=new JLabel(" ");
    private final JButton apply=new JButton(International.t("Apply"));
    private final JButton remove=new JButton(International.t("Remove media"));
    private JPanel form,transport;
    private final JSpinner time=new JSpinner(new SpinnerNumberModel(0L,0L,86400000000L,20L));
    private final Timer refresh=new Timer(100,e->refresh());
    private File selected;
    /** the settings as the dialog showed them first: a choice left alone keeps the media's own value (a "cover" fit, a
     *  "click" start or the GIF's own repeat count, which this dialog no longer offers) */
    private final boolean scaleShown,aspectShown,repeatShown;
    private final JSpinner volume=new JSpinner(new SpinnerNumberModel(100,0,100,1));
    private final JCheckBox muted=new JCheckBox(International.t("Mute")),keyEnabled=new JCheckBox(International.t("Color key"));
    private final JSpinner from=new JSpinner(new SpinnerNumberModel(0L,0L,86400000L,100L)),to=new JSpinner(new SpinnerNumberModel(0L,0L,86400000L,100L));
    private final JSpinner tolerance=new JSpinner(new SpinnerNumberModel(0,0,255,1)),feather=new JSpinner(new SpinnerNumberModel(0,0,255,1));
    private final JButton keyColor=new JButton(International.t("Key color…"));
    private int rgb=0x00ff00;
    private boolean busy;

    static void open(IconTypeEditor icons,OButton button,File file){
        for(Window child:icons.getOwnedWindows()){
            if(child instanceof ButtonMediaDialog dialog&&dialog.isDisplayable()){
                if(dialog.button!=button&&!dialog.busy){dialog.dispose();continue;} // (another button's: this one's is wanted)
                if(file!=null&&!dialog.busy&&dialog.button==button)dialog.selectFile(file);
                dialog.toFront();
                return;
            }
        }
        ButtonMediaDialog dialog=new ButtonMediaDialog(icons,button);
        if(file!=null)dialog.selectFile(file);
        dialog.setVisible(true);
    }
    private ButtonMediaDialog(IconTypeEditor icons,OButton button){
        super(icons,International.t("GIF / MP4…"),ModalityType.MODELESS);this.icons=icons;this.button=button;stack=((OCardBase)button.parent).stack;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);setLayout(new BorderLayout(8,8));
        form=new JPanel(new GridLayout(0,2,8,8));form.setBorder(BorderFactory.createEmptyBorder(12,12,0,12));
        form.add(new JLabel(International.t("Media file:")));JPanel source=new JPanel(new BorderLayout(4,0));source.add(path);
        JButton browse=new JButton(International.t("Browse…"));source.add(browse,BorderLayout.EAST);form.add(source);
        form.add(new JLabel(International.t("Media type:")));form.add(kind);
        form.add(new JLabel(International.t("Storage:")));form.add(row(embed,link));
        form.add(new JLabel(International.t("Display:")));form.add(row(scale,aspect));
        form.add(new JLabel(International.t("Start:")));form.add(row(autoStart,scriptStart));
        form.add(new JLabel(International.t("Playback:")));form.add(row(repeat,controller));
        form.add(new JLabel(International.t("Volume:")));JPanel sound=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));sound.add(volume);sound.add(muted);form.add(sound);
        form.add(new JLabel(International.t("Start / End (ms, 0 = full):")));JPanel range=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));range.add(from);range.add(to);form.add(range);
        form.add(keyEnabled);JPanel key=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));key.add(keyColor);key.add(new JLabel(International.t("Tolerance:")));key.add(tolerance);key.add(new JLabel(International.t("Feather:")));key.add(feather);form.add(key);
        add(form,BorderLayout.NORTH);
        ButtonGroup stores=new ButtonGroup();stores.add(embed);stores.add(link);starts.add(autoStart);starts.add(scriptStart);
        java.awt.Component[] cells=form.getComponents();form.removeAll();form.setLayout(new java.awt.GridBagLayout());
        for(int i=0;i<cells.length;i++){
            java.awt.GridBagConstraints constraints=new java.awt.GridBagConstraints();constraints.gridx=i%2;constraints.gridy=i/2;
            constraints.weightx=i%2==0?0:1;constraints.fill=java.awt.GridBagConstraints.HORIZONTAL;constraints.insets=new java.awt.Insets(4,0,4,i%2==0?14:0);
            form.add(cells[i],constraints);
        }
        ButtonMedia m=button.media;
        volume.setValue(m.volume);muted.setSelected(m.muted);from.setValue(m.inMs);to.setValue(m.outMs);keyEnabled.setSelected(m.key.enabled);rgb=m.key.rgb;tolerance.setValue(m.key.tolerance);feather.setValue(m.key.feather);
        (m.uri.isEmpty()?embed:link).setSelected(true);
        path.setText(mediaPath(stack,m));
        scaleShown=!m.fit.equals("native");aspectShown=!m.fit.equals("stretch");scale.setSelected(scaleShown);aspect.setSelected(aspectShown);
        if(m.start.equals("auto"))autoStart.setSelected(true);else if(m.start.equals("script"))scriptStart.setSelected(true);
        // the media's own repeat count (-1): a GIF's loop count, mostly forever; a movie plays once
        repeatShown=m.repeat==0||m.repeat<0&&!m.video();repeat.setSelected(repeatShown);controller.setSelected(m.controller);
        scale.addActionListener(e->videoControls());
        JPanel center=new JPanel(new GridLayout(0,1));center.add(new JLabel(International.t("Playback controls use the applied media.")));
        transport=new JPanel(new FlowLayout());
        for(String action:new String[]{"playing","paused","rewind"}){
            JButton control=new JButton(action.equals("playing")?International.t("Play"):action.equals("paused")?International.t("Pause / Stop"):International.t("Rewind"));
            control.addActionListener(e->control(action));transport.add(control);
        }
        transport.add(time);transport.add(new JLabel("ms"));JButton seek=new JButton(International.t("Seek"));transport.add(seek);
        seek.addActionListener(e->{OCard cd=card();if(cd!=null){stack.animations.seek(button,cd,((Number)time.getValue()).longValue()*1000);AnimationDesktop.changed(stack);}});
        center.add(transport);center.add(status);center.setBorder(BorderFactory.createEmptyBorder(8,12,0,12));add(center);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));JButton close=new JButton(International.t("Close"));
        actions.add(remove);actions.add(apply);actions.add(close);add(actions,BorderLayout.SOUTH);
        browse.addActionListener(e->{JFileChooser chooser=new JFileChooser();chooser.setFileFilter(new FileNameExtensionFilter("GIF / MP4","gif","mp4","m4v"));if(chooser.showOpenDialog(this)==JFileChooser.APPROVE_OPTION)selectFile(chooser.getSelectedFile());});
        apply.addActionListener(e->apply());close.addActionListener(e->dispose());
        remove.addActionListener(e->{if(!busy){assign(ButtonMedia.NONE);selected=null;path.setText("");}});
        path.setTransferHandler(new TransferHandler(){
            public boolean canImport(TransferSupport support){return !busy&&support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);}
            public boolean importData(TransferSupport support){if(!canImport(support))return false;try{
                List<?> files=(List<?>)support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                if(files.size()!=1||!(files.get(0) instanceof File file))return false;selectFile(file);return true;
            }catch(Exception ex){return false;}}
        });
        addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){refresh.stop();}});
        path.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void insertUpdate(javax.swing.event.DocumentEvent e){videoControls();}
            public void removeUpdate(javax.swing.event.DocumentEvent e){videoControls();}
            public void changedUpdate(javax.swing.event.DocumentEvent e){videoControls();}
        });
        keyColor.setBackground(new java.awt.Color(rgb));keyColor.addActionListener(e->{java.awt.Color color=JColorChooser.showDialog(this,International.t("Key color…"),new java.awt.Color(rgb));if(color!=null){rgb=color.getRGB()&0xffffff;keyColor.setBackground(color);}});
        java.awt.Component[] named={path,kind,embed,link,scale,aspect,autoStart,scriptStart,repeat,controller,volume,muted,from,to,keyEnabled,keyColor,tolerance,feather,apply,remove,status};
        String[] names={"mediaPath","mediaType","mediaEmbed","mediaLink","mediaScale","mediaAspect","mediaStartAuto","mediaStartScript","mediaRepeat","mediaController","mediaVolume","mediaMuted","mediaIn","mediaOut","mediaKey","mediaKeyColor","mediaTolerance","mediaFeather","mediaApply","mediaRemove","mediaStatus"};
        for(int i=0;i<named.length;i++)named[i].setName(names[i]);
        videoControls();refresh.start();refresh();pack();setLocationRelativeTo(icons);
    }
    private static JPanel row(java.awt.Component... parts){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,8,0));for(java.awt.Component c:parts)p.add(c);return p;}
    static String mediaPath(OStack stack,ButtonMedia media){
        if(media.uri.isEmpty())return java.util.Objects.toString(stack.rsrc.getName1(media.resource,media.resourceType()),"");
        try{return MediaFiles.displayPath(java.net.URI.create(media.uri));}
        catch(IllegalArgumentException e){return media.uri;}
    }
    private void selectFile(File file){selected=file;path.setText(file.getAbsolutePath());}
    private File selectedFile(){return selected!=null&&path.getText().equals(selected.getAbsolutePath())?selected:null;}
    /** the media the dialog will apply is a movie: what the chosen file holds, else the assigned media's kind */
    private Boolean draftVideo(){
        File file=selectedFile();
        if(file==null){String text=path.getText().trim();
            if(text.isEmpty())return null;
            if(button.media.active()&&text.equals(mediaPath(stack,button.media)))return button.media.video();
            try{file=MediaFiles.localFile(stack,MediaFiles.reference(text));}catch(Exception e){return null;}
        }
        return isVideo(file);
    }
    /** GIF or MP4 from the file's first bytes ("GIF8", an ISO media "ftyp" box), the name only when it cannot be read */
    static Boolean isVideo(File file){
        if(file==null)return null;
        byte[] head=new byte[12];int n=0;
        try(java.io.InputStream in=new java.io.FileInputStream(file)){while(n<head.length){int r=in.read(head,n,head.length-n);if(r<0)break;n+=r;}}catch(java.io.IOException e){n=0;}
        if(n>=4&&head[0]=='G'&&head[1]=='I'&&head[2]=='F'&&head[3]=='8')return false;
        if(n>=8&&head[4]=='f'&&head[5]=='t'&&head[6]=='y'&&head[7]=='p')return true;
        String name=file.getName().toLowerCase(java.util.Locale.ROOT);
        return name.endsWith(".gif")?Boolean.FALSE:name.endsWith(".mp4")||name.endsWith(".m4v")?Boolean.TRUE:null;
    }
    private void videoControls(){
        Boolean kindNow=draftVideo();boolean video=!busy&&Boolean.TRUE.equals(kindNow);
        kind.setText(kindNow==null?" ":kindNow?"MP4 (H.264 / AAC)":"GIF");
        aspect.setEnabled(!busy&&scale.isSelected());
        for(java.awt.Component c:new java.awt.Component[]{controller,volume,muted,from,to,keyEnabled,keyColor,tolerance,feather})c.setEnabled(video);
    }
    private static void enable(java.awt.Container root,boolean enabled){for(java.awt.Component c:root.getComponents()){c.setEnabled(enabled);if(c instanceof java.awt.Container nested)enable(nested,enabled);}}
    private void loading(boolean value){busy=value;enable(form,!value);enable(transport,!value);apply.setEnabled(!value);remove.setEnabled(!value);videoControls();}
    private OCard card(){return AnimationSession.displayedCard(button);}
    private void control(String action){OCard cd=card();if(cd!=null){stack.animations.control(button,cd,action);AnimationDesktop.changed(stack);refresh();}}
    private void refresh(){
        if(busy)return;
        if(stack!=HZ.stack()||stack.curCard==null||!AuthoringUndo.attached(button)){dispose();return;} // (the button deleted too)
        OCard cd=card();if(cd==null)return;
        if(!button.media.active()){status.setText(International.t("No media assigned"));return;}
        String error=stack.animations.mediaError(button,cd);
        String state=switch(stack.animations.mediaState(button,cd)){case "playing" -> International.t("Play");case "loading" -> International.t("Loading media…");case "buffering" -> International.t("Waiting for media…");case "blocked" -> International.t("Click to start media");case "unavailable" -> International.t("Media unavailable");default -> International.t("Pause / Stop");};
        status.setText(error.isEmpty()?state+"  "+stack.animations.mediaTime(button,cd)/1000+" / "+stack.animations.mediaDuration(button,cd)/1000+" ms":error);
    }
    private void assign(ButtonMedia media){
        if(!media.uri.isEmpty())stack.animations.forgetLink(media.uri);
        AuthoringUndo.Snapshot before=AuthoringUndo.capture();button.media=media;((OCardBase)button.parent).changed=true;OStack.userEdit();
        AuthoringUndo.commit(before);AnimationDesktop.changed(stack);
        icons.refreshButtonIcon();
    }
    private void apply(){
        if(busy||stack!=HZ.stack()||!AuthoringUndo.attached(button))return;
        final ButtonMedia old=button.media;
        final Boolean kindNow=draftVideo();
        if(kindNow==null){JOptionPane.showMessageDialog(this,International.t("Choose a GIF or MP4 file."),International.t("GIF / MP4…"),JOptionPane.ERROR_MESSAGE);return;}
        final boolean video=kindNow;
        final String fitting=scale.isSelected()==scaleShown&&aspect.isSelected()==aspectShown?old.fit:!scale.isSelected()?"native":aspect.isSelected()?"contain":"stretch";
        final String starting=autoStart.isSelected()?"auto":scriptStart.isSelected()?"script":old.start;
        final int loops=repeat.isSelected()==repeatShown&&old.active()&&old.video()==video?old.repeat:repeat.isSelected()?0:1;
        final boolean link=this.link.isSelected(),bar=controller.isSelected();
        final long in=((Number)from.getValue()).longValue(),out=((Number)to.getValue()).longValue();
        final int gain=((Number)volume.getValue()).intValue();final boolean mute=muted.isSelected();
        final ChromaKey key=new ChromaKey(keyEnabled.isSelected(),rgb,((Number)tolerance.getValue()).intValue(),((Number)feather.getValue()).intValue());

        try {
            final boolean keep=!link&&selectedFile()==null&&old.active()&&old.video()==video&&path.getText().equals(stack.rsrc.getName1(old.resource,old.resourceType()));
            if(keep&&!video){assign(new ButtonMedia(old.resource,"",fitting,starting,loops));return;}
            final File file=keep?new File(stack.rsrc.getFilePathAll(old.resource,old.resourceType())):MediaFiles.localFile(stack,MediaFiles.reference(path.getText()));
            loading(true);status.setText(International.t("Loading media…"));
            new SwingWorker<Object[],Void>(){
                protected Object[] doInBackground() throws Exception{
                    if(!video)return new Object[]{GifImport.convert(file)};
                    ButtonVideoTools.Info info=keep?new ButtonVideoTools.Info(old.videoWidth,old.videoHeight,old.videoDurationMs,old.audio):ButtonVideoTools.probe(file);
                    if(in>=info.durationMs()||out>info.durationMs()||out>0&&out<=in)throw new java.io.IOException("Invalid video start/end range");
                    java.awt.image.BufferedImage image=!keep||in!=old.inMs?ButtonVideoTools.poster(file,info,in):null;
                    return new Object[]{info,image};
                }
                protected void done(){try{
                    Object[] result=get();if(!isDisplayable()||stack!=HZ.stack()||!AuthoringUndo.attached(button))return;
                    Rsrc resources=icons.session.work;
                    int id=keep?old.resource:link?0:video?MediaImport.addFile(resources,file,"VIDE",16000):MediaImport.addAnimation(resources,file.getName(),(byte[])result[0],16000);
                    String uri=link?MediaFiles.reference(stack,file).toString():"";
                    int posterId=old.video()?old.poster:0;
                    if(video&&result[1]!=null)posterId=MediaImport.addIcon(resources,file.getName()+" poster",(java.awt.image.BufferedImage)result[1],16000);
                    // Save through the same resource session as the icon picker so a later icon save keeps the media.
                    if((!keep&&!link||video&&result[1]!=null)&&!icons.session.save())return;
                    if(video){ButtonVideoTools.Info info=(ButtonVideoTools.Info)result[0];
                        assign(new ButtonMedia(id,uri,fitting,starting,loops,"video",info.width(),info.height(),info.durationMs(),info.audio(),gain,mute,in,out,posterId,key,bar));
                    }else assign(new ButtonMedia(id,uri,fitting,starting,loops));
                    selected=null;path.setText(link?MediaFiles.displayPath(MediaFiles.reference(stack,file)):stack.rsrc.getName1(id,button.media.resourceType()));
                }catch(Exception ex){Throwable cause=ex.getCause()==null?ex:ex.getCause();JOptionPane.showMessageDialog(ButtonMediaDialog.this,cause.getMessage(),International.t("GIF / MP4…"),JOptionPane.ERROR_MESSAGE);}
                finally{loading(false);refresh();}}
            }.execute();
        }catch(Exception ex){JOptionPane.showMessageDialog(this,ex.getMessage(),International.t("GIF / MP4…"),JOptionPane.ERROR_MESSAGE);}
    }
}

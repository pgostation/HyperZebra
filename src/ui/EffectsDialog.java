import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.Component;
import javax.swing.*;

/** Appearance settings for the object whose Info dialog opened this editor, with live preview on the card. */
final class EffectsDialog extends JPanel {
    static final String[] KINDS={"none","blur","grayscale","sepia","invert","brightness","contrast","saturate","hue","opacity","custom"};
    static final String[] LABELS={"None","Blur","Grayscale","Sepia","Invert","Brightness","Contrast","Saturation","Hue rotation","Opacity","Custom / SVG"};
    final JComboBox<String> kind=new JComboBox<>();
    final JSlider amount=new JSlider(),strength=new JSlider(0,100,100);
    final JLabel amountValue=new JLabel(),strengthValue=new JLabel(),error=new JLabel(" ");
    final JTextArea source=new JTextArea(5,48);
    final JButton apply=new JButton(International.t("Apply"));
    private final OObject object;
    private boolean loading;

    EffectsDialog(OObject object) {
        super(new BorderLayout(10,10));setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        this.object=object;
        for(String label:LABELS)kind.addItem(International.t(label));
        JPanel form=new JPanel(new GridLayout(0,2,8,8));
        form.add(new JLabel(International.t("Effect target:")));
        form.add(new JLabel(object instanceof OStack?International.t("Whole visible card"):object instanceof OPicture?((OPicture)object).parent.getShortName()+" / "+International.t("Picture only"):object.getShortName()));
        form.add(new JLabel(International.t("Effect:")));form.add(kind);
        addPixelFilters(form);
        JPanel amountRow=new JPanel(new BorderLayout(6,0));amountRow.add(amount);amountRow.add(amountValue,BorderLayout.EAST);
        form.add(new JLabel(International.t("Effect amount:")));form.add(amountRow);
        JPanel strengthRow=new JPanel(new BorderLayout(6,0));strengthRow.add(strength);strengthRow.add(strengthValue,BorderLayout.EAST);
        form.add(new JLabel(International.t("Effect strength (%):")));form.add(strengthRow);add(form,BorderLayout.NORTH);
        JPanel edit=new JPanel(new BorderLayout(4,4));
        edit.add(new JLabel(International.t("Effects in order, separated by semicolons, or an SVG filter:")),BorderLayout.NORTH);
        edit.add(new JScrollPane(source));
        JPanel footer=new JPanel(new BorderLayout(8,4));footer.add(error);footer.add(apply,BorderLayout.EAST);edit.add(footer,BorderLayout.SOUTH);add(edit);
        kind.addActionListener(e -> {if(!loading){configureAmount(true);preset();}});
        amount.addChangeListener(e -> {amountValue.setText(Integer.toString(amount.getValue()));if(!loading)preset();});
        strength.addChangeListener(e -> {strengthValue.setText(strength.getValue()+"%");if(!loading)change("effectstrength",Integer.toString(strength.getValue()));});
        apply.addActionListener(e -> {if(change("effects",source.getText()))load();});
        load();
    }
    private void addPixelFilters(JPanel form) {
        OStack stack=HZ.stack();
        if (stack==null) return;
        var filters=stack.pixelEffects.definitions().stream().filter(def->!def.transition()).toList();
        if (filters.isEmpty()) return;
        JComboBox<PixelEffects.Definition> programs=new JComboBox<>();
        for (var def:filters) programs.addItem(def);
        programs.setSelectedIndex(-1);
        programs.setName("pixelFilter");
        programs.addActionListener(event->{
            var def=(PixelEffects.Definition)programs.getSelectedItem();
            if (def!=null) {
                source.setText("pixel "+def.name());
                apply.doClick();
            }
        });
        form.add(new JLabel(International.t("Pixel filter")));
        form.add(programs);
    }
    private OObject target(){return object;}
    private void load() {
        loading=true;
        try {
            VisualEffects fx=EffectProperties.settings(target(),false);source.setText(fx.text);source.setCaretPosition(0);
            strength.setValue(Math.round(fx.strength));strengthValue.setText(strength.getValue()+"%");
            String[] words=fx.text.split("\\s+");int index=fx.text.isEmpty()?0:KINDS.length-1;
            if(words.length<=2)for(int i=1;i<KINDS.length-1;i++)if(KINDS[i].equals(words[0]))index=i;
            kind.setSelectedIndex(index);configureAmount(false);
            if(index>0&&index<KINDS.length-1&&words.length==2)try{amount.setValue(Math.round(Float.parseFloat(words[1])));}catch(NumberFormatException ignored){}
            amountValue.setText(Integer.toString(amount.getValue()));error.setText(" ");
        } catch(xTalkException e){error.setText(e.getMessage());}
        finally{loading=false;}
    }
    private void configureAmount(boolean reset) {
        String k=KINDS[kind.getSelectedIndex()];
        boolean previous=loading;loading=true;
        amount.setMinimum(k.equals("hue")?-360:0);
        amount.setMaximum(k.equals("blur")?32:k.equals("hue")?360:k.equals("brightness")||k.equals("contrast")||k.equals("saturate")?400:100);
        amount.setEnabled(!k.equals("none")&&!k.equals("custom"));
        if(reset)amount.setValue(k.equals("blur")?4:k.equals("hue")?0:100);
        loading=previous;
    }
    private void preset() {
        String k=KINDS[kind.getSelectedIndex()];if(k.equals("custom"))return;
        String text=k.equals("none")?"":k+" "+amount.getValue();
        if(change("effects",text))source.setText(text);
    }
    private boolean change(String property,String value) {
        try {TUtil.SetProperty(target(),property,value);OStack.userEdit();error.setText(" ");return true;}
        catch(xTalkException e){error.setText(International.t(e.getMessage()));return false;}
    }
    static void open(Component owner,OObject object) {
        if(PCARD.pc==null||HZ.stack()==null||HZ.stack().curCard==null||!EffectProperties.supports(object))return;
        AuthoringUndo.Snapshot before=AuthoringUndo.capture();
        try {
            EffectsDialog editor=new EffectsDialog(object);
            String close=International.t("Close");
            JOptionPane.showOptionDialog(owner,editor,International.t("Appearance Effects"),JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,new Object[]{close},close);
        } finally {AuthoringUndo.commit(before);}
    }
}

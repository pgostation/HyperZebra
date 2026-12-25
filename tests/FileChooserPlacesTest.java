import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JFileChooser;
import javax.swing.JList;

/**
 * The "Places" list of the launcher's file dialogs (FileChooserPlaces): Swing's chooser has no Finder sidebar and,
 * on macOS, its only root is "/" with /Volumes hidden, so a mounted volume was unreachable. Every volume must be
 * listed, each one only once, and picking one must take the chooser there.
 */
public class FileChooserPlacesTest {
    public static void main(String[] args) throws Exception {
        JFileChooser chooser=new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        FileChooserPlaces.attach(chooser);
        JList<?> list=listOf(chooser.getAccessory());
        if(list==null) throw new AssertionError("no Places list in the chooser accessory");
        List<String> paths=new ArrayList<String>();
        for(int i=0;i<list.getModel().getSize();i++) paths.add(pathOf(list.getModel().getElementAt(i)));

        File home=new File(System.getProperty("user.home","."));
        assertHas(paths,home.getCanonicalPath(),"the home folder");
        assertHas(paths,AppPaths.stateDirectory().getCanonicalPath(),"HyperZebra HD");
        File[] roots=File.listRoots();
        if(roots!=null)for(File root:roots)if(root.isDirectory())assertHas(paths,root.getCanonicalPath(),"the root "+root);
        File[] mounted=new File("/Volumes").listFiles();
        if(mounted!=null)for(File volume:mounted){
            String name=volume.getName();
            if(name.startsWith(".")||name.startsWith("com.apple."))continue; //Appleの内部マウント(スナップショット)は出さない
            if(volume.isDirectory()) assertHas(paths,volume.getCanonicalPath(),"the volume "+name);
        }
        //起動ボリュームはFinderの名前で出す("/"ではなく"Macintosh HD")
        File boot=new File("/Volumes/Macintosh HD");
        if(boot.isDirectory()) assertName(list,boot.getCanonicalPath(),boot.getName());
        for(int i=0;i<paths.size();i++)
            if(paths.indexOf(paths.get(i))!=i) throw new AssertionError("listed twice: "+paths.get(i));

        //選ぶとそのフォルダへ移動する(ボリュームがあればボリュームで、無ければホームで確かめる)
        int target=paths.size()-1;
        list.setSelectedIndex(target);
        String went=chooser.getCurrentDirectory().getCanonicalPath();
        if(!went.equals(paths.get(target))) throw new AssertionError("picking a place did not move the chooser: "+went+" != "+paths.get(target));
        System.out.println("FileChooserPlacesTest passed ("+paths.size()+" places)");
        //移動先の一覧はSwingの非デーモンスレッドが読む: 遅い外付けボリュームだと読み終わらずJVMが終わらないので待たない
        System.exit(0);
    }

    private static void assertName(JList<?> list,String path,String name) throws Exception {
        for(int i=0;i<list.getModel().getSize();i++){
            Object place=list.getModel().getElementAt(i);
            if(pathOf(place).equals(path)&&String.valueOf(place).equals(name)) return;
        }
        throw new AssertionError("Places does not show "+path+" as \""+name+"\"");
    }

    private static void assertHas(List<String> paths,String path,String what){
        if(!paths.contains(path)) throw new AssertionError("Places is missing "+what+": "+path+" in "+paths);
    }

    private static String pathOf(Object place) throws Exception {
        java.lang.reflect.Field field=place.getClass().getDeclaredField("file");
        field.setAccessible(true);
        return ((File)field.get(place)).getCanonicalPath();
    }

    private static JList<?> listOf(java.awt.Component component){
        if(component instanceof JList) return (JList<?>)component;
        if(component instanceof java.awt.Container)
            for(java.awt.Component child:((java.awt.Container)component).getComponents()){
                JList<?> found=listOf(child);
                if(found!=null) return found;
            }
        return null;
    }
}

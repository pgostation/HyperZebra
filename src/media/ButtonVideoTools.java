import java.io.*;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Desktop MP4 metadata and bounded decoder pipes. The OS helper takes precedence over FFmpeg. */
final class ButtonVideoTools {
    record Info(int width,int height,long durationMs,boolean audio) {}
    record Command(List<String> args, boolean nativeDecoder) {
        Process start() throws IOException {
            try {
                Process process=new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                try{process.getOutputStream().close();}
                catch(IOException e){process.destroyForcibly();throw e;}
                return process;
            } catch(IOException e) {
                throw new IOException(nativeDecoder ? "Cannot start the OS MP4 decoder"
                    : "FFmpeg and FFprobe are required when the OS MP4 decoder is unavailable (hz.ffmpeg / hz.ffprobe)",e);
            }
        }
    }

    private static final ScheduledExecutorService timeout=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"Video process timeout");t.setDaemon(true);return t;});
    static String tool(String name){
        String override=System.getProperty("hz."+name);if(override!=null&&!override.isBlank())return override;
        String suffix=System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("win")?".exe":"";
        for(String dir:new String[]{new File(AppPaths.distributionDirectory(),"Support Files/FFmpeg").getPath(),"/opt/homebrew/bin","/usr/local/bin","/usr/bin"}){
            File file=new File(dir,name+suffix);if(file.isFile()&&file.canExecute())return file.getAbsolutePath();
        }
        return name+suffix;
    }
    static File nativeHelper() {
        String override=System.getProperty("hz.video.helper");
        if(override!=null)return override.equals("none")?null:new File(override).getAbsoluteFile();
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        String name=os.startsWith("mac")?"hz-video":os.startsWith("windows")?"hz-video.exe":null;
        if(name==null)return null;
        // jpackage and JAR releases place the helper beside the JAR. Developer tools use build/classes.
        try {
            File code=new File(ButtonVideoTools.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File directory=code.getParentFile();
            if(directory!=null){
                File helper=new File(directory,name);
                if(helper.isFile()&&helper.canExecute())return helper;
            }
        }catch(java.net.URISyntaxException ignored){}
        return null;
    }

    interface Decode<T> { T read(Command command) throws IOException; }
    private interface Fallback<T> { T read() throws IOException; }

    private static <T> T preferNative(Command command, Decode<T> nativeDecode, Fallback<T> fallback) throws IOException {
        if(command==null)return fallback.read();
        try{return nativeDecode.read(command);}
        catch(IOException nativeFailure){
            if(Thread.currentThread().isInterrupted())throw nativeFailure;
            try{return fallback.read();}
            catch(IOException e){e.addSuppressed(nativeFailure);throw e;}
        }
    }

    private static Command nativeCommand(String mode,File file,String... parameters) {
        File helper=nativeHelper();
        if(helper==null)return null;
        List<String> args=new ArrayList<>(List.of(helper.getPath(),mode,file.getAbsolutePath()));
        args.addAll(List.of(parameters));
        return new Command(args,true);
    }

    static ScheduledFuture<?> deadline(Process process) {
        return timeout.schedule(process::destroyForcibly,30,TimeUnit.SECONDS);
    }

    static byte[] capture(List<String> args,int limit) throws IOException {
        return capture(new Command(args,false),limit);
    }

    private static byte[] capture(Command command,int limit) throws IOException {
        Process p=command.start();ScheduledFuture<?> kill=deadline(p);
        try(InputStream in=p.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] block=new byte[8192];int n;while((n=in.read(block))>=0){if(out.size()+n>limit)throw new IOException("Video decoder output exceeds its limit");out.write(block,0,n);}
            checkExit(p);return out.toByteArray();
        }finally{kill.cancel(false);p.destroyForcibly();}
    }

    static void checkExit(Process process) throws IOException {
        try {
            if(!process.waitFor(5,TimeUnit.SECONDS)||process.exitValue()!=0)
                throw new IOException("Cannot decode MP4 (unsupported, damaged, or decoder timed out)");
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Video decoding interrupted",e);}
    }

    static Info probe(File file) throws IOException {
        validateFile(file);
        return preferNative(nativeCommand("probe",file),ButtonVideoTools::probeNative,()->probeFFmpeg(file));
    }

    private static Info probeNative(Command command) throws IOException {
        try {
            String[] values=new String(capture(command,128),StandardCharsets.US_ASCII).trim().split("\\s+");
            if(values.length!=4)throw new IOException("Invalid OS MP4 metadata");
            int w=Integer.parseInt(values[0]),h=Integer.parseInt(values[1]);
            long duration=Long.parseLong(values[2]);
            if(!validGeometry(w,h,duration)||!Set.of("0","1").contains(values[3]))
                throw new IOException("Invalid OS MP4 metadata");
            return new Info(w,h,duration,values[3].equals("1"));
        }catch(NumberFormatException e){throw new IOException("Invalid OS MP4 metadata",e);}
    }

    private static boolean validGeometry(int w,int h,long duration) {
        return w>0&&h>0&&w<=1920&&h<=1920&&(long)w*h<=ButtonVideo.MAX_PIXELS&&duration>0&&duration<=86400000;
    }

    private static Info probeFFmpeg(File file) throws IOException {
        String text=new String(capture(List.of(tool("ffprobe"),"-v","error","-select_streams","v:0","-show_entries",
            "stream=codec_name,profile,level,pix_fmt,width,height,avg_frame_rate:stream_tags=rotate:stream_side_data=rotation:format=duration,format_name","-of","default=noprint_wrappers=1",file.getAbsolutePath()),16384),StandardCharsets.UTF_8);
        Map<String,String> values=new HashMap<>();for(String line:text.split("\\R")){int eq=line.indexOf('=');if(eq>0)values.put(line.substring(0,eq),line.substring(eq+1));}
        try {
            if(!"h264".equals(values.get("codec_name"))||!"yuv420p".equals(values.get("pix_fmt"))||!values.getOrDefault("format_name","").contains("mp4"))throw new IllegalArgumentException();
            if(!Set.of("Constrained Baseline","Baseline","Main","High").contains(values.getOrDefault("profile",""))||Integer.parseInt(values.get("level"))>42)throw new IllegalArgumentException();
            int w=Integer.parseInt(values.get("width")),h=Integer.parseInt(values.get("height"));
            int rotation=(int)Math.round(Double.parseDouble(values.getOrDefault("rotation",values.getOrDefault("TAG:rotate","0"))));
            if(rotation%90!=0)throw new IllegalArgumentException();if(Math.abs(rotation)%180==90){int tmp=w;w=h;h=tmp;}
            long duration=Math.round(Double.parseDouble(values.get("duration"))*1000);
            String[] fraction=values.getOrDefault("avg_frame_rate","30/1").split("/");double fps=Double.parseDouble(fraction[0])/(fraction.length>1?Double.parseDouble(fraction[1]):1);
            if(!validGeometry(w,h,duration)||!Double.isFinite(fps)||fps<=0||fps>60.01)throw new IllegalArgumentException();
            String audio=new String(capture(List.of(tool("ffprobe"),"-v","error","-select_streams","a:0","-show_entries","stream=codec_name","-of","csv=p=0",file.getAbsolutePath()),1024),StandardCharsets.UTF_8).trim();
            if(!audio.isEmpty()&&!audio.equals("aac"))throw new IllegalArgumentException();
            return new Info(w,h,duration,!audio.isEmpty());
        }catch(RuntimeException e){throw new IOException("Use MP4 with 8-bit H.264 Baseline/Main/High (yuv420p, level <= 4.2), AAC or no audio, up to 1080p / 60 fps / 24 hours",e);}
    }
    static void validateFile(File file) throws IOException {if(!file.isFile()||file.length()<16||file.length()>ButtonVideo.MAX_FILE_BYTES)throw new IOException("MP4 is missing or exceeds 256 MB");}
    private static List<String> decode(File file,long us,boolean audio,boolean oneFrame){
        List<String> cmd=new ArrayList<>(List.of(tool("ffmpeg"),"-v","error","-nostdin","-threads","2","-ss",String.format(Locale.ROOT,"%.6f",us/1e6),"-i",file.getAbsolutePath()));
        if(audio)cmd.addAll(List.of("-map","0:a:0","-vn","-ac","2","-ar","48000","-f","s16le","pipe:1"));
        else {cmd.addAll(List.of("-map","0:v:0","-an","-vf","fps=30","-threads","2"));if(oneFrame)cmd.addAll(List.of("-frames:v","1"));cmd.addAll(List.of("-pix_fmt","rgba","-f","rawvideo","pipe:1"));}
        return cmd;
    }
    static <T> T video(File file,Info info,long us,boolean single,Decode<T> reader) throws IOException {
        return preferNative(nativeCommand("video",file,Long.toString(us),single?"1":"0",
            Integer.toString(info.width),Integer.toString(info.height)),reader,
            ()->reader.read(new Command(decode(file,us,false,single),false)));
    }

    static <T> T audio(File file,long us,Decode<T> reader) throws IOException {
        return preferNative(nativeCommand("audio",file,Long.toString(us)),reader,
            ()->reader.read(new Command(decode(file,us,true,false),false)));
    }

    static BufferedImage poster(File file,Info info,long ms) throws IOException {
        long target=Math.min(Math.max(0,ms),info.durationMs);
        boolean tail=target>=info.durationMs-1000;
        long from=tail?Math.max(0,info.durationMs-1000):target;
        int size=info.width*info.height*4;
        byte[] rgba=video(file,info,from*1000,!tail,command->{
            if(!tail){
                byte[] frame=capture(command,size);
                if(frame.length!=size)throw new IOException("Cannot read MP4 poster");
                return frame;
            }
            Process p=command.start();ScheduledFuture<?> kill=deadline(p);
            byte[] frame=new byte[size],next=new byte[size];boolean any=false;
            try(InputStream in=p.getInputStream()){
                for(int i=0;;i++){
                    int n=in.readNBytes(next,0,size);
                    if(n==0){checkExit(p);break;}
                    if(n!=size)throw new IOException("Incomplete MP4 poster");
                    byte[] swap=frame;frame=next;next=swap;
                    any=true;if(from+i*1000/30>=target-34)break;
                }
                if(!any)throw new IOException("Cannot read MP4 poster");
                return frame;
            }finally{kill.cancel(false);p.destroyForcibly();}
        });
        BufferedImage image=new BufferedImage(info.width,info.height,BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,info.width,info.height,argb(rgba),0,info.width);return image;
    }

    static int[] argb(byte[] rgba) {
        int[] pixels=new int[rgba.length/4];
        argb(rgba,pixels);
        return pixels;
    }

    static void argb(byte[] rgba,int[] pixels) {
        for (int i=0,j=0;i<pixels.length;i++,j+=4)
            pixels[i]=(rgba[j+3]&255)<<24|(rgba[j]&255)<<16|(rgba[j+1]&255)<<8|rgba[j+2]&255;
    }
}

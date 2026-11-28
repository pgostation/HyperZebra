import java.io.*;
import java.util.concurrent.*;
import javax.sound.sampled.*;

/** Two live video frame buffers, a bounded PCM pipe, and the audio device's sample clock. */
final class DesktopButtonVideo extends ButtonVideo {
    private static final java.util.concurrent.atomic.AtomicInteger openClips=new java.util.concurrent.atomic.AtomicInteger();
    private final ButtonMedia media;private final File file;
    private final ThreadPoolExecutor decoder=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,new LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"Button video decoder");t.setDaemon(true);return t;});
    private Future<?> task;private volatile long generation;private volatile Process videoProcess;
    private volatile HzImage image;private volatile String status="loading",problem="";
    private volatile boolean closed;private volatile long position,baseTime,started;
    private volatile int level=100;private volatile boolean muted;
    private volatile AudioRun audio;
    DesktopButtonVideo(OStack stack,ButtonMedia media) throws IOException {
        this.media=media;
        try{file=media.uri.isEmpty()?new File(stack.rsrc.getFilePathAll(media.resource,"VIDE")):MediaFiles.localFile(stack,new java.net.URI(media.uri));}
        catch(Exception e){throw new IOException("MP4 file not found",e);}
        ButtonVideoTools.validateFile(file);
        if(media.videoWidth<1||media.videoHeight<1||(long)media.videoWidth*media.videoHeight>MAX_PIXELS)throw new IOException("Invalid MP4 dimensions");
        if(openClips.incrementAndGet()>16){openClips.decrementAndGet();decoder.shutdownNow();throw new IOException("At most 16 video sessions may be retained; close the stack to release them");}
        position=media.inMs*1000;level=media.volume;muted=media.muted;
    }
    @Override HzImage frame(){return image;}
    @Override long timeUs(){
        if(!status.equals("playing"))return position;
        AudioRun a=audio;long elapsed=a!=null? a.line.getLongFramePosition()*1_000_000/48000+(a.ended?Math.max(0,System.nanoTime()-a.endNanos)/1000:0):Math.max(0,System.nanoTime()-started)/1000;
        return Math.min(media.endMs()*1000,baseTime+elapsed);
    }
    @Override String state(){return status;}
    @Override String error(){return problem;}
    @Override void volume(int percent,boolean muted){level=Math.max(0,Math.min(100,percent));this.muted=muted;}
    @Override synchronized void request(boolean play,long seekUs){
        if(closed)return;
        long target=seekUs<0?timeUs():Math.max(media.inMs*1000,Math.min(media.endMs()*1000,seekUs));
        // Polls do not restart a decoder. Explicit transport changes replace the previous generation.
        generation++;position=target;status=play?"buffering":"loading";problem="";
        if(videoProcess!=null)videoProcess.destroyForcibly();AudioRun previous=audio;audio=null;if(previous!=null)previous.close();
        if(task!=null)task.cancel(true);
        decoder.purge();
        if(!play&&seekUs<0&&image!=null){status="paused";task=null;return;}
        long token=generation;task=decoder.submit(()->decode(token,play,target));
    }
    private Process firstFrame(ButtonVideoTools.Command command,long token,byte[] bytes) throws IOException {
        Process process=command.start();
        boolean ready=false;
        ScheduledFuture<?> deadline=ButtonVideoTools.deadline(process);
        try {
            synchronized(this){
                if(token!=generation){Thread.currentThread().interrupt();throw new InterruptedIOException();}
                videoProcess=process;
            }
            if(process.getInputStream().readNBytes(bytes,0,bytes.length)!=bytes.length)
                throw new IOException("MP4 decoder returned no complete video frame");
            ready=true;
            return process;
        }finally{
            deadline.cancel(false);
            if(!ready)process.destroyForcibly();
        }
    }

    private void decode(long token,boolean play,long target){
        Process process=null;
        try {
            // Seeking exactly to an end can land past the final source frame (notably at 24 fps).
            // Read at most one second of its tail into the same two buffers to retain the final image.
            boolean tail=!play&&target>=media.endMs()*1000-33334;
            long decodeAt=tail?Math.max(media.inMs*1000,media.endMs()*1000-1_000_000):target;
            ButtonVideoTools.Info info=new ButtonVideoTools.Info(media.videoWidth,media.videoHeight,media.videoDurationMs,media.audio);
            byte[] bytes=new byte[media.videoWidth*media.videoHeight*4];
            process=ButtonVideoTools.video(file,info,decodeAt,!play&&!tail,command->firstFrame(command,token,bytes));
            if(token!=generation||closed)return;
            if(play){
                AudioRun run=null;
                if(media.audio&&!Boolean.getBoolean("hz.video.noAudio"))try{run=new AudioRun(target,token);}
                catch(Exception e){problem="Audio output unavailable: "+e.getMessage();}
                synchronized(this){
                    if(token!=generation){if(run!=null)run.close();return;}
                    audio=run;baseTime=target;started=System.nanoTime();status="playing";
                }
            }
            InputStream in=process.getInputStream();
            long index=0,end=media.endMs()*1000;
            while(token==generation&&!closed){
                long due=decodeAt+index*1_000_000/30;
                if(play&&due>end)break;
                while(play&&token==generation&&due>timeUs()+1000)Thread.sleep(2);
                synchronized(this){
                    if(token!=generation)return;
                    if(!play||due>=timeUs()-50000)image=new HzImage(media.videoWidth,media.videoHeight,ButtonVideoTools.argb(bytes));
                    if(!play&&(!tail||due>=target-33334)){position=target;status="paused";return;}
                }
                if(timeUs()>=end)break;
                int n=in.readNBytes(bytes,0,bytes.length);
                if(n==0){ButtonVideoTools.checkExit(process);break;}
                if(n!=bytes.length)throw new IOException("Incomplete MP4 video frame");
                index++;
            }
            if(token!=generation||closed)return;
            if(!play){synchronized(this){if(token==generation){position=target;status="paused";}}return;}
            while(token==generation&&timeUs()<end)Thread.sleep(2);
            synchronized(this){if(token==generation){position=end;status="ended";AudioRun a=audio;audio=null;if(a!=null)a.close();}}
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(Exception e){
            synchronized(this){
                if(token==generation&&!closed){
                    problem=e.getMessage()==null?"MP4 decoder failed":e.getMessage();status="unavailable";
                    AudioRun a=audio;audio=null;if(a!=null)a.close();
                }
            }
        }finally{
            if(process!=null)process.destroyForcibly();
            synchronized(this){if(token==generation||videoProcess==process)videoProcess=null;}
        }
    }
    @Override synchronized void close(){if(closed)return;closed=true;openClips.decrementAndGet();generation++;status="unavailable";if(videoProcess!=null)videoProcess.destroyForcibly();if(audio!=null){audio.close();audio=null;}if(task!=null)task.cancel(true);decoder.shutdownNow();image=null;}
    /** Test seam substitutes the audio device while keeping the real PCM decoder. */
    interface AudioDevice { SourceDataLine open(AudioFormat format) throws LineUnavailableException; }
    static AudioDevice audioDevice=format->{SourceDataLine line=AudioSystem.getSourceDataLine(format);line.open(format,48000/10*4);return line;};
    private final class AudioRun {
        final SourceDataLine line;
        private Process process;
        private volatile boolean stopped;
        volatile boolean ended;
        volatile long endNanos;

        AudioRun(long us,long token) throws LineUnavailableException {
            line=audioDevice.open(new AudioFormat(48000,16,2,true,false));
            try{line.start();}catch(RuntimeException e){line.close();throw e;}
            Thread pump=new Thread(()->pump(us,token),"Button video audio");
            pump.setDaemon(true);
            pump.start();
        }

        private void pump(long us,long token){
            byte[] data=new byte[8192];
            try {
                // Decide on the backend before writing samples to the line. Another
                // decoder can retry startup without repeating audio already played.
                int n=ButtonVideoTools.audio(file,us,command->firstSamples(command,token,data));
                if(n>0){
                    try(InputStream in=process.getInputStream()){
                        do {
                            int gain=muted?0:level;
                            if(gain!=100)for(int i=0;i+1<n;i+=2){int sample=(short)((data[i]&255)|(data[i+1]<<8));sample=sample*gain/100;data[i]=(byte)sample;data[i+1]=(byte)(sample>>8);}
                            int at=0;while(at<n&&!stopped&&token==generation)at+=line.write(data,at,n-at);
                        }while(!stopped&&token==generation&&(n=in.readNBytes(data,0,data.length))>0);
                        if(!stopped&&token==generation)ButtonVideoTools.checkExit(process);
                    }
                }
                if(!stopped&&token==generation)line.drain();
            }catch(Exception e){
                synchronized(DesktopButtonVideo.this){
                    if(!stopped&&token==generation)problem="MP4 audio unavailable: "+e.getMessage();
                }
            }finally{
                synchronized(this){if(process!=null)process.destroyForcibly();}
                endNanos=System.nanoTime();ended=true;
            }
        }

        private int firstSamples(ButtonVideoTools.Command command,long token,byte[] data) throws IOException {
            Process started=command.start();
            boolean ready=false;
            ScheduledFuture<?> deadline=ButtonVideoTools.deadline(started);
            try {
                synchronized(this){
                    if(stopped||token!=generation){Thread.currentThread().interrupt();throw new InterruptedIOException();}
                    process=started;
                }
                int n=started.getInputStream().readNBytes(data,0,data.length);
                if(n<data.length)ButtonVideoTools.checkExit(started);
                if(n%4!=0)throw new IOException("Incomplete MP4 audio sample");
                ready=true;
                return n;
            }finally{
                deadline.cancel(false);
                if(!ready)started.destroyForcibly();
            }
        }

        synchronized void close(){
            stopped=true;
            if(process!=null)process.destroyForcibly();
            line.stop();line.flush();line.close();
        }
    }
}

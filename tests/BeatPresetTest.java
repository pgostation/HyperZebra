import java.util.ArrayList;
import java.util.List;

/**
 * 「拍に合わせる」(BeatPreset, MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2): the peak keys sit exactly on the beat times of the tempo
 * (rounded to the millisecond), also where the beat is not a whole number of milliseconds and across a change of tempo;
 * each pattern takes its beats (every beat, 1 and 3, 2 and 4, the half beats, the bar heads) between the bars asked for;
 * the value comes back to rest half way (pulse) or nine tenths of the way (flash) and holds; a scale's y (and a 3D size's
 * z) go with x; keys of the motion outside the bars stay.
 */
public class BeatPresetTest {
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }

    private static Show.Def def(List<Show.Tempo> tempo) {
        return new Show.Def("Beat",true,Show.Start.MANUAL,null,false,30_000,null,List.of(),List.of(),List.of(),List.of()).withTempo(tempo);
    }
    /** The beat times (rounded) a pattern stands for, worked out from the tempo's own list */
    private static List<Integer> expected(Show.Def def,BeatPreset.Pattern pattern,int first,int last) {
        List<Integer> out=new ArrayList<>();
        for (double[] b:def.beats(0,Timeline.MAX_MS,pattern==BeatPreset.Pattern.OFF_BEATS?2:1)) {
            int bar=(int)b[1], beat=(int)b[2], step=(int)b[3];
            if (bar<first || bar>last) continue;
            boolean in=switch (pattern) {
                case EVERY_BEAT -> step==0; case ODD_BEATS -> step==0 && beat%2==1; case EVEN_BEATS -> step==0 && beat%2==0;
                case OFF_BEATS -> step==1; case BAR_HEADS -> step==0 && beat==1;
            };
            if (in) out.add((int)Math.round(b[0]));
        }
        return out;
    }

    public static void main(String[] args) {
        // 97 BPM from 333 ms: a beat is 618.556… ms, never a whole number of milliseconds
        Show.Def odd=def(List.of(new Show.Tempo(333,97,4)));
        int[] counts={12,6,6,12,3};
        for (BeatPreset.Pattern pattern:BeatPreset.Pattern.values()) {
            BeatPreset.Times times=BeatPreset.times(odd,pattern,2,4);
            List<Integer> want=expected(odd,pattern,2,4);
            List<Integer> got=new ArrayList<>();
            for (int ms:times.at()) got.add(ms);
            check(got.equals(want) && want.size()==counts[pattern.ordinal()],pattern+": "+got+" vs "+want);
            for (BeatPreset.Shape shape:BeatPreset.Shape.values()) {
                List<Timeline.Key> keys=BeatPreset.keys(times,shape,Timeline.Property.BRIGHTNESS,100,160);
                List<Integer> peaks=new ArrayList<>();
                for (Timeline.Key k:keys) if (k.x()==160) peaks.add(k.ms());
                check(peaks.equals(want),"the peaks exactly on the beats: "+pattern+" "+shape);
                Timeline.Track track=new Timeline.Track(Timeline.CARD_TARGET,Timeline.Property.BRIGHTNESS,keys);
                for (int i=0;i<want.size();i++) {
                    int beat=want.get(i), next=i+1<want.size()?want.get(i+1):times.end();
                    check(track.at(beat*1000L).x()==160,"at the beat the peak");
                    check(track.at((next-1)*1000L).x()==100,"back at rest before the next beat");
                    double share=shape==BeatPreset.Shape.PULSE?0.5:0.9;
                    int back=beat+(int)Math.round((next-beat)*share);
                    check(track.at(back*1000L).x()==100 && track.at((back-2)*1000L).x()>100,"at rest from "+share+" of the way: "+pattern+" "+shape);
                }
            }
        }
        // bar 2 beat 1 is four beats after the first tempo's start
        int head=BeatPreset.times(odd,BeatPreset.Pattern.BAR_HEADS,2,2).at()[0];
        check(head==(int)Math.round(333+4*60000.0/97),"bar 2: "+head);

        // a change of tempo: 120 BPM in 4, then 90 in 3 from 2000 ms (a new bar); the keys follow the beats across it
        Show.Def change=def(List.of(new Show.Tempo(0,120,4),new Show.Tempo(2000,90,3)));
        BeatPreset.Times across=BeatPreset.times(change,BeatPreset.Pattern.EVERY_BEAT,1,3);
        List<Integer> got=new ArrayList<>();
        for (int ms:across.at()) got.add(ms);
        check(got.equals(List.of(0,500,1000,1500,2000,2667,3333,4000,4667,5333)),"across the tempo change: "+got);
        check(across.end()==6000,"the next beat after bar 3: "+across.end());

        // a scale's y and a 3D size's z go with x
        BeatPreset.Times one=BeatPreset.times(change,BeatPreset.Pattern.BAR_HEADS,1,1);
        Timeline.Key scale=BeatPreset.keys(one,BeatPreset.Shape.PULSE,Timeline.Property.SCALE,100,110).get(0);
        Timeline.Key size=BeatPreset.keys(one,BeatPreset.Shape.PULSE,Timeline.Property.SCALE3D,100,120).get(0);
        check(scale.y()==110 && scale.z()==0 && size.y()==120 && size.z()==120,"y and z: "+scale+" "+size);

        // put into a motion: its keys outside the new ones stay, those between them go
        List<Timeline.Key> existing=List.of(new Timeline.Key(100,100,0,Timeline.Curve.LINEAR),new Timeline.Key(1200,130,0,Timeline.Curve.LINEAR),
            new Timeline.Key(9000,100,0,Timeline.Curve.LINEAR));
        List<Timeline.Key> keys=BeatPreset.keys(BeatPreset.times(change,BeatPreset.Pattern.EVERY_BEAT,1,1),BeatPreset.Shape.FLASH,Timeline.Property.OPACITY,100,40);
        List<Timeline.Key> merged=BeatPreset.merged(existing,keys);
        check(merged.get(0).ms()==0 && merged.stream().noneMatch(k->k.ms()==1200) && merged.get(merged.size()-1).ms()==9000
            && merged.stream().anyMatch(k->k.ms()==100)==false,"merged: "+merged);
        new Timeline.Track(new Timeline.Target(0,"button",1),Timeline.Property.OPACITY,merged);
        System.out.println("BeatPresetTest OK");
    }
}

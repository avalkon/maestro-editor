package com.digero.maestro.noteedit;

import java.util.*;

/** Musical bars anchored to each time signature event. A mid-bar change
 * closes a short measure and starts a new bar without moving any notes. */
final class StudioMeterMap {
    record Bar(long index,long start,long end,long beat) {}
    private record Segment(long start,long end,long firstBar,long bar,long beat) {}
    private final List<Segment> segments=new ArrayList<>();
    StudioMeterMap(long bar){segments.add(new Segment(0,Long.MAX_VALUE,0,bar,bar/4));}
    StudioMeterMap(StudioProject project){
        var meters=new ArrayList<StudioProject.Meter>();
        meters.add(new StudioProject.Meter(0,project.numerator,project.denominator));meters.addAll(project.meterChanges);
        long index=0;
        for(int i=0;i<meters.size();i++){
            var m=meters.get(i);long end=i+1<meters.size()?meters.get(i+1).tick():Long.MAX_VALUE;
            long beat=StudioProject.PPQ*4L/m.denominator(),bar=beat*m.numerator();
            segments.add(new Segment(m.tick(),end,index,bar,beat));
            if(end!=Long.MAX_VALUE)index+=Math.ceilDiv(end-m.tick(),bar);
        }
    }
    Bar at(long tick){
        tick=Math.max(0,tick);Segment s=segments.getFirst();
        for(var segment:segments){if(segment.start()>tick)break;s=segment;}
        return make(s,(tick-s.start())/s.bar());
    }
    Bar index(long index){
        index=Math.max(0,index);Segment s=segments.getFirst();
        for(var segment:segments){if(segment.firstBar()>index)break;s=segment;}
        return make(s,index-s.firstBar());
    }
    private static Bar make(Segment s,long relative){
        long start=s.start()+relative*s.bar();
        return new Bar(s.firstBar()+relative,start,Math.min(s.end(),start+s.bar()),Math.max(1,s.beat()));
    }
    /** Zero means current bar start, or previous bar if already at its start.
     * Nonzero jumps go to exact measure starts, including shortened measures. */
    long navigate(long tick,int bars){
        tick=Math.clamp(tick,0,StudioProject.MAX_TICK);var current=at(tick);
        long target=current.index()+(bars==0?(tick==current.start()?-1:0):bars);
        return index(Math.clamp(target,0,at(StudioProject.MAX_TICK).index())).start();
    }
    long count(long end){var b=at(end);return b.index()+(b.start()<end?1:0);}
}

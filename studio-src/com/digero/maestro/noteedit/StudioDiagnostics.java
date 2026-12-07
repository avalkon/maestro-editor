package com.digero.maestro.noteedit;

import com.digero.maestro.abc.ChordLimitReport;
import com.digero.maestro.abc.TimingLimitReport;
import java.util.*;
import java.util.function.LongToDoubleFunction;

/** Timeline warnings use original notes and actual project tempo-map seconds. */
public final class StudioDiagnostics {
    private StudioDiagnostics(){}
    public enum Kind { RANGE, POLYPHONY, TOTAL_POLYPHONY, SHORT_NOTE, RAPID_ATTACK }
    public record Issue(UUID trackId,long tick,long end,Kind kind,String description) {
        @Override public String toString(){return description;}
    }
    private record Edge(int pitch,int delta){}
    public static List<Issue> scan(StudioProject p){return scan(p,StudioStats.audible(p));}
    /** The workspace already computes the exact same audible polyphony for
     * its graph. Share that sweep instead of repeating it for warnings. */
    static List<Issue> scan(StudioProject p,StudioStats.Polyphony total){
        List<Issue> issues=new ArrayList<>();
        var map=p.meterMap();var tempo=new StudioTempoMap(p);
        for(var t:p.tracks){
            NavigableMap<Long,List<Edge>> edges=new TreeMap<>();List<EditableNote> playable=new ArrayList<>();
            for(var c:t.clips)for(var n:c.notes){
                if(!StudioIO.playable(t,n.pitch())){
                    issues.add(new Issue(t.id,n.start(),n.end(),Kind.RANGE,t.name+": MIDI pitch "+n.pitch()+" outside LOTRO range"));continue;
                }
                edges.computeIfAbsent(n.start(),k->new ArrayList<>()).add(new Edge(n.pitch(),1));
                edges.computeIfAbsent(n.end(),k->new ArrayList<>()).add(new Edge(n.pitch(),-1));
                playable.add(n);
            }
            issues.addAll(timing(t.name,playable,tick->map.at(tick).index()+1,tick->tempo.secondsAt(tick)*1_000_000,t.id));
            int[] active=new int[128];int count=0;
            for(var entry:edges.entrySet()){
                for(var e:entry.getValue())if(e.delta()<0&&active[e.pitch()]>0&&--active[e.pitch()]==0)count--;
                for(var e:entry.getValue())if(e.delta()>0&&active[e.pitch()]++==0)count++;
                if(count>ChordLimitReport.LIMIT){
                    Long next=edges.higherKey(entry.getKey());
                    if(next!=null)issues.add(new Issue(t.id,entry.getKey(),next,Kind.POLYPHONY,t.name+": "+count+" simultaneous pitches (limit 6)"));
                }
            }
        }
        long start=-1;int peak=0;
        for(var event:total.points().entrySet()){
            if(event.getValue()>64){if(start<0)start=event.getKey();peak=Math.max(peak,event.getValue());}
            else if(start>=0){issues.add(new Issue(null,start,event.getKey(),Kind.TOTAL_POLYPHONY,"Total audible polyphony: "+peak+" voices (limit 64)"));start=-1;peak=0;}
        }
        issues.sort(Comparator.comparingLong(Issue::tick).thenComparing(Issue::description));
        return List.copyOf(issues);
    }
    /** Both imported endpoints round to the Studio grid; their difference
     * has up to one tick of uncertainty. Only suppress a warning when the
     * minimum falls inside that interval (the writer emits >=60,000 us). */
    static boolean trulyShort(LongToDoubleFunction micros,long a,long b){
        double duration=micros.applyAsDouble(b)-micros.applyAsDouble(a);
        double uncertainty=(micros.applyAsDouble(a+1)-micros.applyAsDouble(a)
            +micros.applyAsDouble(b)-micros.applyAsDouble(b-1))/2;
        return duration+uncertainty < TimingLimitReport.MIN_MICROS-0.001;
    }
    static List<Issue> timing(String name,List<EditableNote> notes,long bar,LongToDoubleFunction micros,UUID trackId){
        return timing(name,notes,tick->tick/bar+1,micros,trackId);
    }
    private static List<Issue> timing(String name,List<EditableNote> notes,java.util.function.LongUnaryOperator bar,LongToDoubleFunction micros,UUID trackId){
        List<Issue> result=new ArrayList<>();TreeSet<Long> onsets=new TreeSet<>();
        for(var n:notes){
            onsets.add(n.start());
            if(trulyShort(micros,n.start(),n.end()))
                result.add(new Issue(trackId,n.start(),n.end(),Kind.SHORT_NOTE,name+", bar "+bar.applyAsLong(n.start())+": "+(long)((micros.applyAsDouble(n.end())-micros.applyAsDouble(n.start()))/1000)+" ms note (60 ms minimum)"));
        }
        Long prior=null;
        for(long start:onsets){
            if(prior!=null&&trulyShort(micros,prior,start))
                result.add(new Issue(trackId,prior,start,Kind.RAPID_ATTACK,name+", bar "+bar.applyAsLong(prior)+": "+(long)((micros.applyAsDouble(start)-micros.applyAsDouble(prior))/1000)+" ms between distinct attacks"));
            prior=start;
        }
        return result;
    }
}

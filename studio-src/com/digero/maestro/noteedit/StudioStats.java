package com.digero.maestro.noteedit;

import java.util.*;
import com.digero.common.abc.LotroInstrumentSampleDuration;

/** Authored-note statistics, independent of the preview synthesizer's ring-out. */
final class StudioStats {
    private StudioStats(){}
    record Part(int notes,int low,int high,int minVelocity,int maxVelocity,int meanVelocity,int polyphony){}
    record Polyphony(NavigableMap<Long,Integer> points,int peak){
        long peakTick(){return points.entrySet().stream().filter(e->e.getValue()==peak).mapToLong(Map.Entry::getKey).findFirst().orElse(0);}
        int at(long tick){var e=points.floorEntry(tick);return e==null?0:e.getValue();}
    }
    private record Edge(int pitch,int delta){}
    static Part part(StudioProject.Track track){return part(track,polyphony(track).peak);}
    static Part part(StudioProject.Track track,int peak){
        int count=0,min=127,max=0,minV=127,maxV=0;long total=0;
        for(var c:track.clips)for(var n:c.notes){
            count++;min=Math.min(min,n.pitch());max=Math.max(max,n.pitch());
            minV=Math.min(minV,n.velocity());maxV=Math.max(maxV,n.velocity());total+=n.velocity();
        }
        return new Part(count,min,max,minV,maxV,count==0?0:(int)Math.round((double)total/count),peak);
    }
    static Polyphony polyphony(StudioProject.Track track){
        TreeMap<Long,List<Edge>> edges=new TreeMap<>();
        for(var c:track.clips)for(var n:c.notes){
            edges.computeIfAbsent(n.start(),k->new ArrayList<>()).add(new Edge(n.pitch(),1));
            edges.computeIfAbsent(n.end(),k->new ArrayList<>()).add(new Edge(n.pitch(),-1));
        }
        int peak=0;NavigableMap<Long,Integer> points=new TreeMap<>();
        int[] active=new int[128];int count=0;
        for(var event:edges.entrySet()){
            var at=event.getValue();
            for(var e:at)if(e.delta<0&&active[e.pitch]>0&&--active[e.pitch]==0)count--;
            for(var e:at)if(e.delta>0&&active[e.pitch]++==0)count++;
            peak=Math.max(peak,count);points.put(event.getKey(),count);
        }
        return new Polyphony(Collections.unmodifiableNavigableMap(points),peak);
    }
    /** Sum distinct notes per track; coincident pitches on different instruments count separately. */
    static Polyphony total(Collection<Polyphony> tracks){
        TreeMap<Long,Integer> deltas=new TreeMap<>();
        for(var track:tracks){int before=0;for(var at:track.points.entrySet()){deltas.merge(at.getKey(),at.getValue()-before,Integer::sum);before=at.getValue();}}
        int count=0,peak=0;TreeMap<Long,Integer> points=new TreeMap<>();
        for(var at:deltas.entrySet()){count+=at.getValue();peak=Math.max(count,peak);points.put(at.getKey(),count);}
        return new Polyphony(Collections.unmodifiableNavigableMap(points),peak);
    }
    /** Same sample-duration policy as Maestro's PolyphonyHistogram, on the authored timeline. */
    static Polyphony audible(StudioProject project){
        TreeMap<Long,Integer> edges=new TreeMap<>();var tempo=new StudioTempoMap(project);
        for(var t:project.tracks){
            if(!project.audible(t))continue;
            var ins=t.instrument();
            int bus=project.busLevel(t),master=project.masterLevel;
            for(var c:t.clips)for(var n:c.notes){
                if(!StudioIO.playable(t,n.pitch())||StudioIO.scaleLevel(t.controlAt(7,n.start()),bus,master)==0)continue;
                int pitch=StudioIO.lotroPitch(t,n.pitch());
                Long duration=null;
                try{duration=LotroInstrumentSampleDuration.getDura(ins.friendlyName,pitch);}catch(java.io.IOException ignored){}
                double start=tempo.secondsAt(n.start()),end;
                if(ins.isSustainable(pitch)){
                    end=tempo.secondsAt(n.end())+.2;
                    if(duration!=null)end=Math.min(end,start+duration/1_000_000.0);
                }else end=start+(duration==null?1:duration/1_000_000.0);
                long stop=Math.max(n.start()+1,tickAtSeconds(project,end));
                edges.merge(n.start(),1,Integer::sum);edges.merge(stop,-1,Integer::sum);
            }
        }
        int count=0,peak=0;TreeMap<Long,Integer> points=new TreeMap<>();
        for(var at:edges.entrySet()){count+=at.getValue();peak=Math.max(peak,count);points.put(at.getKey(),count);}
        return new Polyphony(Collections.unmodifiableNavigableMap(points),peak);
    }
    static long tickAtSeconds(StudioProject p,double seconds){
        double remain=seconds*1_000_000;long last=0;int mpq=500_000;
        for(var t:p.tempos){double span=(t.tick()-last)*(double)mpq/StudioProject.PPQ;if(remain<span)break;remain-=span;last=t.tick();mpq=t.mpq();}
        return last+Math.max(0,Math.round(remain*StudioProject.PPQ/mpq));
    }
    static long bars(StudioProject p){return p.meterMap().count(p.songEnd());}
    static String time(double seconds){
        long ms=Math.round(seconds*1000);var out=StudioText.number(new StringBuilder(14),ms/60000,2,'0').append(':');
        StudioText.number(out,ms/1000%60,2,'0').append('.');return StudioText.number(out,ms%1000,3,'0').toString();
    }
}

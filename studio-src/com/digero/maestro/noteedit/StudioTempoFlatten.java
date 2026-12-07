package com.digero.maestro.noteedit;

import java.util.*;

/** Convert elapsed seconds to ticks at a single target tempo for an export copy.
 * Note identities and simultaneous attacks survive; project tempo/meter data is untouched. */
final class StudioTempoFlatten {
    static long tick(StudioProject source,long tick,int bpm){
        long t=Math.round(source.secondsAt(tick)*bpm*StudioProject.PPQ/60.0);
        if(t<0||t>StudioProject.MAX_TICK)throw new IllegalArgumentException("Flattened tempo exceeds timeline limit");return t;
    }
    static StudioProject convert(StudioProject source,int bpm)throws Exception{
        if(!source.meterChanges.isEmpty())throw new IllegalArgumentException("Tempo conversion still requires a single time signature.");
        StudioProject p=StudioIO.decode(StudioIO.bytes(source));p.tempos.clear();p.tempo(0,bpm);
        for(int i=0;i<p.tracks.size();i++){var t=p.tracks.get(i);var original=source.tracks.get(i);
            for(var c:t.clips){c.start=tick(source,c.start,bpm);c.end=Math.max(c.start+1,tick(source,c.end,bpm));
                c.notes.replaceAll(n->{long start=tick(source,n.start(),bpm),end=Math.max(start+1,tick(source,n.end(),bpm));return new EditableNote(n.id(),n.pitch(),n.velocity(),n.channel(),start,end);});
                c.end=Math.max(c.end,c.notes.stream().mapToLong(EditableNote::end).max().orElse(c.end));
            }
            for(int cc:original.automationLanes()){var points=t.automation(cc);points.clear();original.renderedAutomation(cc,source.songEnd()).forEach((at,value)->points.put(tick(source,at,bpm),value));t.curve(cc,StudioAutomation.Curve.STEP);}
        }
        p.markers.replaceAll(m->new StudioProject.Marker(tick(source,m.tick(),bpm),m.name()));p.validate();return p;
    }
}

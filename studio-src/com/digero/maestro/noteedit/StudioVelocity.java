package com.digero.maestro.noteedit;

import java.util.*;

/** One immutable fader gesture baseline, so rounding never accumulates across slider events. */
final class StudioVelocity {
    final Map<StudioProject.Clip,List<EditableNote>> baseline=new LinkedHashMap<>();
    final int maximum;
    StudioVelocity(Collection<StudioProject.Track> tracks){
        int max=0;
        for(var t:tracks)for(var c:t.clips){var notes=List.copyOf(c.notes);baseline.put(c,notes);for(var n:notes)max=Math.max(max,n.velocity());}
        maximum=max;
    }
    void apply(int target){
        if(maximum==0)return;
        int peak=Math.clamp(target,1,127);
        for(var e:baseline.entrySet()){
            List<EditableNote> notes=e.getKey().notes;notes.clear();
            for(var n:e.getValue())notes.add(new EditableNote(n.id(),n.pitch(),Math.clamp((int)Math.round(n.velocity()*peak/(double)maximum),1,127),n.channel(),n.start(),n.end()));
        }
    }
    static int peak(Collection<StudioProject.Track> tracks){
        int result=0;for(var t:tracks)for(var c:t.clips)result=Math.max(result,c.peakVelocity());return result;
    }
}

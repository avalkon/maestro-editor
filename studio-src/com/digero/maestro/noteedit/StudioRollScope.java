package com.digero.maestro.noteedit;

import java.util.*;

/** View-only, session-local piano roll visibility and controller edit focus.
 * The arrangement-selected clip remains the time window and insertion target. */
final class StudioRollScope {
    enum Visibility {
        EDITABLE("Editable"), GHOST("Ghost (read-only)"), HIDDEN("Hidden");
        final String label;Visibility(String label){this.label=label;}
        public String toString(){return label;}
    }
    private final Map<UUID,Visibility> visibility=new HashMap<>();
    UUID controllerTarget;
    Visibility requested(StudioProject.Track t){return visibility.getOrDefault(t.id,Visibility.EDITABLE);}
    void set(StudioProject.Track t,Visibility state){
        if(state==Visibility.EDITABLE)visibility.remove(t.id);else visibility.put(t.id,state);
    }
    void reset(){visibility.clear();controllerTarget=null;}
    void prune(StudioProject p){var ids=new HashSet<UUID>();for(var t:p.tracks)ids.add(t.id);visibility.keySet().retainAll(ids);if(!ids.contains(controllerTarget))controllerTarget=null;}
    Visibility effective(StudioProject p,StudioProject.Track active,StudioProject.Track t,boolean multi,boolean ghosts,boolean mutedGhosts){
        if(t==active)return Visibility.EDITABLE;
        if(!multi)return ghosts?Visibility.GHOST:Visibility.HIDDEN;
        var wanted=requested(t);
        return wanted==Visibility.EDITABLE&&mutedGhosts&&!p.audible(t)?Visibility.GHOST:wanted;
    }
    static boolean overlaps(StudioProject.Track t,StudioProject.Clip window){
        return window!=null&&t.clips.stream().anyMatch(c->c.start<window.end&&c.end>window.start);
    }
}

package com.digero.maestro.noteedit;

import java.util.*;

/** A bounded automation pass, preserving untouched points and restoring the
 * pre-pass curve at the boundary. A hold is stored as two anchors, not a
 * stream of identical timer samples. */
final class StudioAutomationWrite {
    enum Mode {
        READ("Read"), WRITE("Write"), TOUCH("Touch"), LATCH("Latch");
        final String label;Mode(String label){this.label=label;}public String toString(){return label;}
    }
    record Key(UUID track,int lane){}
    static final class Stroke {
        final StudioProject.Track track;final int lane;
        final NavigableMap<Long,Integer> original,points;
        final int initial,max;final StudioAutomation.Curve curve;
        final long start;long last,anchor;int value;
        Stroke(StudioProject.Track track,int lane,long tick,int value){
            this.track=track;this.lane=lane;points=track.automation(lane);original=new TreeMap<>(points);
            initial=track.initialControl(lane);curve=track.curve(lane);max=StudioAutomation.max(lane);
            start=last=anchor=tick;this.value=Math.clamp(value,0,max);
            if(tick>0)points.put(tick-1,prior(tick-1));
            points.put(tick,this.value);
        }
        int prior(long tick){return StudioAutomation.value(original,initial,curve,tick,max);}
        void advance(long at){
            at=Math.clamp(at,0,StudioProject.MAX_TICK);if(at<=last)return;
            if(last>anchor)points.remove(last);
            points.subMap(last,false,at,true).clear();points.put(at,value);last=at;
        }
        void change(long at,int next){
            // Timer advancement is only a provisional held endpoint. Incoming
            // MIDI captured before that endpoint still belongs at its own tick.
            at=Math.clamp(at,anchor,StudioProject.MAX_TICK);next=Math.clamp(next,0,max);
            long horizon=last;
            if(next==value){advance(at);return;}
            if(at<=last&&last>anchor){points.remove(last);last=anchor;}
            if(at>last)advance(at-1);
            points.subMap(last,false,at,true).clear();points.put(at,next);value=next;last=anchor=at;
            advance(horizon);
        }
        int finish(long tick,long end){
            // A queued touch-up can precede the timer's provisional endpoint.
            // Restore original explicit points beyond the real release.
            long boundary=Math.clamp(Math.min(tick,end),anchor,StudioProject.MAX_TICK);
            if(boundary<last){
                points.remove(last);points.putAll(original.subMap(boundary,false,last,true));last=anchor;
            }
            advance(boundary);
            if(last<end&&last<StudioProject.MAX_TICK){long restore=last+1;int old=prior(restore);points.put(restore,old);return old;}
            return prior(last);
        }
    }
    private StudioAutomationWrite(){}
}

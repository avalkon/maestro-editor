package com.digero.maestro.noteedit;

import java.util.*;

/** Diatonic harmony generator. Builds a complete phrase before modifying the
 * arrangement; every chord is voiced into the destination's playable range. */
final class StudioProgressions {
    enum Scale {
        MAJOR("Major",new int[]{0,2,4,5,7,9,11}),
        MINOR("Natural minor",new int[]{0,2,3,5,7,8,10});
        final String label;final int[] intervals;Scale(String label,int[] intervals){this.label=label;this.intervals=intervals;}
        public String toString(){return label;}
    }
    record Result(long start,StudioPhrase phrase){}
    static int[] degrees(String text){
        String[] parts=text.strip().split("[\\s,;–—-]+");
        if(parts.length<1||parts.length>128)throw new IllegalArgumentException("Enter 1–128 scale degrees (1 through 7)");
        int[] degrees=new int[parts.length];
        for(int i=0;i<parts.length;i++)try{degrees[i]=Integer.parseInt(parts[i]);if(degrees[i]<1||degrees[i]>7)throw new NumberFormatException();}
        catch(NumberFormatException ex){throw new IllegalArgumentException("Use scale degrees 1–7, for example 1 5 6 4.");}
        return degrees;
    }
    static int[] intervals(Scale scale,int degree,boolean seventh){
        int root=scale.intervals[degree-1],size=seventh?4:3;int[] out=new int[size];
        for(int i=0;i<size;i++){int step=degree-1+i*2;out[i]=scale.intervals[step%7]+12*(step/7)-root;}
        return out;
    }
    static int[] voicing(StudioProject.Track track,int key,int preferred,Scale scale,int degree,boolean seventh,boolean close,int[] previous){
        int rootClass=Math.floorMod(key+scale.intervals[degree-1],12);int[] intervals=intervals(scale,degree,seventh);int[] best=null;long bestCost=Long.MAX_VALUE;
        for(int root=rootClass;root<=127;root+=12)for(int inversion=0;inversion<(close?intervals.length:1);inversion++){
            int[] offsets=StudioPatterns.inversion(intervals,inversion),pitches=offsets.clone();for(int i=0;i<pitches.length;i++)pitches[i]+=root;
            if(Arrays.stream(pitches).anyMatch(n->n>127||!StudioIO.playable(track,n)))continue;
            long center=Math.abs(Arrays.stream(pitches).sum()-preferred*pitches.length);
            long cost=center+inversion*2;
            if(previous!=null&&close){cost=center/4;for(int i=0;i<pitches.length;i++)cost+=12L*Math.abs(pitches[i]-previous[i]);}
            if(cost<bestCost){bestCost=cost;best=pitches;}
        }
        if(best==null)throw new IllegalArgumentException("No playable voicing for scale degree "+degree+" on "+track.name);
        return best;
    }
    static Result build(StudioProject project,StudioProject.Track track,int key,int preferred,Scale scale,int[] degrees,boolean seventh,boolean close,StudioPatterns.Pattern pattern,int perBar,long cursor,int velocity){
        if(key<0||key>11||preferred<0||preferred>127||degrees.length<1||degrees.length>128||perBar<1||perBar>4||velocity<1||velocity>127)
            throw new IllegalArgumentException("Invalid chord progression options");
        if(track.drums||track.instrument()==com.digero.common.abc.LotroInstrument.BASIC_DRUM||track.instrument()==com.digero.common.abc.LotroInstrument.BASIC_COWBELL||track.instrument()==com.digero.common.abc.LotroInstrument.MOOR_COWBELL)
            throw new IllegalArgumentException("Choose a melodic instrument for chord progressions.");
        var grid=new StudioSnapGrid(project,perBar);long start=grid.ceil(Math.max(0,cursor)),at=start;var notes=new ArrayList<StudioPhrase.Note>();int[] previous=null;
        for(int degree:degrees){
            if(degree<1||degree>7)throw new IllegalArgumentException("Scale degrees must be 1–7");
            long end=grid.next(at);if(end>StudioProject.MAX_TICK||end<=at)throw new IllegalArgumentException("Progression exceeds timeline limit");
            int[] pitches=voicing(track,key,preferred,scale,degree,seventh,close,previous);previous=pitches;
            int[] order=StudioPatterns.sequence(pitches,pattern);
            if(pattern==StudioPatterns.Pattern.BLOCK)for(int pitch:order)notes.add(new StudioPhrase.Note(pitch,velocity,at-start,end-start));
            else{
                if(end-at<order.length)throw new IllegalArgumentException("Not enough ticks for arpeggio");
                for(int i=0;i<order.length;i++)notes.add(new StudioPhrase.Note(order[i],velocity,at-start+(end-at)*i/order.length,at-start+(end-at)*(i+1)/order.length));
            }
            at=end;
        }
        return new Result(start,new StudioPhrase("Progression "+scale.label,at-start,notes));
    }
}

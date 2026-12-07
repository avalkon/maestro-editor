package com.digero.maestro.noteedit;

import java.util.*;

final class StudioPatterns {
    enum Pattern { BLOCK("Block chord"), UP("Arpeggio up"), DOWN("Arpeggio down"), UP_DOWN("Arpeggio up/down");
        final String label;Pattern(String label){this.label=label;}public String toString(){return label;}}
    static int[] inversion(int[] intervals,int inversion){
        int[] out=intervals.clone();for(int i=0;i<Math.floorMod(inversion,out.length);i++)out[i]+=12;Arrays.sort(out);return out;
    }
    static int[] sequence(int[] notes,Pattern pattern){
        if(pattern==Pattern.BLOCK||pattern==Pattern.UP)return notes.clone();
        if(pattern==Pattern.DOWN){int[] out=notes.clone();for(int a=0,b=out.length-1;a<b;a++,b--){int t=out[a];out[a]=out[b];out[b]=t;}return out;}
        int[] out=Arrays.copyOf(notes,Math.max(1,notes.length*2-2));for(int i=notes.length;i<out.length;i++)out[i]=notes[out.length-i];return out;
    }
    static List<EditableNote> insert(StudioProject.Track t,StudioProject.Clip clip,int channel,int root,int[] intervals,Pattern pattern,long start,long duration,int velocity){
        int[] pitches=sequence(intervals,pattern);if(Arrays.stream(pitches).anyMatch(n->!StudioIO.playable(t,root+n)))throw new IllegalArgumentException("Voicing exceeds LOTRO range");
        if(pattern==Pattern.BLOCK)return StudioNoteTools.chord(clip,channel,root,pitches,start,duration,velocity);
        long end=Math.min(clip.end,start+duration);if(start<clip.start||end-start<pitches.length)throw new IllegalArgumentException("Not enough clip space for this arpeggio");
        var out=new ArrayList<EditableNote>();for(int i=0;i<pitches.length;i++){long a=start+(end-start)*i/pitches.length,b=start+(end-start)*(i+1)/pitches.length;out.add(EditableNote.create(root+pitches[i],velocity,channel,a,b));}clip.notes.addAll(out);return out;
    }
    static int fitPitch(StudioProject.Track t,int pitch,int root,int[] scale){
        if(scale.length==0)return pitch;for(int distance=0;distance<128;distance++){for(int p:new int[]{pitch-distance,pitch+distance})if(p>=0&&p<=127&&StudioIO.playable(t,p)&&Arrays.stream(scale).anyMatch(n->n==Math.floorMod(p-root,12)))return p;}
        throw new IllegalArgumentException("No playable scale pitches for this track");
    }
    static StudioPhrase repeat(StudioPhrase phrase,int copies,int transpose){
        if(copies<1||copies>128||phrase.length()>StudioProject.MAX_TICK/copies||(long)phrase.notes().size()*copies>2_000_000)throw new IllegalArgumentException("Repeated phrase exceeds project limits");
        var notes=new ArrayList<StudioPhrase.Note>();for(int i=0;i<copies;i++){long start=phrase.length()*i;for(var n:phrase.notes()){int pitch=n.pitch()+i*transpose;if(pitch<0||pitch>127)throw new IllegalArgumentException("Repeated phrase exceeds MIDI pitch range");notes.add(new StudioPhrase.Note(pitch,n.velocity(),start+n.start(),start+n.end()));}}
        String suffix=" × "+copies;return new StudioPhrase(phrase.name().substring(0,Math.min(phrase.name().length(),200-suffix.length()))+suffix,phrase.length()*copies,notes);
    }
}

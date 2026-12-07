package com.digero.maestro.noteedit;

import java.util.*;

/** A reusable independent phrase with clip-relative positions and no note identifiers. */
public record StudioPhrase(String name,long length,List<Note> notes) {
    public record Note(int pitch,int velocity,long start,long end) {
        public Note {
            if(pitch<0||pitch>127||velocity<1||velocity>127||start<0||end<=start)throw new IllegalArgumentException("Invalid phrase note");
        }
    }
    public StudioPhrase {
        name=Objects.requireNonNull(name).strip();notes=List.copyOf(notes);
        if(name.isEmpty()||name.length()>200||length<1||length>StudioProject.MAX_TICK||notes.stream().anyMatch(n->n.end()>length))
            throw new IllegalArgumentException("Invalid phrase");
    }
    public static StudioPhrase capture(String name,StudioProject.Clip clip){
        return new StudioPhrase(name,clip.end-clip.start,clip.notes.stream().map(n->new Note(n.pitch(),n.velocity(),n.start()-clip.start,n.end()-clip.start)).toList());
    }
    static StudioPhrase captureSelection(String name,List<EditableNote> notes){
        if(notes.isEmpty())throw new IllegalArgumentException("Select at least one note");
        long start=notes.stream().mapToLong(EditableNote::start).min().orElseThrow(),end=notes.stream().mapToLong(EditableNote::end).max().orElseThrow();
        return new StudioPhrase(name,end-start,notes.stream().map(n->new Note(n.pitch(),n.velocity(),n.start()-start,n.end()-start)).toList());
    }
    public StudioProject.Clip insert(StudioProject p,StudioProject.Track track,long start){
        if(start<0||start>StudioProject.MAX_TICK-length)throw new IllegalArgumentException("Phrase exceeds timeline");
        var clip=p.addClip(track,name,start,start+length);
        for(var n:notes)clip.notes.add(EditableNote.create(n.pitch(),n.velocity(),p.channel(track),start+n.start(),start+n.end()));
        return clip;
    }
    @Override public String toString(){return name+" · "+notes.size()+" notes";}
}

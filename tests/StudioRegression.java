package com.digero.maestro.noteedit;
import javax.sound.midi.*;
import java.nio.file.*;
import java.util.*;
public class StudioRegression {
    static void check(boolean expected,String message){if(!expected)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("studio-regression-");
        try{
            var p=StudioProject.demo();p.validate();var lead=p.tracks.getFirst();var clip=lead.clips.getFirst();int count=lead.notes().size();
            long split=p.bar()*2;var right=p.split(lead,clip,split);check(clip.end==right.start,"split contiguous");
            check(lead.notes().size()==count,"split preserves notes at boundaries");
            p.move(lead,right,right.start+p.bar());check(right.start==split+p.bar(),"move clip start");check(right.notes.stream().allMatch(n->n.start()>=right.start&&n.end()<=right.end),"move note positions");
            var copy=p.duplicate(lead,right);check(copy.notes.size()==right.notes.size(),"duplicate notes");
            check(!copy.notes.getFirst().id().equals(right.notes.getFirst().id()),"duplicate ids");
            p.markers.add(new StudioProject.Marker(p.bar(),"Verse"));
            p.validate();byte[] saved=StudioIO.bytes(p);Path project=dir.resolve("song.mst");StudioIO.save(p,project);
            var again=StudioIO.open(project);check(Arrays.equals(saved,StudioIO.bytes(again)),"lossless project round trip");
            lead.solo=true;check(p.audible(lead)&&!p.audible(p.tracks.get(1)),"solo");
            Path midi=dir.resolve("song.mid");StudioIO.exportMidi(p,midi);
            var seq=MidiSystem.getSequence(midi.toFile());check(seq.getTracks().length==2,"audible-only export");
            byte[] original=Files.readAllBytes(midi);
            var imported=StudioIO.importFile(midi);check(imported.project().tracks.size()==1,"MIDI import");
            check(imported.project().tracks.getFirst().notes().size()==lead.notes().size(),"MIDI notes round-trip");
            check(imported.project().markers.size()==p.markers.size(),"marker round-trip");
            try{StudioIO.exportMidi(imported.project(),midi);throw new AssertionError("Source overwrite permitted");}catch(java.io.IOException expected){}
            check(Arrays.equals(original,Files.readAllBytes(midi)),"source unchanged");
            lead.solo=false;
            var abc=StudioIO.prepareAbc(p);check(abc.text().contains("%%made-for Lute of Ages"),"inherited ABC export");
            Path abcPath=dir.resolve("song.abc");Files.writeString(abcPath,abc.text());
            var abcImport=StudioIO.importFile(abcPath);check(!abcImport.project().tracks.isEmpty(),"legacy ABC import");
            // Tempo maps and controller events in MIDI
            p.tempo(p.bar(),150);Path tempo=dir.resolve("tempo.mid");StudioIO.exportMidi(p,tempo);
            var tempoImport=StudioIO.importFile(tempo).project();check(tempoImport.bpm(p.bar())==150,"tempo map preserved");
            try{StudioIO.prepareAbc(p);throw new AssertionError("Variable BPM ABC silently flattened");}catch(java.io.IOException expected){}
            var blank=StudioProject.blank();var b=blank.tracks.getFirst();var bc=b.clips.getFirst();bc.notes.add(EditableNote.create(48,82,0,30,1200));
            var br=blank.split(b,bc,480);check(bc.notes.getFirst().end()==480&&br.notes.getFirst().start()==480,"crossing note deliberately split");
            check(bc.notes.getFirst().velocity()==br.notes.getFirst().velocity(),"split velocity");
            // Single ordinary ABC tune, independent of strict LOTRO formatting
            Path folk=dir.resolve("folk.abc");Files.writeString(folk,"X:1\nT:Simple tune\nM:4/4\nL:1/8\nQ:1/4=120\nK:C\nCDEF GABc|\n");
            var folkImport=StudioIO.importFile(folk);check(folkImport.project().tracks.getFirst().notes().size()==8,"standard ABC import");
            System.out.println("PASS: clip split/move/duplicate, lossless project save, solo export, MIDI + ABC import, markers, source protection, tempo maps.");
            System.out.println("ABC output diagnostics: "+abc.warnings());
        }finally{try(var files=Files.walk(dir)){files.sorted(Comparator.reverseOrder()).forEach(f->{try{Files.deleteIfExists(f);}catch(Exception ignored){}});}}
    }
}

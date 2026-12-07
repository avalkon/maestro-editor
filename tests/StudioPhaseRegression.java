package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import java.nio.file.*;
import java.util.*;

public class StudioPhaseRegression {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static boolean cc(Sequence s,int controller,int value,long tick){
        for(var t:s.getTracks())for(int i=0;i<t.size();i++){
            var e=t.get(i);
            if(e.getTick()==tick&&e.getMessage() instanceof ShortMessage m&&m.getCommand()==ShortMessage.CONTROL_CHANGE&&m.getData1()==controller&&m.getData2()==value)return true;
        }return false;
    }
    static long clicks(Sequence s){
        long n=0;for(var t:s.getTracks())for(int i=0;i<t.size();i++)
            if(t.get(i).getMessage() instanceof MetaMessage m&&m.getType()==0x7f&&StudioMetronome.isEvent(m.getData()))n++;
        return n;
    }
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("studio-phase-");
        try{
            var p=StudioProject.blank();var t=p.tracks.getFirst();var c=t.clips.getFirst();c.notes.clear();
            for(int pitch=48;pitch<55;pitch++)c.notes.add(EditableNote.create(pitch,85,0,0,960));
            c.notes.add(EditableNote.create(60,70,0,970,980));
            c.notes.add(EditableNote.create(61,60,0,990,1100));
            c.notes.add(EditableNote.create(127,90,0,1500,1800));
            var found=StudioDiagnostics.scan(p);
            for(var kind:StudioDiagnostics.Kind.values())if(kind!=StudioDiagnostics.Kind.TOTAL_POLYPHONY)check(found.stream().anyMatch(i->i.kind()==kind),"Missing diagnostic "+kind);
            var phrase=StudioPhrase.capture("Seven notes",c);p.phrases.add(phrase);
            var other=p.addTrack("Other",false);var placed=phrase.insert(p,other,c.end);
            check(placed.notes.getFirst().start()==c.end&&placed.notes.getFirst().channel()==p.channel(other)&&!placed.notes.getFirst().id().equals(c.notes.getFirst().id()),"Phrase relative placement");
            Path f=dir.resolve("phrase.mphrase");StudioIO.savePhrase(p,phrase,f);check(phrase.equals(StudioIO.openPhrase(f)),"Phrase interchange");
            t.automationPoint(7,480,80);t.automationPoint(10,960,32);p.masterLevel=50;
            check(t.controlAt(7,479)==100&&t.controlAt(7,480)==80&&t.controlAt(10,960)==32,"Stepped controls");
            var raw=StudioIO.sequence(p,false,true,false);check(cc(raw,7,80,480)&&cc(raw,10,32,960),"Playback automation");
            var midi=StudioIO.sequence(p,true,false,false);check(cc(midi,7,40,480)&&cc(midi,10,32,960),"Scaled export automation");
            check(clicks(midi)==0,"Export must not contain click events");StudioIO.addMetronome(p,raw);check(clicks(raw)>0,"Playback click events");
            Path mid=dir.resolve("test.mid");StudioIO.exportMidi(p,mid);
            var imported=StudioIO.importFile(mid).project().tracks.getFirst();
            check(imported.controlAt(7,480)==40&&imported.controlAt(10,960)==32,"MIDI CC7/10 import");
            var warnings=StudioIO.prepareAbc(p).warnings();check(warnings.stream().anyMatch(s->s.contains("volume automation"))&&warnings.stream().anyMatch(s->s.contains("pan automation")),"ABC loss warnings");
            byte[] bytes=StudioIO.bytes(p);var decoded=StudioIO.decode(bytes);
            check(Arrays.equals(bytes,StudioIO.bytes(decoded))&&decoded.phrases.equals(p.phrases),"V2 roundtrip");
            var legacy=StudioIO.open(Path.of("examples/Lanterns-at-dusk.mstudio"));
            check(!legacy.tracks.isEmpty()&&legacy.phrases.isEmpty(),"V1 project compatibility");
            var recovery=new StudioRecovery(dir.resolve("recovery"));recovery.save(p);
            check(recovery.candidates().equals(List.of(recovery.path()))&&Arrays.equals(bytes,StudioIO.bytes(StudioIO.open(recovery.path()))),"Recovery snapshot");
            recovery.clear();check(recovery.candidates().isEmpty(),"Recovery cleared");
            System.out.println("PASS: phrase files, independent placement, automation import/export, ABC warnings, playback-only click, diagnostics, V1/V2 projects and recovery.");
        }finally{try(var paths=Files.walk(dir)){for(Path file:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(file);}}
    }
}

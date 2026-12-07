package com.digero.maestro.noteedit;

import com.digero.common.abc.LotroInstrument;
import java.io.File;
import java.util.*;
import javax.sound.midi.*;

public class StudioAudioMemoryRegression {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static void model(){
        var p=new StudioProject();
        var lute=p.addTrack("Lute",false);lute.lotro=LotroInstrument.LUTE_OF_AGES.name();
        var drum=p.addTrack("Drum",true);var harp=p.addTrack("Harp",false);harp.lotro=LotroInstrument.BASIC_HARP.name();harp.mute=true;
        int l=LotroInstrument.LUTE_OF_AGES.midi.id(),d=LotroInstrument.BASIC_DRUM.midi.id(),h=LotroInstrument.BASIC_HARP.midi.id();
        check(StudioSoundbank.programs(p,true,true).equals(List.of(Set.of(l),Set.of(0,d),Set.of(h))),"Isolated programs include drums and muted/empty tracks");
        check(StudioSoundbank.programs(p,true,false).equals(List.of(Set.of(l,d,h,0))),"Master port program union");
        var plan=StudioSoundbank.programs(p,true,true);harp.lotro=LotroInstrument.BASIC_FLUTE.name();
        check(!StudioSoundbank.programs(p,true,true).equals(plan),"Instrument change invalidates plan");
        for(int i=0;i<15;i++)p.addTrack("Extra "+i,false);
        check(StudioSoundbank.programs(p,true,false).size()==2,"Multiport patch sets");
        check(StudioSoundbank.programs(new StudioProject(),true,true).equals(List.of(Set.of())),"Empty project plan");

        var c=p.addClip(lute,"Notes",0,960);var a=EditableNote.create(60,90,0,0,480);var b=EditableNote.create(62,120,0,480,900);
        check(c.peakVelocity()==0,"Empty peak");c.notes.addAll(List.of(a,b));
        check(c.peakVelocity()==120&&StudioVelocity.peak(List.of(lute))==120,"Cached peak");
        c.notes.set(1,EditableNote.create(62,40,0,480,900));check(c.peakVelocity()==90,"Set invalidates peak");
        c.notes.replaceAll(n->new EditableNote(n.id(),n.pitch(),20,n.channel(),n.start(),n.end()));check(c.peakVelocity()==20,"Bulk replace invalidates peak");
        c.notes.subList(0,1).clear();check(c.peakVelocity()==20,"Sublist mutation");c.notes.removeIf(n->true);check(c.peakVelocity()==0,"Remove invalidates peak");
        check(StudioStats.time(3661.234).equals("61:01.234"),"Long elapsed time formatting");
        check(StudioMidiDisplay.field("Aé").equals("Ae     "),"Display normalization and padding");
        var profiles=new StudioMidiProfiles(StudioTestPreferences.fresh());var learn=new StudioMidiLearn(StudioTestPreferences.fresh());
        var initial=profiles.effective(learn.bindings);check(initial==profiles.effective(learn.bindings),"Stable mapping snapshot reused");
        profiles.configure("surface",new StudioMidiProfiles.Config(StudioMidiProfiles.Type.COMPACT_MC,1,StudioMidiLearn.Mode.ABSOLUTE,true,false,true,true));
        var configured=profiles.effective(learn.bindings);check(configured!=initial&&!configured.isEmpty()&&configured==profiles.effective(learn.bindings),"Profile changes invalidate mapping cache");
    }
    static void real(File file)throws Exception{
        var bank=MidiSystem.getSoundbank(file);
        int lute=LotroInstrument.LUTE_OF_AGES.midi.id(),drum=LotroInstrument.BASIC_DRUM.midi.id();
        var a=MidiSystem.getSynthesizer();var b=MidiSystem.getSynthesizer();
        try(var as=StudioPcm.open(a,bank,Set.of(lute));var bs=StudioPcm.open(b,bank,Set.of(drum,0))){
            check(a.getLoadedInstruments().length>0&&Arrays.stream(a.getLoadedInstruments()).allMatch(i->i.getPatch().getProgram()==lute),"Only lute loaded");
            check(Arrays.stream(b.getLoadedInstruments()).allMatch(i->Set.of(drum,0).contains(i.getPatch().getProgram())),"Only percussion and kit fallback loaded");
            var ar=a.getReceiver();var br=b.getReceiver();
            ar.send(new ShortMessage(ShortMessage.PROGRAM_CHANGE,0,lute,0),-1);
            br.send(new ShortMessage(ShortMessage.PROGRAM_CHANGE,9,drum,0),-1);
            ar.send(new ShortMessage(ShortMessage.CONTROL_CHANGE,0,10,0),-1);
            br.send(new ShortMessage(ShortMessage.CONTROL_CHANGE,9,10,127),-1);
            ar.send(new ShortMessage(ShortMessage.NOTE_ON,0,60,100),-1);
            br.send(new ShortMessage(ShortMessage.NOTE_ON,9,60,100),-1);
            var mix=new StudioPcm.Mix(List.of(as,bs));byte[] out=new byte[4096];double left=-120,right=-120;
            for(int i=0;i<20;i++){mix.read(out,0,out.length);left=Math.max(left,mix.levels[0].leftPeak());right=Math.max(right,mix.levels[1].rightPeak());}
            check(left>-60&&right>-60,"Selective melodic and drum patches really sound on independent streams");
        }finally{a.close();b.close();}
        System.out.println("PASS: real selectively loaded LOTRO melodic and percussion PCM.");
    }
    public static void main(String[] args)throws Exception{
        model();System.out.println("PASS: selective per-route program plans, program-change invalidation, mutation-safe velocity maxima, display formatting and mapping cache.");
        if(args.length>0)real(new File(args[0]));
    }
}

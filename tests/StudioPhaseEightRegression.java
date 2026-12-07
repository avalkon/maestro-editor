package com.digero.maestro.noteedit;

import javax.swing.*;
import javax.sound.midi.*;
import javax.sound.sampled.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class StudioPhaseEightRegression {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void model()throws Exception{
        var p=new StudioProject();p.tempo(0,120);p.tempo(960,90);var t=p.addTrack("Lute",false);var other=p.addTrack("Harp",false);
        var c=p.addClip(t,"Melody",0,3840);c.notes.add(EditableNote.create(60,90,0,480,1440));c.notes.add(EditableNote.create(64,80,0,1920,2400));
        var bus=p.addBus("Strings");t.busId=bus.id;bus.level=50;t.level=50;
        check(StudioIO.effectiveLevel(p,t)==25,"Bus gain");
        t.automationPoint(7,960,80);check(StudioIO.effectiveLevel(p,t,960)==40,"Bus scales automation");
        bus.solo=true;check(p.audible(t)&&!p.audible(other),"Bus solo");bus.mute=true;check(!p.audible(t),"Bus mute");
        bus.mute=false;bus.solo=false;
        var round=StudioIO.decode(StudioIO.bytes(p));check(round.buses.size()==1&&round.bus(round.tracks.getFirst()).level==50,"V6 bus round trip");
        var seq=StudioIO.sequence(p,true,false,false);boolean scaled=false;for(var lane:seq.getTracks())for(int i=0;i<lane.size();i++){var e=lane.get(i);if(e.getTick()==960&&e.getMessage() instanceof ShortMessage m&&m.getCommand()==ShortMessage.CONTROL_CHANGE&&m.getData1()==7&&m.getData2()==40)scaled=true;}check(scaled,"Bus scaled MIDI CC");
        byte[] source=StudioIO.bytes(p);var flat=StudioTempoFlatten.convert(p,120);check(flat.tempos.size()==1,"Flattened tempo");
        for(int i=0;i<c.notes.size();i++){var n=c.notes.get(i);var q=flat.tracks.getFirst().clips.getFirst().notes.get(i);check(Math.abs(p.secondsAt(n.start())-flat.secondsAt(q.start()))<.001&&Math.abs(p.secondsAt(n.end())-flat.secondsAt(q.end()))<.001,"Elapsed time preserved");}
        var abc=StudioIO.prepareAbc(p,StudioOrganic.Mode.DIRECT,true);check(abc.text().contains("K: C maj")&&!abc.warnings().isEmpty(),"Opt-in ABC conversion");check(Arrays.equals(source,StudioIO.bytes(p)),"Export does not modify source");
        boolean rejected=false;try{StudioIO.prepareAbc(p);}catch(Exception ex){rejected=true;}check(rejected,"Variable tempo remains opt-in");
        p.removeBus(bus);check(t.busId==null&&StudioIO.effectiveLevel(p,t)==50,"Remove bus preserves track");
        var prefs=StudioTestPreferences.fresh();var learn=new StudioMidiLearn(prefs);
        var learnSource=new StudioMidiLearn.Source("surface",StudioMidiLearn.Kind.CC,2,21);
        var binding=new StudioMidiLearn.Binding(learnSource,StudioMidiLearn.Target.PLAY,0,StudioMidiLearn.Mode.BUTTON,false);
        learn.bind(new StudioMidiLearn.Binding(learnSource,StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.ABSOLUTE,false));learn.bind(binding);learn.save();learn=new StudioMidiLearn(prefs);
        check(learn.bindings.size()==1&&learn.bindings.get(learnSource).equals(binding),"Unique MIDI learn assignment persistence");
        check(learn.pressed(binding,127)&&!learn.pressed(binding,127)&&!learn.pressed(binding,0)&&learn.pressed(binding,64),"CC transport rising edges");
        check(new StudioRecording.Sustain().accept(new ShortMessage(ShortMessage.CONTROL_CHANGE,0,64,127)).isEmpty(),"Keyboard sustain remains reserved for notes");
        var take=p.addClip(t,"Take",0,3840);var rec=new StudioRecording(p,t,take,new StudioRecording.Range(0,3840),StudioRecording.Mode.OVERDUB,0);
        check(rec.controller(10,240,30)&&rec.controller(7,960,24)&&rec.controller(10,1200,50),"Record volume and pan");rec.finish(900);check(t.automation(10).get(240L)==30&&!t.automation(10).containsKey(1200L)&&t.automation(7).get(960L)==80,"Controller capture stops and restores overwritten future points");
        check(Arrays.equals(StudioPatterns.inversion(new int[]{0,4,7},1),new int[]{4,7,12}),"Chord inversion");
        check(Arrays.equals(StudioPatterns.sequence(new int[]{0,4,7},StudioPatterns.Pattern.UP_DOWN),new int[]{0,4,7,4}),"Arpeggio order");
        check(StudioPatterns.fitPitch(t,61,0,new int[]{0,2,4,5,7,9,11})==60,"Scale fit tie");
        var phrase=new StudioPhrase("Pattern",480,List.of(new StudioPhrase.Note(60,90,0,240)));var repeated=StudioPatterns.repeat(phrase,3,2);check(repeated.length()==1440&&repeated.notes().getLast().pitch()==64&&repeated.notes().getLast().start()==960,"Repeated transposed phrase");
        byte[] left={0,64,0,0},right={0,0,0,32},out=new byte[4];
        var mix=new StudioPcm.Mix(List.of(new AudioInputStream(new ByteArrayInputStream(left),StudioPcm.FORMAT,1),new AudioInputStream(new ByteArrayInputStream(right),StudioPcm.FORMAT,1)));check(mix.read(out,0,4)==4&&mix.levels[0].rightPeak()==-120&&mix.levels[1].leftPeak()==-120&&out[1]==64&&out[3]==32,"Per-stream and mixed PCM");
        int[] hits={0,0};Map<Integer,Receiver> routes=new HashMap<>();for(int i=0;i<2;i++){final int index=i;routes.put(i,new Receiver(){public void send(MidiMessage m,long time){hits[index]++;}public void close(){}});}
        var port=StudioAudio.portReceiver(routes);port.send(new ShortMessage(ShortMessage.NOTE_ON,1,60,80),-1);check(hits[0]==0&&hits[1]==1,"Isolated port routing");
        try(var pdf=StudioFrame.class.getResourceAsStream("/docs/Composer-User-Manual.pdf")){check(pdf!=null&&new String(pdf.readNBytes(5)).equals("%PDF-"),"Bundled PDF manual");}
    }
    static void migrate()throws Exception{
        Path dir=Files.createTempDirectory("composer-msx-test-");Path midi=dir.resolve("source.mid"),msx=dir.resolve("song.msx");
        var prefs=java.util.prefs.Preferences.userRoot().node("composer/msx-test-"+UUID.randomUUID());com.digero.maestro.abc.AbcSong song=null;
        try{
            var initial=new StudioProject();var track=initial.addTrack("Original",false);var clip=initial.addClip(track,"Original",0,3840);
            clip.notes.add(EditableNote.create(60,90,0,0,960));clip.notes.add(EditableNote.create(64,90,0,960,1920));
            MidiSystem.write(StudioIO.sequence(initial,true,false,false),1,midi.toFile());
            com.digero.common.i18n.LocaleManager.init(true);com.digero.common.i18n.UIText.init();
            var save=new com.digero.maestro.view.SaveAndExportSettings(prefs.node("export"));save.skipSilenceAtStart=false;
            song=new com.digero.maestro.abc.AbcSong(midi.toFile(),new com.digero.maestro.abc.PartAutoNumberer(prefs.node("numbers")),new com.digero.maestro.abc.PartNameTemplate(prefs.node("names")),new com.digero.maestro.abc.ExportFilenameTemplate(prefs.node("filename")),new com.digero.maestro.view.InstrNameSettings(prefs.node("instruments")),null,new com.digero.maestro.view.MiscSettings(null,false),false,save,true,null);
            song.setTitle("Migration fixture");song.setComposer("Fixture author");
            for(var ti:song.getSequenceInfo().getTrackList())if(ti.hasEvents()){
                var part=song.createNewPart();part.setTitle("Edited lute");part.setInstrument(com.digero.common.abc.LotroInstrument.LUTE_OF_AGES);part.setTrackEnabled(ti.getTrackNumber(),true);part.setTrackTranspose(ti.getTrackNumber(),2);
            }
            com.digero.maestro.util.XmlUtil.saveDocument(song.saveToXml(),msx.toFile());byte[] before=Files.readAllBytes(msx),original=Files.readAllBytes(midi);
            var migrated=StudioIO.importFile(msx);var p=migrated.project();
            check(p.title.equals("Migration fixture")&&p.composer.equals("Fixture author")&&p.tracks.getFirst().notes().stream().anyMatch(n->n.pitch()==62),"MSX migrated metadata and authored transposition");
            check(p.sourcePaths.size()==2&&Arrays.equals(before,Files.readAllBytes(msx))&&Arrays.equals(original,Files.readAllBytes(midi)),"MSX and MIDI protected");
            check(!migrated.warnings().isEmpty(),"Migration disclaimer");
        }finally{if(song!=null)song.discard();prefs.removeNode();Files.deleteIfExists(msx);Files.deleteIfExists(midi);Files.deleteIfExists(dir);}
    }
    static void realPcm(File file)throws Exception{
        var bank=MidiSystem.getSoundbank(file);var a=MidiSystem.getSynthesizer();var b=MidiSystem.getSynthesizer();
        int patch=com.digero.common.abc.LotroInstrument.LUTE_OF_AGES.midi.id();
        try(var as=StudioPcm.open(a,bank,Set.of(patch));var bs=StudioPcm.open(b,bank,Set.of(patch))){
            var mix=new StudioPcm.Mix(List.of(as,bs));var port=StudioAudio.portReceiver(Map.of(0,a.getReceiver(),1,b.getReceiver()));
            for(int i=0;i<2;i++){port.send(new ShortMessage(ShortMessage.PROGRAM_CHANGE,i,patch,0),-1);port.send(new ShortMessage(ShortMessage.CONTROL_CHANGE,i,10,i==0?0:127),-1);}
            port.send(new ShortMessage(ShortMessage.NOTE_ON,0,60,100),-1);
            byte[] out=new byte[4096];double active=-120,idle=-120;for(int i=0;i<12;i++){mix.read(out,0,out.length);active=Math.max(active,mix.levels[0].leftPeak());idle=Math.max(idle,mix.levels[1].leftPeak());}check(active>-60&&idle<-90,"Isolated real SoundFont track meter");
            port.send(new ShortMessage(ShortMessage.NOTE_ON,1,64,100),-1);double left=-120,right=-120;for(int i=0;i<12;i++){mix.read(out,0,out.length);left=Math.max(left,mix.levels[1].leftPeak());right=Math.max(right,mix.levels[1].rightPeak());}check(right>-60&&right>left,"Isolated track stereo pan");
        }finally{a.close();b.close();}
        System.out.println("PASS: real LOTRO SoundFont isolated stereo track levels.");
    }
    static void ui()throws Exception{
        var s=StudioTestPreferences.frame();try{
            s.project=new StudioProject();s.project.tempo(0,120);var t=s.project.addTrack("Lute",false);var c=s.project.addClip(t,"Notes",0,3840);
            var n=EditableNote.create(60,90,0,480,960);var other=EditableNote.create(64,80,0,1440,1920);c.notes.add(n);c.notes.add(other);
            StudioComposerRegression.invoke(s,"selectFirst");StudioComposerRegression.invoke(s,"refreshAll");s.setSize(1480,1100);StudioComposerRegression.layout(s);
            int[] base=s.workspace.heights();
            s.workspace.resizeBoundary(0,40);int[] first=s.workspace.heights();check(first[0]==base[0]+40&&first[1]==base[1]-40&&first[2]==base[2],"Independent top divider");
            s.workspace.resizeBoundary(1,-30);base=s.workspace.heights();check(base[0]==first[0]&&base[1]==first[1]-30&&base[2]==first[2]+30,"Independent bottom divider");
            for(int i=0;i<30;i++){
                s.editor.collapse.doClick(0);check(Arrays.equals(s.workspace.heights(),new int[]{base[0]+base[1]-34,34,base[2]}),"Fold middle lends above");
                s.editor.collapse.doClick(0);check(Arrays.equals(base,s.workspace.heights()),"Exact middle restore");
                s.arrangement.collapse.doClick(0);check(Arrays.equals(s.workspace.heights(),new int[]{34,base[0]+base[1]-34,base[2]}),"Fold top lends below");s.arrangement.collapse.doClick(0);
                s.console.collapse.doClick(0);check(Arrays.equals(s.workspace.heights(),new int[]{base[0],base[1]+base[2]-34,34}),"Fold bottom lends above");s.console.collapse.doClick(0);
                check(Arrays.equals(base,s.workspace.heights()),"Repeated folding never drifts");
            }
            s.reorderPane("mixer","tracks");check(Arrays.equals(s.workspace.heights(),new int[]{base[2],base[0],base[1]}),"Reorder preserves each pane height");s.reorderPane("mixer","roll");
            s.workspace.resizeBoundary(0,-100);s.workspace.resizeBoundary(1,70);StudioComposerRegression.layout(s);s.piano.fitPitch();
            List<StudioAudition.Request> requests=new ArrayList<>();s.auditionSink=requests::add;
            int x=s.piano.x(n.start())+3,y=s.piano.py(n.pitch())+s.piano.NOTE_H/2;
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_RELEASED,x,y,MouseEvent.BUTTON1,0);
            check(requests.size()==1&&requests.getFirst().pitch()==60&&requests.getFirst().milliseconds()==250,"Individual note audition half beat");
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_DRAGGED,x+21,y-s.piano.NOTE_H,MouseEvent.NOBUTTON,InputEvent.BUTTON1_DOWN_MASK);
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_RELEASED,x+21,y-s.piano.NOTE_H,MouseEvent.BUTTON1,0);
            check(requests.size()==3&&requests.get(1).pitch()==60&&requests.get(2).pitch()==61,"Move auditions both endpoints");
            var moved=c.notes.stream().filter(k->k.id().equals(n.id())).findFirst().orElseThrow();s.selectedNotes.add(other.id());x=s.piano.x(moved.start())+3;y=s.piano.py(moved.pitch())+s.piano.NOTE_H/2;
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_RELEASED,x,y,MouseEvent.BUTTON1,0);
            check(requests.size()==3,"Group selection is silent");
            s.selectedNotes.clear();x=s.piano.x(2640)+3;y=s.piano.py(62)+s.piano.NOTE_H/2;
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
            StudioComposerRegression.mouse(s.piano,MouseEvent.MOUSE_RELEASED,x,y,MouseEvent.BUTTON1,0);
            check(requests.size()==4&&requests.getLast().pitch()==62,"Draw note audition");
        }finally{s.uiTimer.stop();s.autosaveTimer.stop();s.audio.close();}
    }
    public static void main(String[] args)throws Exception{model();migrate();SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});System.out.println("PASS: independent pane dividers and 90 fold/restore cycles, note audition, buses, ABC tempo flattening, MIDI CC learn/capture, patterns, isolated PCM, MSX migration and bundled manual.");if(args.length>0)realPcm(new File(args[0]));}
}

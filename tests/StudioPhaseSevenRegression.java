package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import javax.sound.sampled.*;
import javax.swing.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class StudioPhaseSevenRegression {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static ShortMessage msg(int cmd,int ch,int p,int v)throws Exception{return new ShortMessage(cmd,ch,p,v);}
    static void model()throws Exception{
        var p=new StudioProject();p.tempo(0,120);var t=p.addTrack("Lute",false);var c=p.addClip(t,"Original",0,3840);
        c.notes.add(EditableNote.create(60,80,0,100,1800));c.notes.add(EditableNote.create(64,70,0,2000,2500));
        var take=p.addClip(t,"Take",480,1440);var r=new StudioRecording(p,t,take,new StudioRecording.Range(480,1440),StudioRecording.Mode.REPLACE,0);
        var sustain=new StudioRecording.Sustain();
        for(var e:sustain.accept(msg(ShortMessage.NOTE_ON,0,62,90)))r.accept(e,480);
        check(sustain.accept(msg(ShortMessage.CONTROL_CHANGE,0,64,127)).isEmpty(),"Pedal down");
        check(sustain.accept(msg(ShortMessage.NOTE_OFF,0,62,0)).isEmpty(),"Sustain defers release");
        check(sustain.accept(msg(ShortMessage.CONTROL_CHANGE,1,64,0)).isEmpty(),"Independent pedal channels");
        for(var e:sustain.accept(msg(ShortMessage.CONTROL_CHANGE,0,64,0)))r.accept(e,960);
        r.accept(new StudioRecording.Edge(0,65,100,true),1200);r.finish(1440);
        check(take.notes.size()==2&&take.notes.getFirst().end()==960&&take.notes.getLast().end()==1440,"Pedal duration and punch-out clamp");
        check(c.notes.size()==3&&c.notes.get(0).end()==480&&c.notes.get(1).start()==1440&&c.notes.get(2).start()==2000,"Replace preserves both crossing tails and later notes");
        p.validate();
        var overdub=p.addClip(t,"Overdub",1440,1920);var capture=new StudioRecording(p,t,overdub,new StudioRecording.Range(1440,1920),StudioRecording.Mode.OVERDUB,50);
        check(capture.compensated(1600)==1504,"Latency uses tempo mapping");
        capture.accept(new StudioRecording.Edge(0,70,90,true),1600);capture.finish(1800);check(c.notes.size()==3&&overdub.notes.size()==1,"Overdub retains existing notes");
        var empty=p.addClip(t,"Empty",2800,3000);new StudioRecording(p,t,empty,new StudioRecording.Range(2800,3000),StudioRecording.Mode.OVERDUB,0).finish(3000);check(!t.clips.contains(empty),"Empty take removed");
        long before=c.notes.getFirst().start();long slip=StudioProject.slipDelta(c,240,new StudioSnapGrid(p,16));p.slip(c,slip);check(c.start==0&&c.end==3840&&c.notes.getFirst().start()==before+slip,"Slip preserves clip bounds");
        t.level=0;t.automationPoint(7,960,100);t.curve(7,StudioAutomation.Curve.LINEAR);check(t.controlAt(7,480)==50,"Linear envelope");
        t.curve(7,StudioAutomation.Curve.SMOOTH);check(t.controlAt(7,240)==16&&t.controlAt(7,720)==84,"Smooth envelope");
        var rendered=t.renderedAutomation(7,3840);for(long at=0;at<=960;at++){var e=rendered.floorEntry(at);check((e==null?0:e.getValue())==t.controlAt(7,at),"Rendered automation is exact at every tick");}
        check(rendered.size()<=127,"Bounded CC event density");
        var restored=StudioIO.decode(StudioIO.bytes(p));check(restored.tracks.getFirst().curve(7)==StudioAutomation.Curve.SMOOTH,"V5 automation curve roundtrip");
        var presets=new StudioPercussionPresets(StudioTestPreferences.fresh());presets.save("Drum kit",Map.of(35,48,40,60));check(presets.names().equals(List.of("Drum kit"))&&presets.load("Drum kit").get(40)==60,"Reusable percussion preset");presets.delete("Drum kit");check(presets.names().isEmpty(),"Preset deletion");
        var prefs=StudioTestPreferences.fresh();var options=new StudioOptions(prefs);options.recordingLatencyMillis=23;options.recordingCountIn=2;options.recordingMode=StudioRecording.Mode.REPLACE;options.pcmMonitor=true;options.abcPlayer="/tmp/player";options.save();var loaded=new StudioOptions(prefs);check(loaded.recordingLatencyMillis==23&&loaded.recordingCountIn==2&&loaded.recordingMode==StudioRecording.Mode.REPLACE&&loaded.pcmMonitor&&loaded.abcPlayer.equals("/tmp/player"),"New options persisted");
        byte[] pcm={0,64,0,0,0,-64,0,0};var level=StudioPcm.level(pcm,pcm.length);check(Math.abs(level.leftPeak()+6.0206)<.01&&level.rightPeak()==-120&&Math.abs(level.leftRms()+6.0206)<.01,"Actual stereo dBFS sample measurements");
        var mixed=new StudioPcm.Mix(List.of(new AudioInputStream(new ByteArrayInputStream(pcm),StudioPcm.FORMAT,2),new AudioInputStream(new ByteArrayInputStream(pcm),StudioPcm.FORMAT,2)));byte[] out=new byte[8];check(mixed.read(out,0,8)==8&&out[0]==-1&&out[1]==127&&out[3]==0,"Port mixing saturates, stereo stays independent");
        check(StudioPlayerPreview.command("/tmp/My Player.jar",Path.of("example.abc")).contains("/tmp/My Player.jar"),"ABC Player paths are not shell split");
        check(StudioPlayerPreview.command("",Path.of("example.abc")).contains("com.digero.abcplayer.AbcPlayer"),"Bundled ABC Player entrypoint");
    }
    static void ui()throws Exception{
        var s=StudioTestPreferences.frame();try{
            s.project=new StudioProject();var t=s.project.addTrack("Lute",false);var a=s.project.addClip(t,"A",0,3840);var b=s.project.addClip(t,"B",3840,7680);
            a.notes.add(EditableNote.create(60,90,0,480,960));b.notes.add(EditableNote.create(65,90,0,4320,4800));
            StudioComposerRegression.invoke(s,"selectFirst");StudioComposerRegression.invoke(s,"refreshAll");s.setSize(1480,1000);StudioComposerRegression.layout(s);
            int y=StudioFrame.RULER+12,width=s.headers.getPreferredSize().width;
            StudioComposerRegression.mouse(s.headers,MouseEvent.MOUSE_PRESSED,50,y,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
            check(a.notes.getFirst().pitch()==60&&b.notes.getFirst().pitch()==65,"Header no longer transposes");
            var transpose=StudioFrame.class.getDeclaredMethod("transposeClips",Collection.class,int.class);transpose.setAccessible(true);
            transpose.invoke(s,t.clips,12);
            check(a.notes.getFirst().pitch()==72&&b.notes.getFirst().pitch()==77&&s.headers.getPreferredSize().width==width,"Track context transpose");
            s.fold(t);StudioComposerRegression.mouse(s.headers,MouseEvent.MOUSE_PRESSED,50,y,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);
            check(a.notes.getFirst().pitch()==72&&b.notes.getFirst().pitch()==77,"Compact header no longer transposes");
            StudioComposerRegression.invoke(s,"undo");t=s.project.tracks.getFirst();a=t.clips.getFirst();b=t.clips.getLast();check(a.notes.getFirst().pitch()==60&&b.notes.getFirst().pitch()==65,"Track transpose single-step undo");
            s.fold(t);int mods=InputEvent.ALT_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK,x=s.timeline.x(960);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_DRAGGED,x+28,y,MouseEvent.NOBUTTON,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_RELEASED,x+28,y,MouseEvent.BUTTON1,InputEvent.ALT_DOWN_MASK);
            check(a.start==0&&a.end==3840&&a.notes.getFirst().start()>480,"Alt drag slips notes");
            mods=InputEvent.SHIFT_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK;
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_PRESSED,0,20,MouseEvent.BUTTON1,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_DRAGGED,110,20,MouseEvent.NOBUTTON,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_RELEASED,110,20,MouseEvent.BUTTON1,InputEvent.SHIFT_DOWN_MASK);
            check(s.timeRange!=null&&s.timeRange.start()==0&&s.timeRange.end()==3840,"Ruler range gesture");
        }finally{s.uiTimer.stop();s.autosaveTimer.stop();s.audio.close();}
    }
    static void wav(File bank)throws Exception{
        var p=new StudioProject();var t=p.addTrack("Lute",false);t.lotro=com.digero.common.abc.LotroInstrument.LUTE_OF_AGES.name();t.pan=0;
        var c=p.addClip(t,"Plucked",0,960);c.notes.add(EditableNote.create(60,100,0,0,20));
        Path file=Files.createTempFile("composer-pcm-test-",".wav");try{StudioPcm.render(p,file,bank,true,2,i->{});
            try(var audio=AudioSystem.getAudioInputStream(file.toFile())){check(audio.getFormat().getChannels()==2&&audio.getFormat().getSampleRate()==44100,"Stereo 44.1kHz WAV");byte[] pcm=audio.readAllBytes();var level=StudioPcm.level(pcm,pcm.length);check(level.leftPeak()>-60&&level.leftPeak()>level.rightPeak(),"Real SoundFont PCM and pan");byte[] tail=Arrays.copyOfRange(pcm,44100*4/8,44100*4/4);check(StudioPcm.level(tail,tail.length).leftPeak()>-90,"Plucked note rings after short written release");}
        }finally{Files.deleteIfExists(file);}
        System.out.println("PASS: real SoundFont offline stereo WAV, panning and plucked ring-out.");
    }
    public static void main(String[] args)throws Exception{model();SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});System.out.println("PASS: transpose, slip, time ranges, sustain, punch/replace, latency, curves, presets and stereo PCM math.");if(args.length>0)wav(new File(args[0]));}
}

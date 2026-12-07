package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.prefs.Preferences;

public class StudioPhaseSixRegression {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void model()throws Exception{
        var p=new StudioProject();var t=p.addTrack("Lute",false);var other=p.addTrack("Flute",false);
        var a=p.addClip(t,"A",0,9600);var b=p.addClip(other,"B",0,9600);
        a.notes.add(EditableNote.create(60,80,0,400,800));b.notes.add(EditableNote.create(64,75,1,4000,4500));
        p.meter(3840,3,4);p.meter(6720,7,8);p.meter(9000,5,8);
        var map=p.meterMap();
        check(map.at(3839).index()==0&&map.at(3840).index()==1&&map.at(6720).index()==2&&map.at(9000).index()==3,"Changing meter bar numbering");
        check(map.at(6720).end()==9000&&map.at(9000).end()==11400,"Mid-measure signature closes partial measure");
        var grid=new StudioSnapGrid(p,12);check(grid.tick(12)==3840&&grid.tick(24)==6720&&grid.tick(36)==9000&&grid.tick(37)==9200,"Snap restarts every bar");
        for(long tick=0;tick<14000;tick++)check(grid.floor(tick)<=tick&&grid.ceil(tick)>=tick&&grid.next(tick)>tick,"Grid ordered");
        var tiny=new StudioProject();tiny.meter(1,3,4);var tinyGrid=new StudioSnapGrid(tiny,64);check(tinyGrid.next(0)==1&&tinyGrid.next(1)>1,"Tiny partial measure cannot stall snapping");
        p.groupClips("Verse",List.of(a.id,b.id));check(p.expandGroups(List.of(a.id)).equals(Set.of(a.id,b.id)),"Select group from a member");
        var original=List.copyOf(a.notes);p.resizeBounds(t,a,0,10000);check(original.equals(a.notes),"Edge resizing preserves note data");
        try{p.resizeBounds(t,a,500,10000);throw new AssertionError("Resize clipped existing note");}catch(IllegalArgumentException expected){}
        var clone=StudioIO.decode(StudioIO.bytes(p));check(clone.meterChanges.equals(p.meterChanges)&&clone.clipGroups.equals(p.clipGroups),"V4 groups/meters roundtrip");
        var right=p.split(t,a,2000);check(p.groupFor(a.id).members().contains(right.id),"Split retains group");
        other.clips.remove(b);p.pruneGroups();p.validate();check(p.groupFor(a.id).members().equals(Set.of(a.id,right.id)),"Deleted group member pruned");p.ungroupClips(List.of(a.id));check(p.clipGroups.isEmpty(),"Ungroup");
        Path file=Files.createTempFile("composer-meter-",".mid");
        try{StudioIO.exportMidi(clone,file);var imported=StudioIO.importFile(file).project();check(imported.meterChanges.equals(clone.meterChanges),"MIDI meter map roundtrip");
            var seq=StudioIO.sequence(clone,false,true,false);StudioIO.addMetronome(clone,seq);
            var accents=new ArrayList<Long>();var conductor=seq.getTracks()[0];for(int i=0;i<conductor.size();i++){var e=conductor.get(i);if(e.getMessage() instanceof MetaMessage m&&m.getType()==0x7f&&StudioMetronome.isEvent(m.getData())&&StudioMetronome.accent(m.getData()))accents.add(e.getTick());}
            check(accents.containsAll(List.of(0L,3840L,6720L,9000L)),"Metronome resets at meter boundaries");
            try{StudioIO.prepareAbc(clone);throw new AssertionError("Mixed meter silently converted");}catch(java.io.IOException expected){check(expected.getMessage().contains("time signature"),"Mixed meter explanation");}
        }finally{Files.deleteIfExists(file);}
        var prefs=Preferences.userRoot().node("composer-layout-test-"+UUID.randomUUID());
        try{var l=new StudioWorkspaceLayout(prefs);l.move("mixer","tracks");l.folded.add("roll");l.right=true;l.sidebarWidth=321;l.weights.put("tracks",.4);l.snap=12;l.bounds=new Rectangle(25,50,1400,850);l.maximized=true;l.save();
            var r=new StudioWorkspaceLayout(prefs);check(r.order.equals(List.of("mixer","tracks","roll"))&&r.folded.contains("roll")&&r.right&&r.sidebarWidth==321&&r.snap==12&&r.maximized&&r.bounds.equals(l.bounds)&&r.weights.get("tracks")==.4,"Persisted workspace geometry, ordering, fold and sidebar");
        }finally{prefs.removeNode();}
    }
    static void routing()throws Exception{
        var p=new StudioProject();p.tempo(0,600);
        Set<Integer> unique=new HashSet<>();
        for(int i=0;i<20;i++){var t=p.addTrack("Lane "+i,i==2||i==19);t.pan=i*6;var c=p.addClip(t,"Clip",0,960);c.notes.add(EditableNote.create(60,80+i,p.channel(t),0,480));check(unique.add(p.route(t)),"Independent MIDI route");}
        check(p.portCount()==2&&p.channel(p.tracks.get(2))==9&&p.channel(p.tracks.get(19))==9&&p.port(p.tracks.get(19))==1,"Separate GM percussion ports");
        Path file=Files.createTempFile("composer-ports-",".mid");
        try{StudioIO.exportMidi(p,file);var imported=StudioIO.importFile(file).project();check(imported.tracks.size()==20&&imported.portCount()==2&&imported.tracks.get(19).pan==114,"MIDI Port meta roundtrip");check(imported.tracks.stream().filter(t->t.drums).count()==2,"Independent imported percussion lanes");}finally{Files.deleteIfExists(file);}
        var seq=StudioIO.playbackSequence(p,false,false,0,0);
        var actual=ConcurrentHashMap.<Integer>newKeySet();var off=ConcurrentHashMap.<Integer>newKeySet();
        Sequencer clock=MidiSystem.getSequencer(false);
        try{clock.open();clock.setSequence(seq);clock.getTransmitter().setReceiver(new Receiver(){
            public void send(MidiMessage m,long stamp){var r=StudioMidiRouting.decode(m);if(r!=null){if(r.message().getCommand()==ShortMessage.NOTE_ON)actual.add(r.route());if(r.message().getCommand()==ShortMessage.NOTE_OFF)off.add(r.route());}}
            public void close(){}
        });clock.start();long deadline=System.nanoTime()+3_000_000_000L;while(clock.isRunning()&&System.nanoTime()<deadline)Thread.sleep(5);
            check(actual.equals(unique)&&off.equals(unique),"Real sequencer delivers every encoded port route and note-off");
        }finally{clock.close();}
        // Run receiver dispatch without requiring physical sound hardware.
        class Sink implements Receiver{final List<ShortMessage> notes=new ArrayList<>();public void send(MidiMessage m,long stamp){if(m instanceof ShortMessage s&&s.getCommand()==ShortMessage.NOTE_ON)notes.add(s);}public void close(){}}
        var audio=new StudioAudio();var sink0=new Sink();var sink1=new Sink();var output=StudioAudio.class.getDeclaredField("outputs");output.setAccessible(true);output.set(audio,List.of(sink0,sink1));var multi=StudioAudio.class.getDeclaredField("multiPort");multi.setAccessible(true);multi.set(audio,true);
        var receiver=StudioAudio.class.getDeclaredField("metered");receiver.setAccessible(true);var send=(Receiver)receiver.get(audio);audio.syncMix(p);
        int route0=p.route(p.tracks.get(2)),route1=p.route(p.tracks.get(19));send.send(StudioMidiRouting.encode(route0,new ShortMessage(ShortMessage.NOTE_ON,9,60,80)),-1);send.send(StudioMidiRouting.encode(route1,new ShortMessage(ShortMessage.NOTE_ON,9,60,111)),-1);
        check(sink0.notes.size()==1&&sink1.notes.size()==1&&audio.takePeak(route0)==80&&audio.takePeak(route1)==111&&audio.heldVelocity(route1)==111,"Independent output routing and metering");
        p.tracks.get(19).mute=true;audio.syncMix(p);send.send(StudioMidiRouting.encode(route1,new ShortMessage(ShortMessage.NOTE_ON,9,60,120)),-1);
        check(sink1.notes.size()==1&&audio.heldVelocity(route1)==0&&audio.heldVelocity(route0)==80,"Port-specific mute");
        audio.close();
        var abcProject=new StudioProject();for(int i=0;i<20;i++){var t=abcProject.addTrack("ABC part "+i,false);var c=abcProject.addClip(t,"Clip",0,3840);c.notes.add(EditableNote.create(60,90,abcProject.channel(t),0,960));}
        Path abc=Files.createTempFile("composer-ports-",".abc");try{Files.writeString(abc,StudioIO.prepareAbc(abcProject).text());check(StudioIO.importFile(abc).project().tracks.size()==20,"Direct ABC round-trip above 16 tracks");}finally{Files.deleteIfExists(abc);}
    }
    static void ui()throws Exception{
        var s=StudioTestPreferences.frame();try{
            s.project=new StudioProject();var t=s.project.addTrack("Misty Mountain Harp",false);var c=s.project.addClip(t,"Resize",3840,11520);c.notes.add(EditableNote.create(60,90,0,4800,6000));
            StudioComposerRegression.invoke(s,"selectFirst");StudioComposerRegression.invoke(s,"refreshAll");s.setSize(1480,1000);StudioComposerRegression.layout(s);
            int width=s.headers.getPreferredSize().width;s.fold(t);check(s.headers.getPreferredSize().width==width&&StudioFrame.compactName(t.name).equals("MM Harp"),"Track header fixed width");
            s.fold(t);int y=StudioFrame.RULER+12,x=s.timeline.x(c.end)-4;var mods=InputEvent.SHIFT_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK;
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_DRAGGED,x+110,y,MouseEvent.NOBUTTON,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_RELEASED,x+110,y,MouseEvent.BUTTON1,InputEvent.SHIFT_DOWN_MASK);
            check(c.start==3840&&c.end==15360&&c.notes.getFirst().start()==4800,"Shift drag right edge expands clip");
            x=s.timeline.x(c.start)+4;StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_DRAGGED,x-110,y,MouseEvent.NOBUTTON,mods);
            StudioComposerRegression.mouse(s.timeline,MouseEvent.MOUSE_RELEASED,x-110,y,MouseEvent.BUTTON1,InputEvent.SHIFT_DOWN_MASK);
            check(c.start==0&&c.end==15360&&c.notes.getFirst().start()==4800,"Shift drag left edge expands clip");
            s.reorderPane("mixer","tracks");check(s.orderedSections().getFirst()==s.console,"Pane drag/reorder model");
            s.moveSidebar(true);check(s.inspectorSplit.getRightComponent()!=s.workspace,"Sidebar right");
            check(new StudioFrame.ShortcutRows().getScrollableUnitIncrement(new Rectangle(),SwingConstants.VERTICAL,1)==32,"Shortcut scrolling per row");
        }finally{s.audio.close();}
    }
    public static void main(String[] args)throws Exception{model();routing();SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});System.out.println("PASS: variable meters, V4 groups, MIDI meter/port imports, real multiport sequencer, isolated mixer, persistent workspace and dual-edge resizing.");}
}

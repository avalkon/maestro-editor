package com.digero.maestro.noteedit;

import java.nio.file.*;
import java.util.*;
import javax.sound.midi.*;
import javax.swing.*;
import static com.digero.maestro.noteedit.StudioMidiSurfaceRegression.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Target.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Mode.*;
import static com.digero.maestro.noteedit.StudioSurfaceTransportRegression.*;

public class StudioSurfaceAutomationRegression {
    static final int BEND=StudioAutomation.BEND,PRESSURE=StudioAutomation.PRESSURE;
    static void model()throws Exception{
        var p=new StudioProject();var t=p.addTrack("Lute",false);var clip=p.addClip(t,"Notes",0,3840);
        clip.notes.add(EditableNote.create(60,90,0,0,1920));
        t.automationPoint(BEND,0,8192);t.automationPoint(BEND,960,16381);t.automationPoint(PRESSURE,480,73);
        t.automationPoint(1,240,33);t.automationPoint(11,5000,87);t.automationPoint(64,600,127);t.automationPoint(64,900,0);
        t.curve(BEND,StudioAutomation.Curve.LINEAR);
        check(t.controlAt(BEND,480)==12287&&t.renderedAutomation(BEND,960).size()<=129,"Full-resolution bend and bounded curve sampling");
        check(p.songEnd()==5000&&t.controlAt(11,0)==127,"Late automation and expression default");
        var decoded=StudioIO.decode(StudioIO.bytes(p));var d=decoded.tracks.getFirst();
        check(d.automation(BEND).equals(t.automation(BEND))&&d.automation(PRESSURE).equals(t.automation(PRESSURE))&&d.curve(BEND)==StudioAutomation.Curve.LINEAR,"New project format round trip");
        var dup=decoded.duplicateTrack(d);check(dup.automation(1).equals(d.automation(1))&&dup.automation(64).equals(d.automation(64))&&dup.curve(BEND)==d.curve(BEND),"Automation copied with track");
        var seq=StudioIO.sequence(p,true,false,false);
        var lane=seq.getTracks()[1];var messages=new ArrayList<ShortMessage>();
        for(int i=0;i<lane.size();i++)if(lane.get(i).getMessage() instanceof ShortMessage m)messages.add(m);
        check(messages.stream().anyMatch(m->m.getCommand()==ShortMessage.PITCH_BEND&&StudioAutomation.input(m)==16381),"14-bit bend export");
        check(messages.stream().anyMatch(m->m.getCommand()==ShortMessage.CHANNEL_PRESSURE&&m.getData1()==73),"Channel pressure data1");
        Path midi=Files.createTempFile("composer-auto-",".mid");
        try{
            StudioIO.exportMidi(p,midi);var imported=StudioIO.importFile(midi).project();var it=imported.tracks.getFirst();
            check(it.automation(BEND).get(960L)==16381&&it.automation(PRESSURE).get(480L)==73&&it.automation(11).get(5000L)==87&&it.automation(64).get(600L)==127,"MIDI import preserves high-res controllers and trailing events");
        }finally{Files.deleteIfExists(midi);}
        Sequence separate=new Sequence(Sequence.PPQ,960);var notes=separate.createTrack();var controls=separate.createTrack();
        StudioIO.shortMsg(notes,ShortMessage.NOTE_ON,0,60,90,0);StudioIO.shortMsg(notes,ShortMessage.NOTE_OFF,0,60,0,960);
        controls.add(new MidiEvent(StudioAutomation.message(0,BEND,15001),480));controls.add(new MidiEvent(StudioAutomation.message(0,11,90),720));
        var merged=StudioIO.fromSequence(separate,Path.of("separate.mid"),null,false).project();
        check(merged.tracks.size()==1&&merged.tracks.getFirst().automation(BEND).get(480L)==15001&&merged.tracks.getFirst().automation(11).get(720L)==90,"Controller-only SMF chunks merge by port/channel");
        var playback=StudioIO.playbackSequence(p,false,true,480,1920);
        var loopTrack=playback.getTracks()[1];boolean atLoop=false;
        for(int i=0;i<loopTrack.size();i++){var e=loopTrack.get(i);if(e.getTick()==480&&e.getMessage() instanceof ShortMessage m&&m.getCommand()==ShortMessage.PITCH_BEND&&StudioAutomation.input(m)==12287)atLoop=true;}
        check(atLoop,"Loop restores full-resolution bend state at entry");
        check(StudioIO.prepareAbc(p).warnings().stream().anyMatch(w->w.contains("channel pressure")),"ABC unsupported expression warning");
        var take=p.addClip(t,"Take",0,7680);var rec=new StudioRecording(p,t,take,new StudioRecording.Range(0,7680),StudioRecording.Mode.OVERDUB,0);
        check(rec.controller(BEND,1500,12345)&&rec.controller(PRESSURE,1700,82)&&rec.controller(2,2000,56),"Record expressive controls");
        rec.finish(1800);check(t.automation(BEND).get(1500L)==12345&&t.automation(PRESSURE).get(1700L)==82&&!t.automation(2).containsKey(2000L),"Trim controller events after stop");
        var w=p.addTrack("Write",false);w.automationPoint(1,100,10);w.automationPoint(1,200,20);w.automationPoint(1,500,50);
        var stroke=new StudioAutomationWrite.Stroke(w,1,150,75);stroke.advance(160);stroke.advance(180);stroke.change(250,90);stroke.advance(260);
        int restored=stroke.finish(300,3840);
        check(w.automation(1).get(100L)==10&&!w.automation(1).containsKey(200L)&&w.automation(1).get(500L)==50&&restored==20,"Write interval only; future points preserved");
        check(w.controlAt(1,149)==10&&w.controlAt(1,249)==75&&w.controlAt(1,250)==90&&w.controlAt(1,301)==20,"Restore prior values at boundary");
        check(w.automation(1).size()<12,"Held values compressed");
        // A Swing timer can advance ahead of a physical MIDI sample already
        // queued on the event dispatch thread. Preserve exact sample and release
        // ticks instead of shifting points or consuming untouched future nodes.
        var late=p.addTrack("Late MIDI",false);late.automationPoint(1,0,10);late.automationPoint(1,175,43);late.automationPoint(1,220,60);
        var queued=new StudioAutomationWrite.Stroke(late,1,100,20);
        queued.advance(200);queued.change(120,30);queued.change(145,40);
        check(late.automation(1).get(120L)==30&&late.automation(1).get(145L)==40&&late.automation(1).get(200L)==40,"Delayed movement uses captured times rather than timer");
        queued.finish(160,3840);
        check(late.automation(1).get(160L)==40&&late.automation(1).get(161L)==10&&late.automation(1).get(175L)==43&&late.automation(1).get(220L)==60&&!late.automation(1).containsKey(200L),"Delayed release restores future points and trims provisional hold");
        var prefs=StudioTestPreferences.fresh();var learn=new StudioMidiLearn(prefs);var profiles=new StudioMidiProfiles(prefs);
        var banked=new StudioMidiLearn.Binding(source("ext",note(0,60,127)),TRACK_REL,2,BUTTON,StudioMidiLearn.Feedback.MC_BUTTON,true);
        learn.bind(banked);learn.save();profiles.configure("ext",StudioMidiProfilesRegression.config(StudioMidiProfiles.Type.EXTENDER_MC,2,true));
        check(new StudioMidiLearn(prefs).bindings.get(banked.source()).banked(),"Bank-relative persistence");
        profiles.step(1,false,40);check(profiles.trackIndex(banked)==10,"Banked mapping follows device bank");
        var backup=StudioSurfaceConfig.decode(StudioSurfaceConfig.encode(learn,profiles));
        check(backup.bindings().equals(List.of(banked))&&backup.profiles().equals(profiles.snapshot()),"Surface backup round trip");
        try{StudioSurfaceConfig.decode("format=wrong".getBytes());throw new AssertionError("Malformed backup accepted");}catch(java.io.IOException expected){}
        try{new StudioMidiLearn.Binding(source("ext",cc(0,99,10)),JOG_BAR,0,ABSOLUTE,false);throw new AssertionError("Absolute jog accepted");}catch(IllegalArgumentException expected){}
    }
    static void crossMapping()throws Exception{
        var a=new StudioMidiPorts.Port("compact","X-TOUCH COMPACT",null);
        var b=new StudioMidiPorts.Port("ext","X-TOUCH EXTENDER",null);
        var capture=new StudioMidiCapture(a,true,null,List.of(a,b));
        check(!capture.destinationSurface.isEnabled(),"Destination surface only applies to layer toggle");
        capture.target.setSelectedItem(AUTOMATION_LAYER);capture.destinationSurface.setSelectedIndex(1);
        capture.accept(note(0,26,127));capture.accept(note(0,26,0));capture.feedback.setSelectedItem(StudioMidiLearn.Feedback.MC_BUTTON);
        var learned=capture.binding();
        check(learned.source().port().equals("compact")&&learned.layerPort().equals("ext")&&learned.output()==StudioMidiLearn.Feedback.MC_BUTTON,"Learn a Compact button with Extender destination and local lamp");
        check(new StudioMidiCapture(a,true,learned,List.of(a,b)).binding().equals(learned),"Edit preserves cross surface mapping");
        check(new StudioMidiCapture(a,true,learned,List.of(a)).binding().equals(learned),"Edit preserves disconnected target");
        var self=binding("compact",note(0,27,127),AUTOMATION_LAYER,0,BUTTON,false);
        check(StudioMidiLearn.decode(StudioMidiLearn.encode(self)).layerPort().equals("compact"),"Legacy mapping still targets same device");
        var prefs=StudioTestPreferences.fresh();var learn=new StudioMidiLearn(prefs);var profiles=new StudioMidiProfiles(prefs);
        learn.bind(learned);learn.bind(self);learn.save();
        check(new StudioMidiLearn(prefs).bindings.get(learned.source()).equals(learned),"Cross destination persists");
        var bytes=StudioSurfaceConfig.encode(learn,profiles);
        check(new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1).contains("Composer Surface 2"),"Cross-surface backup distinguishes new format");
        check(StudioSurfaceConfig.decode(bytes).bindings().equals(List.of(learned,self)),"Cross/self mappings round trip from backup");
        try{new StudioMidiLearn.Binding(learned.source(),PLAY,0,BUTTON,StudioMidiLearn.Feedback.NONE,false,"ext");throw new AssertionError("Invalid destination accepted");}catch(IllegalArgumentException expected){}
    }
    static void ui()throws Exception{
        var k=new Device("nanoKONTROL2");var port=new StudioMidiPorts.Port("nano","nanoKONTROL2",k.info);
        var prefs=StudioTestPreferences.fresh();var f=new StudioFrame(new StudioOptions(prefs),new StudioAudio(new StudioMidiPorts(p->k)));
        try{
            f.project=new StudioProject();f.project.meter(7680,3,4);f.project.meter(12000,5,8);
            for(int i=0;i<12;i++){var t=f.project.addTrack("Track "+(i+1),false);t.level=i==0?20:100;f.project.addClip(t,"Test",0,24000);}
            f.track=f.project.tracks.getFirst();f.clip=f.track.clips.getFirst();StudioComposerRegression.invoke(f,"refreshAll");
            f.project.markers.add(new StudioProject.Marker(4500,"A"));f.project.markers.add(new StudioProject.Marker(13000,"B"));
            f.midiLearn.bind(binding("nano",note(0,70,127),NEXT_BAR,0,BUTTON,false));
            f.midiLearn.bind(binding("nano",note(0,71,127),PREVIOUS_MARKER,0,BUTTON,false));
            f.midiLearn.bind(binding("nano",note(0,72,127),NEXT_MARKER,0,BUTTON,false));
            f.midiLearn.bind(binding("nano",cc(0,21,1),JOG_BAR,0,SIGNED_BIT,false));
            f.midiLearn.bind(binding("nano",cc(0,22,1),JOG_BEAT,0,SIGNED_BIT,false));
            f.midiLearn.bind(binding("nano",note(0,73,127),LOOP,0,BUTTON,false));
            f.midiLearn.bind(binding("nano",note(0,74,127),PUNCH,0,BUTTON,false));
            f.midiLearn.bind(binding("nano",note(0,75,127),AUTOMATION_LAYER,0,BUTTON,false));
            String name=port.name();
            check("nextBar".equals(f.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(StudioOptions.stroke("Ctrl+End"))),"Next bar key default");
            f.playhead=11500;action(f,"nextBar");check(f.playhead==12000,"Next shortened bar key");
            press(f,"nano",name,70);check(f.playhead==14400,"Next bar MIDI in 5/8");
            press(f,"nano",name,71);check(f.playhead==13000,"Previous marker");
            press(f,"nano",name,71);check(f.playhead==4500,"Previous from exact marker");
            press(f,"nano",name,72);check(f.playhead==13000,"Next marker");
            f.playhead=7680;f.surfaceInput("nano",name,cc(0,21,2),0,null);check(f.playhead==12000,"Two accelerated jog bars across shortened measure");
            f.surfaceInput("nano",name,cc(0,22,65),0,null);check(f.playhead==11520,"Previous beat across meter boundary");
            f.surfaceInput("nano",name,cc(0,22,1),0,null);check(f.playhead==12000,"Next beat across meter boundary");
            press(f,"nano",name,73);check(f.loop&&f.loopButton.isSelected(),"Loop button and UI");press(f,"nano",name,73);check(!f.loop,"Loop off");
            press(f,"nano",name,74);check(!f.punchEnabled,"Punch requires range");
            f.timeRange=new StudioRecording.Range(960,1920);press(f,"nano",name,74);check(f.punchEnabled,"Punch on");press(f,"nano",name,74);check(!f.punchEnabled,"Punch off");
            // Profile fader and banked custom mapping keep their own destination.
            f.midiProfiles.configure("nano",StudioMidiProfilesRegression.config(StudioMidiProfiles.Type.NANO_CC,1,true));
            var banked=new StudioMidiLearn.Binding(source("nano",note(0,76,127)),TRACK_REL,1,BUTTON,StudioMidiLearn.Feedback.NONE,true);
            f.midiLearn.bind(banked);f.syncMidiFeedback();
            f.surfaceInput("nano",name,cc(0,0,20),0,null);f.stepSurfaceBank(1,true);
            var ninth=f.project.tracks.get(8);check(f.midiTrack(banked)==ninth,"Custom mapping follows bank");
            f.surfaceInput("nano",name,cc(0,0,21),0,null);check(ninth.level==100,"Pickup blocks immediate change after bank");
            f.surfaceInput("nano",name,cc(0,0,100),0,null);f.surfaceInput("nano",name,cc(0,0,90),0,null);check(ninth.level==90,"Pickup after crossing");
            press(f,"nano",name,76);check(f.relativeTracks.contains(ninth.id),"Banked REL button toggles correct strip");
            press(f,"nano",name,76);check(!f.relativeTracks.contains(ninth.id),"Banked REL returns to level");
            // Layer with relative control avoids physical pickup; edits selected controller, not Level/REL.
            f.midiLearn.bind(new StudioMidiLearn.Binding(source("nano",cc(0,23,1)),LEVEL,1,SIGNED_BIT,StudioMidiLearn.Feedback.NONE,true));
            f.lane.setSelectedItem("Modulation CC1");f.playhead=960;press(f,"nano",name,75);
            check(f.automationLayers.contains("nano"),"Automation layer active");
            f.surfaceInput("nano",name,cc(0,23,5),960,null);
            check(ninth.automation(1).get(960L)==5&&ninth.level==90,"Stopped layer writes selected controller only");
            check(StudioMidiDisplay.text(f.project,9,Set.of(),1,960).substring(56,63).equals("09A  5 "),"Automation display replaces level");
            int undo=f.undo.size();
            f.playing=true;f.surfaceInput("nano",name,cc(0,23,5),1500,null);check(f.undo.size()==undo&&!ninth.automation(1).containsKey(1500L),"Read mode does not overwrite");
            f.playing=false;f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.LATCH);f.playing=true;
            f.surfaceInput("nano",name,cc(0,23,6),1500,null);
            check(f.automationWrites.size()==1&&f.undo.size()==undo+1,"Latch starts one undoable pass");
            f.playing=false;f.playhead=1800;StudioComposerRegression.invoke(f,"stopTransport");
            check(f.automationWrites.isEmpty()&&ninth.automation(1).containsKey(1800L),"Latch holds to stop");
            ninth.automation(1).clear();ninth.automationPoint(1,0,20);ninth.automationPoint(1,1100,50);ninth.automationPoint(1,2000,80);
            f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.TOUCH);f.playing=true;
            f.surfaceInput("nano",name,cc(0,23,10),960,null);
            check(f.automationWrites.size()==1,"Touch begins with movement");
            var advance=StudioFrame.class.getDeclaredMethod("advanceAutomationPass",long.class,long.class);advance.setAccessible(true);
            advance.invoke(f,1400L,System.nanoTime()+1_000_000_000L);
            check(f.automationWrites.isEmpty()&&ninth.controlAt(1,1400)==30&&ninth.controlAt(1,1401)==50&&ninth.automation(1).get(2000L)==80,"Touch timeout ends hold and restores original curve");
            f.playing=false;f.audio.midiPorts.connect(port,null,false,e->{});f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.WRITE);f.playing=true;
            StudioComposerRegression.invoke(f,"beginAutomationPass");
            check(f.automationWrites.size()==4,"Write seeds connected bank strip lanes at playback start");
            f.playing=false;f.playhead=1500;StudioComposerRegression.invoke(f,"stopTransport");
            check(f.automationWrites.isEmpty()&&ninth.controlAt(1,1500)==20&&ninth.automation(1).get(2000L)==80,"Write pass holds original starting fader value, then returns to original later nodes");
            f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.READ);
        }finally{f.audio.close();}
    }
    // Reproduce the real failure path: learning an automation command on
    // a button already owned by a factory profile, with global overrides off.
    static void hardwareLayer()throws Exception{
        var x=new Device("X-TOUCH EXTENDER");var y=new Device("X-TOUCH COMPACT");
        var ext=new StudioMidiPorts.Port("ext","X-TOUCH EXTENDER",x.info);
        var compact=new StudioMidiPorts.Port("compact","X-TOUCH COMPACT",y.info);
        var ports=new StudioMidiPorts(p->p.id().equals("ext")?x:y);
        var f=new StudioFrame(new StudioOptions(StudioTestPreferences.fresh()),new StudioAudio(ports));
        try{
            f.uiTimer.stop();f.autosaveTimer.stop();
            f.project=new StudioProject();
            for(int i=0;i<10;i++){
                var t=f.project.addTrack("Track "+(i+1),false);t.level=40+i;t.pan=64;
                var c=f.project.addClip(t,"Notes",0,15360);c.notes.add(EditableNote.create(60,90,0,0,3840));
                t.automationPoint(1,960,91-i);
            }
            var first=f.project.tracks.getFirst();var ninth=f.project.tracks.get(8);
            f.track=first;f.clip=first.clips.getFirst();StudioComposerRegression.invoke(f,"refreshAll");
            f.playhead=960;f.lane.setSelectedItem("Modulation CC1");
            ports.connect(ext,ext,false,e->{});ports.connect(compact,compact,false,e->{});
            f.midiProfiles.configure("ext",StudioMidiProfilesRegression.config(StudioMidiProfiles.Type.EXTENDER_MC,1,false));
            f.midiProfiles.configure("compact",StudioMidiProfilesRegression.config(StudioMidiProfiles.Type.COMPACT_MC,2,false));
            var toggle=new StudioMidiLearn.Binding(source("ext",note(0,24,127)),AUTOMATION_LAYER,0,BUTTON,StudioMidiLearn.Feedback.MC_BUTTON);
            var touch=binding("ext",note(0,25,127),AUTO_TOUCH,0,BUTTON,false);
            f.midiLearn.bind(toggle);f.midiLearn.bind(touch);
            check(f.midiProfiles.binding(toggle.source(),f.midiLearn.bindings)==toggle&&f.midiProfiles.effective(f.midiLearn.bindings).get(toggle.source())==toggle,"Explicit layer button wins over profile Select");
            check(f.midiProfiles.binding(touch.source(),f.midiLearn.bindings)==touch,"Explicit automation mode wins over profile Select");
            f.syncMidiFeedback();
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==40*129,"Extender starts at mixer level");
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(y,0))==48*129,"Compact starts at mixer level");
            press(f,"ext",ext.name(),24);
            check(f.automationLayers.equals(Set.of("ext"))&&f.track==first,"Learned layer button changes only its own surface; not Select");
            check(f.surfaceLayersButton.getText().equals("Layers: 1")&&f.surfaceLayersButton.getToolTipText().contains("Modulation CC1"),"Visible layer indicator");
            check(f.inputInfo.getText().contains("Auto 1")&&f.inputInfo.getToolTipText().contains("Automation: Modulation CC1"),"Footer shows active layer");
            check(f.surfaceLayerFaderCount("ext")==8&&f.surfaceLayerFaderCount("compact")==2,"Current effective strip counts");
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==91*129,"Layer transition sends new motor target immediately");
            check(StudioMidiProfilesRegression.lamp(x,24,127),"Layer button lamp follows actual layer");
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(y,0))==48*129,"Other device remains mixer level");
            press(f,"ext",ext.name(),25);check(f.automationWriteMode==StudioAutomationWrite.Mode.TOUCH&&f.track==first,"Learned Touch changes mode, not selected track");
            f.surfaceInput("ext",ext.name(),note(0,104,127),960,null);
            check(!f.setSurfaceAutomationLayer("ext",false)&&f.automationLayers.contains("ext"),"Layer switch guarded while physically touching fader");
            f.surfaceInput("ext",ext.name(),bend(0,(55*129)^0x2000),960,null);
            check(first.automation(1).get(960L)==55&&first.level==40&&first.clips.getFirst().notes.getFirst().velocity()==90,"Motor fader writes selected CC, not mixer gain or velocity");
            f.surfaceInput("ext",ext.name(),note(0,104,0),960,null);
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==55*129,"Release acknowledges automation position");
            f.lane.setSelectedItem("Pitch bend");
            check(f.surfaceLayersButton.getToolTipText().contains("Pitch bend")&&StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==64*129,"Changing lane retargets motor and UI");
            f.playing=true;
            check(!f.setSurfaceAutomationLayer("ext",false)&&f.automationLayers.contains("ext"),"Switch blocked during playback");
            f.playing=false;
            check(f.setSurfaceAutomationLayer("ext",false)&&f.automationLayers.isEmpty(),"Direct UI setter returns to mixer");
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==40*129,"Mixer motor restores level");
            check(f.surfaceLayersButton.getText().equals("Layers: 0"),"Indicator clears");
            check(f.setSurfaceAutomationLayer("compact",true),"Directly activate second device without a learned button");
            f.lane.setSelectedItem("Modulation CC1");
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(y,0))==83*129,"Direct layer selects bank-relative automation");
            f.surfaceInput("compact",compact.name(),note(0,104,127),960,null);
            f.surfaceInput("compact",compact.name(),bend(0,(72*129)^0x2000),960,null);
            f.surfaceInput("compact",compact.name(),note(0,104,0),960,null);
            check(ninth.automation(1).get(960L)==72&&ninth.level==48&&first.automation(1).get(960L)==55,"Compact layer writes its own banked track");
            // A Compact button drives the Extender alone and its lamp mirrors
            // the destination. Extender must send no motor feedback while writing,
            // even on genuine touch-up.
            check(f.setSurfaceAutomationLayer("compact",false),"Return Compact to mixer");
            var cross=new StudioMidiLearn.Binding(source("compact",note(0,26,127)),AUTOMATION_LAYER,0,BUTTON,StudioMidiLearn.Feedback.MC_BUTTON,false,"ext");
            f.midiLearn.bind(cross);f.syncMidiFeedback();
            press(f,"compact",compact.name(),26);
            check(f.automationLayers.equals(Set.of("ext"))&&StudioMidiProfilesRegression.lamp(y,26,127),"Compact button activates only Extender and gets destination lamp");
            check(f.midiIndicatorValue(cross,null)==127&&StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==55*129,"Destination motor follows automation");
            first.automationPoint(1,1175,93);first.automationPoint(1,2000,100);
            f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.TOUCH);
            f.setAutomationControls(false);check(f.displayLaneMode()==0&&f.laneMode>0,"Hidden automation does not reset selected physical controller");
            f.playing=true;f.syncMidiFeedback();
            long beforeMotor=motorCount(x),beforeOther=motorCount(y);
            ninth.level=67;f.syncMidiFeedback();
            check(motorCount(y)>beforeOther&&motorCount(x)==beforeMotor,"Mixer-layer motor still works while automation motors are silent");
            f.surfaceInput("ext",ext.name(),note(0,104,127),1010,null);
            f.surfaceInput("ext",ext.name(),bend(0,(55*129)^0x2000),1020,null);
            check(f.automationWrites.size()==1,"Initial identical-value movement still starts Touch");
            var advance=StudioFrame.class.getDeclaredMethod("advanceAutomationPass",long.class,long.class);advance.setAccessible(true);
            advance.invoke(f,1190L,System.nanoTime());
            int raw66=66*129+17,raw77=77*129+41;
            f.surfaceInput("ext",ext.name(),bend(0,raw66^0x2000),1080,null);f.syncMidiFeedback();
            f.surfaceInput("ext",ext.name(),note(0,104,0),1090,null);
            check(motorCount(x)==beforeMotor,"Brief touch-up must not send a motor target to Extender");
            // Genuine movement before touch returns is captured.
            f.surfaceInput("ext",ext.name(),bend(0,raw66^0x2000),1091,null);
            f.surfaceInput("ext",ext.name(),bend(0,raw77^0x2000),1120,null);f.syncMidiFeedback();
            check(first.automation(1).get(1080L)==66&&first.automation(1).get(1120L)==77&&f.automationWrites.size()==1,"Sensor dropout cannot swallow continued movement or split Touch stroke");
            f.surfaceInput("ext",ext.name(),note(0,104,127),1125,null);
            f.surfaceInput("ext",ext.name(),bend(0,raw77^0x2000),1130,null);
            f.surfaceInput("ext",ext.name(),note(0,104,0),1140,null);f.syncMidiFeedback();
            check(motorCount(x)==beforeMotor,"Genuine release must not send a motor target to Extender");
            check(f.automationWrites.size()==1,"Touch-up debounce waits briefly");
            advance.invoke(f,1200L,System.nanoTime()+StudioFrame.TOUCH_RELEASE_GRACE+1);
            check(f.automationWrites.isEmpty()&&first.automation(1).get(1140L)==77&&first.automation(1).get(1175L)==93,"Genuine Touch release restores future nodes at captured tick");
            check(motorCount(x)==beforeMotor&&first.level==40,"No release or curve feedback or gain change");
            f.playing=false;f.playhead=1140;f.syncMidiFeedback();
            check(motorCount(x)>beforeMotor&&StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==77*129,"Motor feedback reacquires automation value after stop");
            // Recreate the slow fade with recurring false touch releases.
            // The real hardware pauses input for ~500 ms after a motor
            // command; zero position output throughout the pass is essential.
            f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.WRITE);f.playing=true;
            StudioComposerRegression.invoke(f,"beginAutomationPass");f.syncMidiFeedback();
            long initialMotors=motorCount(x);
            f.midiMonitor.clear();
            f.surfaceInput("ext",ext.name(),note(0,104,127),2100,null);
            for(int i=0;i<112;i++){
                long tick=2100+28L*i;int value=120-i;int physical=(value<<7)+37;
                if(i>0&&i%14==0){
                    f.surfaceInput("ext",ext.name(),note(0,104,0),tick-1,null);
                    check(motorCount(x)==initialMotors,"Extender flickering release is motor-silent");
                }
                if(i>14&&i%14==3)f.surfaceInput("ext",ext.name(),note(0,104,127),tick-1,null);
                f.surfaceInput("ext",ext.name(),bend(0,physical^0x2000),tick,null);
                advance.invoke(f,tick+12,System.nanoTime());f.syncMidiFeedback();
                check(first.automation(1).get(tick)==value,"Every distinct fade sample captured despite sensor dropouts, sample "+i);
                check(motorCount(x)==initialMotors,"No Extender position command at any sample");
            }
            f.surfaceInput("ext",ext.name(),note(0,104,0),5230,null);
            check(motorCount(x)==initialMotors,"Write outputs no motor commands, including final release");
            String trace=f.midiMonitor.faderText();
            check(trace.contains("Touch up: motor silent for write pass")&&trace.contains("no touch")&&trace.contains("UI delay")&&!trace.contains(" OUT "),"Trace separates received time, UI delay and motor-silent releases");
            f.playing=false;f.playhead=5230;StudioComposerRegression.invoke(f,"stopTransport");
            check(motorCount(x)>initialMotors,"Stop re-enables Extender motor feedback");
            // Latch and Write are likewise protected even before any touch.
            for(var writeMode:List.of(StudioAutomationWrite.Mode.LATCH,StudioAutomationWrite.Mode.WRITE)){
                f.automationMode.setSelectedItem(writeMode);f.playing=true;long n=motorCount(x);
                f.syncMidiFeedback();first.automationPoint(1,0,23);f.syncMidiFeedback();
                check(motorCount(x)==n,"No automatic motor reposition in "+writeMode);
                f.playing=false;f.syncMidiFeedback();
            }
            f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.READ);f.playing=true;
            long read=motorCount(x);first.automationPoint(1,0,38);f.syncMidiFeedback();
            check(motorCount(x)>read&&StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==38*129,"Read playback follows automation motor positions");
            f.playing=false;
            // Preserve the working Compact write-release behavior.
            check(f.setSurfaceAutomationLayer("compact",true),"Compact automation independently enabled");
            f.automationMode.setSelectedItem(StudioAutomationWrite.Mode.WRITE);f.playing=true;
            StudioComposerRegression.invoke(f,"beginAutomationPass");f.syncMidiFeedback();
            long compactMotors=motorCount(y),extenderMotors=motorCount(x);
            int compactRaw=58*129+7;
            f.surfaceInput("compact",compact.name(),note(0,104,127),6000,null);
            f.surfaceInput("compact",compact.name(),bend(0,compactRaw^0x2000),6030,null);
            f.surfaceInput("compact",compact.name(),note(0,104,0),6040,null);
            check(motorCount(y)==compactMotors+1&&StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(y,0))==compactRaw,"Compact retains exact release acknowledgement");
            check(motorCount(x)==extenderMotors,"Extender remains motor-silent alongside Compact");
            check(f.midiMonitor.faderText().contains("Release acknowledgement, exact raw"),"Compact acknowledgement still traced");
            f.playing=false;f.playhead=6040;StudioComposerRegression.invoke(f,"stopTransport");
            check(f.setSurfaceAutomationLayer("compact",false),"Return Compact to mixer");
            // Disconnected destinations must not silently toggle the source.
            f.setSurfaceAutomationLayer("ext",false);ports.disconnect("ext");f.midiFeedback.reset(cross.source());
            press(f,"compact",compact.name(),26);
            check(f.automationLayers.isEmpty()&&f.status.getText().contains("not connected"),"Missing destination is a no-op");
        }finally{f.audio.close();}
    }
    static long motorCount(Device d){return d.received.stream().filter(m->m instanceof ShortMessage x&&x.getCommand()==ShortMessage.PITCH_BEND).count();}
    public static void main(String[] args)throws Exception{
        model();SwingUtilities.invokeAndWait(()->{try{crossMapping();ui();hardwareLayer();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: next-bar/marker/beat jog, loop/punch, bank-aware learn and pickup, config backup, 14-bit MIDI automation, project roundtrip, ABC warning, automation layer and write boundaries, overlapping factory-button overrides, per-device layer selection and motor retargeting, cross-surface learn and lamp feedback, motor-silent Extender write passes, Compact release acknowledgement, continuous fades despite intermittent touch, trace and captured timing.");
    }
}

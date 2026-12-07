package com.digero.maestro.noteedit;

import javax.sound.midi.ShortMessage;
import javax.swing.*;
import java.util.*;
import static com.digero.maestro.noteedit.StudioMidiSurfaceRegression.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Target.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Mode.*;

public class StudioSurfaceTransportRegression {
    static void model(){
        var p=new StudioProject();p.meter(7680,3,4);p.meter(12000,5,8);
        var map=p.meterMap();
        check(map.navigate(0,0)==0&&map.navigate(3920,0)==3840&&map.navigate(3840,0)==0,"Current and previous measure");
        check(map.at(12000).index()==4&&map.navigate(12000,0)==10560,"Previous shortened measure");
        check(map.navigate(4000,5)==map.index(6).start()&&map.navigate(map.index(6).start(),-5)==3840,"Count measures across time signatures");
        check(map.navigate(25,-10)==0&&map.navigate(StudioProject.MAX_TICK,10)<=StudioProject.MAX_TICK,"Navigation bounds");
    }
    static void action(StudioFrame f,String id){f.getActionMap().get(id).actionPerformed(new java.awt.event.ActionEvent(f,0,id));}
    static void press(StudioFrame f,String port,String name,int n)throws Exception{
        f.surfaceInput(port,name,note(0,n,127),0,null);f.surfaceInput(port,name,note(0,n,0),0,null);
    }
    static void ui()throws Exception{
        var x=new Device("X-TOUCH EXTENDER");var k=new Device("nanoKONTROL2");
        var ext=new StudioMidiPorts.Port("ext","X-TOUCH EXTENDER",x.info);
        var nano=new StudioMidiPorts.Port("nano","nanoKONTROL2",k.info);
        var ports=new StudioMidiPorts(p->p.id().equals("ext")?x:k);
        var prefs=StudioTestPreferences.fresh();
        var f=new StudioFrame(new StudioOptions(prefs),new StudioAudio(ports));
        try{
            f.project=new StudioProject();f.project.meter(7680,3,4);f.project.meter(12000,5,8);
            var t=f.project.addTrack("Lute",false);t.level=40;
            var c=f.project.addClip(t,"Take",0,3840);c.notes.add(EditableNote.create(60,100,0,0,960));c.notes.add(EditableNote.create(63,37,0,960,1920));
            var other=f.project.addTrack("Harp",false);var d=f.project.addClip(other,"Take 2",0,3840);d.notes.add(EditableNote.create(60,80,1,0,960));
            f.project.masterLevel=50;f.track=t;f.clip=c;
            StudioComposerRegression.invoke(f,"refreshAll");
            int count=f.undo.size();var map=f.project.meterMap();f.playhead=4000;
            String[] ids={"barStart","back5Bars","forward5Bars","back10Bars","forward10Bars"};
            String[] keys={"Ctrl+Home","Ctrl+Left","Ctrl+Right","Ctrl+Shift+Left","Ctrl+Shift+Right"};
            var targets=new StudioMidiLearn.Target[]{BAR_START,BACK_5_BARS,FORWARD_5_BARS,BACK_10_BARS,FORWARD_10_BARS};
            int[] bars={0,-5,5,-10,10};
            for(int i=0;i<ids.length;i++){
                check(ids[i].equals(f.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(StudioOptions.stroke(keys[i]))),"Keyboard binding "+ids[i]);
                check(f.menuBindings.containsValue(ids[i]),"Menu shortcut "+ids[i]);
                f.playhead=map.index(12).start()+11;long expected=map.navigate(f.playhead,bars[i]);action(f,ids[i]);check(f.playhead==expected,"Keyboard navigation "+ids[i]);
                f.midiLearn.bind(binding("nano",note(0,80+i,127),targets[i],0,BUTTON,false));
                f.playhead=map.index(12).start()+11;press(f,"nano",nano.name(),80+i);check(f.playhead==expected,"MIDI navigation + release "+ids[i]);
            }
            check(f.undo.size()==count&&f.playhead>f.project.songEnd(),"Navigation does not edit and can reach empty bars");
            f.recording=true;long at=f.playhead;action(f,"back5Bars");check(f.playhead==at,"No navigation during recording");f.recording=false;
            check(f.menuBindings.keySet().stream().noneMatch(m->m.getText().equals("Test Extender display colors…")),"Obsolete command removed");
            ports.connect(ext,ext,false,e->{});ports.connect(nano,null,false,e->{});
            f.midiProfiles.configure("ext",StudioMidiProfilesRegression.config(StudioMidiProfiles.Type.EXTENDER_MC,1,true));
            f.midiLearn.bind(new StudioMidiLearn.Binding(source("ext",note(0,60,127)),TRACK_REL,1,BUTTON,StudioMidiLearn.Feedback.MC_BUTTON));
            f.midiLearn.bind(binding("nano",note(0,62,127),MASTER_REL,0,BUTTON,false));
            f.midiLearn.bind(binding("nano",cc(0,9,0),MASTER,0,ABSOLUTE,false));
            f.midiLearn.save();check(new StudioMidiLearn(prefs).bindings.values().stream().anyMatch(b->b.target()==TRACK_REL),"New target persists");
            f.syncMidiFeedback();check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==40*129,"Initial motor follows LEVEL");
            press(f,"ext",ext.name(),60);
            check(f.relativeTracks.contains(t.id)&&f.trackFaders.get(t.id).mode.isSelected()&&f.undo.size()==count,"REL switch reflects UI without editing");
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==100*129&&StudioMidiProfilesRegression.lamp(x,60,127),"REL motor and lamp");
            f.surfaceInput("ext",ext.name(),bend(0,(100*129)^8192),0,null);
            check(c.notes.getFirst().velocity()==100,"Motor echo does not edit notes");
            f.surfaceInput("ext",ext.name(),note(0,104,127),0,null);
            press(f,"ext",ext.name(),60);check(f.relativeTracks.contains(t.id),"Cannot switch mode while touched");
            f.surfaceInput("ext",ext.name(),bend(0,(20*129)^8192),0,null);
            check(c.notes.getFirst().velocity()==20&&c.notes.get(1).velocity()==7&&t.level==40,"Track REL writes velocities, not level");
            f.surfaceInput("ext",ext.name(),bend(0,(100*129)^8192),0,null);
            f.surfaceInput("ext",ext.name(),note(0,104,0),0,null);
            check(c.notes.get(1).velocity()==37&&f.undo.size()==count+1,"One gesture without rounding drift");
            check(StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==100*129,"Immediate motor release acknowledgment");
            f.surfaceInput("ext",ext.name(),note(0,104,127),0,null);
            f.surfaceInput("ext",ext.name(),bend(0,(60*129)^8192),0,null);
            f.surfaceInput("ext",ext.name(),note(0,104,0),0,null);
            check(c.notes.getFirst().velocity()==60&&c.notes.get(1).velocity()==22&&d.notes.getFirst().velocity()==80,"Track mode independent");
            // Use the mouse-driven mode toggle too, avoiding simulated lamp echoes.
            f.trackFaders.get(t.id).mode.doClick();
            check(!f.relativeTracks.contains(t.id)&&StudioMidiLearn.raw(StudioMidiProfilesRegression.lastPosition(x,0))==40*129,"Return motor to stored LEVEL");
            f.surfaceInput("nano",nano.name(),cc(0,9,50),0,null);
            press(f,"nano",nano.name(),62);check(f.relativeMaster,"Master REL via MIDI");
            f.surfaceInput("nano",nano.name(),cc(0,9,51),0,null);
            check(d.notes.getFirst().velocity()==80&&f.project.masterLevel==50,"Nonmotor pickup blocks jump");
            f.surfaceInput("nano",nano.name(),cc(0,9,80),0,null);
            f.surfaceInput("nano",nano.name(),cc(0,9,40),0,null);
            check(c.notes.getFirst().velocity()==30&&d.notes.getFirst().velocity()==40&&f.project.masterLevel==50,"Master REL scales all written notes, not mixer gain");
            f.surfaceInput("nano",nano.name(),cc(0,9,0),0,null);
            check(c.notes.stream().allMatch(n->n.velocity()==1)&&d.notes.getFirst().velocity()==1,"REL cannot create silent notes");
            press(f,"nano",nano.name(),62);check(!f.relativeMaster,"Master returns to Level");
            f.surfaceInput("nano",nano.name(),cc(0,9,10),0,null);check(f.project.masterLevel==50,"Pickup returning to Level");
            f.surfaceInput("nano",nano.name(),cc(0,9,50),0,null);f.surfaceInput("nano",nano.name(),cc(0,9,65),0,null);check(f.project.masterLevel==65,"Pickup completes");
        }finally{f.audio.close();}
        var custom=StudioTestPreferences.fresh();custom.put("shortcut.undo","Ctrl+Home");
        var upgraded=new StudioFrame(new StudioOptions(custom));
        try{
            check("undo".equals(upgraded.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(StudioOptions.stroke("Ctrl+Home"))),"Existing custom shortcut preserved on upgrade");
            check(upgraded.options.shortcuts.get("barStart").isEmpty(),"Conflicting new default left unassigned");
        }finally{upgraded.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        model();SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: meter-aware keyboard and surface navigation, legacy shortcut preservation, Level/REL mode switching, touched motor gestures, nonmotor pickup, and writable track/master velocity scaling.");
    }
}

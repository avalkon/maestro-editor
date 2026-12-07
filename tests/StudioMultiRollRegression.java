package com.digero.maestro.noteedit;

import java.awt.event.*;
import java.util.*;
import javax.swing.*;
import static com.digero.maestro.noteedit.StudioNavigationRegression.*;

public class StudioMultiRollRegression {
    static void choose(StudioFrame s,StudioProject.Track t){
        for(int i=0;i<s.controllerTrack.getItemCount();i++)if(s.controllerTrack.getItemAt(i).id().equals(t.id)){s.controllerTrack.setSelectedIndex(i);return;}
        throw new AssertionError("Target missing: "+t.name);
    }
    static void shiftClick(JComponent c,int x,int y){
        c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),InputEvent.SHIFT_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
        c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),InputEvent.SHIFT_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
    }
    static StudioProject.Track find(StudioFrame s,UUID id){return s.project.tracks.stream().filter(t->t.id.equals(id)).findFirst().orElseThrow();}
    static void ui()throws Exception {
        var s=StudioTestPreferences.frame();
        try{
            s.project=new StudioProject();
            var a=s.project.addTrack("Lute",false);var ac=s.project.addClip(a,"Reference",0,7680);
            var b=s.project.addTrack("Harp",false);var bc=s.project.addClip(b,"Harmony",0,3840);
            var c=s.project.addTrack("Flute",false);var cc=s.project.addClip(c,"Counterpoint",240,4800);
            var d=s.project.addTrack("Later",false);s.project.addClip(d,"Later clip",9600,12000);
            var an=EditableNote.create(60,110,s.project.channel(a),480,960);
            var bn=EditableNote.create(60,35,s.project.channel(b),480,960);
            var cn=EditableNote.create(72,75,s.project.channel(c),960,1440);
            ac.notes.add(an);bc.notes.add(bn);cc.notes.add(cn);
            a.automationPoint(11,960,20);b.automationPoint(11,960,80);b.automationPoint(11,1920,110);c.automationPoint(11,960,50);
            var aid=a.id;var bid=b.id;var cid=c.id;
            s.rollBeatWidth=160;invoke(s,"selectFirst");invoke(s,"refreshAll");
            s.setSize(1480,1100);layout(s);layout(s);s.piano.setSize(s.piano.getPreferredSize().width,380);s.piano.topPitch=78;
            s.pianoScroll.getHorizontalScrollBar().setValue(0);s.snap.setSelectedItem(16);
            s.allNotesToggle.doClick();
            check(s.rollPartsButton.isEnabled()&&s.rollNotes().size()==3,"All parts shows overlapping notes only");
            check(s.controllerTracks().equals(List.of(a,b,c)),"Nonoverlapping later track excluded");
            var snapshot=StudioIO.bytes(s.project);
            s.selectedNotes.add(bn.id());s.setRollVisibility(b,StudioRollScope.Visibility.GHOST);
            check(s.rollNotes().size()==2&&s.controllerTracks().equals(List.of(a,c))&&!s.selectedNotes.contains(bn.id()),"Ghost is visible but cannot be selected or controller edited");
            check(s.controllerOverlays().contains(b),"Ghost automation reference remains visible");
            s.setRollVisibility(b,StudioRollScope.Visibility.HIDDEN);
            check(!s.controllerOverlays().contains(b)&&s.rollNotes().size()==2,"Hidden part omitted from both lanes");
            s.setRollVisibility(b,StudioRollScope.Visibility.EDITABLE);
            check(Arrays.equals(snapshot,StudioIO.bytes(s.project)),"View filters never mutate project");
            int x=s.piano.x(600),y=s.piano.py(60)+4;
            click(s.piano,x,y,MouseEvent.BUTTON1);
            check(s.selectedNotes.equals(Set.of(an.id())),"Ordinary overlap click chooses current part");
            shiftClick(s.piano,x,y);
            check(s.selectedNotes.equals(Set.of(bn.id())),"Shift-click cycles to buried track");
            shiftClick(s.piano,x,y);
            check(s.selectedNotes.equals(Set.of(an.id())),"Cycle wraps back to first");
            click(s.piano,s.piano.x(480),s.piano.velocityY(bn.velocity()),MouseEvent.BUTTON1);
            check(s.selectedNotes.equals(Set.of(bn.id())),"Velocity handle hit selects shorter coincident bar");
            check(s.piano.velocityHit(s.piano.x(480),s.piano.velocityY(an.velocity())).note().equals(an),"Longer coincident velocity bar independently selectable");
            invoke(s,"selectCurrentPartNotes");check(s.selectedNotes.equals(Set.of(an.id())),"Current part select excludes other tracks");
            s.lane.setSelectedItem("Expression CC11");choose(s,b);
            check(s.controllerTarget()==b&&s.track==a&&s.clip==ac,"Controller selection preserves arrangement track and clip");
            check(s.controllerOverlays().equals(List.of(a,c)),"Other curves are references");
            var withOverlay=paint(s.piano,0,900,380);
            check(withOverlay.getRGB(s.piano.x(960),s.piano.automationY(80))==StudioFrame.trackColor(b).getRGB(),"Selected automation point rendered in track color");
            int refX=s.piano.x(1200),refY=s.piano.automationY(50);
            int referencePixel=withOverlay.getRGB(refX,refY);
            s.setRollVisibility(c,StudioRollScope.Visibility.HIDDEN);
            var withoutOverlay=paint(s.piano,0,900,380);
            check(referencePixel!=withoutOverlay.getRGB(refX,refY),"Hiding a reference part removes its rendered automation");
            s.setRollVisibility(c,StudioRollScope.Visibility.EDITABLE);
            s.automationCurve.setSelectedItem(StudioAutomation.Curve.LINEAR);
            check(b.curve(11)==StudioAutomation.Curve.LINEAR&&a.curve(11)==StudioAutomation.Curve.STEP,"Interpolation targets chosen track only");
            int newY=s.piano.automationY(63),value=s.piano.automationAt(newY);
            drag(s.piano,s.piano.x(960),s.piano.automationY(80),s.piano.x(1440),newY);
            check(!b.automation(11).containsKey(960L)&&b.automation(11).get(1440L)==value&&a.automation(11).get(960L)==20&&c.automation(11).get(960L)==50,"Horizontal/vertical edit and other curves untouched");
            var before=new TreeMap<>(b.automation(11));
            drag(s.piano,s.piano.x(1440),s.piano.automationY(value),s.piano.x(1920),s.piano.automationY(70));
            check(b.automation(11).equals(before),"Collision cannot overwrite a neighboring point");
            click(s.piano,s.piano.x(1440),s.piano.automationY(value),MouseEvent.BUTTON3);
            check(!b.automation(11).containsKey(1440L)&&b.automation(11).containsKey(1920L),"Right-click delete only target point");
            invoke(s,"undo");b=find(s,bid);a=find(s,aid);c=find(s,cid);
            check(b.automation(11).equals(before)&&s.controllerTarget()==b,"Undo restores deleted point and retargets current live track object");
            s.setRollVisibility(b,StudioRollScope.Visibility.GHOST);
            check(s.controllerTarget()==a&&!s.controllerTracks().contains(b),"Ghosting target safely falls back to current part");
            s.setRollVisibility(b,StudioRollScope.Visibility.EDITABLE);choose(s,b);
            s.lane.setSelectedItem("Pitch bend");int bendY=s.piano.automationY(12345),bend=s.piano.automationAt(bendY);
            click(s.piano,s.piano.x(2400),bendY,MouseEvent.BUTTON1);
            check(b.automation(StudioAutomation.BEND).get(2400L)==bend&&bend>127&&a.automation(StudioAutomation.BEND).isEmpty(),"Full pitch bend lane range for other track");
            s.lane.setSelectedItem("Velocity");s.selectedNotes.clear();s.selectedNotes.addAll(Set.of(an.id(),bn.id(),cn.id()));
            invoke(s,"copyNotes");s.playhead=2400;invoke(s,"pasteNotesAcrossTracks");
            check(a.clips.size()==1&&b.clips.size()==1&&c.clips.size()==1&&a.notes().size()==2&&b.notes().size()==2&&c.notes().size()==2,"Paste reuses existing covering clips");
            invoke(s,"undo");a=find(s,aid);b=find(s,bid);c=find(s,cid);
            s.playhead=8400;invoke(s,"pasteNotesAcrossTracks");
            check(a.notes().size()==2&&b.notes().size()==2&&c.notes().size()==2,"Multi-track paste keeps source tracks and creates covering clips");
            check(a.notes().getLast().start()==8400&&b.notes().getLast().start()==8400&&c.notes().getLast().start()==8880,"Multi-track paste preserves relative timing");
            check(b.notes().getLast().velocity()==35&&b.notes().getLast().channel()==s.project.channel(b),"Velocity/channel preserved on destination");
            invoke(s,"undo");a=find(s,aid);b=find(s,bid);c=find(s,cid);
            check(a.notes().size()==1&&b.notes().size()==1&&c.notes().size()==1,"Paste undone as one operation");
            s.allNotesToggle.doClick();
            check(!s.controllerTrack.isEnabled()&&s.controllerTarget()==a&&s.rollNotes().size()==1,"Current part scope restored");
        }finally{s.audio.close();}
    }
    static void shortcutPreference(){
        var prefs=StudioTestPreferences.fresh();prefs.put("shortcut.selectNote","Shift+Click");
        var s=new StudioFrame(new StudioOptions(prefs));
        try{check(s.chords.get("selectNote").equals(StudioShortcut.parse("Shift+Click"))&&!s.chords.containsKey("cycleNote"),"New default cannot shadow existing customized gesture");}finally{s.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        SwingUtilities.invokeAndWait(()->{try{ui();shortcutPreference();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: multi-track roll visibility and ghost protection, independent controller target and overlay, point drag/collision/delete/undo, pitch bend, overlapping note cycle, velocity hit, routed multi-track paste and shortcut migration.");
    }
}

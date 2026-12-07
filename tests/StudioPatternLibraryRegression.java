package com.digero.maestro.noteedit;

import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import static com.digero.maestro.noteedit.StudioNavigationRegression.*;

public class StudioPatternLibraryRegression {
    static void library()throws Exception{
        Path dir=Files.createTempDirectory("composer-phrase-library");
        try{
            var p=StudioProject.blank();var c=p.tracks.getFirst().clips.getFirst();
            var a=EditableNote.create(60,70,0,240,480);var b=EditableNote.create(64,90,0,720,1200);c.notes.addAll(List.of(a,b));
            var phrase=StudioPhrase.capture("Harp arpeggio",c);var selected=StudioPhrase.captureSelection("Selected melody",List.of(a,b));
            check(selected.length()==960&&selected.notes().getFirst().start()==0&&selected.notes().getLast().start()==480,"Selection capture trims leading/trailing silence");
            var lib=new StudioPhraseLibrary(dir);var before=StudioIO.bytes(p);
            var entry=lib.add(p,phrase);var duplicate=lib.add(p,phrase);check(!entry.file().equals(duplicate.file()),"Duplicate names have independent files");
            var reopened=new StudioPhraseLibrary(dir);check(reopened.scan().entries().size()==2,"Personal library reloads across projects");
            var renamed=reopened.rename(p,entry,"Harp rising arpeggio");check(renamed.file().equals(entry.file())&&renamed.phrase().notes().equals(phrase.notes()),"Rename preserves identity/notes");
            check(StudioPhraseLibrary.matches(renamed.phrase(),"HARP rising")&&!StudioPhraseLibrary.matches(phrase,"rising"),"Search all words, case insensitive");
            Files.writeString(dir.resolve("bad.mphrase"),"broken");
            var scan=reopened.scan();check(scan.entries().size()==2&&scan.warnings().size()==1&&Files.exists(dir.resolve("bad.mphrase")),"Malformed entry reported, valid entries retained");
            check(Arrays.equals(before,StudioIO.bytes(p)),"Personal library never modifies source song");
            var other=StudioProject.blank();var inserted=renamed.phrase().insert(other,other.tracks.getFirst(),1920);
            check(inserted.notes.getFirst().start()==2160&&inserted.notes.getFirst().velocity()==70&&!inserted.notes.getFirst().id().equals(a.id()),"Cross-project phrase preserves relative notes with fresh IDs");
            reopened.remove(renamed);check(reopened.scan().entries().size()==1&&Files.exists(duplicate.file()),"Remove deletes only exact selected entry");
            var portable=dir.resolve("portable.mphrase");StudioIO.savePhrase(p,selected,portable);check(StudioIO.openPhrase(portable).equals(selected),"Legacy portable phrase format unchanged");
            p.phrases.add(selected);check(StudioIO.decode(StudioIO.bytes(p)).phrases.equals(List.of(selected)),"Project phrase roundtrip unchanged");
        }finally{try(var walk=Files.walk(dir)){for(var file:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(file);}}
    }
    static void progressions()throws Exception{
        var p=StudioProject.blank();var t=p.tracks.getFirst();p.meter(3840,3,4);p.meter(6720,5,8);
        int[] deg=StudioProgressions.degrees("1, 5 – 6 4");check(Arrays.equals(deg,new int[]{1,5,6,4}),"Custom degree parsing");
        try{StudioProgressions.degrees("1 8");throw new AssertionError("Invalid degree accepted");}catch(IllegalArgumentException expected){}
        check(Arrays.equals(StudioProgressions.intervals(StudioProgressions.Scale.MAJOR,2,false),new int[]{0,3,7}),"Major ii chord");
        check(Arrays.equals(StudioProgressions.intervals(StudioProgressions.Scale.MINOR,5,true),new int[]{0,3,7,10}),"Natural minor v7 chord");
        var result=StudioProgressions.build(p,t,0,54,StudioProgressions.Scale.MAJOR,deg,false,true,StudioPatterns.Pattern.BLOCK,1,0,80);
        check(result.start()==0&&result.phrase().notes().size()==12&&result.phrase().length()==11520,"Progression follows 4/4, 3/4, 5/8 and 5/8");
        check(result.phrase().notes().get(3).start()==3840&&result.phrase().notes().get(6).start()==6720&&result.phrase().notes().get(9).start()==9120,"Each chord starts at real bar boundary");
        for(int i=0;i<deg.length;i++){
            var chord=result.phrase().notes().subList(i*3,i*3+3);int root=StudioProgressions.Scale.MAJOR.intervals[deg[i]-1];
            var expected=new HashSet<Integer>();for(int n:StudioProgressions.intervals(StudioProgressions.Scale.MAJOR,deg[i],false))expected.add((root+n)%12);
            var actual=new HashSet<Integer>();for(var n:chord){actual.add(n.pitch()%12);check(StudioIO.playable(t,n.pitch()),"Every generated pitch playable");}
            check(actual.equals(expected),"Inversions retain chord quality");
        }
        var arp=StudioProgressions.build(p,t,0,54,StudioProgressions.Scale.MINOR,new int[]{1,4},true,false,StudioPatterns.Pattern.UP_DOWN,2,1,90);
        check(arp.start()==1920&&arp.phrase().notes().size()==12,"Arpeggiated seventh progression starts at next half-bar");
        var notes=arp.phrase().notes();for(int i=1;i<notes.size();i++)check(notes.get(i-1).end()==notes.get(i).start(),"Contiguous arp subdivisions");
        var newClip=result.phrase().insert(p,t,result.start());check(newClip.notes.size()==12,"Progression inserted as phrase");p.validate();
        try{StudioProgressions.build(p,t,0,54,StudioProgressions.Scale.MAJOR,deg,false,true,StudioPatterns.Pattern.BLOCK,1,StudioProject.MAX_TICK,80);throw new AssertionError("Timeline overflow accepted");}catch(IllegalArgumentException expected){}
    }
    static EditableNote byId(StudioProject.Clip c,UUID id){return c.notes.stream().filter(n->n.id().equals(id)).findFirst().orElseThrow();}
    static void transformations(){
        var p=StudioProject.blank();var a=p.tracks.getFirst();var ac=a.clips.getFirst();ac.notes.clear();
        var b=p.addTrack("Harmony",false);var bc=p.addClip(b,"Chords",0,3840);
        var a1=EditableNote.create(60,60,0,240,360);var a2=EditableNote.create(64,80,0,240,360);var a3=EditableNote.create(67,90,0,480,600);
        var b1=EditableNote.create(55,55,1,240,360);var b2=EditableNote.create(57,65,1,960,1080);
        ac.notes.addAll(List.of(a1,a2,a3));bc.notes.addAll(List.of(b1,b2));var groups=new LinkedHashMap<StudioProject.Clip,StudioProject.Track>();groups.put(ac,a);groups.put(bc,b);
        var selected=Set.of(a1.id(),a2.id(),a3.id(),b1.id(),b2.id());
        StudioTransforms.humanize(groups,selected,100,10,986);
        var first=byId(ac,a1.id());check(first.start()==byId(ac,a2.id()).start()&&first.start()==byId(bc,b1.id()).start(),"One offset for same attack across tracks");
        check(first.end()-first.start()==120&&byId(ac,a2.id()).velocity()-first.velocity()==20,"Duration and relative accents maintained");
        check(first.start()<byId(ac,a3.id()).start(),"Adjacent attack order preserved");
        // Restore exact originals for separate deterministic operations.
        ac.notes.clear();bc.notes.clear();ac.notes.addAll(List.of(a1,a2,a3));bc.notes.addAll(List.of(b1,b2));
        StudioTransforms.humanize(groups,Set.of(a1.id(),b1.id()),100,10,47);
        check(byId(ac,a1.id()).start()==240&&byId(bc,b1.id()).start()==240&&byId(ac,a2.id()).equals(a2),"Unselected chord tone pins timing on affected tracks");
        ac.notes.clear();bc.notes.clear();ac.notes.addAll(List.of(a1,a2,a3));bc.notes.addAll(List.of(b1,b2));
        StudioTransforms.ramp(groups,selected,30,110,false);
        check(byId(ac,a1.id()).velocity()==30&&byId(ac,a2.id()).velocity()==30&&byId(bc,b2.id()).velocity()==110&&byId(ac,a3.id()).velocity()==57,"Absolute ramp uses actual attack time");
        StudioTransforms.ramp(groups,Set.of(a1.id()),200,50,true);check(byId(ac,a1.id()).velocity()==60&&byId(ac,a2.id()).velocity()==30,"Relative single-attack ramp preserves unselected note");
        StudioTransforms.gate(groups,Set.of(a1.id()),50);check(byId(ac,a1.id()).end()-byId(ac,a1.id()).start()==60&&byId(ac,a2.id()).end()==360,"Gate changes only target duration");
        ac.notes.clear();bc.notes.clear();ac.notes.addAll(List.of(a1,a2,a3));bc.notes.addAll(List.of(b1,b2));
        int count=StudioTransforms.swing(groups,selected,new StudioSnapGrid(p,16),75);
        check(count==3&&byId(ac,a1.id()).start()==360&&byId(ac,a2.id()).start()==360&&byId(bc,b1.id()).start()==360&&byId(ac,a3.id()).start()==480,"75% swing shifts chord offbeats, downbeats stay");
        check(StudioTransforms.swing(groups,selected,new StudioSnapGrid(p,16),75)==0,"Already swung positions do not accumulate");
        p.validate();
    }
    static void ui()throws Exception{
        var prefs=StudioTestPreferences.fresh();var s=new StudioFrame(new StudioOptions(prefs));
        try{
            check(!s.automationToggle.isSelected()&&!s.automationTools.isVisible()&&s.displayLaneMode()==0,"Novice default hides automation controls");
            check(s.lotro.getParent()==s.automationToggle.getParent()&&s.lotro.getParent().getComponentZOrder(s.lotro)<s.automationToggle.getParent().getComponentZOrder(s.automationToggle),"Automation button after instrument selectors");
            s.automationToggle.doClick();check(s.automationTools.isVisible()&&s.options.automationControls,"Automation controls expand");
            s.lane.setSelectedItem("Modulation CC1");s.automationMode.setSelectedItem(StudioAutomationWrite.Mode.TOUCH);
            s.automationLayers.add("example");s.syncMidiFeedback();int lane=s.laneMode;var bytes=StudioIO.bytes(s.project);int undos=s.undo.size();
            s.automationToggle.doClick();check(!s.automationTools.isVisible()&&s.displayLaneMode()==0&&s.laneMode==lane&&s.automationWriteMode==StudioAutomationWrite.Mode.TOUCH&&s.automationLayers.contains("example"),"Collapse view without changing automation target, mode or layers");
            check(s.automationToggle.getForeground().equals(StudioFrame.GOLD)&&s.automationToggle.getToolTipText().contains("Modulation CC1"),"Hidden active automation visibly flagged");
            check(Arrays.equals(bytes,StudioIO.bytes(s.project))&&s.undo.size()==undos,"Toggle is view-only");
            s.automationToggle.doClick();check(s.displayLaneMode()==lane&&s.lane.getSelectedItem().equals("Modulation CC1"),"Reopen restores controller view");
            s.options.save();check(new StudioOptions(prefs).automationControls,"Visibility persisted");
            var phrase=new StudioPhrase("Project drum rhythm",480,List.of(new StudioPhrase.Note(60,90,0,240)));
            var personal=new StudioPhrase("Personal rising arpeggio",960,List.of(new StudioPhrase.Note(64,90,0,240)));
            var browser=new StudioPhraseBrowser(List.of(phrase),List.of(new StudioPhraseLibrary.Entry(Path.of("demo.mphrase"),personal)),"");
            check(browser.model.size()==2,"Both scopes shown");browser.search.setText("rising");check(browser.model.size()==1&&browser.selected().phrase().equals(personal)&&browser.preview.phrase.equals(personal),"Search updates preview");
            browser.scope.setSelectedIndex(1);check(browser.model.isEmpty()&&browser.preview.phrase==null,"Project scope excludes personal entry");
        }finally{s.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        library();progressions();transformations();SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: optional automation controls retain MIDI routing, personal/project phrase browser and portable persistence, meter-aware chord progressions, chord-preserving humanize, velocity ramps, gates and swing.");
    }
}

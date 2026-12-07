package com.digero.maestro.noteedit;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import javax.swing.*;

public class StudioWorkspaceRegression {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void invoke(StudioFrame s,String name)throws Exception{
        var method=StudioFrame.class.getDeclaredMethod(name);method.setAccessible(true);method.invoke(s);
    }
    static void layout(Container c){c.doLayout();for(Component child:c.getComponents())if(child instanceof Container a)layout(a);}
    static JLabel findLabel(Container root,String text){
        for(Component c:root.getComponents()){
            if(c instanceof JLabel l&&text.equals(l.getText()))return l;
            if(c instanceof Container child){JLabel result=findLabel(child,text);if(result!=null)return result;}
        }
        return null;
    }
    static JMenuItem findMenu(Container root,String name){
        for(Component c:root.getComponents()){
            if(c instanceof JMenu j){for(Component item:j.getMenuComponents())if(item instanceof JMenuItem m&&name.equals(m.getText()))return m;}
            if(c instanceof Container child){var found=findMenu(child,name);if(found!=null)return found;}
        }
        return null;
    }
    static boolean hasFill(JToggleButton b,Color color){
        b.setSize(40,25);var image=new BufferedImage(40,25,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();b.print(g);g.dispose();
        int matching=0;for(int x=3;x<37;x++)for(int y=3;y<22;y++)if(image.getRGB(x,y)==color.getRGB())matching++;
        return matching>=100;
    }
    static void metadataAndTiming()throws Exception{
        Path path=Files.createTempFile("studio-exact-minimum-",".abc");
        String source="""
            %abc-2.1
            %%song-title Threshold test
            %%song-composer Example composer
            %%song-transcriber Example transcriber
            X: 1
            T: Threshold test - Flute
            %%part-name Flute
            %%made-for Basic Flute
            C: Example composer
            Z: Example transcriber
            M: 4/4
            Q: 137
            L: 1/1751825
            K: C
            C60000 D60000 E60000 F60000 z60000 G60000 z60000 |]
            """;
        try{
            Files.writeString(path,source);
            var p=StudioIO.importFile(path).project();var t=p.tracks.getFirst();var c=t.clips.getFirst();
            check(p.title.equals("Threshold test")&&p.composer.equals("Example composer")&&p.transcriber.equals("Example transcriber"),"ABC song metadata import");
            check(t.notes().stream().anyMatch(n->(p.secondsAt(n.end())-p.secondsAt(n.start()))*1e6<60_000),"Fixture demonstrates prior false-positive");
            check(StudioDiagnostics.scan(p).stream().noneMatch(i->i.kind()==StudioDiagnostics.Kind.SHORT_NOTE||i.kind()==StudioDiagnostics.Kind.RAPID_ATTACK),"Exact 60000 duration must not be flagged due to rounding");
            t.customColor=0x5237ae;byte[] before=StudioIO.bytes(p);
            var out=StudioIO.prepareAbc(p);
            check(out.warnings().stream().noneMatch(w->w.contains("ms note")||w.contains("ms between")),"No false minimum warnings on unchanged ABC");
            check(out.text().contains("C: Example composer")&&out.text().contains("Z: Example transcriber")&&out.text().contains("T: Threshold test"),"ABC metadata export");
            var lengths=java.util.regex.Pattern.compile("[A-Ga-gz](\\d+)").matcher(out.text());int count=0;
            while(lengths.find()){check(Long.parseLong(lengths.group(1))>=60_000,"Emitted ABC duration below 60 ms");count++;}
            check(count>=5,"Checked exported events");
            check(Arrays.equals(before,StudioIO.bytes(p))&&Files.readString(path).equals(source),"Export must not change project or source ABC");
            var decoded=StudioIO.decode(before);
            check(decoded.tracks.getFirst().customColor==t.customColor&&decoded.composer.equals(p.composer)&&decoded.transcriber.equals(p.transcriber),"V3 round trip");
            c.notes.add(EditableNote.create(72,80,0,1000,1010));c.notes.add(EditableNote.create(74,80,0,1020,1120));
            check(StudioDiagnostics.scan(p).stream().anyMatch(i->i.kind()==StudioDiagnostics.Kind.SHORT_NOTE),"Genuine short note still flagged");
            check(StudioDiagnostics.scan(p).stream().anyMatch(i->i.kind()==StudioDiagnostics.Kind.RAPID_ATTACK),"Genuine rapid attacks still flagged");
            check(StudioIO.prepareAbc(p).warnings().stream().anyMatch(w->w.contains("ms note")),"Genuine short note still reported at export");
        }finally{Files.deleteIfExists(path);}
        // Minimal v2 binary (no color override/song info fields) remains readable.
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try(DataOutputStream o=new DataOutputStream(buffer)){
            o.writeUTF("MAESTRO-STUDIO/2");o.writeUTF("Old composition");o.writeInt(4);o.writeInt(4);o.writeInt(100);
            o.writeInt(1);o.writeLong(0);o.writeInt(500000);
            o.writeInt(0);o.writeInt(0);o.writeInt(1);
            o.writeLong(0);o.writeLong(1);o.writeUTF("Lute");o.writeInt(24);o.writeInt(100);o.writeInt(64);o.writeInt(2);
            for(int i=0;i<4;i++)o.writeBoolean(false);o.writeUTF("LUTE_OF_AGES");
            o.writeInt(0);o.writeInt(0);o.writeInt(0);o.writeInt(0);
        }
        var old=StudioIO.decode(buffer.toByteArray());
        check(old.title.equals("Old composition")&&old.composer.isEmpty()&&old.tracks.getFirst().customColor==-1&&old.tracks.getFirst().color==2,"V2 backward compatibility");
    }
    static void names(){
        StudioProject p=new StudioProject();
        var a=p.addTrack("Lute",false);var b=p.addTrack("Lute",false);var c=p.addTrack("Lute",false);
        check(a.name.equals("Lute 1")&&b.name.equals("Lute 2")&&c.name.equals("Lute 3"),"Duplicate track numbering");
        var d=p.addTrack("Harp",false);p.renameTrack(d,"Lute");
        check(d.name.equals("Lute 4"),"Rename duplicate group");
        var duplicate=p.duplicateTrack(b);check(duplicate.name.equals("Lute 5"),"Track duplication uses the group number");
        var e=p.addTrack("Lute 2",false);check(e.name.equals("Lute 6"),"Duplicate numbered name not nested");
        a.customColor=0x112233;var copy=p.duplicateTrack(a);check(copy.customColor==a.customColor,"Duplicate retains the assigned color");
    }
    static void preferencesIsolation(){
        // A normal configured profile must still restore its settings, while
        // a new test fixture always starts with default settings.
        var saved=StudioTestPreferences.fresh();
        saved.putBoolean("multi",true);
        saved.putBoolean("mutedGhosts",false);
        saved.putBoolean("trackVel",true);
        saved.put("shortcut.save","Ctrl+F9");
        var layout=saved.node("layout");layout.putInt("snap",12);layout.putDouble("trackZoom",480);
        layout.put("order","mixer,tracks,roll");layout.putBoolean("right",true);
        var configured=new StudioFrame(new StudioOptions(saved));
        var clean=StudioTestPreferences.frame();
        try{
            check(configured.multiTrackRoll&&configured.allNotesToggle.isSelected()&&!configured.ghostMutedTracks&&configured.showTrackVelocities,"Configured piano-roll and view preferences restored");
            check(configured.snapDiv==12&&configured.timelineBarWidth==480&&configured.layoutState.right&&configured.layoutState.order.getFirst().equals("mixer"),"Configured workspace preferences restored");
            check(configured.chords.get("save").equals(StudioShortcut.parse("Ctrl+F9")),"Configured shortcut restored");
            check(!clean.multiTrackRoll&&!clean.allNotesToggle.isSelected()&&clean.ghostMutedTracks&&!clean.showTrackVelocities,"Clean test scope independent of saved preferences");
            check(clean.snapDiv==16&&clean.timelineBarWidth==110&&!clean.layoutState.right&&clean.layoutState.order.getFirst().equals("tracks"),"Clean test workspace independent of saved preferences");
            clean.options.multi=true;clean.options.shortcuts.put("save","Ctrl+F8");clean.options.save();
            check(saved.getBoolean("multi",false)&&saved.get("shortcut.save","").equals("Ctrl+F9"),"Test writes do not alter another profile");
            var next=StudioTestPreferences.frame();
            try{check(!next.multiTrackRoll&&next.chords.get("save").equals(StudioShortcut.parse("Ctrl+S")),"New fixture independent of prior test writes");}
            finally{next.audio.close();}
        }finally{configured.audio.close();clean.audio.close();}
    }
    static void ui()throws Exception{
        var s=StudioTestPreferences.frame();
        try{
            s.project=new StudioProject();
            var a=s.project.addTrack("Lute",false);var ac=s.project.addClip(a,"Current",0,s.project.bar()*32);
            var an=EditableNote.create(60,60,0,0,960);ac.notes.add(an);
            var b=s.project.addTrack("Harp",false);var bc=s.project.addClip(b,"Other",0,ac.end);
            var bn=EditableNote.create(64,85,1,960,1920);bc.notes.add(bn);bc.notes.add(EditableNote.create(67,99,1,960,1920));
            for(int i=2;i<10;i++)s.project.addTrack("Part "+i,false);
            var tenth=s.project.tracks.get(9);check(s.project.channel(tenth)==10,"MIDI channel 10 is reserved");
            invoke(s,"selectFirst");invoke(s,"refreshAll");
            s.setSize(1480,1100);layout(s);layout(s);
            check(findLabel(s.mixer,"TRACK 10").getToolTipText().equals("MIDI channel 11"),"Mixer ordinal consistent with track header");
            check(s.rollNotes().size()==1,"Current part scope");
            s.allNotesToggle.doClick();check(s.multiTrackRoll&&s.multiRollMenu.isSelected()&&s.rollNotes().size()==3,"Toolbar multi scope");
            s.selectedNotes.add(bn.id());s.mixButtons.get(b.id)[0].doClick();
            check(b.mute&&s.rollNotes().size()==1&&!s.selectedNotes.contains(bn.id()),"Mute creates noneditable ghost and clears selection");
            var ghostMenu=findMenu(s,"Ghost muted / solo-excluded tracks in multi-view");
            ghostMenu.doClick();check(s.rollNotes().size()==3,"Disable ghosting to edit muted notes");
            ghostMenu.doClick();check(s.rollNotes().size()==1,"Re-enable muted ghosts");
            check(hasFill(s.mixButtons.get(b.id)[0],StudioFrame.ACTIVE_RED),"Rendered red mute");
            s.mixButtons.get(a.id)[1].doClick();check(hasFill(s.mixButtons.get(a.id)[1],StudioFrame.ACTIVE_BLUE),"Rendered blue solo");
            s.mixButtons.get(a.id)[2].doClick();check(hasFill(s.mixButtons.get(a.id)[2],StudioFrame.ACTIVE_RED),"Rendered red arm");
            s.mixButtons.get(a.id)[1].doClick();s.mixButtons.get(b.id)[0].doClick();
            check(s.rollNotes().size()==3,"Unmute restores overlapping notes");
            s.draw=false;s.allNotesToggle.doClick();check(!s.multiTrackRoll&&s.rollNotes().size()==1,"Toggle returns to current clip");
            s.songTitle.setText("New song");s.songComposer.setText("Composer");s.songTranscriber.setText("Transcriber");invoke(s,"applySongInfo");
            check(s.project.title.equals("New song")&&s.project.composer.equals("Composer")&&s.project.transcriber.equals("Transcriber"),"Song info UI applies");
            var velocityMenu=findMenu(s,"Show velocities in arrangement clips");velocityMenu.doClick();check(s.showTrackVelocities,"All clip velocity preview toggle");
            findMenu(s,"Show polyphony meters in track list").doClick();
            check(s.showTrackPolyphony&&s.polyphony.get(b.id).at(960)==2&&s.polyphony.get(b.id).at(1920)==0,"Track polyphony counts current distinct pitches, note-off boundaries");
            check(s.statsText.getText().contains("32 bars")&&s.statsText.getText().contains("Peak polyphony: 1"),"Stats sidebar");
            check(s.position.getText().contains("32 bars")&&s.time.getText().contains("/"),"Transport totals");
            s.snap.setSelectedItem(4);
            StudioNavigationRegression.drag(s.timeline,s.timeline.x(0),30,s.timeline.x(1920),30);
            check(s.playhead==1920&&!s.rulerDragging,"Arrangement ruler scrubbing");
            StudioNavigationRegression.drag(s.piano,s.piano.x(0)+1,12,s.piano.x(2880)+1,12);
            check(s.playhead==2880&&!s.rulerDragging,"Piano ruler scrubbing");
            s.playhead=s.project.bar()*20;s.followToggle.setSelected(true);invoke(s,"followPlayhead");
            check(s.timelineScroll.getHorizontalScrollBar().getValue()>0&&s.pianoScroll.getHorizontalScrollBar().getValue()>0,"Follow both views inside active clip");
            StudioNavigationRegression.drag(s.headers,16,StudioFrame.RULER+12,16,StudioFrame.RULER+StudioFrame.ROW*2+12);
            check(s.project.tracks.get(2)==a&&findLabel(s.mixer,"TRACK 03")!=null,"Track drag order and mixer relabel");
            invoke(s,"undo");check(s.project.tracks.getFirst().id.equals(a.id),"Undo track reorder");
        }finally{s.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        metadataAndTiming();names();
        SwingUtilities.invokeAndWait(()->{try{com.formdev.flatlaf.FlatDarkLaf.setup();preferencesIsolation();ui();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: exact 60 ms ABC round-trip, real short-note diagnostics, song metadata, V2/V3 compatibility, preference isolation, track colors and numbering, rendered mixer states, muted ghosts, song stats, ruler scrubbing, follow and track drag/undo.");
    }
}

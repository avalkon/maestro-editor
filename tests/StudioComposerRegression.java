package com.digero.maestro.noteedit;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import javax.sound.midi.*;
import javax.swing.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

public class StudioComposerRegression {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void invoke(StudioFrame f,String name)throws Exception{var m=StudioFrame.class.getDeclaredMethod(name);m.setAccessible(true);m.invoke(f);}
    static void layout(Container c){c.doLayout();for(Component child:c.getComponents())if(child instanceof Container a)layout(a);}
    static void mouse(JComponent c,int type,int x,int y,int button,int modifiers){
        c.dispatchEvent(new MouseEvent(c,type,System.currentTimeMillis(),modifiers,x,y,type==MouseEvent.MOUSE_DRAGGED?0:1,false,button));
    }
    static void press(JComponent c,int x,int y){mouse(c,MouseEvent.MOUSE_PRESSED,x,y,MouseEvent.BUTTON1,InputEvent.BUTTON1_DOWN_MASK);}
    static void drag(JComponent c,int x,int y){mouse(c,MouseEvent.MOUSE_DRAGGED,x,y,MouseEvent.NOBUTTON,InputEvent.BUTTON1_DOWN_MASK);}
    static void release(JComponent c,int x,int y){mouse(c,MouseEvent.MOUSE_RELEASED,x,y,MouseEvent.BUTTON1,0);}
    static List<Integer> pitches(StudioProject.Track t){return t.notes().stream().map(EditableNote::pitch).sorted().toList();}
    static List<Integer> velocities(StudioProject.Track t){return t.notes().stream().map(EditableNote::velocity).toList();}
    static void model()throws Exception{
        var p=new StudioProject();var a=p.addTrack("Lute",false);var b=p.addTrack("Harp",false);
        var ac=p.addClip(a,"Part",0,p.bar());var bc=p.addClip(b,"Other",0,p.bar());
        ac.notes.add(EditableNote.create(60,40,0,0,960));ac.notes.add(EditableNote.create(64,80,0,0,480));
        bc.notes.add(EditableNote.create(60,100,1,240,720));
        var total=StudioStats.total(List.of(StudioStats.polyphony(a),StudioStats.polyphony(b)));
        check(total.peak()==3&&total.at(240)==3&&total.at(480)==2&&total.at(960)==0,"Total polyphony counts same pitch on other instruments and off-before-on");
        var gesture=new StudioVelocity(List.of(a));gesture.apply(54);gesture.apply(73);
        check(velocities(a).equals(List.of(37,73))&&velocities(b).equals(List.of(100)),"Relative scaling from original baseline");
        gesture.apply(80);check(velocities(a).equals(List.of(40,80)),"Reversible within gesture");
        var act=new StudioVelocityActivity();act.on(0,60,99);act.on(0,61,42);
        check(act.held(0)==42,"Latest attack supersedes hold");act.off(0,61);check(act.held(0)==42,"Hold latest during earlier sustain");
        act.off(0,60);check(act.held(0)==0,"Last note-off clears hold");
        act.on(0,60,80);act.on(0,60,90);act.off(0,60);check(act.held(0)==90,"Repeated pitch holds until all note-offs");act.clear(0);check(act.held(0)==0,"Explicit mute/stop clears activity");
        var prefs=Preferences.userRoot().node("composer-test-"+UUID.randomUUID());
        try{var o=new StudioOptions(prefs);o.peakMillis=2500;o.holdSustain=false;o.edgeScroll=false;o.placementKey=KeyEvent.VK_F7;o.timing=StudioOrganic.Mode.MULTI2;o.shortcuts.put("save","control F9");o.save();
            var r=new StudioOptions(prefs);check(r.peakMillis==2500&&!r.holdSustain&&!r.edgeScroll&&r.placementKey==KeyEvent.VK_F7&&r.timing==StudioOrganic.Mode.MULTI2&&r.shortcut("save","control S").equals("control F9"),"Persisted options");
            StudioOptions.validate(Map.of("save","control F7"),KeyEvent.VK_F7);
            try{StudioOptions.validate(Map.of("save","F7"),KeyEvent.VK_F7);throw new AssertionError("Placement shortcut conflict accepted");}catch(IllegalArgumentException expected){}
            try{StudioOptions.validate(Map.of("save","control S","stop","ctrl S"),KeyEvent.VK_F7);throw new AssertionError("Duplicate shortcut accepted");}catch(IllegalArgumentException expected){}
        }finally{prefs.removeNode();}
    }
    static void phaseFiveModel()throws Exception{
        var complex=StudioShortcut.parse("t+d+2+m+ctrl+alt+click");
        check(complex.keys().size()==6&&complex.trigger().equals(StudioShortcut.CLICK),"Arbitrary key+mouse chord");
        check(complex.equals(StudioShortcut.parse(complex.text()))&&complex.equals(StudioShortcut.parse("alt+ctrl+m+2+d+t+Click")),"Canonical chord roundtrip/order independence");
        check(StudioShortcut.parse("Ctrl+Click").matches(Set.of(),InputEvent.CTRL_DOWN_MASK,StudioShortcut.CLICK),"Modifier-only mouse chord");
        check(!StudioShortcut.parse("Ctrl+Click").matches(Set.of(KeyEvent.VK_H),InputEvent.CTRL_DOWN_MASK,StudioShortcut.CLICK),"Exact held-key match");
        var p=new StudioProject();var a=p.addTrack("Lute",false);a.lotro="LUTE_OF_AGES";var c=p.addClip(a,"Roll",0,p.bar()*2);
        for(int i=0;i<70;i++)c.notes.add(EditableNote.create(60,90,0,10L*i,10L*i+1));
        var voices=StudioStats.audible(p);
        check(voices.peak()==70&&voices.peakTick()==690&&StudioStats.polyphony(a).peak()==1,"Sample ring-out includes repeated attacks without changing chord polyphony");
        check(StudioDiagnostics.scan(p).stream().anyMatch(i->i.kind()==StudioDiagnostics.Kind.TOTAL_POLYPHONY&&i.description().contains("70")),"Over-64 diagnostic");
        a.mute=true;check(StudioStats.audible(p).peak()==0,"Mute excludes sample tails");a.mute=false;
        p.masterLevel=0;check(StudioStats.audible(p).peak()==0,"Zero-level notes excluded");p.masterLevel=100;
        var flute=p.addTrack("Flute",false);flute.lotro="BASIC_FLUTE";var f=p.addClip(flute,"Sustain",0,p.bar());f.notes.add(EditableNote.create(60,90,1,0,960));flute.solo=true;
        check(StudioStats.audible(p).at(960)==1&&StudioStats.audible(p).at(1400)==0,"Sustained release cap and solo");
        p.tempo(960,60);check(StudioStats.tickAtSeconds(p,.7)==1152,"Microsecond release tail crosses tempo change correctly");
        var drum=p.addTrack("Drums",true);var beat=p.addClip(drum,"Beat",0,p.bar());var original=EditableNote.create(40,90,9,0,240);beat.notes.add(original);
        int dest=java.util.stream.IntStream.rangeClosed(36,72).filter(n->StudioIO.playable(drum,n)&&n!=40).findFirst().orElseThrow();
        StudioFrame.remapPercussion(drum,Map.of(40,dest));check(beat.notes.getFirst().id().equals(original.id())&&beat.notes.getFirst().pitch()==dest&&beat.notes.getFirst().velocity()==90,"Drum remap preserves note identity and timing");
        Path folder=Files.createTempDirectory("composer-extension");try{
            Path newFile=folder.resolve("test.cmpsr"),legacy=folder.resolve("test.mstudio");
            StudioIO.save(p,newFile);StudioIO.save(p,legacy);
            check(Arrays.equals(StudioIO.bytes(StudioIO.open(newFile)),StudioIO.bytes(StudioIO.open(legacy))),"New extension and silent legacy project compatibility");
            check(StudioFrame.projectPath(newFile)&&StudioFrame.projectPath(legacy)&&StudioFrame.musicPath(folder.resolve("Song.MID"))&&StudioFrame.musicPath(folder.resolve("Song.abc"))&&!StudioFrame.musicPath(newFile),"File type routing");
        }finally{try(var files=Files.list(folder)){for(var file:files.toList())Files.delete(file);}Files.delete(folder);}
    }
    static void phaseFiveUI()throws Exception{
        var s=StudioTestPreferences.frame();
        try{
            s.project=new StudioProject();var a=s.project.addTrack("Lute",false);var b=s.project.addTrack("Flute",false);var d=s.project.addTrack("Third",false);
            var c=s.project.addClip(a,"A",0,s.project.bar()*4);var other=s.project.addClip(b,"B",0,s.project.bar());
            c.notes.add(EditableNote.create(60,90,0,0,100));other.notes.add(EditableNote.create(60,90,1,0,100));
            invoke(s,"selectFirst");invoke(s,"refreshAll");s.setSize(1480,1100);layout(s);layout(s);
            // Verify all defaults are compatible, including S vs Ctrl+S and Ctrl+C vs Ctrl+Shift+C.
            var conflict=StudioFrame.class.getDeclaredMethod("conflict",String.class,StudioShortcut.class,String.class,StudioShortcut.class);conflict.setAccessible(true);
            var ids=new ArrayList<>(s.chords.keySet());for(int i=0;i<ids.size();i++)for(int j=i+1;j<ids.size();j++)check(conflict.invoke(s,ids.get(i),s.chords.get(ids.get(i)),ids.get(j),s.chords.get(ids.get(j)))==null,"Default shortcut conflict: "+ids.get(i)+" / "+ids.get(j));
            s.draw=false;s.piano.topPitch=72;
            s.options.shortcuts.put("placeNote","Ctrl+Click");invoke(s,"installShortcuts");int n=c.notes.size();
            mouse(s.piano,MouseEvent.MOUSE_PRESSED,s.piano.x(960)+3,s.piano.py(67)+3,MouseEvent.BUTTON1,InputEvent.CTRL_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK);release(s.piano,s.piano.x(960)+3,s.piano.py(67)+3);
            check(c.notes.size()==n+1,"Ctrl+click placement");
            s.options.shortcuts.put("placeNote","T+D+2+M+Ctrl+Alt+Click");s.options.shortcuts.put("marker","");invoke(s,"installShortcuts");
            s.heldKeys.addAll(Set.of(KeyEvent.VK_T,KeyEvent.VK_D,KeyEvent.VK_2,KeyEvent.VK_M));
            mouse(s.piano,MouseEvent.MOUSE_PRESSED,s.piano.x(1920)+3,s.piano.py(66)+3,MouseEvent.BUTTON1,InputEvent.CTRL_DOWN_MASK|InputEvent.ALT_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK);release(s.piano,s.piano.x(1920)+3,s.piano.py(66)+3);s.heldKeys.clear();
            check(c.notes.size()==n+2,"Six-key mouse-chord placement");
            s.options.shortcuts.put("marquee","H+Drag");invoke(s,"installShortcuts");s.draw=true;s.heldKeys.add(KeyEvent.VK_H);
            press(s.piano,s.piano.x(2880)+3,s.piano.py(70)+3);check(s.piano.marqueeOrigin!=null,"Assignable drag-select in draw mode");release(s.piano,s.piano.x(2880)+3,s.piano.py(70)+3);s.heldKeys.clear();
            // Individual and global folding, shared header/timeline geometry.
            press(s.headers,10,s.rowTop(0)+12);release(s.headers,10,s.rowTop(0)+12);
            check(s.rowHeight(a)==29&&s.rowAt(s.rowTop(1)+2)==1,"Compact row geometry");
            press(s.headers,s.headers.getWidth()-12,12);release(s.headers,s.headers.getWidth()-12,12);
            check(s.project.tracks.stream().allMatch(t->s.rowHeight(t)==29),"Fold all");
            press(s.headers,s.headers.getWidth()-12,12);release(s.headers,s.headers.getWidth()-12,12);
            check(s.project.tracks.stream().allMatch(t->s.rowHeight(t)==StudioFrame.ROW),"Expand all");
            // Ctrl+click adds a clip; dragging both preserves original lane and time offsets.
            press(s.timeline,s.timeline.x(0)+6,s.rowTop(0)+20);release(s.timeline,s.timeline.x(0)+6,s.rowTop(0)+20);
            mouse(s.timeline,MouseEvent.MOUSE_PRESSED,s.timeline.x(0)+6,s.rowTop(1)+20,MouseEvent.BUTTON1,InputEvent.CTRL_DOWN_MASK|InputEvent.BUTTON1_DOWN_MASK);mouse(s.timeline,MouseEvent.MOUSE_RELEASED,s.timeline.x(0)+6,s.rowTop(1)+20,MouseEvent.BUTTON1,InputEvent.CTRL_DOWN_MASK);
            check(s.selectedClips.size()==2,"Toggle multi-clip selection");
            press(s.timeline,s.timeline.x(0)+6,s.rowTop(1)+20);drag(s.timeline,s.timeline.x(s.project.bar())+6,s.rowTop(1)+20);release(s.timeline,s.timeline.x(s.project.bar())+6,s.rowTop(1)+20);
            check(c.start==s.project.bar()&&other.start==s.project.bar(),"Group clip move");
            s.jumpToPeak();check(s.playhead==s.totalPolyphony.peakTick(),"Jump to first audible peak");
            invoke(s,"undo");check(s.project.tracks.getFirst().clips.getFirst().start==0&&s.project.tracks.get(1).clips.getFirst().start==0,"Group gesture has one undo");
            check(s.timeline.getTransferHandler()!=null&&s.piano.getTransferHandler()!=null,"File drop installed on both canvases");
        }finally{s.audio.close();}
    }
    static void ui()throws Exception{
        var s=StudioTestPreferences.frame();try{
            s.options.totalPolyphony=true;s.options.edgeScroll=true;s.options.audiblePolyphony=false;s.options.holdSustain=true;
            s.project=new StudioProject();var a=s.project.addTrack("Lute",false);var c=s.project.addClip(a,"Long clip",0,s.project.bar()*40);
            c.notes.add(EditableNote.create(60,40,0,480,960));c.notes.add(EditableNote.create(64,80,0,960,1440));
            var b=s.project.addTrack("Flute",false);b.lotro="BASIC_FLUTE";var d=s.project.addClip(b,"Other",0,c.end);d.notes.add(EditableNote.create(72,100,1,480,960));
            for(int i=2;i<12;i++)s.project.addTrack("Part "+i,false);
            invoke(s,"selectFirst");invoke(s,"refreshAll");s.setSize(1480,1100);layout(s);layout(s);
            var f=s.trackFaders.get(a.id);f.mode.doClick();check(f.relative()&&f.slider.getValue()==80,"Relative mode starts at loudest actual note");
            f.slider.setValueIsAdjusting(true);f.slider.setValue(60);f.slider.setValue(73);f.slider.setValueIsAdjusting(false);
            check(velocities(a).equals(List.of(37,73))&&a.level==100,"Track relative fader scales notes, not CC7");
            check(s.trackFaders.get(b.id).slider.getValue()==b.level,"Other strip untouched");
            invoke(s,"undo");a=s.project.tracks.getFirst();b=s.project.tracks.get(1);c=a.clips.getFirst();check(velocities(a).equals(List.of(40,80)),"One-step gesture undo");
            s.masterFader.mode.doClick();check(s.masterFader.slider.getValue()==100,"Master max");s.masterFader.slider.setValue(50);
            check(velocities(a).equals(List.of(20,40))&&velocities(b).equals(List.of(50))&&s.project.masterLevel==100,"Master relative gain scales all notes");
            var seq=StudioIO.sequence(s.project,true,false,false);
            check(java.util.stream.IntStream.range(0,seq.getTracks()[1].size()).mapToObj(i->seq.getTracks()[1].get(i).getMessage()).anyMatch(m->m instanceof ShortMessage msg&&msg.getCommand()==ShortMessage.NOTE_ON&&msg.getData2()==20),"Relative velocities serialized in MIDI");
            var meter=s.meters.get(a.id);s.options.peakMillis=100;meter.pulse(99,99,0);meter.pulse(42,42,20_000_000);
            check(meter.value==42&&meter.peak==99,"Held body uses latest attack and separate peak");meter.pulse(0,42,101_000_000);check(meter.value==42&&meter.peak==0,"Peak duration independent of sustain");
            s.options.holdSustain=false;meter.pulse(0,42,140_000_000);check(meter.value<42,"Disable sustain hold");
            // Ruler remains visible and interactive after vertical scrolling.
            var vp=s.timelineScroll.getViewport();vp.setViewPosition(new Point(0,StudioFrame.RULER+StudioFrame.ROW*3));int top=vp.getViewPosition().y;
            check(top>=StudioFrame.RULER,"Fixture vertically scrolled");var image=new BufferedImage(vp.getWidth(),vp.getHeight(),BufferedImage.TYPE_INT_RGB);
            Graphics2D g=image.createGraphics();g.translate(0,-top);s.timeline.printAll(g);g.dispose();
            check((image.getRGB(11,6)&0xffffff)==0x263746,"Ruler background pinned above scrolled tracks");
            var trackBefore=s.track;press(s.timeline,s.timeline.x(s.project.bar()),top+30);release(s.timeline,s.timeline.x(s.project.bar()),top+30);
            check(s.playhead==s.project.bar()&&s.track==trackBefore,"Sticky ruler seeks instead of clicking covered track");
            check(s.piano.keyLabel(a,61).equals("C#4"),"All chromatic note names");
            var drum=s.project.tracks.get(2);drum.lotro="BASIC_DRUM";check(!s.piano.keyLabel(drum,40).equals("E2")&&!s.piano.keyLabel(drum,40).startsWith("Unmapped"),"LOTRO drum registry label");
            s.draw=false;s.piano.topPitch=72;s.pianoScroll.getViewport().setViewPosition(new Point(0,0));
            int n=c.notes.size();s.getActionMap().get("placePressed").actionPerformed(new ActionEvent(s,0,""));
            press(s.piano,s.piano.x(1920)+2,s.piano.py(67)+4);release(s.piano,s.piano.x(1920)+2,s.piano.py(67)+4);
            s.getActionMap().get("placeReleased").actionPerformed(new ActionEvent(s,0,""));
            check(c.notes.size()==n+1&&!s.draw&&!s.placementHeld,"F-key placement with Draw off");
            // Drag a marquee to the right edge without moving the mouse again.
            int x=s.piano.x(0)+8,y=s.piano.py(70)+2;
            press(s.piano,x,y);int right=s.pianoScroll.getViewport().getWidth()-3;drag(s.piano,right,y+35);
            check(s.piano.edge!=null,"Marquee starts edge timer");for(int i=0;i<12;i++)s.piano.edge.advance();
            int scrolled=s.pianoScroll.getViewport().getViewPosition().x;check(scrolled>0&&s.piano.marquee!=null,"Continuous horizontal autoscroll during selection");
            release(s.piano,right+scrolled,y+35);check(!s.piano.edge.timer.isRunning(),"Edge timer stopped on release");
            // Move a written note while holding at the edge.
            s.pianoScroll.getViewport().setViewPosition(new Point(0,0));s.piano.fitPitch();
            var original=c.notes.getFirst();
            s.piano.topPitch=original.pitch()+Math.max(1,(s.piano.gridBottom()-s.piano.TOP)/s.piano.NOTE_H/2);int px=s.piano.x(original.start())+3,py=s.piano.py(original.pitch())+3;
            press(s.piano,px,py);drag(s.piano,right,py);for(int i=0;i<8;i++)s.piano.edge.advance();
            int scroll=s.pianoScroll.getViewport().getViewPosition().x;check(scroll>0,"Continuous horizontal autoscroll during note drag");release(s.piano,right+scroll,py);
            check(c.notes.stream().anyMatch(note->note.id().equals(original.id())&&note.start()>original.start()),"Note drag commits after edge scrolling");
        }finally{if(s.piano.edge!=null)s.piano.edge.stop();if(s.timeline.edge!=null)s.timeline.edge.stop();s.audio.close();}
    }
    record Timing(int count,double maxAttack){}
    static Timing compare(StudioProject p,StudioOrganic.Mode mode,Path path)throws Exception{
        byte[] before=StudioIO.bytes(p);var out=StudioIO.prepareAbc(p,mode);Files.writeString(path,out.text());var q=StudioIO.importFile(path).project();
        check(Arrays.equals(before,StudioIO.bytes(p)),"ABC export does not modify project");
        check(out.text().lines().filter(l->l.startsWith("K:")).allMatch(l->l.equals("K: C maj"))&&out.text().contains("K: C maj"),"Every timing mode exports C major");
        if(mode!=StudioOrganic.Mode.DIRECT)check(out.text().matches("(?s).*%%organic-version\\s+"+(mode==StudioOrganic.Mode.MULTI2?"2":"1")+"\\b.*"),"True legacy organic variant");
        Map<Integer,Deque<EditableNote>> after=new HashMap<>();for(var n:q.tracks.getFirst().notes())after.computeIfAbsent(n.pitch(),k->new ArrayDeque<>()).add(n);
        double max=0;for(var n:p.tracks.getFirst().notes()){
            var notes=after.get(n.pitch());if(notes==null||notes.isEmpty())continue;
            max=Math.max(max,1000*Math.abs(p.secondsAt(n.start())-q.secondsAt(notes.removeFirst().start())));
        }
        return new Timing(q.tracks.getFirst().notes().size(),max);
    }
    static void organic()throws Exception{
        Path f=Files.createTempFile("composer-timing-",".abc");
        try{
            var p=new StudioProject();p.tempo(0,137);var t=p.addTrack("Flute",false);t.lotro="BASIC_FLUTE";t.program=t.instrument().midi.id();
            var c=p.addClip(t,"Rapid",0,p.bar()*8);for(int i=0;i<48;i++)c.notes.add(EditableNote.create(60+i%12,90,0,i*110L,i*110L+100));
            var direct=compare(p,StudioOrganic.Mode.DIRECT,f);var single=compare(p,StudioOrganic.Mode.SINGLE,f);var multi=compare(p,StudioOrganic.Mode.MULTI2,f);
            check(direct.count==48&&multi.count==48&&multi.maxAttack<direct.maxAttack/4,"Multi-stage 2 retains rapid notes with markedly less cumulative drift");
            check(single.count<48,"Single-stage note-loss fixture");
            System.out.printf(Locale.ROOT,"Timing fixture: direct %d max %.1f ms, single %d, multi2 %d max %.1f ms%n",direct.count,direct.maxAttack,single.count,multi.count,multi.maxAttack);
            var demo=StudioProject.demo();demo.composer="Test composer";demo.transcriber="Test transcriber";demo.tracks.getFirst().pan=21;
            var drum=demo.addTrack("Drum LOTRO",false);drum.lotro="BASIC_DRUM";drum.program=drum.instrument().midi.id();demo.addClip(drum,"Beat",0,demo.bar()).notes.add(EditableNote.create(40,90,0,0,240));
            var gm=demo.addTrack("Drum GM",true);demo.addClip(gm,"Beat",0,demo.bar()).notes.add(EditableNote.create(42,90,9,0,240));
            var muted=demo.addTrack("Muted",false);demo.addClip(muted,"Muted",0,demo.bar()).notes.add(EditableNote.create(60,90,0,0,240));muted.mute=true;
            for(var mode:List.of(StudioOrganic.Mode.SINGLE,StudioOrganic.Mode.MULTI2)){
                byte[] before=StudioIO.bytes(demo);var export=StudioIO.prepareAbc(demo,mode);Files.writeString(f,export.text());var q=StudioIO.importFile(f).project();
                check(q.title.equals(demo.title)&&q.composer.equals(demo.composer)&&q.transcriber.equals(demo.transcriber),"Round-trip song fields");
                check(q.tracks.size()==demo.tracks.size()-1&&q.tracks.stream().noneMatch(k->k.name.equals("Muted")),"Mute export");
                check(q.tracks.stream().map(k->k.name).toList().equals(demo.tracks.stream().filter(k->!k.mute).map(k->k.name).toList()),"ABC part sections retain project ordering");
                for(var source:demo.tracks)if(!source.mute){
                    var target=q.tracks.stream().filter(k->k.name.equals(source.name)).findFirst().orElseThrow();
                    check(pitches(source).equals(pitches(target))&&target.lotro.equals(source.lotro)&&target.pan==source.pan,"Organic UUID track mapping, instrument, pitch and pan: "+source.name);
                }
                check(Arrays.equals(before,StudioIO.bytes(demo)),"Organic export snapshot isolation");
            }
        }finally{Files.deleteIfExists(f);}
    }
    public static void main(String[] args)throws Exception{
        model();phaseFiveModel();organic();
        SwingUtilities.invokeAndWait(()->{try{com.formdev.flatlaf.FlatDarkLaf.setup();ui();phaseFiveUI();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: total polyphony, relative velocities and gesture undo, settings and shortcut conflicts, held/peak meters, sticky ruler, drum labels, F-key note placement, edge scrolling, real organic exports, arbitrary shortcut chords, ring-out voice limit, native extension, folding, group clips, drum mapping and peak seeking.");
    }
}

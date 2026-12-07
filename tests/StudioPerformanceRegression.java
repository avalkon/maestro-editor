package com.digero.maestro.noteedit;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import javax.sound.midi.*;
import javax.swing.*;
import static com.digero.maestro.noteedit.StudioNavigationRegression.*;

/** Correctness tests for indexed painting, sequence preparation and bounded
 * history. Timing measurements are in the separate opt-in benchmark. */
public final class StudioPerformanceRegression {
    static void query(StudioProject.Clip c,long from,long to){
        var expected=c.notes.stream().filter(n->to>from&&n.start()<to&&n.end()>from).toList();
        check(c.notesIn(from,to).equals(expected),"Interval query must match original list order, "+from+"–"+to);
    }
    static void index(){
        var p=StudioProject.blank();var c=p.tracks.getFirst().clips.getFirst();c.end=100_000;
        var random=new Random(781);
        var sustained=EditableNote.create(60,95,0,1,c.end-1);c.notes.add(sustained);
        for(int i=0;i<1600;i++){long at=random.nextInt(95_000);c.notes.add(EditableNote.create(12+random.nextInt(110),90,0,at,at+1+random.nextInt(5000)));}
        for(int i=0;i<500;i++){long start=random.nextInt(100_000);query(c,start,start+random.nextInt(3000));}
        check(c.notesIn(99_998,99_999).contains(sustained),"Long note spanning the viewport remains visible");
        c.notes.set(0,sustained.resize(10));query(c,98_000,100_000);
        c.notes.add(1,sustained);query(c,98_000,100_000);
        var iterator=c.notes.listIterator();iterator.next();iterator.set(sustained.move(1,0));query(c,0,100_000);
        iterator.remove();query(c,0,100_000);
        var sub=c.notes.subList(2,20);sub.clear();query(c,0,100_000);
        c.notes.subList(0,8).replaceAll(n->n.move(0,1));query(c,0,100_000);
        c.notes.replaceAll(n->new EditableNote(n.id(),n.pitch(),80,n.channel(),n.start(),n.end()));query(c,0,100_000);
        c.notes.removeIf(n->n.pitch()>90);query(c,0,100_000);
        c.notes.sort(Comparator.comparingLong(EditableNote::start).reversed());query(c,0,100_000);
        check(c.lowPitch()==c.notes.stream().mapToInt(EditableNote::pitch).min().orElseThrow()&&c.highPitch()==c.notes.stream().mapToInt(EditableNote::pitch).max().orElseThrow(),"Cached pitch range");
        c.notes.clear();query(c,0,100_000);check(c.lowPitch()==48&&c.highPitch()==60,"Empty range fallback");
    }
    static void timing(){
        var p=new StudioProject();var random=new Random(903);
        for(long t=120;t<80_000;t+=120+random.nextInt(700))p.tempo(t,10+random.nextInt(591));
        var indexed=new StudioTempoMap(p);
        for(long t=-1;t<100_000;t+=17)check(Double.doubleToLongBits(p.secondsAt(t))==Double.doubleToLongBits(indexed.secondsAt(t)),"Exact tempo prefix lookup");
        for(var t:p.tempos)check(p.secondsAt(t.tick())==indexed.secondsAt(t.tick()),"Tempo boundary");
    }
    static void history(){
        Deque<byte[]> a=new ArrayDeque<>(),b=new ArrayDeque<>();
        byte[] newest=new byte[6],prior=new byte[5];a.push(prior);a.push(newest);b.push(new byte[4]);
        StudioHistory.trim(a,b,10,100);check(a.size()==1&&a.peek()==newest&&b.size()==1,"Oldest distant undo dropped, redo and latest retained");
        StudioHistory.trim(a,b,2,100);check(a.size()==1&&a.peek()==newest&&b.isEmpty(),"Oversize snapshot always retains single undo");
        a.clear();for(int i=0;i<8;i++)a.push(new byte[1]);StudioHistory.trim(a,b,100,3);check(a.size()==3,"Step limit retained");
    }
    static List<String> messages(javax.sound.midi.Track track,boolean routed){
        var result=new ArrayList<String>();
        for(int i=0;i<track.size();i++){
            var event=track.get(i);ShortMessage m=null;
            if(routed){var decoded=StudioMidiRouting.decode(event.getMessage());if(decoded!=null)m=decoded.message();}
            else if(event.getMessage() instanceof ShortMessage shortMessage)m=shortMessage;
            if(m!=null)result.add(event.getTick()+":"+m.getCommand()+":"+m.getChannel()+":"+m.getData1()+":"+m.getData2());
        }
        return result;
    }
    static void midi()throws Exception{
        var p=new StudioProject();
        for(int i=0;i<17;i++){
            var t=p.addTrack("Part "+i,i==8);
            var c=p.addClip(t,"Phrase",0,3840);
            c.notes.add(EditableNote.create(60,90,p.channel(t),0,960));
            c.notes.add(EditableNote.create(60,80,p.channel(t),960,1920));
            c.notes.add(EditableNote.create(64,75,p.channel(t),960,2880));
            t.automationPoint(7,960,66);t.automationPoint(11,960,54);t.automationPoint(11,2880,88);t.automationPoint(StudioAutomation.BEND,1920,10000);
        }
        p.tempo(1920,97);p.meter(1920,3,4);p.markers.add(new StudioProject.Marker(960,"Section"));
        var normal=StudioIO.sequence(p,false,true,false);var routed=StudioIO.playbackSequence(p,false,false,0,0);
        check(routed.getTickLength()==normal.getTickLength()&&routed.getTracks().length==normal.getTracks().length,"Routed sequence length/lanes unchanged");
        for(int i=0;i<p.tracks.size();i++){
            var raw=messages(normal.getTracks()[i+1],false);var multi=messages(routed.getTracks()[i+1],true);
            check(raw.equals(multi),"Direct routing preserves the exact raw channel event order");
            var lane=routed.getTracks()[i+1];for(int j=0;j<lane.size();j++){var e=StudioMidiRouting.decode(lane.get(j).getMessage());if(e!=null)check(e.route()==p.route(p.tracks.get(i)),"Correct route on every event");}
        }
        var at=messages(normal.getTracks()[1],false).stream().filter(v->v.startsWith("960:")).toList();
        check(at.equals(List.of("960:176:0:7:66","960:176:0:11:54","960:128:0:60:0","960:144:0:60:80","960:144:0:64:75")),"Same-tick automation, offs, and onsets retain exact priority and ordering");
        var loop=StudioIO.playbackSequence(p,false,true,960,2880);var loopAt=messages(loop.getTracks()[1],true).stream().filter(v->v.startsWith("960:")).toList();
        check(loopAt.getFirst().equals("960:176:0:123:0")&&loopAt.get(1).startsWith("960:192:0:")
            &&loopAt.subList(loopAt.size()-at.size(),loopAt.size()).equals(at),"Routed loop restores state before written events");
        p.tracks.subList(1,p.tracks.size()).clear();var single=StudioIO.playbackSequence(p,false,true,960,2880);
        var singleAt=messages(single.getTracks()[1],false).stream().filter(v->v.startsWith("960:")).toList();
        check(singleAt.getFirst().equals("960:176:0:11:54")&&singleAt.subList(singleAt.size()-at.size(),singleAt.size()).equals(at),"Single-port loop controller setup order");
    }
    static void damagePaint(JComponent canvas,int x,int width,BufferedImage image){
        Graphics2D g=image.createGraphics();g.setClip(x,0,width,image.getHeight());canvas.paint(g);g.dispose();
    }
    static void samePixels(BufferedImage a,BufferedImage b,String name){
        check(a.getWidth()==b.getWidth()&&a.getHeight()==b.getHeight(),"Image dimensions");
        for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++)if(a.getRGB(x,y)!=b.getRGB(x,y))throw new AssertionError(name+" differs at "+x+","+y);
    }
    static void ui()throws Exception{
        var s=StudioTestPreferences.frame();try{
            s.project=StudioPerformanceBenchmark.song(3,512);var t=s.project.tracks.getFirst();var c=t.clips.getFirst();
            var longNote=EditableNote.create(60,100,s.project.channel(t),1,70000);c.notes.add(longNote);
            invoke(s,"selectFirst");invoke(s,"refreshAll");s.setSize(1480,1000);layout(s);layout(s);
            s.rollBeatWidth=90;s.piano.topPitch=76;s.timeline.setSize(s.timeline.getPreferredSize());s.piano.setSize(s.piano.getPreferredSize().width,330);
            s.allNotesToggle.doClick();
            var from=24000L;var to=30000L;
            check(s.rollNotesIn(from,to).equals(s.rollNotes().stream().filter(r->r.note().start()<to&&r.note().end()>from).toList()),"Multi-track query matches full editable scope");
            check(s.piano.noteHits(s.piano.x(26000),s.piano.py(60)+2).stream().anyMatch(r->r.note().id().equals(longNote.id())),"Hit a long note whose attack is far outside viewport");
            c.notes.remove(longNote);check(s.piano.noteHits(s.piano.x(26000),s.piano.py(60)+2).stream().noneMatch(r->r.note().id().equals(longNote.id())),"Immediate index invalidation after deletion");
            c.notes.add(longNote);
            s.project.markers.add(new StudioProject.Marker(3840,"A marker label that extends across the playhead"));
            // Compare narrow playhead damage with a full redraw including ruler labels.
            long previous=3840+120,next=3840+360;
            for(int mode=0;mode<3;mode++){
                if(mode>0){s.lane.setSelectedItem("Expression CC11");t.curve(11,mode==1?StudioAutomation.Curve.STEP:StudioAutomation.Curve.LINEAR);}
                for(var canvas:List.of(s.timeline,s.piano)){
                    int width=900,height=canvas==s.timeline?250:330;
                    s.playhead=previous;var partial=paint(canvas,0,width,height);
                    s.playhead=next;
                    int x1=canvas==s.timeline?s.timeline.x(previous):s.piano.x(previous);
                    int x2=canvas==s.timeline?s.timeline.x(next):s.piano.x(next);
                    damagePaint(canvas,x1-8,17,partial);damagePaint(canvas,x2-8,17,partial);
                    samePixels(partial,paint(canvas,0,width,height),"Playhead-only "+canvas.getClass().getSimpleName()+" mode "+mode);
                }
            }
        }finally{s.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        index();timing();history();midi();
        SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: indexed note queries and all mutations, tempo precision, history limits, exact routed and loop event order, long-note hit testing and playhead dirty-strip rendering.");
    }
}

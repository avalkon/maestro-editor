package com.digero.maestro.noteedit;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.swing.SwingUtilities;
import static com.digero.maestro.noteedit.StudioNavigationRegression.*;

/** Opt-in, headless benchmark. No timing assertions or sound hardware needed. */
public final class StudioPerformanceBenchmark {
    static StudioProject song(int tracks,int notesPerTrack){
        var p=new StudioProject();p.title="Large composition benchmark";
        long length=notesPerTrack*240L;
        for(int i=0;i<tracks;i++){
            var t=p.addTrack("Instrument "+(i+1),false);
            t.lotro=(i%2==0?com.digero.common.abc.LotroInstrument.BASIC_LUTE:com.digero.common.abc.LotroInstrument.BASIC_FLUTE).name();
            var c=p.addClip(t,"Long phrase",0,length);
            for(int n=0;n<notesPerTrack;n++){
                long at=n*240L;
                c.notes.add(EditableNote.create(48+(n+i)%24,55+(n%70),p.channel(t),at,at+180));
                if(n%4==0){t.automationPoint(7,at,80+n%40);t.automationPoint(11,at,32+n%90);}
            }
        }
        p.meter(length/2,3,4);
        for(long at=38400;at<length;at+=38400)p.tempo(at,90+(int)(at/38400)%80);
        return p;
    }
    interface Task {void run()throws Exception;}
    static void measure(String name,int warm,int runs,Task task)throws Exception{
        for(int i=0;i<warm;i++)task.run();
        long[] elapsed=new long[runs];
        for(int i=0;i<runs;i++){long start=System.nanoTime();task.run();elapsed[i]=System.nanoTime()-start;}
        Arrays.sort(elapsed);
        System.out.printf(Locale.ROOT,"%s: %.2f ms median (%.2f–%.2f ms)%n",name,elapsed[runs/2]/1e6,elapsed[0]/1e6,elapsed[runs-1]/1e6);
    }
    static void viewportPaint(javax.swing.JComponent c,int x,int y,int width,int height){
        BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();g.translate(-x,-y);g.setClip(x,y,width,height);c.paint(g);g.dispose();
    }
    public static void main(String[] args)throws Exception{
        int tracks=args.length>0?Integer.parseInt(args[0]):24,notes=args.length>1?Integer.parseInt(args[1]):4000;
        var p=song(tracks,notes);
        System.out.printf("Fixture: %d tracks, %,d notes, %,d controller points, %d meter/tempo changes%n",tracks,tracks*notes,tracks*2*((notes+3)/4),p.meterChanges.size()+p.tempos.size()-1);
        measure("Project snapshot",1,5,()->StudioIO.bytes(p));
        measure("Diagnostics",1,5,()->StudioDiagnostics.scan(p));
        measure("MIDI sequence",1,5,()->StudioIO.sequence(p,false,true,true));
        measure("Routed playback sequence",1,5,()->StudioIO.playbackSequence(p,true,false,0,0));
        SwingUtilities.invokeAndWait(()->{
            var s=StudioTestPreferences.frame();
            try{
                s.project=p;invoke(s,"selectFirst");
                measure("Full workspace refresh",1,5,()->invoke(s,"refreshAll"));
                s.setSize(1480,1000);layout(s);layout(s);
                s.timeline.setSize(s.timeline.getPreferredSize());
                s.piano.setSize(s.piano.getPreferredSize().width,330);
                s.piano.topPitch=76;
                int timeX=s.timeline.x(p.songEnd()/2),rollX=s.piano.x(p.songEnd()/2);
                measure("Arrangement viewport",3,9,()->viewportPaint(s.timeline,timeX,0,1050,355));
                measure("Single-part piano roll",3,9,()->viewportPaint(s.piano,rollX,0,1050,330));
                s.allNotesToggle.doClick();
                measure("All-parts piano roll",3,9,()->viewportPaint(s.piano,rollX,0,1050,330));
                measure("Note hit-test",5,15,()->s.piano.noteHits(rollX+50,s.piano.py(60)+3));
                s.lane.setSelectedItem("Expression CC11");
                measure("All-parts automation view",3,9,()->viewportPaint(s.piano,rollX,0,1050,330));
            }catch(Exception e){throw new RuntimeException(e);}finally{s.audio.close();}
        });
    }
}

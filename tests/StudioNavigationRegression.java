package com.digero.maestro.noteedit;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.Set;
import java.util.function.LongToIntFunction;

public class StudioNavigationRegression {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void layout(Container c){c.doLayout();for(Component k:c.getComponents())if(k instanceof Container child)layout(child);}
    static void invoke(StudioFrame s,String name)throws Exception{var m=StudioFrame.class.getDeclaredMethod(name);m.setAccessible(true);m.invoke(s);}
    static void wheel(JComponent c,int mask,int x,int y,int rotations){
        c.dispatchEvent(new MouseWheelEvent(c,MouseEvent.MOUSE_WHEEL,System.currentTimeMillis(),mask,x,y,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,rotations));
    }
    static void click(JComponent c,int x,int y,int button){
        c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),0,x,y,1,false,button));
        c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,x,y,1,false,button));
    }
    static void checkGridArithmetic(){
        int[] divisions={1,2,3,4,6,8,12,16,24,32,48,64};
        var project=StudioProject.blank();
        for(int numerator=1;numerator<=32;numerator++)for(int denominator:new int[]{1,2,4,8,16,32}){
            project.numerator=numerator;project.denominator=denominator;
            long bar=project.bar();
            for(int div:divisions){
                var grid=new StudioSnapGrid(bar,div);
                for(long barNumber:new long[]{0,8,StudioProject.MAX_TICK/bar-1}){
                    long base=barNumber*div;
                    check(grid.tick(base)==barNumber*bar&&grid.tick(base+div)==(barNumber+1)*bar,"Measure endpoints");
                    for(int j=0;j<div;j++){
                        long index=base+j,at=grid.tick(index),next=grid.tick(index+1);
                        check(at==barNumber*bar+(j*bar+div/2)/div,"Rounded boundary");
                        check(next>at&&next-at>=bar/div&&next-at<=Math.ceilDiv(bar,div),"Uneven rounding or drift");
                        check(grid.floor(at)==at&&grid.ceil(at)==at&&grid.nearest(at)==at&&grid.next(at)==next,"Boundary identity");
                        check(grid.floor(next-1)==at&&grid.ceil(at+1)==next,"Floor/ceil cell");
                        long mid=at+(next-at)/2;
                        check(grid.nearest(mid)==(mid-at<next-mid?at:next),"Nearest grid point");
                    }
                }
            }
        }
        check(new StudioSnapGrid(2880,12).tick(1)==240,"3/4 with 1/12");
        check(new StudioSnapGrid(2880,3).tick(1)==960,"3/4 with 1/3");
        check(new StudioSnapGrid(2880,6).tick(1)==480,"3/4 with 1/6");
        var grid=new StudioSnapGrid(2880,12);
        check(grid.floor(-5)==0&&grid.nearest(-5)==0&&grid.ceil(-5)==0,"Before project start");
        check(grid.nearestInRange(5,100,800)==240,"Bounded start");
        check(grid.nearestInRange(800,100,800)==720,"Bounded end");
        check(grid.nearestInRange(150,100,200)==150,"Off-grid short clip");
        System.out.println("PASS: all supported time signatures and snap values, fractional-tick boundaries and late-song bars.");
    }

    static BufferedImage paint(JComponent component,int left,int width,int height){
        var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();g.translate(-left,0);g.setClip(left,0,width,height);
        component.paint(g);g.dispose();return image;
    }

    static void verifyPaintedGrid(JComponent canvas,LongToIntFunction toX,StudioSnapGrid grid,long barIndex,int y,String context){
        long first=barIndex*grid.divisions();
        int left=toX.applyAsInt(grid.tick(first)),right=toX.applyAsInt(grid.tick(first+grid.divisions()));
        var image=paint(canvas,left,right-left+1,y+1);
        Set<Integer> expected=new HashSet<>(),actual=new HashSet<>();
        for(int i=0;i<=grid.divisions();i++)expected.add(toX.applyAsInt(grid.tick(first+i))-left);
        for(int x=0;x<image.getWidth();x++){
            int color=image.getRGB(x,y)&0xffffff;
            if(color==0x607385||color==0x455467||color==0x3b4a59)actual.add(x);
        }
        check(expected.equals(actual),context+": expected grid columns "+expected+" but saw "+actual);
    }

    static StudioFrame meterFrame(int num,int den,int div,long clipBar)throws Exception{
        var s=StudioTestPreferences.frame();s.project=StudioProject.blank();s.project.numerator=num;s.project.denominator=den;
        var c=s.project.tracks.getFirst().clips.getFirst();
        c.start=clipBar*s.project.bar();c.end=c.start+3*s.project.bar();c.notes.clear();
        s.playhead=0;s.snap.setSelectedItem(div);s.showRange=false;s.timelineBarWidth=640;
        s.rollBeatWidth=640.0*StudioProject.PPQ/s.project.bar();
        invoke(s,"selectFirst");invoke(s,"refreshAll");s.setSize(1480,1100);layout(s);
        s.timeline.setSize(s.timeline.getPreferredSize());s.piano.setSize(s.piano.getPreferredSize().width,300);
        s.piano.topPitch=72;s.pianoScroll.getHorizontalScrollBar().setValue(0);
        return s;
    }

    static void checkMeterCanvases()throws Exception{
        for(int[] meter:new int[][]{{3,4,3},{3,4,6},{3,4,12},{5,8,6},{7,8,12},{5,16,64},{11,8,48},{1,32,64}}){
            int num=meter[0],den=meter[1],div=meter[2];
            var s=meterFrame(num,den,div,8);
            try{
                String name=num+"/"+den+" snap 1/"+div;
                verifyPaintedGrid(s.timeline,s.timeline::x,s.snapGrid(),2,StudioFrame.RULER+10,"Arrangement "+name);
                verifyPaintedGrid(s.piano,s.piano::x,s.snapGrid(),9,s.piano.TOP+4,"Piano roll "+name);
            }finally{s.audio.close();}
        }
        System.out.println("PASS: rendered arrangement and piano-roll lines exactly match snap boundaries, including misaligned beats and later clips.");
    }

    static void drag(JComponent c,int x,int y,int endX,int endY){
        c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),InputEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
        c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_DRAGGED,System.currentTimeMillis(),InputEvent.BUTTON1_DOWN_MASK,endX,endY,0,false,MouseEvent.NOBUTTON));
        c.dispatchEvent(new MouseEvent(c,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,endX,endY,1,false,MouseEvent.BUTTON1));
    }

    static void checkMeterEditing()throws Exception{
        var s=meterFrame(3,4,12,8);
        try{
            var c=s.clip;var grid=s.snapGrid();long base=c.start,cell=240;
            int pitch=60,y=s.piano.py(pitch)+4;
            click(s.piano,s.piano.x(base+3*cell)+2,y,MouseEvent.BUTTON1);
            check(c.notes.size()==1&&c.notes.getFirst().start()==base+3*cell&&c.notes.getFirst().end()==base+4*cell,"Draw 3/4 1/12");
            var note=c.notes.getFirst();
            drag(s.piano,s.piano.x(note.start())+2,y,s.piano.x(note.start()+2*cell)+2,y);
            note=c.notes.getFirst();check(note.start()==base+5*cell&&note.end()==base+6*cell,"Slide with 3/4 subdivision");
            drag(s.piano,s.piano.x(note.end())-2,y,s.piano.x(note.end()+cell)-2,y);
            note=c.notes.getFirst();check(note.start()==base+5*cell&&note.end()==base+7*cell,"Resize with 3/4 subdivision");
            c.notes.set(0,note.move(0,30));invoke(s,"quantize");
            check(c.notes.getFirst().start()==base+5*cell&&c.notes.getFirst().end()==base+7*cell,"Quantize note, keep length");
            click(s.piano,s.piano.x(base+9*cell)+1,12,MouseEvent.BUTTON1);
            check(s.playhead==base+9*cell,"Piano ruler seek on snap");
            click(s.timeline,s.timeline.x(base+8*cell)+1,30,MouseEvent.BUTTON1);
            check(s.playhead==base+8*cell,"Arrangement ruler seek on same snap");
            s.lane.setSelectedIndex(1);
            click(s.piano,s.piano.x(base+10*cell)+1,s.piano.automationY(64),MouseEvent.BUTTON1);
            check(s.track.volumeAutomation.containsKey(base+10*cell),"Automation uses the same snap");
            invoke(s,"copyNotes");s.playhead=base+8*cell+15;invoke(s,"pasteNotes");
            check(c.notes.stream().anyMatch(n->n.start()==base+8*cell),"Pasted note snaps to cursor");
            long st=c.start;int cx=s.timeline.x(st)+10,cy=StudioFrame.RULER+8;
            drag(s.timeline,cx,cy,cx+s.timeline.x(cell),cy);
            check(c.start==st+cell,"Arrangement clip drag uses meter snap");
            s.playhead=base+cell*2+10;invoke(s,"addClip");
            check(s.clip.start==base+cell*2,"New clip uses meter snap");
        }finally{s.audio.close();}
        var odd=meterFrame(5,16,64,8);
        try{
            var g=odd.snapGrid();long idx=8L*g.divisions()+15,at=g.tick(idx);
            // Use several rounded boundaries, including those that round to a
            // pixel slightly before their exact musical position.
            for(int j=0;j<8;j++){
                long point=g.tick(idx+j);
                check(odd.piano.drawNoteStart(odd.piano.x(point))==point,"Pixel alignment at fractional grid boundary");
            }
            int y=odd.piano.py(60)+4;
            click(odd.piano,odd.piano.x(at),y,MouseEvent.BUTTON1);
            check(odd.clip.notes.getFirst().start()==at&&odd.clip.notes.getFirst().end()==g.tick(idx+1),"Draw fractional-tick cell exactly");
        }finally{odd.audio.close();}
        System.out.println("PASS: drawing, moving, resizing, quantizing, seeking, pasting, automation and clips use the measure-relative grid.");
    }

    public static void main(String[] args)throws Exception{
        checkGridArithmetic();
        SwingUtilities.invokeAndWait(()->{try{
            com.digero.common.i18n.LocaleManager.init(true);com.digero.common.i18n.UIText.init();com.formdev.flatlaf.FlatDarkLaf.setup();
            var s=StudioTestPreferences.frame();s.project=StudioProject.blank();
            var a=s.project.tracks.getFirst();var c=a.clips.getFirst();c.end=3840*24;c.notes.clear();
            c.notes.add(EditableNote.create(60,90,0,960,1440));
            var b=s.project.addTrack("Second",false);var d=s.project.addClip(b,"Other",0,c.end);var n=EditableNote.create(62,70,1,1920,2400);d.notes.add(n);
            invoke(s,"selectFirst");invoke(s,"refreshAll");s.setSize(1480,1100);layout(s);
            layout(s);
            for(int div:new int[]{1,2,3,6}){s.snap.setSelectedItem(div);check(s.snapGrid().tick(1)==3840/div,"4/4 snap 1/"+div);}
            s.snap.setSelectedItem(16);
            int old=s.piano.NOTE_H;double width=s.rollBeatWidth;
            wheel(s.piano,InputEvent.CTRL_DOWN_MASK,400,65,-2);
            check(s.piano.NOTE_H>old&&s.rollBeatWidth>width,"Two-axis piano zoom");
            int before=s.pianoScroll.getHorizontalScrollBar().getValue();
            wheel(s.piano,InputEvent.SHIFT_DOWN_MASK,400,65,3);
            check(s.pianoScroll.getHorizontalScrollBar().getValue()>before,"Piano horizontal wheel");
            double bars=s.timelineBarWidth;wheel(s.timeline,InputEvent.CTRL_DOWN_MASK,400,60,-3);check(s.timelineBarWidth>bars,"Timeline horizontal zoom");
            before=s.timelineScroll.getHorizontalScrollBar().getValue();wheel(s.timeline,InputEvent.SHIFT_DOWN_MASK,400,60,3);
            check(s.timelineScroll.getHorizontalScrollBar().getValue()>before,"Timeline horizontal wheel");
            s.pianoScroll.getHorizontalScrollBar().setValue(0);s.piano.topPitch=66;
            s.multiTrackRoll=true;invoke(s,"refreshSelection");
            click(s.piano,s.piano.x(n.start())+3,s.piano.py(n.pitch())+4,MouseEvent.BUTTON1);
            check(s.selectedNotes.contains(n.id())&&s.velocity.getValue().equals(70),"Other track selection and current velocity");
            s.velocity.setValue(77);
            check(d.notes.getFirst().velocity()==77&&c.notes.getFirst().velocity()==90,"Edits affect owning track");
            s.lane.setSelectedIndex(1);int x=s.piano.x(960),y=s.piano.automationY(64);
            click(s.piano,x,y,MouseEvent.BUTTON1);check(a.controlAt(7,960)>=62&&a.controlAt(7,960)<=66,"Automation lane insertion");
            click(s.piano,x,y,MouseEvent.BUTTON3);check(a.volumeAutomation.isEmpty(),"Automation lane removal");
            s.audio.close();
            checkMeterCanvases();
            checkMeterEditing();
            System.out.println("PASS: meter-relative snap grids, real canvas grid lines and edits, modifier-wheel zoom and scrolling, editable overlapping tracks, velocity, automation lane mouse actions.");
        }catch(Exception e){throw new RuntimeException(e);}});
    }
}

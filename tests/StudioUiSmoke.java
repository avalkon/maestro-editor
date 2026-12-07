package com.digero.maestro.noteedit;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import com.formdev.flatlaf.FlatDarkLaf;
public class StudioUiSmoke {
    private static void layout(Container c){c.doLayout();for(Component comp:c.getComponents())if(comp instanceof Container child)layout(child);}
    public static void main(String[] args)throws Exception{
        SwingUtilities.invokeAndWait(()->{
            try{
                com.digero.common.i18n.LocaleManager.init(true);com.digero.common.i18n.UIText.init();FlatDarkLaf.setup();
                UIManager.put("Panel.background",StudioFrame.BG);
                var studio=StudioTestPreferences.frame();studio.project=StudioProject.demo();
                var first=StudioProject.class; // Force all model classes available.
                var select=StudioFrame.class.getDeclaredMethod("selectFirst");select.setAccessible(true);select.invoke(studio);
                var refresh=StudioFrame.class.getDeclaredMethod("refreshAll");refresh.setAccessible(true);refresh.invoke(studio);
                studio.setSize(1480,1100);layout(studio);layout(studio);
                studio.piano.fitPitch();layout(studio);
                var n=studio.clip.notes.stream().filter(note->studio.piano.py(note.pitch())>=studio.piano.TOP && studio.piano.py(note.pitch())<studio.piano.gridBottom()-studio.piano.NOTE_H).findFirst().orElseThrow();
                int x=studio.piano.x(n.start())+3,y=studio.piano.py(n.pitch())+5;
                studio.piano.dispatchEvent(new java.awt.event.MouseEvent(studio.piano,java.awt.event.MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),0,x,y,1,false,java.awt.event.MouseEvent.BUTTON1));
                studio.piano.dispatchEvent(new java.awt.event.MouseEvent(studio.piano,java.awt.event.MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,x,y,1,false,java.awt.event.MouseEvent.BUTTON1));
                if(!studio.selectedNotes.contains(n.id())||!studio.velocity.getValue().equals(n.velocity()))throw new AssertionError("Selected note velocity not shown");
                int changed=n.velocity()+4;studio.velocity.setValue(changed);
                if(studio.clip.notes.stream().noneMatch(note->note.id().equals(n.id())&&note.velocity()==changed))throw new AssertionError("Velocity change not committed");
                var undo=StudioFrame.class.getDeclaredMethod("undo");undo.setAccessible(true);undo.invoke(studio);
                if(studio.clip.notes.stream().noneMatch(note->note.id().equals(n.id())&&note.velocity()==n.velocity()))throw new AssertionError("Undo did not restore velocity");
                // Select it again for a screenshot of the real inspector.
                studio.piano.dispatchEvent(new java.awt.event.MouseEvent(studio.piano,java.awt.event.MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),0,x,y,1,false,java.awt.event.MouseEvent.BUTTON1));
                studio.piano.dispatchEvent(new java.awt.event.MouseEvent(studio.piano,java.awt.event.MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,x,y,1,false,java.awt.event.MouseEvent.BUTTON1));
                studio.console.collapse(true);if(studio.mixBody.isVisible())throw new AssertionError("Console collapse failed");studio.console.collapse(false);
                layout(studio);
                BufferedImage image=new BufferedImage(1480,1100,BufferedImage.TYPE_INT_RGB);
                var g=image.createGraphics();studio.printAll(g);g.dispose();
                ImageIO.write(image,"png",Path.of(args[0]).toFile());
                // Real interaction: drag an arrangement clip onto the next track then undo.
                var oldClip=studio.clip;var oldTrack=studio.track;int sx=studio.timeline.x(oldClip.start)+20;
                int sy=StudioFrame.RULER+12;
                studio.timeline.dispatchEvent(new java.awt.event.MouseEvent(studio.timeline,java.awt.event.MouseEvent.MOUSE_PRESSED,System.currentTimeMillis(),java.awt.event.InputEvent.BUTTON1_DOWN_MASK,sx,sy,1,false,java.awt.event.MouseEvent.BUTTON1));
                studio.timeline.dispatchEvent(new java.awt.event.MouseEvent(studio.timeline,java.awt.event.MouseEvent.MOUSE_DRAGGED,System.currentTimeMillis(),java.awt.event.InputEvent.BUTTON1_DOWN_MASK,sx,sy+StudioFrame.ROW,0,false,java.awt.event.MouseEvent.NOBUTTON));
                studio.timeline.dispatchEvent(new java.awt.event.MouseEvent(studio.timeline,java.awt.event.MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),0,sx,sy+StudioFrame.ROW,1,false,java.awt.event.MouseEvent.BUTTON1));
                if(oldTrack.clips.contains(oldClip)||!studio.project.tracks.get(1).clips.contains(oldClip))throw new AssertionError("Cross-track clip drag failed");
                undo.invoke(studio);
                if(studio.project.tracks.getFirst().clips.stream().noneMatch(c->c.id.equals(oldClip.id)))throw new AssertionError("Undo clip drag failed");
                studio.audio.close();
                System.out.println("PASS: Studio panel construction, actual note selection, current-velocity display, velocity editing, undo, mixer collapse, cross-track clip drag and offscreen rendering.");
            }catch(Exception e){throw new RuntimeException(e);}
        });
    }
}

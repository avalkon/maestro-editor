package com.digero.maestro.noteedit;

import javax.swing.*;
import java.awt.*;

/** Display shortcuts without installing a second, independent Swing key binding. */
final class StudioMenuItems {
    private StudioMenuItems(){}
    static final String SHORTCUT="composer.shortcut";
    static String label(JMenuItem item){return (String)item.getClientProperty(SHORTCUT);}
    static Dimension size(JMenuItem item,Dimension normal){String text=label(item);if(text!=null&&!text.isBlank())normal.width+=item.getFontMetrics(item.getFont()).stringWidth(text)+28;return normal;}
    static void paint(JMenuItem item,Graphics gr){
        String text=label(item);if(text==null||text.isBlank())return;
        Graphics g=gr.create();g.setFont(item.getFont());var fm=g.getFontMetrics();
        g.setColor(item.isArmed()?item.getForeground():UIManager.getColor("MenuItem.acceleratorForeground")==null?item.getForeground():UIManager.getColor("MenuItem.acceleratorForeground"));
        g.drawString(text,item.getWidth()-fm.stringWidth(text)-15,(item.getHeight()-fm.getHeight())/2+fm.getAscent());g.dispose();
    }
    static class Item extends JMenuItem{
        Item(String name){super(name);}public Dimension getPreferredSize(){return StudioMenuItems.size(this,super.getPreferredSize());}
        protected void paintComponent(Graphics g){super.paintComponent(g);StudioMenuItems.paint(this,g);}
    }
    static class Check extends JCheckBoxMenuItem{
        Check(String name,boolean active){super(name,active);}public Dimension getPreferredSize(){return StudioMenuItems.size(this,super.getPreferredSize());}
        protected void paintComponent(Graphics g){super.paintComponent(g);StudioMenuItems.paint(this,g);}
    }
    static class Radio extends JRadioButtonMenuItem{
        Radio(String name,boolean active){super(name,active);}public Dimension getPreferredSize(){return StudioMenuItems.size(this,super.getPreferredSize());}
        protected void paintComponent(Graphics g){super.paintComponent(g);StudioMenuItems.paint(this,g);}
    }
}

package com.digero.maestro.noteedit;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;

/** Three independent neighboring pane boundaries, never nested split panes.
 * The stored weights describe the all-expanded layout only. Folded panes lend
 * their unused height to the nearest expanded pane above (below if none). */
final class StudioPaneStack extends JPanel {
    static final int GAP=7, HEADER=34, MIN_OPEN=65;
    private final StudioWorkspaceLayout state;
    private final Runnable changed;
    private List<StudioFrame.Section> sections=List.of();
    private final JComponent[] bars=new JComponent[2];
    StudioPaneStack(StudioWorkspaceLayout state,Runnable changed){
        super(null);this.state=state;this.changed=changed;setBackground(StudioFrame.BG);
        for(int i=0;i<2;i++){final int boundary=i;bars[i]=new JComponent(){
            @Override protected void paintComponent(Graphics g){g.setColor(StudioFrame.LINE);g.fillRect(0,0,getWidth(),getHeight());g.setColor(isResizable(boundary)?StudioFrame.DIM:StudioFrame.LINE);for(int x=-6;x<=6;x+=6)g.fillOval(getWidth()/2+x,getHeight()/2-1,2,2);}
        };bars[i].setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));bars[i].setToolTipText("Resize neighboring panes");var drag=new MouseAdapter(){int y;boolean active;
            public void mousePressed(MouseEvent e){active=SwingUtilities.isLeftMouseButton(e)&&isResizable(boundary);y=SwingUtilities.convertPoint(bars[boundary],e.getPoint(),StudioPaneStack.this).y;}
            public void mouseDragged(MouseEvent e){if(!active)return;int now=SwingUtilities.convertPoint(bars[boundary],e.getPoint(),StudioPaneStack.this).y;resizeBoundary(boundary,now-y);y=now;}
            public void mouseReleased(MouseEvent e){if(active)changed.run();active=false;}
        };bars[i].addMouseListener(drag);bars[i].addMouseMotionListener(drag);}
    }
    void arrange(List<StudioFrame.Section> order){removeAll();sections=List.copyOf(order);for(var s:sections)add(s);for(var b:bars)add(b);revalidate();doLayout();repaint();}
    @Override public Dimension getMinimumSize(){return new Dimension(80,3*HEADER+2*GAP);}
    /** Stable integer budgets from full-height weights with a minimum header. */
    static int[] baseHeights(int available,double[] weights){
        int[] out=new int[weights.length];int min=Math.min(MIN_OPEN,Math.max(0,available/weights.length));
        boolean[] fixed=new boolean[weights.length];int remaining=Math.max(0,available);double sum=Arrays.stream(weights).sum();
        for(int pass=0;pass<weights.length;pass++)for(int i=0;i<weights.length;i++)if(!fixed[i]&&sum>0&&remaining*weights[i]/sum<min){out[i]=min;fixed[i]=true;remaining-=min;sum-=weights[i];}
        int used=0,last=-1;for(int i=0;i<weights.length;i++)if(!fixed[i]){out[i]=sum>0?(int)Math.round(remaining*weights[i]/sum):0;used+=out[i];last=i;}
        if(last>=0)out[last]+=remaining-used;return out;
    }
    static int[] displayed(int[] base,boolean[] folded){
        int[] result=base.clone();
        for(int i=0;i<folded.length;i++)if(folded[i]){
            int gift=Math.max(0,base[i]-HEADER);result[i]=Math.min(base[i],HEADER);
            int dest=i-1;while(dest>=0&&folded[dest])dest--;
            if(dest<0){dest=i+1;while(dest<folded.length&&folded[dest])dest++;}
            if(dest<result.length&&dest>=0)result[dest]+=gift;
        }return result;
    }
    private int total(){return Math.max(0,getHeight()-2*GAP);}
    int[] bases(){return baseHeights(total(),sections.stream().mapToDouble(s->state.weights.get(s.id)).toArray());}
    int[] heights(){boolean[] folds=new boolean[sections.size()];for(int i=0;i<folds.length;i++)folds[i]=sections.get(i).minimized;return displayed(bases(),folds);}
    private int above(int boundary){for(int i=boundary;i>=0;i--)if(!sections.get(i).minimized)return i;return -1;}
    private boolean isResizable(int boundary){return sections.size()==3&&!sections.get(boundary+1).minimized&&above(boundary)>=0;}
    void resizeBoundary(int boundary,int delta){
        if(!isResizable(boundary)||delta==0||total()<=0)return;int a=above(boundary),b=boundary+1;int[] base=bases();
        int min=Math.min(MIN_OPEN,total()/3);int d=Math.clamp(delta,min-base[a],base[b]-min);
        base[a]+=d;base[b]-=d;for(int i=0;i<3;i++)state.weights.put(sections.get(i).id,Math.max(.000001,base[i]/(double)total()));
        doLayout();repaint();
    }
    JComponent divider(int index){return bars[index];}
    @Override public void doLayout(){if(sections.size()!=3)return;int[] h=heights();int y=0;
        for(int i=0;i<3;i++){sections.get(i).setBounds(0,y,getWidth(),h[i]);sections.get(i).doLayout();y+=h[i];if(i<2){bars[i].setBounds(0,y,getWidth(),GAP);bars[i].setCursor(Cursor.getPredefinedCursor(isResizable(i)?Cursor.N_RESIZE_CURSOR:Cursor.DEFAULT_CURSOR));y+=GAP;}}
    }
}

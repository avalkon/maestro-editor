package com.digero.maestro.noteedit;

import java.awt.*;
import java.awt.event.*;
import java.util.HashSet;
import java.util.Set;
import javax.swing.*;

/** Modal capture keeps held chords out of the application's editing handlers. */
final class StudioShortcutCapture {
    private StudioShortcutCapture(){}
    static String capture(Component owner,String old,String trigger){
        boolean either=trigger==null;String initial=either?StudioShortcut.KEY:trigger;String[] capturedTrigger={initial};
        JDialog dialog=new JDialog(SwingUtilities.getWindowAncestor(owner),"Capture shortcut",Dialog.ModalityType.APPLICATION_MODAL);
        JLabel hint=new JLabel("<html>Hold the desired keys together"+(either?". Release to accept a keyboard chord, or click the capture area while holding keys.":initial.equals(StudioShortcut.KEY)?". Release to accept.":", then "+initial.toLowerCase()+" the capture area.")+"<br>Esc cancels; Space alone clears.</html>");
        JLabel area=new JLabel("Press keys here",SwingConstants.CENTER);area.setOpaque(true);area.setBackground(new Color(0x263746));area.setPreferredSize(new Dimension(420,92));
        JPanel panel=new JPanel(new BorderLayout(8,8));panel.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));panel.add(hint,BorderLayout.NORTH);panel.add(area);
        JTextField manual=new JTextField(old,22);manual.setToolTipText("Type a shortcut, for example Ctrl+H+Click; blank clears");
        JPanel south=new JPanel(new BorderLayout(4,5));south.add(manual,BorderLayout.NORTH);
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT));JButton apply=new JButton("Apply typed"),clear=new JButton("Clear"),cancel=new JButton("Cancel");buttons.add(apply);buttons.add(clear);buttons.add(cancel);south.add(buttons,BorderLayout.SOUTH);panel.add(south,BorderLayout.SOUTH);dialog.setContentPane(panel);
        String[] result={old};cancel.addActionListener(e->dialog.dispose());clear.addActionListener(e->{result[0]="";dialog.dispose();});
        Runnable typed=()->{try{String value=manual.getText().strip();var chord=StudioShortcut.parse(value);if(chord!=null&&trigger!=null&&!trigger.equals(chord.trigger()))throw new IllegalArgumentException("This gesture requires "+trigger);result[0]=chord==null?"":chord.text();dialog.dispose();}catch(IllegalArgumentException ex){JOptionPane.showMessageDialog(dialog,ex.getMessage(),"Invalid shortcut",JOptionPane.WARNING_MESSAGE);}};
        apply.addActionListener(e->typed.run());manual.addActionListener(e->typed.run());
        area.setFocusable(true);dialog.addWindowListener(new WindowAdapter(){public void windowOpened(WindowEvent e){area.requestFocusInWindow();}});
        Set<Integer> held=new HashSet<>(),largest=new HashSet<>();
        Runnable accept=()->{result[0]=new StudioShortcut(largest,capturedTrigger[0]).text();dialog.dispose();};
        KeyEventDispatcher dispatcher=e->{
            if(!dialog.isActive())return false;int code=e.getKeyCode();
            if(e.getID()==KeyEvent.KEY_PRESSED&&code==KeyEvent.VK_ESCAPE){dialog.dispose();return true;}
            if(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()==manual){held.clear();largest.clear();return false;}
            if(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JButton)return false;
            if(e.getID()==KeyEvent.KEY_PRESSED){
                if(code==KeyEvent.VK_ESCAPE){dialog.dispose();return true;}
                held.add(code);if(held.size()>=largest.size()){largest.clear();largest.addAll(held);}
                area.setText(new StudioShortcut(held,capturedTrigger[0]).text());
            }else if(e.getID()==KeyEvent.KEY_RELEASED){
                held.remove(code);
                if(held.isEmpty()){
                    if(largest.equals(Set.of(KeyEvent.VK_SPACE))){result[0]="";dialog.dispose();}
                    else if(initial.equals(StudioShortcut.KEY)&&!largest.isEmpty())accept.run();
                    else{largest.clear();area.setText("Hold keys and "+initial.toLowerCase());}
                }
            }return true;
        };
        MouseAdapter mouse=new MouseAdapter(){
            void store(){largest.clear();largest.addAll(held);if(either){if(held.isEmpty())return;capturedTrigger[0]=StudioShortcut.CLICK;}accept.run();}
            public void mousePressed(MouseEvent e){area.requestFocusInWindow();if((either||initial.equals(StudioShortcut.CLICK))&&SwingUtilities.isLeftMouseButton(e)||initial.equals(StudioShortcut.RIGHT)&&SwingUtilities.isRightMouseButton(e))store();}
            public void mouseDragged(MouseEvent e){if(initial.equals(StudioShortcut.DRAG))store();}
            public void mouseWheelMoved(MouseWheelEvent e){if(initial.equals(StudioShortcut.WHEEL))store();}
        };area.addMouseListener(mouse);area.addMouseMotionListener(mouse);area.addMouseWheelListener(mouse);
        var manager=KeyboardFocusManager.getCurrentKeyboardFocusManager();manager.addKeyEventDispatcher(dispatcher);
        try{dialog.pack();dialog.setLocationRelativeTo(owner);dialog.setVisible(true);}finally{manager.removeKeyEventDispatcher(dispatcher);dialog.dispose();}
        return result[0];
    }
}

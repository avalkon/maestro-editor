package com.digero.maestro.noteedit;

import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Preview and recover a copy. Only the selected candidate is decoded; stale
 * worker results never change the current selection. */
final class StudioProjectBrowser {
    record Choice(Path path,StudioProject project){}
    private record Entry(Path path,long time,String label){
        @Override public String toString(){return date(time)+"  ·  "+label;}
    }
    private static String label(Path p,boolean recovery){
        if(!recovery)return "Previous version";
        try{String origin=StudioRecovery.origin(p);if(!origin.isBlank())return Path.of(origin).getFileName().toString();}catch(InvalidPathException ignored){}
        return "Unsaved composition";
    }
    private static String date(long time){return time<=0?"Unknown date":DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()));}
    static String preview(Path path,StudioProject p,boolean recovery){
        long notes=0,clips=0;
        for(var t:p.tracks){clips+=t.clips.size();for(var c:t.clips)notes+=c.notes.size();}
        String original=recovery?StudioRecovery.origin(path):"";
        return p.title+"\n"+(!p.composer.isBlank()?"Composer: "+p.composer+"\n":"")
            +"\nSaved: "+date(StudioRecovery.modified(path))
            +"\n"+p.tracks.size()+" tracks · "+clips+" clips · "+notes+" notes"
            +"\n"+StudioStats.bars(p)+" bars · "+StudioStats.time(p.secondsAt(p.songEnd()))
            +"\n"+p.numerator+"/"+p.denominator+" initial meter"
            +"\n\n"+(recovery?"Original project: "+(original.isBlank()?"Unnamed or unavailable":original)+"\n\n":"")
            +"Snapshot: "+path+"\n\nOpens as an unsaved copy; the existing project is not overwritten.";
    }
    static Choice showDialog(Component parent,List<Path> paths,StudioRecovery recovery){
        boolean recovering=recovery!=null;
        JDialog dialog=new JDialog(SwingUtilities.getWindowAncestor(parent),recovering?"Recover autosave":"Restore project backup",Dialog.ModalityType.APPLICATION_MODAL);
        DefaultListModel<Entry> model=new DefaultListModel<>();
        for(Path p:paths)model.addElement(new Entry(p,StudioRecovery.modified(p),label(p,recovering)));
        JList<Entry> list=new JList<>(model);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JTextArea info=new JTextArea("Select a snapshot.",12,40);info.setEditable(false);info.setLineWrap(true);info.setWrapStyleWord(true);
        JButton open=new JButton("Open as copy"),close=new JButton("Cancel"),remove=new JButton("Discard snapshot…");open.setEnabled(false);remove.setEnabled(false);
        Choice[] selected={null},answer={null};
        list.addListSelectionListener(e->{
            if(e.getValueIsAdjusting())return;
            Entry entry=list.getSelectedValue();selected[0]=null;open.setEnabled(false);remove.setEnabled(recovering&&entry!=null);
            if(entry==null){info.setText("Select a snapshot.");return;}
            info.setText("Loading preview…");
            new SwingWorker<StudioProject,Void>(){
                protected StudioProject doInBackground()throws Exception{return StudioIO.open(entry.path);}
                protected void done(){
                    if(!dialog.isDisplayable()||list.getSelectedValue()!=entry)return;
                    try{var p=get();selected[0]=new Choice(entry.path,p);info.setText(preview(entry.path,p,recovering));open.setEnabled(true);}
                    catch(Exception ex){info.setText("This snapshot could not be read.\n\n"+(ex.getCause()==null?ex:ex.getCause()).getMessage());}
                    info.setCaretPosition(0);
                }
            }.execute();
        });
        open.addActionListener(e->{if(selected[0]!=null){answer[0]=selected[0];dialog.dispose();}});
        close.addActionListener(e->dialog.dispose());
        remove.addActionListener(e->{
            Entry entry=list.getSelectedValue();if(entry==null)return;
            if(JOptionPane.showConfirmDialog(dialog,"Permanently discard this recovery snapshot?\nThe original project file will not be touched.","Discard recovery snapshot",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
            try{recovery.removeCandidate(entry.path);int i=list.getSelectedIndex();model.remove(i);if(!model.isEmpty())list.setSelectedIndex(Math.min(i,model.size()-1));else dialog.dispose();}
            catch(Exception ex){JOptionPane.showMessageDialog(dialog,ex.getMessage(),"Cannot discard snapshot",JOptionPane.WARNING_MESSAGE);}
        });
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT));if(recovering)buttons.add(remove);buttons.add(open);buttons.add(close);
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(list),new JScrollPane(info));split.setResizeWeight(.40);split.setPreferredSize(new Dimension(820,330));
        dialog.add(split);dialog.add(buttons,BorderLayout.SOUTH);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);dialog.pack();dialog.setLocationRelativeTo(parent);dialog.getRootPane().setDefaultButton(open);
        if(!model.isEmpty())list.setSelectedIndex(0);dialog.setVisible(true);return answer[0];
    }
}

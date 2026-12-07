package com.digero.maestro.noteedit;

import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/** Search and preview both libraries together, without altering any project. */
final class StudioPhraseBrowser extends JPanel {
    record Row(int projectIndex,StudioPhraseLibrary.Entry personal,StudioPhrase phrase){
        boolean isPersonal(){return personal!=null;}
        @Override public String toString(){return phrase.name()+"  ·  "+phrase.notes().size()+" notes  ·  "+(isPersonal()?"Personal":"Project");}
    }
    final JTextField search=new JTextField(24);
    final JComboBox<String> scope=new JComboBox<>(new String[]{"All phrases","Project","Personal"});
    final DefaultListModel<Row> model=new DefaultListModel<>();
    final JList<Row> list=new JList<>(model);
    final Preview preview=new Preview();
    final JLabel info=new JLabel("Select a phrase");
    final List<Row> rows;
    StudioPhraseBrowser(List<StudioPhrase> project,List<StudioPhraseLibrary.Entry> personal,String warning){
        super(new BorderLayout(8,8));
        var data=new ArrayList<Row>();
        for(int i=0;i<project.size();i++)data.add(new Row(i,null,project.get(i)));
        for(var entry:personal)data.add(new Row(-1,entry,entry.phrase()));
        data.sort(Comparator.comparing(r->r.phrase().name(),String.CASE_INSENSITIVE_ORDER));rows=List.copyOf(data);
        var filter=new JPanel(new FlowLayout(FlowLayout.LEFT,5,0));filter.add(new JLabel("Search"));filter.add(search);filter.add(scope);add(filter,BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var details=new JPanel(new BorderLayout(4,4));details.add(info,BorderLayout.NORTH);details.add(preview,BorderLayout.CENTER);
        var split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(list),details);split.setResizeWeight(.5);split.setDividerLocation(320);add(split,BorderLayout.CENTER);
        if(!warning.isBlank()){var label=new JLabel(warning);label.setForeground(StudioFrame.GOLD);add(label,BorderLayout.SOUTH);}
        search.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){filter();}public void removeUpdate(DocumentEvent e){filter();}public void changedUpdate(DocumentEvent e){filter();}});
        scope.addActionListener(e->filter());list.addListSelectionListener(e->showSelection());setPreferredSize(new Dimension(690,330));filter();
    }
    void filter(){
        Row previous=list.getSelectedValue();model.clear();int source=scope.getSelectedIndex();
        for(var row:rows)if((source==0||source==2&&row.isPersonal()||source==1&&!row.isPersonal())&&StudioPhraseLibrary.matches(row.phrase(),search.getText()))model.addElement(row);
        if(previous!=null&&model.contains(previous))list.setSelectedValue(previous,true);else if(!model.isEmpty())list.setSelectedIndex(0);else showSelection();
    }
    Row selected(){return list.getSelectedValue();}
    void showSelection(){
        Row row=selected();preview.phrase=row==null?null:row.phrase();
        info.setText(row==null?"No matching phrases":String.format(Locale.ROOT,"%s · %d notes · %.2f quarter notes",row.isPersonal()?"Personal":"Project",row.phrase().notes().size(),row.phrase().length()/(double)StudioProject.PPQ));
        preview.repaint();
    }
    static final class Preview extends JComponent{
        StudioPhrase phrase;
        @Override protected void paintComponent(Graphics graphics){
            var g=(Graphics2D)graphics.create();int w=getWidth(),h=getHeight();g.setColor(StudioFrame.BG);g.fillRect(0,0,w,h);
            if(phrase!=null&&!phrase.notes().isEmpty()&&w>12&&h>12){
                int min=phrase.notes().stream().mapToInt(StudioPhrase.Note::pitch).min().orElse(0),max=phrase.notes().stream().mapToInt(StudioPhrase.Note::pitch).max().orElse(127);
                double row=(h-12.0)/(max-min+1);
                for(int p=min;p<=max;p++){g.setColor(p%12==0?StudioFrame.DIM:StudioFrame.LINE);int y=6+(int)((max-p)*row);g.drawLine(6,y,w-6,y);}
                for(var n:phrase.notes()){
                    int x=6+(int)((w-12.0)*n.start()/phrase.length()),end=6+(int)((w-12.0)*n.end()/phrase.length()),y=6+(int)((max-n.pitch())*row);
                    g.setColor(StudioFrame.ACCENT);g.fillRect(x,y+1,Math.max(1,end-x),Math.max(1,(int)row-2));
                }
            }else{g.setColor(StudioFrame.DIM);g.drawString("No notes to preview",12,24);}
            g.dispose();
        }
    }
}

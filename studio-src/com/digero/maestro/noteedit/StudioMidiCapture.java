package com.digero.maestro.noteedit;

import javax.sound.midi.ShortMessage;
import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/** Learn a stream rather than the first packet. Touch switches, knobs and
 * positions appear independently, and nothing is applied until confirmation. */
final class StudioMidiCapture extends JPanel {
    final StudioMidiPorts.Port port;
    final JComboBox<StudioMidiLearn.Target> target=new JComboBox<>(StudioMidiLearn.Target.values());
    record LayerDestination(String id,String label){public String toString(){return label;}}
    final JComboBox<LayerDestination> destinationSurface=new JComboBox<>();
    final JLabel destinationSurfaceLabel=new JLabel("Toggle layer on");
    final JSpinner slot=new JSpinner(new SpinnerNumberModel(0,0,64,1));
    final JCheckBox banked=new JCheckBox("Follow device bank (strip 1–8)");
    final JComboBox<StudioMidiLearn.Feedback> feedback=new JComboBox<>();
    final JComboBox<Object> mode=new JComboBox<>();
    final DefaultListModel<StudioMidiLearn.Candidate> model=new DefaultListModel<>();
    final JList<StudioMidiLearn.Candidate> list=new JList<>(model);
    final JLabel suggestion=new JLabel("Move the chosen hardware control.");
    final Map<StudioMidiLearn.Source,StudioMidiLearn.Candidate> candidates=new LinkedHashMap<>();
    final boolean output;
    boolean manual,refreshing;
    static final String AUTO="Auto (inspect both directions)";

    StudioMidiCapture(StudioMidiPorts.Port port,boolean output,StudioMidiLearn.Binding existing){this(port,output,existing,List.of(port));}
    StudioMidiCapture(StudioMidiPorts.Port port,boolean output,StudioMidiLearn.Binding existing,List<StudioMidiPorts.Port> surfaces){
        super(new BorderLayout(8,8));this.port=port;this.output=output;
        JPanel controls=new JPanel(new GridLayout(0,2,6,6));
        controls.add(new JLabel("Destination"));controls.add(target);
        destinationSurface.addItem(new LayerDestination("","This surface (default)"));
        for(var surface:surfaces)if(!surface.id().equals(port.id()))destinationSurface.addItem(new LayerDestination(surface.id(),surface.name()));
        if(existing!=null&&!existing.surfacePort().isEmpty()){
            int index=0;for(int i=1;i<destinationSurface.getItemCount();i++)if(destinationSurface.getItemAt(i).id().equals(existing.surfacePort())){index=i;break;}
            if(index==0){destinationSurface.addItem(new LayerDestination(existing.surfacePort(),"Disconnected: "+existing.surfacePort()));index=destinationSurface.getItemCount()-1;}
            destinationSurface.setSelectedIndex(index);
        }
        destinationSurface.setToolTipText("Choose which device changes between Mixer and Automation; the button and its LED stay on the sending device.");
        controls.add(destinationSurfaceLabel);controls.add(destinationSurface);
        controls.add(new JLabel("Track slot (0 = selected track)"));controls.add(slot);controls.add(new JLabel("Track addressing"));controls.add(banked);
        controls.add(new JLabel("Control encoding"));controls.add(mode);
        controls.add(new JLabel(output?"Hardware feedback (optional)":"Feedback (output not connected)"));controls.add(feedback);
        add(controls,BorderLayout.NORTH);
        JPanel middle=new JPanel(new BorderLayout(5,5));middle.add(new JLabel("<html>Move the fader across its range, turn a knob both ways, or press/release a button.<br>Choose the actual position or button message below, not its touch switch.</html>"),BorderLayout.NORTH);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);var scroll=new JScrollPane(list);scroll.setPreferredSize(new Dimension(570,170));middle.add(scroll);middle.add(suggestion,BorderLayout.SOUTH);add(middle);
        target.addActionListener(e->{updateModes();refreshList();});
        banked.addItemListener(e->{
            var model=(SpinnerNumberModel)slot.getModel();
            int n=(Integer)slot.getValue();if(banked.isSelected()){
                slot.setValue(Math.clamp(n,1,8));model.setMinimum(1);model.setMaximum(8);
            }else{model.setMinimum(0);model.setMaximum(64);}
        });
        mode.addActionListener(e->updateHint());
        list.addListSelectionListener(e->{if(!refreshing&&!e.getValueIsAdjusting()){manual=true;updateHint();}});
        if(existing!=null){
            target.setSelectedItem(existing.target());slot.setValue(existing.slot());banked.setSelected(existing.banked());updateModes();mode.setSelectedItem(existing.mode());
            candidates.put(existing.source(),new StudioMidiLearn.Candidate(existing.source()));refreshList();feedback.setSelectedItem(existing.output());
        }else updateModes();
        updateHint();
    }
    private StudioMidiLearn.Target selectedTarget(){return (StudioMidiLearn.Target)target.getSelectedItem();}
    private void updateModes(){
        Object previous=mode.getSelectedItem();mode.removeAllItems();boolean continuous=selectedTarget().continuous();slot.setEnabled(selectedTarget().track());banked.setEnabled(selectedTarget().track());destinationSurface.setEnabled(selectedTarget()==StudioMidiLearn.Target.AUTOMATION_LAYER);destinationSurfaceLabel.setEnabled(destinationSurface.isEnabled());
        if(continuous){if(!selectedTarget().jog())mode.addItem(AUTO);for(var m:StudioMidiLearn.Mode.values())if(m.relative()||!selectedTarget().jog()&&m.absolute())mode.addItem(m);}
        else {mode.addItem(StudioMidiLearn.Mode.BUTTON);if(!selectedTarget().jogPulse())mode.addItem(StudioMidiLearn.Mode.TOGGLE);}
        if(previous!=null)for(int i=0;i<mode.getItemCount();i++)if(previous.equals(mode.getItemAt(i))){mode.setSelectedIndex(i);break;}
        updateHint();
    }
    private boolean compatible(StudioMidiLearn.Source s){
        return selectedTarget().jog()?s.kind()==StudioMidiLearn.Kind.CC:selectedTarget().continuous()?s.kind()!=StudioMidiLearn.Kind.NOTE:s.kind()!=StudioMidiLearn.Kind.PITCH_BEND;
    }
    void accept(ShortMessage m){
        var source=StudioMidiLearn.source(port.id(),m);if(source==null)return;
        var touch=StudioMidiFeedback.touchedPosition(port.name(),source);
        // Factory CC touch switches are not positions. Note touch switches
        // remain visible for button learning (some factory B buttons overlap).
        if(touch!=null&&source.kind()==StudioMidiLearn.Kind.CC)return;
        if(candidates.size()>=128&&!candidates.containsKey(source))return;
        candidates.computeIfAbsent(source,StudioMidiLearn.Candidate::new).accept(StudioMidiLearn.raw(m));refreshList();
    }
    private void refreshList(){
        var selected=list.getSelectedValue();
        var sorted=candidates.values().stream().filter(c->compatible(c.source)).sorted(Comparator
            .<StudioMidiLearn.Candidate>comparingInt(c->c.values.cardinality()).reversed()
            .thenComparing(Comparator.comparingInt((StudioMidiLearn.Candidate c)->c.count).reversed())).toList();
        refreshing=true;try{
            model.clear();sorted.forEach(model::addElement);
            if(manual&&selected!=null&&sorted.contains(selected))list.setSelectedValue(selected,true);
            else if(!sorted.isEmpty())list.setSelectedIndex(0);
        }finally{refreshing=false;}updateHint();
    }
    private StudioMidiLearn.Mode selectedMode(){
        Object selected=mode.getSelectedItem();var c=list.getSelectedValue();
        return selected instanceof StudioMidiLearn.Mode m?m:c==null?StudioMidiLearn.Mode.ABSOLUTE:c.suggest();
    }
    private void updateHint(){
        var c=list.getSelectedValue();var m=selectedMode();
        Object previous=feedback.getSelectedItem();
        feedback.removeAllItems();feedback.addItem(StudioMidiLearn.Feedback.NONE);
        if(c!=null)for(var f:StudioMidiLearn.Feedback.values()){
            if(f==StudioMidiLearn.Feedback.NONE)continue;
            if(f==StudioMidiLearn.Feedback.MOTOR&&port.name().toLowerCase(Locale.ROOT).contains("nanokontrol"))continue;
            if(f==StudioMidiLearn.Feedback.MOTOR&&StudioMidiFeedback.xTouchFamily(port.name())&&!StudioMidiFeedback.hasFactoryTouch(port.name(),c.source))continue;
            if((f==StudioMidiLearn.Feedback.COMPACT_RING||f==StudioMidiLearn.Feedback.COMPACT_BUTTON)&&!StudioMidiFeedback.xTouch(port.name()))continue;
            try{new StudioMidiLearn.Binding(c.source,selectedTarget(),0,m,f);feedback.addItem(f);}catch(IllegalArgumentException ignored){}
        }
        for(int i=0;i<feedback.getItemCount();i++)if(feedback.getItemAt(i)==previous)feedback.setSelectedIndex(i);
        // Preserve a saved feedback preference while the output is disconnected.
        feedback.setEnabled(c!=null);
        suggestion.setText(c==null?"Waiting for compatible messages…":(AUTO.equals(mode.getSelectedItem())?"Detected: "+m+" — override if needed.":c.source.description()+" · value "+c.last));
    }
    StudioMidiLearn.Binding binding()throws Exception{
        var c=list.getSelectedValue();if(c==null)throw new IllegalArgumentException("Move or press the control, then select a received MIDI message.");
        slot.commitEdit();var t=selectedTarget();
        return new StudioMidiLearn.Binding(c.source,t,t.track()?(Integer)slot.getValue():0,selectedMode(),(StudioMidiLearn.Feedback)feedback.getSelectedItem(),t.track()&&banked.isSelected(),t==StudioMidiLearn.Target.AUTOMATION_LAYER?((LayerDestination)destinationSurface.getSelectedItem()).id():"");
    }
}

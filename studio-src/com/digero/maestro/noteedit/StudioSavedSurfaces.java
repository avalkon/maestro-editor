package com.digero.maestro.noteedit;

import java.util.*;
import java.util.function.Consumer;

/** Explicitly repair local MIDI endpoint identity changes, without inferring
 * hardware identity or sending output to an unconfirmed physical port.
 * All mutations are performed on the Swing event thread. */
final class StudioSavedSurfaces {
    record Entry(String id,String name,String state,String bank,int mappings,String output){
        @Override public String toString(){
            return name+" | "+state+" | "+bank+" | "+mappings+" learned | ID "+id;
        }
    }
    private final StudioMidiConnections saved;
    private final StudioMidiProfiles profiles;
    private final StudioMidiLearn learn;
    private final StudioMidiDisplay display;
    private final StudioMidiPorts ports;
    StudioSavedSurfaces(StudioMidiConnections saved,StudioMidiProfiles profiles,StudioMidiLearn learn,
                        StudioMidiDisplay display,StudioMidiPorts ports){
        this.saved=saved;this.profiles=profiles;this.learn=learn;this.display=display;this.ports=ports;
    }
    boolean keyboard(String id){
        var remembered=saved.get(id);var live=ports.get(id);
        return remembered!=null&&remembered.keyboard()||live!=null&&live.keyboard();
    }
    private Set<String> ids(){
        Set<String> ids=new LinkedHashSet<>();
        for(var live:ports.connections())if(!live.keyboard())ids.add(live.input().id());
        for(var remembered:saved.entries())if(!remembered.keyboard())ids.add(remembered.inputId());
        ids.addAll(profiles.configuredPorts());ids.addAll(display.configuredPorts());
        for(var b:learn.bindings.values()){
            ids.add(b.source().port());if(!b.surfacePort().isEmpty())ids.add(b.surfacePort());
        }
        ids.removeIf(this::keyboard);return ids;
    }
    private static boolean available(List<StudioMidiPorts.Port> endpoints,String id,String name){
        return endpoints.stream().anyMatch(p->p.id().equals(id)&&p.name().equals(name));
    }
    List<Entry> entries(List<StudioMidiPorts.Port> inputs,List<StudioMidiPorts.Port> outputs){
        var list=new ArrayList<Entry>();
        for(String id:ids()){
            var old=saved.get(id);var live=ports.get(id);var profile=profiles.config(id);
            String name=old!=null?old.inputName():live!=null?live.input().name():inputs.stream().filter(p->p.id().equals(id)).map(StudioMidiPorts.Port::name).findFirst().orElse(profile.type()==StudioMidiProfiles.Type.NONE?"Saved custom surface":profile.type().toString());
            String outId=old!=null?old.outputId():live!=null&&live.output()!=null?live.output().id():"";
            String outName=old!=null?old.outputName():live!=null&&live.output()!=null?live.output().name():"";
            boolean present=old!=null||live!=null?available(inputs,id,name):inputs.stream().anyMatch(p->p.id().equals(id));
            String state=!present?"Missing input":!outId.isEmpty()&&!available(outputs,outId,outName)?"Missing feedback output":live==null?"Available / disconnected":"Connected";
            int mappings=(int)learn.bindings.values().stream().filter(b->b.source().port().equals(id)).count();
            String bank=profile.type()==StudioMidiProfiles.Type.NONE?"Custom / no preset":"Bank "+profile.order()+" · "+profile.type();
            list.add(new Entry(id,name,state,bank,mappings,outName.isEmpty()?"None":outName));
        }
        list.sort(Comparator.comparing(Entry::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id));
        return List.copyOf(list);
    }
    /** A remembered connection alone is not a conflicting destination setup. */
    boolean hasSettings(String id){
        return profiles.enabled(id)||display.configured(id)||learn.bindings.values().stream().anyMatch(b->b.source().port().equals(id));
    }
    private void requireSurface(String id){
        if(keyboard(id)||!ids().contains(id))throw new IllegalArgumentException("Select a saved control surface, not a musical keyboard.");
    }
    private static StudioMidiLearn.Binding remap(StudioMidiLearn.Binding b,String old,String next){
        var s=b.source();
        if(s.port().equals(old))s=new StudioMidiLearn.Source(next,s.kind(),s.channel(),s.number());
        String destination=b.surfacePort().equals(old)?next:b.surfacePort();
        return new StudioMidiLearn.Binding(s,b.target(),b.slot(),b.mode(),b.output(),b.banked(),destination);
    }
    private Set<StudioMidiLearn.Source> applyMappings(List<StudioMidiLearn.Binding> next){
        Map<StudioMidiLearn.Source,StudioMidiLearn.Binding> proposed=new LinkedHashMap<>();
        for(var b:next)if(proposed.put(b.source(),b)!=null)throw new IllegalArgumentException("Duplicate MIDI mapping after reassignment.");
        Set<StudioMidiLearn.Source> changed=new LinkedHashSet<>();
        for(var b:List.copyOf(learn.bindings.values()))if(!b.equals(proposed.get(b.source()))){changed.add(b.source());learn.clear(b.source());}
        for(var b:next)if(!b.equals(learn.bindings.get(b.source()))){changed.add(b.source());learn.bind(b);}
        if(!changed.isEmpty())learn.save();
        return changed;
    }
    private void removeProfile(String id){
        if(profiles.enabled(id))profiles.configure(id,new StudioMidiProfiles.Config(StudioMidiProfiles.Type.NONE,1,StudioMidiLearn.Mode.ABSOLUTE,false,false,false,false));
    }
    /** Open the selected physical input/output before moving persistent settings.
     * If the old live device is disconnected and opening fails, its saved setup
     * remains intact and can be retried. No output is selected automatically. */
    Set<StudioMidiLearn.Source> reassign(String old,StudioMidiPorts.Port input,StudioMidiPorts.Port output,
                                          boolean replaceDestination,Consumer<StudioMidiPorts.Event> listener)throws javax.sound.midi.MidiUnavailableException{
        requireSurface(old);Objects.requireNonNull(input);String next=input.id();
        if(keyboard(next))throw new IllegalArgumentException("That input is reserved for the musical keyboard.");
        boolean same=old.equals(next);
        if(!same&&hasSettings(next)&&!replaceDestination)
            throw new IllegalArgumentException("The replacement input has its own saved settings. Confirm replacement or choose another input.");
        // Validate all rewritten mappings before opening endpoints or changing preferences.
        var bindings=new ArrayList<StudioMidiLearn.Binding>();var sources=new HashSet<StudioMidiLearn.Source>();
        for(var b:learn.bindings.values()){
            if(!same&&b.source().port().equals(next))continue;
            var moved=same?b:remap(b,old,next);
            if(!sources.add(moved.source()))throw new IllegalArgumentException("Duplicate MIDI mapping after reassignment.");
            bindings.add(moved);
        }
        if(output!=null){
            for(var c:ports.connections())if(!c.input().id().equals(old)&&!c.input().id().equals(next)&&c.output()!=null&&c.output().id().equals(output.id()))
                throw new IllegalArgumentException("That feedback output is already paired with another connected surface.");
            for(var c:saved.entries())if(!c.inputId().equals(old)&&!c.inputId().equals(next)&&c.outputId().equals(output.id()))
                throw new IllegalArgumentException("That feedback output is reserved by another saved surface. Reassign or forget that surface first.");
        }
        var profile=profiles.config(old);boolean manualDisplay=display.configured(old);var displayConfig=display.config(old);
        // Release a stale handle first: it may still own the driver's only
        // transmitter or the output that the user explicitly selected.
        ports.disconnect(old);
        ports.connect(input,output,false,listener);
        if(same){saved.remember(input,output,false);return Set.of();}
        removeProfile(next);removeProfile(old);
        if(profile.type()!=StudioMidiProfiles.Type.NONE)profiles.configure(next,profile);
        Set<StudioMidiLearn.Source> changed=applyMappings(bindings);
        display.forget(next);display.forget(old);
        if(manualDisplay)display.configure(next,displayConfig);
        saved.forget(old);saved.remember(input,output,false);
        return changed;
    }
    /** Permanent, explicit removal includes cross-surface layer commands whose
     * destination no longer exists. Other profiles and mappings are preserved. */
    Set<StudioMidiLearn.Source> forget(String id){
        requireSurface(id);
        ports.disconnect(id);saved.forget(id);removeProfile(id);display.forget(id);
        return applyMappings(learn.bindings.values().stream().filter(b->!b.source().port().equals(id)&&!b.surfacePort().equals(id)).toList());
    }
}

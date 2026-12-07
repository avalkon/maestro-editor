package com.digero.maestro.noteedit;

import javax.sound.midi.MidiUnavailableException;
import java.util.*;
import static com.digero.maestro.noteedit.StudioMidiSurfaceRegression.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Target.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Kind.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Mode.*;

public class StudioSavedSurfacesRegression {
    private static StudioMidiPorts.Port port(String id,String name,Device device){
        return new StudioMidiPorts.Port(id,name,device.info);
    }
    private static StudioMidiProfiles.Config preset(StudioMidiProfiles.Type type,int order){
        return new StudioMidiProfiles.Config(type,order,SIGNED_PITCH_BEND,true,true,true,true,
            StudioMidiProfiles.CompactEncoder.JOG_BEATS);
    }
    private static StudioMidiLearn.Binding layer(String owner,String target,int note){
        return new StudioMidiLearn.Binding(new StudioMidiLearn.Source(owner,NOTE,0,note),AUTOMATION_LAYER,0,BUTTON,
            StudioMidiLearn.Feedback.MC_BUTTON,false,target);
    }
    private static void reject(Runnable action,String reason){
        try{action.run();throw new AssertionError(reason);}catch(IllegalArgumentException expected){}
    }
    static void migrateAndForget()throws Exception{
        var prefs=StudioTestPreferences.fresh();var saved=new StudioMidiConnections(prefs);
        var profiles=new StudioMidiProfiles(prefs);var learn=new StudioMidiLearn(prefs);var display=new StudioMidiDisplay(prefs);
        Device oldDev=new Device("Compact old"),newDev=new Device("Compact new"),newOutput=new Device("Compact feedback"),
            extDev=new Device("Extender"),keyboardDev=new Device("Keyboard"),badDev=new Device("bad");
        var old=port("old","X-Touch Compact hw:20",oldDev);var current=port("new","X-Touch Compact hw:24",newDev);
        var feedback=port("out","X-Touch Compact output hw:24",newOutput);var other=port("ext","Extender",extDev);
        var keyboard=port("keys","Keyboard",keyboardDev);var bad=port("unavailable","Unavailable output",badDev);
        var oldConfig=preset(StudioMidiProfiles.Type.COMPACT_MC,1);
        var extConfig=preset(StudioMidiProfiles.Type.EXTENDER_MC,2);
        var accidental=preset(StudioMidiProfiles.Type.NANO_MC,3);
        profiles.configure(old.id(),oldConfig);profiles.configure(other.id(),extConfig);
        saved.remember(old,old,false);saved.remember(other,other,false);saved.remember(keyboard,null,true);
        var oldMapping=new StudioMidiLearn.Binding(new StudioMidiLearn.Source(old.id(),PITCH_BEND,0,0),LEVEL,2,SIGNED_PITCH_BEND,
            StudioMidiLearn.Feedback.MOTOR,true);
        var inbound=layer(other.id(),old.id(),75);var outbound=layer(old.id(),other.id(),74);
        var unrelated=layer(other.id(),"",76);
        learn.bind(oldMapping);learn.bind(inbound);learn.bind(outbound);learn.bind(unrelated);learn.save();
        var labelConfig=new StudioMidiDisplay.Config(StudioMidiDisplay.Mode.MCU,5);display.configure(old.id(),labelConfig);
        var events=new ArrayList<StudioMidiPorts.Event>();
        var devices=Map.of(old.id(),oldDev,current.id(),newDev,feedback.id(),newOutput,other.id(),extDev,keyboard.id(),keyboardDev);
        try(var ports=new StudioMidiPorts(p->{var d=devices.get(p.id());if(d==null)throw new MidiUnavailableException("Endpoint gone");return d;})){
            var manager=new StudioSavedSurfaces(saved,profiles,learn,display,ports);
            ports.connect(other,other,false,events::add);ports.connect(keyboard,null,true,events::add);
            // A restarted machine no longer lists the old ALSA endpoint.
            var listed=manager.entries(List.of(current,other,keyboard),List.of(feedback,other));
            check(listed.size()==2&&listed.stream().noneMatch(e->e.id().equals(keyboard.id())),"Saved manager excludes keyboard");
            var missing=listed.stream().filter(e->e.id().equals(old.id())).findFirst().orElseThrow();
            check(missing.name().equals(old.name())&&missing.state().equals("Missing input")&&missing.bank().startsWith("Bank 1"),"Missing old ID remains discoverable with saved name and bank");
            check(profiles.availableOrder(current.id())==3,"Original bug reproduced: missing profile reserves bank 1");
            ports.connect(current,null,false,events::add);saved.remember(current,null,false);
            check(!manager.hasSettings(current.id()),"An already connected unconfigured replacement is not a settings conflict");
            profiles.configure(current.id(),accidental);
            var discarded=new StudioMidiLearn.Binding(new StudioMidiLearn.Source(current.id(),CC,0,5),PAN,1,ABSOLUTE,StudioMidiLearn.Feedback.NONE);
            learn.bind(discarded);learn.save();display.configure(current.id(),new StudioMidiDisplay.Config(StudioMidiDisplay.Mode.EXTENDER,9));
            // Explicit consent is required before overwriting an existing destination configuration.
            try{manager.reassign(old.id(),current,feedback,false,events::add);throw new AssertionError("Destination settings overwritten without consent");}
            catch(IllegalArgumentException expected){}
            check(profiles.config(old.id()).equals(oldConfig)&&profiles.config(current.id()).equals(accidental)&&learn.bindings.containsKey(discarded.source()),"Conflict leaves both configurations intact");
            try{manager.reassign(old.id(),keyboard,null,true,events::add);throw new AssertionError("Keyboard used as replacement");}
            catch(IllegalArgumentException expected){}
            try{manager.reassign(old.id(),current,other,true,events::add);throw new AssertionError("Output assigned to another surface was reused");}
            catch(IllegalArgumentException expected){}
            try{manager.reassign(old.id(),current,bad,true,events::add);throw new AssertionError("Unavailable feedback opened");}
            catch(MidiUnavailableException expected){}
            check(profiles.config(old.id()).equals(oldConfig)&&profiles.config(current.id()).equals(accidental)&&saved.get(old.id())!=null&&ports.get(current.id()).output()==null,"Failed opening leaves saved profiles and existing replacement connection intact");

            var changed=manager.reassign(old.id(),current,feedback,true,events::add);
            check(!profiles.enabled(old.id())&&profiles.config(current.id()).equals(oldConfig)&&profiles.config(other.id()).equals(extConfig),"Move profile and exact bank/encoding/settings; keep unrelated profile");
            check(profiles.firstTrack(current.id())==1&&profiles.firstTrack(other.id())==9&&profiles.width()==16,"No ghost bank, existing two-device width preserved");
            var movedSource=new StudioMidiLearn.Source(current.id(),PITCH_BEND,0,0);
            var moved=learn.bindings.get(movedSource);
            check(moved!=null&&moved.target()==LEVEL&&moved.slot()==2&&moved.mode()==SIGNED_PITCH_BEND&&moved.feedback()&&moved.banked(),"Migrate learned bank-aware motor binding intact");
            check(learn.bindings.get(inbound.source()).layerPort().equals(current.id())&&changed.contains(inbound.source()),"Retarget other surface's layer command");
            check(learn.bindings.get(new StudioMidiLearn.Source(current.id(),NOTE,0,74)).layerPort().equals(other.id())&&learn.bindings.get(unrelated.source())==unrelated,"Preserve outbound cross-surface and unrelated mappings");
            check(!learn.bindings.containsKey(oldMapping.source())&&!learn.bindings.containsKey(discarded.source())&&!display.configured(old.id())&&display.config(current.id()).equals(labelConfig),"Remove obsolete ID and explicitly replaced destination settings");
            check(saved.get(old.id())==null&&saved.get(current.id()).outputId().equals(feedback.id())&&ports.get(current.id()).output().id().equals(feedback.id()),"Save current endpoints and exact selected feedback");
            check(ports.send(current.id(),bend(0,8192))&&newOutput.received.size()==1&&extDev.received.isEmpty()&&keyboardDev.received.isEmpty(),"Motor packet only to selected replacement output");
            check(manager.entries(List.of(current,other,keyboard),List.of(feedback,other)).stream().noneMatch(e->e.id().equals(old.id())),"Old ID removed from manager");

            var persisted=new StudioMidiConnections(prefs);var persistedProfiles=new StudioMidiProfiles(prefs);var persistedLearn=new StudioMidiLearn(prefs);
            check(persisted.get(old.id())==null&&persisted.get(current.id()).outputId().equals(feedback.id())&&persistedProfiles.config(current.id()).equals(oldConfig)&&persistedLearn.bindings.get(movedSource).equals(moved),"Migration persists across restart");
            check(new StudioMidiDisplay(prefs).config(current.id()).equals(labelConfig),"Display settings persist across restart");
            // Reconnect the same ID, explicitly selecting input only; don't guess its previous output.
            manager.reassign(current.id(),current,null,false,events::add);
            check(ports.get(current.id()).output()==null&&!ports.send(current.id(),bend(0,8192))&&saved.get(current.id()).outputId().isEmpty()&&profiles.config(current.id()).equals(oldConfig),"Reconnect same ID with no feedback and intact setup");

            reject(()->manager.forget(keyboard.id()),"Keyboard deleted via surface manager");
            manager.forget(current.id());
            check(!profiles.enabled(current.id())&&profiles.availableOrder("spare")==1&&saved.get(current.id())==null&&ports.get(current.id())==null,"Forget releases bank 1 and disconnects");
            check(!learn.bindings.containsKey(movedSource)&&!learn.bindings.containsKey(inbound.source())&&learn.bindings.get(unrelated.source())==unrelated,"Forget removes owner and dangling layer targets only");
            check(!display.configured(current.id())&&profiles.config(other.id()).equals(extConfig)&&ports.hasKeyboard()&&ports.get(other.id())!=null,"Forget leaves other devices and keyboard untouched");
            check(new StudioMidiConnections(prefs).get(current.id())==null&&!new StudioMidiProfiles(prefs).enabled(current.id())&&!new StudioMidiDisplay(prefs).configured(current.id()),"Forget persists");
        }
    }
    static void staleHandleAndOrphans()throws Exception{
        var prefs=StudioTestPreferences.fresh();var saved=new StudioMidiConnections(prefs);
        var profiles=new StudioMidiProfiles(prefs);var learn=new StudioMidiLearn(prefs);var display=new StudioMidiDisplay(prefs);
        Device oldDev=new Device("Old"),newDev=new Device("New");var old=port("old","old device",oldDev);var current=port("new","new device",newDev);
        var invalid=port("bad","failed device",new Device("bad"));var config=preset(StudioMidiProfiles.Type.COMPACT_MC,1);
        saved.remember(old,old,false);profiles.configure(old.id(),config);
        profiles.configure("profile-only",preset(StudioMidiProfiles.Type.NANO_CC,2));
        learn.bind(layer("map-only","",42));learn.save();
        display.configure("display-only",new StudioMidiDisplay.Config(StudioMidiDisplay.Mode.MCU,4));
        var events=new ArrayList<StudioMidiPorts.Event>();
        try(var ports=new StudioMidiPorts(p->{if(p.id().equals(old.id()))return oldDev;if(p.id().equals(current.id()))return newDev;throw new MidiUnavailableException("gone");})){
            var manager=new StudioSavedSurfaces(saved,profiles,learn,display,ports);
            ports.connect(old,old,false,events::add);oldDev.send(note(0,24,127));var queued=events.getFirst();
            check(manager.entries(List.of(current),List.of(current)).size()==4,"List includes stale live connection and profile-, mapping-, display-only orphans");
            try{manager.reassign(old.id(),invalid,null,false,events::add);throw new AssertionError("Unavailable endpoint connected");}
            catch(MidiUnavailableException expected){}
            check(saved.get(old.id())!=null&&profiles.config(old.id()).equals(config)&&!ports.active(queued)&&!oldDev.isOpen(),"Stale handle released, failed open preserves setup and rejects queued old events");
            manager.reassign(old.id(),current,current,false,events::add);
            check(ports.get(current.id())!=null&&profiles.config(current.id()).equals(config)&&saved.get(old.id())==null,"Retry moves saved setup to current controller");
            manager.forget("profile-only");manager.forget("map-only");manager.forget("display-only");
            check(manager.entries(List.of(current),List.of(current)).size()==1,"Obsolete settings deletable even with no saved connection");
            var touch=new StudioMidiFeedback();var oldFader=new StudioMidiLearn.Source(old.id(),PITCH_BEND,0,0);
            var newFader=new StudioMidiLearn.Source(current.id(),PITCH_BEND,0,0);
            touch.touch(oldFader,true,1);check(touch.anyTouched()&&!touch.anyTouchedExcept(old.id()),"Missing port touch can be cleared by explicit repair");
            touch.touch(newFader,true,2);check(touch.anyTouchedExcept(old.id()),"Other connected touched fader still blocks repair");
        }
    }
    public static void main(String[] args)throws Exception{
        migrateAndForget();staleHandleAndOrphans();
        System.out.println("PASS: changed MIDI endpoint IDs, explicit reassign/forget, preserved banks and mappings, cross-surface targets, output isolation, conflict and failure safety, orphan cleanup and persisted restore.");
    }
}

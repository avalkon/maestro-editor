package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

/** Physical MIDI inputs and optional, explicitly paired feedback outputs.
 * The musical keyboard is independent from any number of control surfaces. */
final class StudioMidiPorts implements AutoCloseable {
    record Port(String id,String name,MidiDevice.Info info) {
        @Override public String toString(){return name;}
    }
    record Event(Port port,boolean keyboard,ShortMessage message,long generation){}
    record Connection(Port input,Port output,boolean keyboard,long generation,
                      MidiDevice inputDevice,MidiDevice outputDevice,Transmitter transmitter,Receiver receiver){}
    private final Map<String,Connection> connections=new LinkedHashMap<>();
    private final IdentityHashMap<MidiDevice,Integer> devices=new IdentityHashMap<>();
    private long generation;
    @FunctionalInterface interface Provider {MidiDevice get(Port port)throws MidiUnavailableException;}
    private final Provider provider;
    StudioMidiPorts(){this(p->MidiSystem.getMidiDevice(p.info()));}
    StudioMidiPorts(Provider provider){this.provider=provider;}

    static List<Port> ports(boolean input){
        List<Port> result=new ArrayList<>();
        Map<String,Integer> instances=new HashMap<>();
        for(var info:MidiSystem.getMidiDeviceInfo())try{
            var d=MidiSystem.getMidiDevice(info);
            if(d instanceof Sequencer||d instanceof Synthesizer)continue;
            // Count identical endpoints before capability filtering, so input and
            // output views use the same ID for a duplex Java Sound device.
            String signature=String.join("\u001f",info.getName(),info.getVendor(),info.getDescription(),info.getVersion());
            int instance=instances.merge(signature,1,Integer::sum);
            if(input?d.getMaxTransmitters()==0:d.getMaxReceivers()==0)continue;
            String id=UUID.nameUUIDFromBytes(signature.getBytes(StandardCharsets.UTF_8))+"-"+instance;
            result.add(new Port(id,info.getName()+" · "+info.getDescription()+" ["+instance+"]",info));
        }catch(MidiUnavailableException ignored){}
        return List.copyOf(result);
    }
    List<Connection> connections(){return List.copyOf(connections.values());}
    Connection keyboard(){return connections.values().stream().filter(Connection::keyboard).findFirst().orElse(null);}
    Connection get(String port){return connections.get(port);}
    boolean active(Event event){var c=get(event.port.id);return c!=null&&c.generation==event.generation;}
    boolean hasKeyboard(){var c=keyboard();return c!=null&&c.inputDevice.isOpen();}
    boolean hasSurfaces(){return connections.values().stream().anyMatch(c->!c.keyboard&&c.inputDevice.isOpen());}
    private MidiDevice acquire(Port port)throws MidiUnavailableException{
        var device=provider.get(port);
        if(!devices.containsKey(device))device.open();
        devices.merge(device,1,Integer::sum);return device;
    }
    private void release(MidiDevice device){
        if(device==null)return;Integer count=devices.get(device);
        if(count==null)return;if(count<=1){devices.remove(device);device.close();}else devices.put(device,count-1);
    }
    void connect(Port input,Port output,boolean keyboard,Consumer<Event> listener)throws MidiUnavailableException{
        Objects.requireNonNull(input);Objects.requireNonNull(listener);
        if(keyboard&&output!=null)throw new IllegalArgumentException("Keyboard input cannot have a motor feedback output");
        var existing=get(input.id);
        if(existing!=null&&existing.keyboard!=keyboard)throw new IllegalArgumentException("That input is already connected in a different role. Disconnect it first.");
        if(output!=null&&connections.values().stream().anyMatch(c->!c.input.id.equals(input.id)&&c.output!=null&&c.output.id.equals(output.id)))
            throw new IllegalArgumentException("That feedback output is already assigned to another surface.");
        if(existing!=null){
            // Re-pair just the output, keeping the existing input transmitter.
            // Some drivers allow only one transmitter per port.
            if(Objects.equals(existing.output==null?null:existing.output.id,output==null?null:output.id))return;
            MidiDevice out=null;Receiver rx=null;
            try{
                if(output!=null){out=acquire(output);rx=out.getReceiver();}
                if(existing.receiver!=null)existing.receiver.close();release(existing.outputDevice);
                connections.put(input.id,new Connection(input,output,keyboard,existing.generation,existing.inputDevice,out,existing.transmitter,rx));
            }catch(Exception ex){if(rx!=null)rx.close();release(out);if(ex instanceof MidiUnavailableException unavailable)throw unavailable;throw ex;}
            return;
        }
        MidiDevice in=null,out=null;Transmitter tx=null;Receiver rx=null;
        long serial=++generation;
        try{
            // Open new endpoints before replacing the prior connection. A failure
            // leaves other inputs, including the musical keyboard, untouched.
            in=acquire(input);tx=in.getTransmitter();
            if(output!=null){out=acquire(output);rx=out.getReceiver();}
            tx.setReceiver(new Receiver(){
                public void send(MidiMessage m,long timestamp){if(m instanceof ShortMessage s)listener.accept(new Event(input,keyboard,(ShortMessage)s.clone(),serial));}
                public void close(){}
            });
            if(keyboard){var old=keyboard();if(old!=null)disconnect(old.input.id);}
            else disconnect(input.id);
            connections.put(input.id,new Connection(input,output,keyboard,serial,in,out,tx,rx));
        }catch(Exception ex){
            if(tx!=null)tx.close();if(rx!=null)rx.close();release(out);release(in);
            if(ex instanceof MidiUnavailableException unavailable)throw unavailable;
            throw ex;
        }
    }
    void disconnect(String id){
        var c=connections.remove(id);if(c==null)return;
        c.transmitter.close();if(c.receiver!=null)c.receiver.close();release(c.outputDevice);release(c.inputDevice);
    }
    boolean send(String inputId,MidiMessage message){
        var c=get(inputId);if(c==null||c.receiver==null)return false;
        try{c.receiver.send(message,-1);return true;}catch(RuntimeException e){return false;}
    }
    @Override public void close(){for(var id:List.copyOf(connections.keySet()))disconnect(id);}
}

package com.digero.maestro.noteedit;

import javax.sound.midi.ShortMessage;
import javax.sound.midi.MidiMessage;
import java.util.*;

/** Bounded, copyable log of input packets; never stores MIDI note data in a project. */
final class StudioMidiMonitor {
    private final ArrayDeque<String> lines=new ArrayDeque<>(),faderLines=new ArrayDeque<>();
    private final long started=System.nanoTime();
    private Runnable changed=()->{};
    void changed(Runnable action){changed=action==null?()->{}:action;}
    void accept(String port,boolean keyboard,ShortMessage m){append(port,keyboard?"Keyboard":"Surface",m);}
    void output(String port,ShortMessage m){append(port,"Output",m);}
    void output(String port,MidiMessage m,String description){append(port,"Output",m,description);}
    private void append(String port,String role,ShortMessage m){
        var source=StudioMidiLearn.source(port,m);String desc=source==null?"Other":source.description()+" = "+StudioMidiLearn.raw(m);
        append(port,role,m,desc);
    }
    private void append(String port,String role,MidiMessage m,String desc){
        String bytes=HexFormat.ofDelimiter(" ").withUpperCase().formatHex(m.getMessage());
        lines.addLast(String.format(Locale.ROOT,"%8.3f  %-8s  %s  |  %s  |  %s",(System.nanoTime()-started)/1e9,role,port,bytes,desc));
        if(lines.size()>2000)lines.removeFirst();changed.run();
    }
    void fader(String port,String direction,ShortMessage packet,long tick,String decision){
        fader(port,direction,packet,tick,decision,System.nanoTime());
    }
    /** Input time is captured on the MIDI receiver thread, before Swing queues
     * the event. Separate arrival time from UI processing latency. */
    void fader(String port,String direction,ShortMessage packet,long tick,String decision,long observedAt){
        String delay=direction.equals("IN")?String.format(Locale.ROOT,"  |  UI delay %.1f ms",Math.max(0,System.nanoTime()-observedAt)/1e6):"";
        faderLines.addLast(String.format(Locale.ROOT,"%8.3f  %-4s  %s  |  %s  |  tick %d  |  %s%s",(observedAt-started)/1e9,direction,port,HexFormat.ofDelimiter(" ").withUpperCase().formatHex(packet.getMessage()),tick,decision,delay));
        if(faderLines.size()>8000)faderLines.removeFirst();changed.run();
    }
    String faderText(){return String.join("\n",faderLines);}
    String text(){return String.join("\n",lines);}
    void clear(){lines.clear();faderLines.clear();changed.run();}
}

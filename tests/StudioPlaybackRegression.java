package com.digero.maestro.noteedit;
import javax.sound.midi.*;
import com.digero.common.abc.LotroInstrument;
import java.util.*;
import java.util.concurrent.*;
public class StudioPlaybackRegression {
    public static void main(String[] args)throws Exception {
        var p=StudioProject.blank();var t=p.tracks.getFirst();var c=t.clips.getFirst();
        c.end=240;c.notes.add(EditableNote.create(60,87,0,0,120));t.pan=19;t.level=92;p.masterLevel=80;
        var seq=StudioIO.sequence(p,false,false,false);
        var seen=new CopyOnWriteArrayList<ShortMessage>();
        try(var player=MidiSystem.getSequencer(false)){
            player.open();player.setSequence(seq);player.getTransmitter().setReceiver(new Receiver(){
                public void send(MidiMessage msg,long timestamp){if(msg instanceof ShortMessage s)seen.add((ShortMessage)s.clone());}
                public void close(){}
            });
            player.start();long end=System.nanoTime()+2_000_000_000L;while(player.isRunning()&&System.nanoTime()<end)Thread.sleep(10);
            player.stop();
        }
        if(seen.stream().noneMatch(m->m.getCommand()==ShortMessage.NOTE_ON&&m.getData1()==60&&m.getData2()==87))throw new AssertionError("Note-on not dispatched");
        if(seen.stream().noneMatch(m->m.getCommand()==ShortMessage.NOTE_OFF&&m.getData1()==60))throw new AssertionError("Note-off not dispatched");
        if(seen.stream().noneMatch(m->m.getCommand()==ShortMessage.CONTROL_CHANGE&&m.getData1()==10&&m.getData2()==19))throw new AssertionError("Pan not dispatched");
        if(seen.stream().noneMatch(m->m.getCommand()==ShortMessage.CONTROL_CHANGE&&m.getData1()==7&&m.getData2()==74))throw new AssertionError("Master scaling not dispatched");
        System.out.println("PASS: timed Java MIDI sequencer playback to a test receiver (note-on/off, pan and master-adjusted level).");
        t.lotro=LotroInstrument.BASIC_HARP.name();
        seen.clear();
        try(var player=MidiSystem.getSequencer(false)){
            player.open();player.setSequence(StudioIO.sequence(p,false,true,true));
            Receiver sink=new Receiver(){
                public void send(MidiMessage msg,long timestamp){if(msg instanceof ShortMessage s)seen.add((ShortMessage)s.clone());}
                public void close(){}
            };
            player.getTransmitter().setReceiver(new Receiver(){
                public void send(MidiMessage msg,long timestamp){StudioRingOut.send(sink,msg,timestamp,
                    msg instanceof ShortMessage s&&s.getChannel()==0?LotroInstrument.BASIC_HARP:null,true);}
                public void close(){}
            });
            player.start();long end=System.nanoTime()+2_000_000_000L;
            while(player.isRunning()&&System.nanoTime()<end)Thread.sleep(10);
            if(player.isRunning())throw new AssertionError("Sequencer did not finish");
            if(seen.stream().noneMatch(m->m.getCommand()==ShortMessage.NOTE_ON&&m.getData1()==60&&m.getData2()==87))
                throw new AssertionError("One-shot note-on not dispatched");
            if(seen.stream().anyMatch(m->m.getChannel()==0&&(m.getCommand()==ShortMessage.NOTE_OFF
                ||m.getCommand()==ShortMessage.NOTE_ON&&m.getData2()==0
                ||m.getCommand()==ShortMessage.CONTROL_CHANGE&&(m.getData1()==123||m.getData1()==120))))
                throw new AssertionError("Natural sequencer end terminated one-shot");
        }
        System.out.println("PASS: real sequencer short note and natural end preserved one-shot playback.");
    }
}

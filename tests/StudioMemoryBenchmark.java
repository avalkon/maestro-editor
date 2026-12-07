package com.digero.maestro.noteedit;

import com.digero.common.abc.LotroInstrument;
import javax.sound.midi.*;
import javax.sound.sampled.AudioInputStream;
import java.io.File;
import java.util.*;
import java.util.concurrent.locks.LockSupport;

/** Optional real-SoundFont, real-time sequencer memory diagnostic, without an
 * audio device or Swing. Explicit GC occurs only at measurement boundaries,
 * never in production playback. Compare both live and JVM committed heap. */
public final class StudioMemoryBenchmark {
    static void measure(String point)throws InterruptedException{
        var runtime=Runtime.getRuntime();long before=runtime.totalMemory()-runtime.freeMemory();
        System.gc();Thread.sleep(200);System.gc();Thread.sleep(100);
        System.out.printf(Locale.ROOT,"%s: used before collection %.1f MiB, live after collection %.1f MiB, committed %.1f MiB%n",
            point,before/1048576.,(runtime.totalMemory()-runtime.freeMemory())/1048576.,runtime.totalMemory()/1048576.);
    }
    static StudioProject fixture(boolean same){
        var p=new StudioProject();var instruments=new LotroInstrument[]{LotroInstrument.LUTE_OF_AGES,LotroInstrument.BASIC_HARP,LotroInstrument.BASIC_THEORBO,LotroInstrument.BASIC_FLUTE,
            LotroInstrument.BASIC_CLARINET,LotroInstrument.LONELY_MOUNTAIN_BASSOON,LotroInstrument.BASIC_BAGPIPE,LotroInstrument.BASIC_DRUM,LotroInstrument.LONELY_MOUNTAIN_FIDDLE,
            LotroInstrument.BARDIC_FIDDLE,LotroInstrument.BASIC_FIDDLE,LotroInstrument.MISTY_MOUNTAIN_HARP,LotroInstrument.BASIC_HORN};
        for(var i:instruments){
            var instrument=same?LotroInstrument.LUTE_OF_AGES:i;
            var t=p.addTrack(instrument.friendlyName,instrument==LotroInstrument.BASIC_DRUM);t.lotro=instrument.name();
            var clip=p.addClip(t,"One second loop",0,1920);
            for(int j=0;j<4;j++)clip.notes.add(EditableNote.create(60+instrument.octaveDelta*12+j,96,p.channel(t),480L*j,480L*j+240));
        }
        return p;
    }
    static void run(File file,boolean isolated,boolean full,boolean same,int seconds,boolean natural)throws Exception{
        var p=fixture(same);var bank=MidiSystem.getSoundbank(file);
        boolean ring=StudioRingOut.supports(file,bank);var programs=StudioSoundbank.programs(p,true,isolated);
        var synths=new ArrayList<Synthesizer>();var streams=new ArrayList<AudioInputStream>();var outputs=new ArrayList<Receiver>();var mapping=new HashMap<Integer,Receiver>();var instruments=new HashMap<Integer,LotroInstrument>();
        Sequencer clock=MidiSystem.getSequencer(false);
        try{
            for(var needed:programs){var s=MidiSystem.getSynthesizer();synths.add(s);streams.add(StudioPcm.open(s,bank,full?null:needed));outputs.add(s.getReceiver());}
            for(int i=0;i<p.tracks.size();i++){var t=p.tracks.get(i);int ch=p.channel(t);mapping.put(ch,outputs.get(isolated?i:p.port(t)));instruments.put(ch,t.instrument());}
            measure("Audio opened");
            clock.open();clock.setSequence(StudioIO.playbackSequence(p,true,true,0,1920));
            clock.getTransmitter().setReceiver(new Receiver(){
                public void send(MidiMessage m,long time){if(m instanceof ShortMessage msg){Receiver r=mapping.get(msg.getChannel());if(r!=null)StudioRingOut.send(r,msg,time,instruments.get(msg.getChannel()),ring);}}
                public void close(){}
            });
            clock.setLoopStartPoint(0);clock.setLoopEndPoint(1919);clock.setLoopCount(Sequencer.LOOP_CONTINUOUSLY);clock.start();
            var mix=new StudioPcm.Mix(streams);byte[] data=new byte[4096];long start=System.nanoTime(),sample=start;int frames=0,next=10;
            long blockNanos=Math.round((data.length/4.0)/StudioPcm.FORMAT.getSampleRate()*1e9);
            double peak=-120;
            while(System.nanoTime()-start<seconds*1_000_000_000L){
                mix.read(data,0,data.length);peak=Math.max(peak,StudioPcm.level(data,data.length).leftPeak());frames+=data.length/4;
                sample+=blockNanos;long wait=sample-System.nanoTime();if(wait>0)LockSupport.parkNanos(wait);else if(wait<-blockNanos)sample=System.nanoTime();
                if((System.nanoTime()-start)/1e9>=next){
                    if(natural){var rt=Runtime.getRuntime();System.out.printf(Locale.ROOT,"%d s repeated playback: used %.1f MiB, committed %.1f MiB (no forced GC)%n",next,(rt.totalMemory()-rt.freeMemory())/1048576.,rt.totalMemory()/1048576.);}
                    else {measure(next+" s repeated playback");sample=System.nanoTime();}
                    next+=10;
                }
            }
            clock.stop();measure("Playback stopped");
            System.out.printf(Locale.ROOT,"Rendered %.1f seconds of PCM, peak %.1f dBFS%n",frames/44100.,peak);
            if(peak<-60)throw new AssertionError("No real sample output in benchmark");
        }finally{clock.close();for(var r:outputs)r.close();for(var stream:streams)stream.close();for(var s:synths)s.close();}
    }
    public static void main(String[] args)throws Exception{
        if(args.length<4)throw new IllegalArgumentException("Usage: SoundFont.sf2 master|isolated full|selected seconds [same|mixed] [natural]");
        boolean isolated=args[1].equals("isolated"),full=args[2].equals("full"),same=args.length>4&&args[4].equals("same");
        int seconds=Integer.parseInt(args[3]);if(seconds<1||seconds>3600)throw new IllegalArgumentException("1–3600 seconds");
        measure("Before opening");run(new File(args[0]),isolated,full,same,seconds,args.length>5&&args[5].equals("natural"));measure("Audio closed");
    }
}

package com.digero.maestro.noteedit;
import com.digero.common.abc.LotroInstrument;
import com.sun.media.sound.AudioSynthesizer;
import com.sun.media.sound.SF2Soundbank;
import com.sun.media.sound.SF2Region;
import java.io.File;
import java.io.IOException;
import javax.sound.midi.*;
import javax.sound.sampled.*;
import java.util.*;
public class StudioSoundfontRegression {
    public static void main(String[] args)throws Exception {
        var file=StudioAudio.bundledSoundfont();
        var options=Arrays.asList(args);
        int bankIndex=options.indexOf("--bank");
        if(bankIndex>=0){if(bankIndex+1>=args.length)throw new IllegalArgumentException("--bank requires a path");file=new File(args[bankIndex+1]);}
        if(!StudioAudio.isSoundfontFile(file)){
            if(Arrays.asList(args).contains("--optional")){System.out.println("SKIP: optional SF2 regression (real SoundFont not present)");return;}
            throw new AssertionError("Real bundled SF2 not found: "+file);
        }
        var bank=MidiSystem.getSoundbank(file);
        if(bank==null)throw new AssertionError("Unreadable SF2");
        if(!StudioRingOut.supports(file,bank))throw new AssertionError("Studio bank did not pass one-shot safety validation");
        boolean legacy=checkReleaseZones(bank);
        if(legacy&&options.contains("--require-corrected"))
            throw new AssertionError("Legacy bank: run tools/patch-lotro-release.py or rebuild it");
        if(legacy)System.out.println("Legacy Studio bank: Composer exact ring-out tested; upgrade the SF2 for standalone ring-out.");
        if(StudioRingOut.supports(new File("README.md"),bank))throw new AssertionError("Invalid bank accepted");
        var synth=(AudioSynthesizer)MidiSystem.getSynthesizer();
        // Align 50 ms test windows to Gervill's 10 ms control blocks.
        try(var stream=synth.openStream(new AudioFormat(44100,16,2,true,false),Map.of("load default soundbank",false,"reverb",false,"chorus",false,"control rate",100f))){
            if(!synth.loadAllInstruments(bank))throw new AssertionError("Instruments not loaded");
            var channel=synth.getChannels()[0];
            for(var instrument:LotroInstrument.values()){
                if(bank.getInstrument(new Patch(0,instrument.midi.id()))==null)throw new AssertionError("Missing program "+instrument);
                channel.allSoundOff();channel.programChange(0,instrument.midi.id());channel.noteOn(55,100);
                byte[] bytes=stream.readNBytes(44100*4/2);long power=0;
                for(int i=0;i+1<bytes.length;i+=2){int v=(short)((bytes[i]&255)|(bytes[i+1]<<8));power+=(long)v*v;}
                if(power<100_000L)throw new AssertionError("Silent patch: "+instrument+" power="+power);
                channel.noteOff(55);channel.allSoundOff();stream.readNBytes(44100*4/5);
                System.out.printf("%-27s patch %3d  RMS %.1f%n",instrument.friendlyName,instrument.midi.id(),Math.sqrt(power/(bytes.length/2.0)));
            }
            if(!legacy)checkRingOut(channel,stream);
            checkComposerRingOut(synth,channel,stream);
            var drum=synth.getChannels()[9];drum.programChange(0,LotroInstrument.BASIC_DRUM.midi.id());drum.noteOn(48,100);
            byte[] bytes=stream.readNBytes(44100*4/2);long power=0;
            for(int i=0;i+1<bytes.length;i+=2){int v=(short)((bytes[i]&255)|(bytes[i+1]<<8));power+=(long)v*v;}
            if(power<100_000L)throw new AssertionError("Muted drum channel");
            drum.allSoundOff();stream.readNBytes(44100*4/4);
            channel.programChange(0,LotroInstrument.LUTE_OF_AGES.midi.id());
            channel.controlChange(10,0);channel.noteOn(55,100);
            double[] left=stereoPower(stream.readNBytes(44100*4/2));
            channel.allSoundOff();stream.readNBytes(44100*4/4);
            channel.controlChange(10,127);channel.noteOn(55,100);
            double[] right=stereoPower(stream.readNBytes(44100*4/2));
            if(left[0]<5*left[1]||right[1]<5*right[0])throw new AssertionError("Panning not separated: "+Arrays.toString(left)+" "+Arrays.toString(right));
            channel.allSoundOff();
            System.out.println("PASS: offline stereo PCM responds independently to hard-left and hard-right pan.");
        }finally{synth.close();}
        var p=StudioProject.blank();var t=p.tracks.getFirst();var c=t.clips.getFirst();
        t.lotro=LotroInstrument.BASIC_FLUTE.name();c.notes.add(EditableNote.create(84,80,0,0,480));c.notes.add(EditableNote.create(20,80,0,960,1440));
        var lotro=StudioIO.sequence(p,false,true,true);var gm=StudioIO.sequence(p,false,true,false);
        if(!pitches(lotro).equals(List.of(60)))throw new AssertionError("LOTRO pitch/range handling: "+pitches(lotro));
        if(!pitches(gm).equals(List.of(84,20)))throw new AssertionError("Raw MIDI pitch changed");
        var plucked=StudioProject.blank();var pt=plucked.tracks.getFirst();pt.lotro=LotroInstrument.BASIC_HARP.name();
        pt.clips.getFirst().notes.add(EditableNote.create(55,90,0,120,180));
        for(var seq:List.of(StudioIO.sequence(plucked,false,true,true),StudioIO.sequence(plucked,true,false,false))){
            boolean found=false;for(var tr:seq.getTracks())for(int i=0;i<tr.size();i++)
                if(tr.get(i).getTick()==180&&tr.get(i).getMessage() instanceof ShortMessage sm&&sm.getCommand()==ShortMessage.NOTE_OFF&&sm.getData1()==55)found=true;
            if(!found)throw new AssertionError("Written note length was changed");
        }
        System.out.println("PASS: all 23 SF2 patches rendered to non-silent PCM, drum channel rendered, LOTRO pitch mapping and standard MIDI pitches verified.");
    }
    private static boolean ringOut(LotroInstrument instrument,int key){
        return !instrument.sustainable || instrument==LotroInstrument.STUDENT_FIDDLE && key<LotroInstrument.STUDENT_CHROMATIC_LOWEST.id;
    }
    private static boolean checkReleaseZones(Soundbank bank){
        if(!(bank instanceof SF2Soundbank sf2))throw new AssertionError("Expected SF2");
        var layers=sf2.getLayers();int count=0,corrected=0;
        var instruments=LotroInstrument.values();
        if(layers.length!=instruments.length)throw new AssertionError("Unexpected Studio SF2 layers");
        for(int i=0;i<instruments.length;i++){
            var instrument=instruments[i];var layer=layers[i];
            if(layer.getRegions().size()!=37)throw new AssertionError("Unexpected note zones: "+instrument);
            for(var zone:layer.getRegions()){
                int range=zone.getShort(SF2Region.GENERATOR_KEYRANGE)&0xffff, key=range&255;
                boolean ring=ringOut(instrument,key);
                int release=zone.getShort(SF2Region.GENERATOR_RELEASEVOLENV);
                int mode=zone.getShort(SF2Region.GENERATOR_SAMPLEMODES);
                if(range!=(key|(key<<8))||(!ring&&release!=-2786)||(ring&&release!=8000&&release!=-2786)||ring&&mode!=0)
                    throw new AssertionError("Incorrect release or loop: "+instrument+" key "+key+" release "+release+" mode "+mode);
                if(ring){count++;if(release==8000)corrected++;}
            }
        }
        if(count!=451)throw new AssertionError("Unexpected one-shot zone count: "+count);
        if(corrected!=0&&corrected!=count)throw new AssertionError("Partially upgraded one-shot zone table");
        System.out.println("PASS: all "+count+" one-shot zones and remaining sustained zones match the original instrument registry.");
        return corrected==0;
    }
    private static final int RATE=44100, FRAME=4;
    private static byte[] render(MidiChannel ch,AudioInputStream stream,LotroInstrument inst,int pitch,int holdMs)throws IOException{
        ch.allSoundOff();stream.readNBytes(RATE*FRAME/5);
        ch.programChange(0,inst.midi.id());ch.controlChange(10,64);ch.noteOn(pitch,100);
        int total=RATE*FRAME*9/4,first=RATE*holdMs/1000*FRAME;
        byte[] a=stream.readNBytes(first);
        ch.noteOff(pitch);
        byte[] b=stream.readNBytes(total-first);
        byte[] both=Arrays.copyOf(a,total);System.arraycopy(b,0,both,a.length,b.length);
        ch.allSoundOff();return both;
    }
    private static double rms(byte[] a,int start,int end){
        double power=0;for(int i=start;i+1<end;i+=2){int v=(short)((a[i]&255)|(a[i+1]<<8));power+=(double)v*v;}
        return Math.sqrt(power/((end-start)/2.0));
    }
    private static int at(int ms){return RATE*ms/1000*FRAME;}
    private static void checkRingOut(MidiChannel ch,AudioInputStream stream)throws IOException{
        // Compare a 50 ms MIDI note with the same recorded sample held through its end.
        // The longest one-shot PCM is under two seconds. The SF2 maximum release
        // causes less than about 2 dB of extra attenuation, not an abrupt fade.
        int tested=0;
        for(var inst:LotroInstrument.values()){
            int[] pitches=inst==LotroInstrument.STUDENT_FIDDLE?new int[]{36,37,38}:new int[]{36,55,72};
            int windows=0;double worst=1;
            for(int pitch:pitches){
                if(!ringOut(inst,pitch))continue;
                var released=render(ch,stream,inst,pitch,50);
                var held=render(ch,stream,inst,pitch,2150);
                for(int ms=100;ms<2100;ms+=50){
                    double ref=rms(held,at(ms),at(ms+50));
                    if(ref<15)continue; // Ignore silent/noise-floor portions of the sample.
                    double ratio=rms(released,at(ms),at(ms+50))/ref;
                    worst=Math.min(worst,ratio);windows++;
                    if(ratio<0.78||ratio>1.25)throw new AssertionError("One-shot tail changed: "+inst+" pitch "+pitch+" at "+ms+" ms; RMS ratio "+ratio);
                }
            }
            if(!inst.sustainable||inst==LotroInstrument.STUDENT_FIDDLE){
                if(windows==0)throw new AssertionError("No measurable release tail: "+inst);
                ++tested;System.out.printf("Ring-out: %-27s %3d audible windows, minimum RMS ratio %.3f%n",inst.friendlyName,windows,worst);
            }
        }
        for(var inst:List.of(LotroInstrument.BASIC_FLUTE,LotroInstrument.BASIC_FIDDLE,LotroInstrument.BASIC_BAGPIPE)){
            int pitch=inst==LotroInstrument.BASIC_BAGPIPE?40:55;
            var released=render(ch,stream,inst,pitch,50);
            var held=render(ch,stream,inst,pitch,2150);
            double ref=rms(held,at(300),at(500));
            if(ref<15||rms(released,at(300),at(500))/ref>0.12)
                throw new AssertionError("Sustained instrument no longer releases: "+inst);
        }
        System.out.println("PASS: "+tested+" instrument families ring after 50 ms note-off; sustained notes and the looping drone still release correctly.");
    }
    private static void send(Receiver r,LotroInstrument instrument,int cmd,int a,int b,boolean enabled)throws Exception{
        StudioRingOut.send(r,new ShortMessage(cmd,0,a,b),-1,instrument,enabled);
    }
    private static void checkComposerRingOut(AudioSynthesizer synth,MidiChannel ch,AudioInputStream stream)throws Exception{
        // Production filter: ordinary note-off and the sequencer's end-of-song
        // All Notes Off must not trigger an envelope on a one-shot.
        try(var r=synth.getReceiver()){
            for(var inst:LotroInstrument.values()){
                int key=inst==LotroInstrument.STUDENT_FIDDLE?38:55;
                if(!ringOut(inst,key))continue;
                var held=render(ch,stream,inst,key,2150);
                ch.allSoundOff();stream.readNBytes(at(200));
                ch.programChange(0,inst.midi.id());ch.controlChange(10,64);
                send(r,inst,ShortMessage.NOTE_ON,key,100,true);
                byte[] a=stream.readNBytes(at(50));
                send(r,inst,ShortMessage.NOTE_OFF,key,0,true);
                byte[] middle=stream.readNBytes(at(50));
                send(r,inst,ShortMessage.CONTROL_CHANGE,123,0,true);
                byte[] tail=stream.readNBytes(at(2150));
                byte[] actual=Arrays.copyOf(a,at(2250));
                System.arraycopy(middle,0,actual,a.length,middle.length);
                System.arraycopy(tail,0,actual,a.length+middle.length,tail.length);
                double reference=rms(held,at(100),at(2100)),value=rms(actual,at(100),at(2100));
                if(reference<3||Math.abs(value/reference-1)>0.025)
                    throw new AssertionError("Studio exact ring-out differs from held sample: "+inst+" ratio "+(value/reference));
                if(Arrays.stream(synth.getVoiceStatus()).anyMatch(v->v.active&&v.channel==0))
                    throw new AssertionError("One-shot voice did not end with its PCM: "+inst);
            }
            // Retrigger the same pitch while an earlier sample rings, then stop.
            var harp=LotroInstrument.MISTY_MOUNTAIN_HARP;
            ch.allSoundOff();stream.readNBytes(at(200));ch.programChange(0,harp.midi.id());
            send(r,harp,ShortMessage.NOTE_ON,55,100,true);
            stream.readNBytes(at(50));send(r,harp,ShortMessage.NOTE_OFF,55,0,true);
            stream.readNBytes(at(50));send(r,harp,ShortMessage.NOTE_ON,55,100,true);
            stream.readNBytes(at(50));send(r,harp,ShortMessage.NOTE_ON,55,0,true);
            long active=Arrays.stream(synth.getVoiceStatus()).filter(v->v.active&&v.channel==0&&v.note==55).count();
            if(active<2)throw new AssertionError("Retrigger cut an earlier one-shot");
            // The transport sends CC120 before CC123, bypassing the filter.
            r.send(new ShortMessage(ShortMessage.CONTROL_CHANGE,0,120,0),-1);
            r.send(new ShortMessage(ShortMessage.CONTROL_CHANGE,0,123,0),-1);
            stream.readNBytes(at(100));byte[] silent=stream.readNBytes(at(200));
            if(rms(silent,0,silent.length)>5)throw new AssertionError("Explicit Stop failed to silence ring-out");
            // The mixed Student fiddle has sustained chromatic notes and one-shot flubs.
            var student=LotroInstrument.STUDENT_FIDDLE;
            ch.programChange(0,student.midi.id());send(r,student,ShortMessage.NOTE_ON,55,100,true);
            stream.readNBytes(at(50));send(r,student,ShortMessage.CONTROL_CHANGE,123,0,true);
            stream.readNBytes(at(300));silent=stream.readNBytes(at(200));
            if(rms(silent,0,silent.length)>8)throw new AssertionError("Sustained student chromatic note did not release");
            // A custom/unverified bank (or GM preview) keeps ordinary MIDI releases.
            ch.programChange(0,harp.midi.id());send(r,harp,ShortMessage.NOTE_ON,55,100,false);
            stream.readNBytes(at(50));send(r,harp,ShortMessage.NOTE_OFF,55,0,false);
        }
        System.out.println("PASS: Composer one-shots match held samples, reach end naturally, permit overlapping attacks, stop immediately, and sustained Student fiddle releases remain intact.");
    }
    private static double[] stereoPower(byte[] bytes){
        double[] power=new double[2];
        for(int i=0;i+3<bytes.length;i+=4)for(int c=0;c<2;c++){int k=i+2*c;int v=(short)((bytes[k]&255)|(bytes[k+1]<<8));power[c]+=(double)v*v;}
        return power;
    }
    private static List<Integer> pitches(Sequence seq){
        List<Integer> result=new ArrayList<>();
        for(var t:seq.getTracks())for(int i=0;i<t.size();i++)if(t.get(i).getMessage() instanceof ShortMessage m&&m.getCommand()==ShortMessage.NOTE_ON&&m.getData2()>0)result.add(m.getData1());
        return result;
    }
}

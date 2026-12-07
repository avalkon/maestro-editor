package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.IntConsumer;

/** Pull the JDK software synthesizer's stereo PCM without opening a playback device.
 * The application manifest exports this JDK package; ordinary MIDI remains available
 * on runtimes that do not provide an AudioSynthesizer. */
final class StudioPcm {
    static final AudioFormat FORMAT=new AudioFormat(44100,16,2,true,false);
    record Level(double leftPeak,double rightPeak,double leftRms,double rightRms){}
    static Level level(byte[] data,int count){
        int frames=count/4;if(frames==0)return new Level(-120,-120,-120,-120);
        double l=0,r=0,ls=0,rs=0;
        for(int i=0;i<frames*4;i+=4){double a=sample(data,i)/32768.0,b=sample(data,i+2)/32768.0;l=Math.max(l,Math.abs(a));r=Math.max(r,Math.abs(b));ls+=a*a;rs+=b*b;}
        return new Level(db(l),db(r),db(Math.sqrt(ls/frames)),db(Math.sqrt(rs/frames)));
    }
    private static double db(double v){return Math.max(-120,20*Math.log10(Math.max(v,1e-6)));}
    private static int sample(byte[] b,int at){return (short)((b[at]&255)|(b[at+1]<<8));}
    static AudioInputStream open(Synthesizer synth,Soundbank bank)throws Exception{return open(synth,bank,null);}
    static AudioInputStream open(Synthesizer synth,Soundbank bank,Set<Integer> programs)throws Exception{
        var type=Class.forName("com.sun.media.sound.AudioSynthesizer");
        if(!type.isInstance(synth))throw new MidiUnavailableException("PCM requires the JDK software audio synthesizer.");
        AudioInputStream stream;
        try{stream=(AudioInputStream)type.getMethod("openStream",AudioFormat.class,Map.class).invoke(synth,FORMAT,Map.of("load default soundbank",bank==null));}
        catch(IllegalAccessException e){throw new IOException("PCM needs Java launched with --add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED",e);}
        catch(java.lang.reflect.InvocationTargetException e){throw new IOException("Could not open software audio stream",e.getCause());}
        try{StudioSoundbank.load(synth,bank,programs);}
        catch(Exception e){try{stream.close();}catch(IOException close){e.addSuppressed(close);}synth.close();throw e;}
        return stream;
    }
    /** Keep the ordinary hardware output path, but avoid loading a default
     * GM bank before the selected LOTRO samples on JDK software synths. */
    static void openPlayback(Synthesizer synth,Soundbank bank,Set<Integer> programs)throws Exception{
        boolean opened=false;
        if(bank!=null)try{
            var type=Class.forName("com.sun.media.sound.AudioSynthesizer");
            if(type.isInstance(synth)){
                type.getMethod("open",SourceDataLine.class,Map.class).invoke(synth,null,Map.of("load default soundbank",false));
                opened=true;
            }
        }catch(ClassNotFoundException|NoSuchMethodException|IllegalAccessException ignored){
            // A third-party Java Sound provider can still use its normal open.
        }catch(java.lang.reflect.InvocationTargetException e){throw new IOException("Could not open software audio output",e.getCause());}
        if(!opened){
            synth.open();
            if(bank!=null){Soundbank old=synth.getDefaultSoundbank();if(old!=null)synth.unloadAllInstruments(old);}
        }
        try{StudioSoundbank.load(synth,bank,programs);}
        catch(Exception e){synth.close();throw e;}
    }
    /** Sum independent port streams, saturating only at final output. */
    static final class Mix extends InputStream {
        final List<AudioInputStream> streams;final byte[] buffer=new byte[4096];final int[] sums=new int[2048];
        final Level[] levels;
        Mix(List<AudioInputStream> streams){this.streams=List.copyOf(streams);levels=new Level[streams.size()];}
        @Override public int read(){throw new UnsupportedOperationException("PCM reads must be whole frames");}
        @Override public int read(byte[] b,int off,int len)throws IOException{
            int n=Math.min(len/4*4,buffer.length);if(n==0)return 0;Arrays.fill(sums,0,n/2,0);
            int idx=0;for(var stream:streams){int at=0;while(at<n){int got=stream.read(buffer,at,n-at);if(got<0){Arrays.fill(buffer,at,n,(byte)0);break;}if(got==0)throw new IOException("PCM stream made no progress");at+=got;}
                levels[idx++]=level(buffer,n);for(int i=0;i<n;i+=2)sums[i/2]+=sample(buffer,i);}
            for(int i=0;i<n;i+=2){int v=Math.clamp(sums[i/2],-32768,32767);b[off+i]=(byte)v;b[off+i+1]=(byte)(v>>8);}return n;
        }
    }
    static final class Monitor implements AutoCloseable{
        final SourceDataLine line;final Thread thread;volatile boolean alive=true;volatile Level level;volatile Level[] streamLevels=new Level[0];
        Monitor(List<AudioInputStream> streams)throws LineUnavailableException{
            line=AudioSystem.getSourceDataLine(FORMAT);try{line.open(FORMAT,8192);line.start();}catch(RuntimeException|LineUnavailableException ex){line.close();throw ex;}
            var mix=new Mix(streams);thread=new Thread(()->{byte[] b=new byte[4096];try{while(alive){int n=mix.read(b,0,b.length);level=level(b,n);streamLevels=mix.levels.clone();line.write(b,0,n);}}catch(Exception ignored){}finally{alive=false;level=null;streamLevels=new Level[0];line.close();}},"Composer PCM output");thread.setDaemon(true);thread.start();
        }
        public void close(){alive=false;line.stop();line.flush();line.close();thread.interrupt();try{thread.join(1000);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
    }
    static void render(StudioProject p,Path target,File file,boolean lotro,double tail,IntConsumer progress)throws Exception{
        StudioIO.protect(p,target);
        if(lotro&&!StudioAudio.isSoundfontFile(file))throw new IOException("Select a valid LOTRO SoundFont first.");
        if(!Double.isFinite(tail)||tail<0||tail>60)throw new IllegalArgumentException("Tail must be 0–60 seconds.");
        long frames=Math.round((p.secondsAt(p.songEnd())+tail)*FORMAT.getFrameRate());
        if(frames<1||frames>(Integer.MAX_VALUE-44L)/4)throw new IOException("WAV exceeds the supported 2 GB size. Render a shorter composition.");
        Soundbank bank=file==null?null:MidiSystem.getSoundbank(file);if(file!=null&&bank==null)throw new IOException("Unsupported soundbank.");
        if(lotro)for(var instrument:com.digero.common.abc.LotroInstrument.values())if(bank.getInstrument(new Patch(0,instrument.midi.id()))==null)throw new IOException("SoundFont missing LOTRO patch: "+instrument.friendlyName);
        boolean ring=lotro&&StudioRingOut.supports(file,bank);var synths=new ArrayList<Synthesizer>();var streams=new ArrayList<AudioInputStream>();var receivers=new ArrayList<Receiver>();
        Path dest=target.toAbsolutePath();Path temp=Files.createTempFile(dest.getParent(),".composer-render-",".wav");
        try{
            var programs=StudioSoundbank.programs(p,lotro,false);for(int i=0;i<p.portCount();i++){var synth=MidiSystem.getSynthesizer();synths.add(synth);streams.add(open(synth,bank,programs.get(i)));receivers.add(synth.getReceiver());}
            var sequence=StudioIO.sequence(p,true,false,lotro);int i=1;
            for(var t:p.tracks){if(!p.audible(t))continue;var mt=sequence.getTracks()[i++];var receiver=receivers.get(p.port(t));for(int j=0;j<mt.size();j++){var e=mt.get(j);if(e.getMessage() instanceof ShortMessage m)StudioRingOut.send(receiver,m,Math.round(p.secondsAt(e.getTick())*1_000_000),t.instrument(),ring);}}
            var mix=new Mix(streams);var counted=new FilterInputStream(mix){long done;int last=-1;@Override public int read(byte[] b,int off,int len)throws IOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("WAV render cancelled");int n=super.read(b,off,len);if(n>0){done+=n;int percent=(int)Math.min(100,done*100/(frames*4));if(percent!=last){last=percent;progress.accept(percent);}}return n;}};
            try(var pcm=new AudioInputStream(counted,FORMAT,frames)){if(AudioSystem.write(pcm,AudioFileFormat.Type.WAVE,temp.toFile())<=44)throw new IOException("No PCM frames written.");}
            try{Files.move(temp,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(temp,dest,StandardCopyOption.REPLACE_EXISTING);}
        }finally{for(var r:receivers)r.close();for(var stream:streams)try{stream.close();}catch(IOException ignored){}for(var synth:synths)synth.close();Files.deleteIfExists(temp);}
    }
}

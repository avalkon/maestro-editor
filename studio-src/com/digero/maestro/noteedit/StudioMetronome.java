package com.digero.maestro.noteedit;

import javax.sound.sampled.*;
import java.util.Arrays;

/** Dedicated generated stereo click; no instrument channel is consumed. */
final class StudioMetronome implements AutoCloseable {
    private Clip downbeat,beat;
    static final byte[] BEAT={0x7d,0x53,0x54,0x55,0x44,0};
    static byte[] event(boolean accent){byte[] b=BEAT.clone();b[5]=(byte)(accent?1:0);return b;}
    static boolean isEvent(byte[] bytes){return bytes.length==BEAT.length&&Arrays.equals(bytes,0,5,BEAT,0,5);}
    static boolean accent(byte[] bytes){return bytes[5]==1;}
    static byte[] pcm(boolean accent){
        int frames=2205;byte[] result=new byte[frames*4];
        double hz=accent?1650:1100;for(int i=0;i<frames;i++){
            double envelope=Math.sin(Math.PI*Math.min(1.0,i/48.0)/2)*Math.exp(-i/410.0);
            short sample=(short)Math.round((accent?9000:6000)*envelope*Math.sin(2*Math.PI*hz*i/44100));
            for(int c=0;c<2;c++){result[i*4+c*2]=(byte)sample;result[i*4+c*2+1]=(byte)(sample>>8);}
        }
        return result;
    }
    private Clip create(boolean accent)throws LineUnavailableException{
        Clip c=AudioSystem.getClip();byte[] b=pcm(accent);
        try{c.open(new AudioFormat(44100,16,2,true,false),b,0,b.length);return c;}catch(RuntimeException|LineUnavailableException e){c.close();throw e;}
    }
    synchronized void prepare()throws LineUnavailableException{
        if(downbeat!=null&&beat!=null)return;
        try{downbeat=create(true);beat=create(false);}catch(RuntimeException|LineUnavailableException e){close();throw e;}
    }
    synchronized void click(boolean accented){
        Clip c=accented?downbeat:beat;if(c==null)return;c.stop();c.setFramePosition(0);c.start();
    }
    synchronized void stop(){if(downbeat!=null)downbeat.stop();if(beat!=null)beat.stop();}
    @Override public synchronized void close(){if(downbeat!=null){downbeat.close();downbeat=null;}if(beat!=null){beat.close();beat=null;}}
}

package com.digero.maestro.noteedit;

/** Tracks written note holds, not the SoundFont's acoustic release/ring-out. */
final class StudioVelocityActivity {
    private final int[][] counts=new int[StudioMidiRouting.MAX_ROUTES][128];
    private final int[] active=new int[StudioMidiRouting.MAX_ROUTES],latest=new int[StudioMidiRouting.MAX_ROUTES];
    synchronized void on(int channel,int pitch,int velocity){
        counts[channel][pitch]++;active[channel]++;latest[channel]=velocity;
    }
    synchronized void off(int channel,int pitch){
        if(counts[channel][pitch]>0){counts[channel][pitch]--;if(--active[channel]==0)latest[channel]=0;}
    }
    synchronized int held(int channel){return active[channel]>0?latest[channel]:0;}
    synchronized void clear(int channel){java.util.Arrays.fill(counts[channel],0);active[channel]=latest[channel]=0;}
    synchronized void clearAll(){for(int ch=0;ch<active.length;ch++)clear(ch);}
}

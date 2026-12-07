package com.digero.maestro.noteedit;

import java.util.Arrays;

/** Immutable read-pass tempo index. Prefix sums use exactly the same
 * arithmetic order as StudioProject.secondsAt; lookup is logarithmic. */
final class StudioTempoMap {
    private final long[] ticks;
    private final int[] mpq;
    private final double[] micros;
    StudioTempoMap(StudioProject project){
        int count=project.tempos.size();ticks=new long[count];mpq=new int[count];micros=new double[count];
        long last=0;int previous=500_000;double total=0;
        for(int i=0;i<count;i++){
            var t=project.tempos.get(i);total+=(t.tick()-last)*(double)previous/StudioProject.PPQ;
            ticks[i]=t.tick();mpq[i]=t.mpq();micros[i]=total;last=t.tick();previous=t.mpq();
        }
    }
    double secondsAt(long tick){
        int i=Arrays.binarySearch(ticks,tick);if(i<0)i=-i-2;
        return i<0?tick*500_000.0/StudioProject.PPQ/1_000_000
            :(micros[i]+(tick-ticks[i])*(double)mpq[i]/StudioProject.PPQ)/1_000_000;
    }
}

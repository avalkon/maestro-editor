package com.digero.maestro.noteedit;

import java.util.Deque;

/** Project snapshots are intentionally exact. Large projects retain fewer
 * snapshots instead of accumulating hundreds of megabytes of undo data. */
final class StudioHistory {
    static final long MAX_BYTES=128L*1024*1024;
    static final int MAX_STEPS=100;
    private StudioHistory(){}
    static void trim(Deque<byte[]> recent,Deque<byte[]> other){trim(recent,other,MAX_BYTES,MAX_STEPS);}
    static void trim(Deque<byte[]> recent,Deque<byte[]> other,long bytes,int steps){
        long used=0;
        for(var snapshot:recent)used+=snapshot.length;
        for(var snapshot:other)used+=snapshot.length;
        // Prefer dropping distant states from the stack being filled; never
        // drop its newly pushed snapshot (even if it alone exceeds the cap).
        while(used>bytes||recent.size()+other.size()>steps){
            if(recent.size()>1)used-=recent.removeLast().length;
            else if(!other.isEmpty())used-=other.removeLast().length;
            else break;
        }
    }
}

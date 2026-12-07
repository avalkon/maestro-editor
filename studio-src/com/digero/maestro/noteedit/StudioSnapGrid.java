package com.digero.maestro.noteedit;

/**
 * Measure-relative snap at integer project ticks. A 1/N grid has exactly N
 * intervals in every bar, independent of meter. Round each boundary from the
 * bar origin, never repeatedly add a truncated step (which would drift).
 */
final class StudioSnapGrid {
    private final StudioMeterMap map;
    private final int divisions;
    StudioSnapGrid(long barTicks,int divisions){
        if(divisions<1||barTicks<divisions)throw new IllegalArgumentException("Invalid snap grid");
        this.map=new StudioMeterMap(barTicks);this.divisions=divisions;
    }
    StudioSnapGrid(StudioProject p,int divisions){
        if(divisions<1)throw new IllegalArgumentException("Invalid snap grid");
        this.map=new StudioMeterMap(p);this.divisions=divisions;
    }
    long barTicks(){var b=map.index(0);return b.end()-b.start();}
    int divisions(){return divisions;}
    StudioMeterMap.Bar barAt(long tick){return map.at(tick);}

    long tick(long index){
        if(index<0)throw new IllegalArgumentException("Negative grid index");
        long sub=index%divisions;var bar=map.index(index/divisions);
        return bar.start()+(sub*(bar.end()-bar.start())+divisions/2)/divisions;
    }

    long floorIndex(long tick){
        tick=Math.max(0,tick);
        var bar=map.at(tick);long index=bar.index()*divisions+(tick-bar.start())*divisions/(bar.end()-bar.start());
        // The rounded next boundary may already coincide with this MIDI tick.
        while(tick(index+1)<=tick)index++;
        return index;
    }

    long floor(long tick){return tick(floorIndex(tick));}
    long ceil(long tick){
        long index=floorIndex(tick),at=tick(index);
        return at>=tick?at:tick(index+1);
    }
    long next(long tick){return tick(floorIndex(tick)+1);}
    long nearest(long tick){
        long index=floorIndex(tick),before=tick(index),after=tick(index+1);
        return tick-before<after-tick?before:after;
    }

    /** Preserve clip limits without forcing a quantized note to an off-grid
     * edge, unless the permitted interval contains no grid boundary at all. */
    long nearestInRange(long tick,long min,long max){
        long first=ceil(min),last=floor(max);
        return first<=last?Math.clamp(nearest(tick),first,last):Math.clamp(tick,min,max);
    }

    boolean isBar(long index){return index%divisions==0;}
}

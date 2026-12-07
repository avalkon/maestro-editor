package com.digero.maestro.noteedit;

/** A short, independently releasable preview; never creates a written note. */
final class StudioAudition {
    record Request(StudioProject.Track track,int pitch,int velocity,long tick,int milliseconds){}
    static int duration(StudioProject project,long tick){
        return Math.clamp((int)Math.round(30_000.0/project.bpm(tick)),40,1500);
    }
    private StudioAudition(){}
}

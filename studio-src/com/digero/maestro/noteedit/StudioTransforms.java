package com.digero.maestro.noteedit;

import java.util.*;

/** Selection-aware transformations. Timing operations use absolute song ticks
 * and keep simultaneous attacks together, even across selected tracks/clips. */
final class StudioTransforms {
    private record Target(StudioProject.Clip clip,EditableNote note){}
    private record Attack(long tick,List<Target> notes,long low,long high){}
    private static List<Target> targets(Map<StudioProject.Clip,StudioProject.Track> clips,Set<UUID> selection){
        var out=new ArrayList<Target>();
        for(var c:clips.keySet())for(var n:c.notes)if(selection.isEmpty()||selection.contains(n.id()))out.add(new Target(c,n));
        return out;
    }
    private static void apply(Map<StudioProject.Clip,StudioProject.Track> clips,Map<UUID,EditableNote> replacements){
        for(var c:clips.keySet())c.notes.replaceAll(n->replacements.getOrDefault(n.id(),n));
    }
    private static EditableNote velocity(EditableNote n,int velocity){return new EditableNote(n.id(),n.pitch(),Math.clamp(velocity,1,127),n.channel(),n.start(),n.end());}
    private static List<Attack> attacks(Map<StudioProject.Clip,StudioProject.Track> clips,Set<UUID> selection,boolean symmetric){
        var groups=new TreeMap<Long,List<Target>>();var ids=new HashSet<UUID>();
        for(var t:targets(clips,selection)){ids.add(t.note.id());groups.computeIfAbsent(t.note.start(),k->new ArrayList<>()).add(t);}
        var all=new TreeSet<Long>();var pinned=new HashSet<Long>();
        for(var track:new HashSet<>(clips.values()))for(var clip:track.clips)for(var n:clip.notes){
            all.add(n.start());if(!ids.contains(n.id()))pinned.add(n.start());
        }
        all.addAll(groups.keySet());
        var out=new ArrayList<Attack>();
        for(var e:groups.entrySet()){
            long tick=e.getKey(),low=Long.MIN_VALUE,high=Long.MAX_VALUE;
            for(var t:e.getValue()){low=Math.max(low,t.clip.start-t.note.start());high=Math.min(high,t.clip.end-t.note.end());}
            // Half-gap bounds ensure independently shifted adjacent attack groups
            // cannot collide or reverse. An unselected chord tone pins the attack.
            Long prev=all.lower(tick),next=all.higher(tick);
            if(prev!=null)low=Math.max(low,-(tick-prev-1)/(symmetric?2:1));
            if(next!=null)high=Math.min(high,(next-tick-1)/(symmetric?2:1));
            if(pinned.contains(tick))low=high=0;
            out.add(new Attack(tick,e.getValue(),low,high));
        }
        return out;
    }
    static void humanize(Map<StudioProject.Clip,StudioProject.Track> clips,Set<UUID> selection,int ticks,int velocity,long seed){
        if(ticks<0||ticks>480||velocity<0||velocity>63)throw new IllegalArgumentException("Invalid humanization amount");
        var rng=new Random(seed);var replacements=new HashMap<UUID,EditableNote>();
        for(var attack:attacks(clips,selection,true)){
            long shift=Math.clamp(rng.nextInt(-ticks,ticks+1),attack.low,attack.high);
            int delta=rng.nextInt(-velocity,velocity+1);
            for(var t:attack.notes){var n=t.note;replacements.put(n.id(),velocity(n.move(0,shift),n.velocity()+delta));}
        }
        apply(clips,replacements);
    }
    static void ramp(Map<StudioProject.Clip,StudioProject.Track> clips,Set<UUID> selection,int first,int last,boolean relative){
        int max=relative?300:127;
        if(first<1||first>max||last<1||last>max)throw new IllegalArgumentException("Invalid velocity ramp");
        var notes=targets(clips,selection);if(notes.isEmpty())return;
        long start=notes.stream().mapToLong(t->t.note.start()).min().orElseThrow(),end=notes.stream().mapToLong(t->t.note.start()).max().orElseThrow();
        var replacements=new HashMap<UUID,EditableNote>();
        for(var target:notes){
            var n=target.note;double f=end==start?0:(n.start()-start)/(double)(end-start),value=first+(last-first)*f;
            replacements.put(n.id(),velocity(n,(int)Math.round(relative?n.velocity()*value/100:value)));
        }
        apply(clips,replacements);
    }
    static void gate(Map<StudioProject.Clip,StudioProject.Track> clips,Set<UUID> selection,int percent){
        if(percent<1||percent>400)throw new IllegalArgumentException("Invalid gate percentage");
        var replacements=new HashMap<UUID,EditableNote>();
        for(var t:targets(clips,selection)){
            var n=t.note;long length=Math.max(1,Math.round((n.end()-n.start())*percent/100.0));
            replacements.put(n.id(),n.resize(Math.min(t.clip.end,n.start()+length)));
        }
        apply(clips,replacements);
    }
    /** Move only exact straight offbeats. A repeated application does not
     * continuously push already-swung off-grid notes farther. */
    static int swing(Map<StudioProject.Clip,StudioProject.Track> clips,Set<UUID> selection,StudioSnapGrid grid,int percent){
        if(grid.divisions()%2!=0||percent<50||percent>75)throw new IllegalArgumentException("Swing needs an even snap division and 50–75%");
        var replacements=new HashMap<UUID,EditableNote>();int count=0;
        for(var attack:attacks(clips,selection,false)){
            long index=grid.floorIndex(attack.tick);
            if(index%2==0||grid.tick(index)!=attack.tick)continue;
            long a=grid.tick(index-1),b=grid.tick(index+1),shift=a+Math.round((b-a)*percent/100.0)-attack.tick;
            if(shift==0||shift<attack.low||shift>attack.high)continue;
            for(var target:attack.notes){var n=target.note;replacements.put(n.id(),n.move(0,shift));count++;}
        }
        apply(clips,replacements);return count;
    }
}

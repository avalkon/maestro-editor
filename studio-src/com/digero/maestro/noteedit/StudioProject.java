package com.digero.maestro.noteedit;

import com.digero.common.abc.LotroInstrument;
import java.util.*;

/** Studio owns every clip and note; the imported file is never a write target. */
public final class StudioProject {
    public static final int PPQ = 960;
    public static final int MAX_TRACKS = 64;
    public static final long MAX_TICK = 100_000_000L;
    public record Tempo(long tick, int mpq) {}
    public record Marker(long tick, String name) {}
    public record Meter(long tick,int numerator,int denominator) {}
    public record ClipGroup(UUID id,String name,Set<UUID> members) {
        public ClipGroup {members=Collections.unmodifiableSet(new LinkedHashSet<>(members));}
    }
    public final List<Meter> meterChanges=new ArrayList<>();
    public final List<ClipGroup> clipGroups=new ArrayList<>();
    public static final class Bus {
        UUID id;String name;int level=100;boolean mute,solo;
        Bus(UUID id,String name){this.id=id;this.name=name;}
        public String toString(){return name;}
    }
    public final List<Bus> buses=new ArrayList<>();
    Bus bus(Track t){return t.busId==null?null:buses.stream().filter(b->b.id.equals(t.busId)).findFirst().orElse(null);}
    int busLevel(Track t){var bus=bus(t);return bus==null?100:bus.level;}
    Bus addBus(String name){name=name.strip();if(name.isEmpty()||name.length()>120||buses.size()>=64)throw new IllegalArgumentException("Invalid bus name or bus limit");for(var b:buses)if(b.name.equalsIgnoreCase(name))throw new IllegalArgumentException("Bus name already exists");var b=new Bus(UUID.randomUUID(),name);buses.add(b);return b;}
    void removeBus(Bus bus){buses.remove(bus);for(var t:tracks)if(bus.id.equals(t.busId))t.busId=null;}

    public Meter meterAt(long tick){
        Meter result=new Meter(0,numerator,denominator);
        for(var m:meterChanges){if(m.tick()>tick)break;result=m;}return result;
    }
    private static boolean validMeter(int n,int d){return n>=1&&n<=32&&d>=1&&d<=32&&Integer.bitCount(d)==1;}
    public void meter(long tick,int n,int d){
        if(tick<0||tick>MAX_TICK||!validMeter(n,d))throw new IllegalArgumentException("Invalid time signature");
        if(tick==0){numerator=n;denominator=d;}else {meterChanges.removeIf(m->m.tick()==tick);meterChanges.add(new Meter(tick,n,d));meterChanges.sort(Comparator.comparingLong(Meter::tick));}
    }
    StudioMeterMap meterMap(){return new StudioMeterMap(this);}
    public ClipGroup groupFor(UUID id){return clipGroups.stream().filter(g->g.members().contains(id)).findFirst().orElse(null);}
    public Set<UUID> expandGroups(Collection<UUID> ids){
        Set<UUID> expanded=new LinkedHashSet<>(ids);for(var g:clipGroups)if(!Collections.disjoint(g.members(),ids))expanded.addAll(g.members());return expanded;
    }
    public void groupClips(String name,Collection<UUID> ids){
        var members=expandGroups(ids);if(members.size()<2||name.isBlank())throw new IllegalArgumentException("Select at least two clips and enter a group name.");
        clipGroups.removeIf(g->!Collections.disjoint(g.members(),members));clipGroups.add(new ClipGroup(UUID.randomUUID(),name.strip(),members));
    }
    public void ungroupClips(Collection<UUID> ids){clipGroups.removeIf(g->!Collections.disjoint(g.members(),ids));}
    public void pruneGroups(){
        Set<UUID> live=new HashSet<>();for(var t:tracks)for(var c:t.clips)live.add(c.id);
        clipGroups.replaceAll(g->{Set<UUID> keep=new LinkedHashSet<>(g.members());keep.retainAll(live);return new ClipGroup(g.id(),g.name(),keep);});
        clipGroups.removeIf(g->g.members().size()<2);
    }
    public String title = "Untitled composition", composer = "", transcriber = "";
    public int numerator = 4, denominator = 4, masterLevel = 100;
    public final List<Tempo> tempos = new ArrayList<>(List.of(new Tempo(0,500_000)));
    public final List<Marker> markers = new ArrayList<>();
    public final List<Track> tracks = new ArrayList<>();
    public final List<String> sourcePaths = new ArrayList<>();
    public final List<StudioPhrase> phrases=new ArrayList<>();

    public static final class Track {
        public UUID id = UUID.randomUUID();
        public UUID busId;
        public String name;
        public int program = 0, level = 100, pan = 64, color, customColor = -1;
        public boolean mute, solo, armed, drums;
        public String lotro = LotroInstrument.DEFAULT_INSTRUMENT.name();
        public final List<Clip> clips = new ArrayList<>();
        public final NavigableMap<Long,Integer> volumeAutomation=new TreeMap<>(),panAutomation=new TreeMap<>();
        final Map<Integer,NavigableMap<Long,Integer>> extraAutomation=new TreeMap<>();
        final Map<Integer,StudioAutomation.Curve> extraCurves=new TreeMap<>();
        Set<Integer> automationLanes(){var set=new TreeSet<Integer>();set.add(7);set.add(10);extraAutomation.forEach((cc,points)->{if(!points.isEmpty())set.add(cc);});set.addAll(extraCurves.keySet());return set;}
        void copyAutomation(Track from){for(int cc:from.automationLanes()){automation(cc).putAll(from.automation(cc));curve(cc,from.curve(cc));}}
        long automationEnd(){
            long end=Math.max(volumeAutomation.isEmpty()?0:volumeAutomation.lastKey(),panAutomation.isEmpty()?0:panAutomation.lastKey());
            for(var points:extraAutomation.values())if(!points.isEmpty())end=Math.max(end,points.lastKey());
            return end;
        }
        public NavigableMap<Long,Integer> automation(int cc){
            return switch(cc){case 7->volumeAutomation;case 10->panAutomation;default->{if(!StudioAutomation.supported(cc))throw new IllegalArgumentException("Unsupported automation controller");yield extraAutomation.computeIfAbsent(cc,k->new TreeMap<>());}};
        }
        StudioAutomation.Curve volumeCurve=StudioAutomation.Curve.STEP,panCurve=StudioAutomation.Curve.STEP;
        StudioAutomation.Curve curve(int cc){return switch(cc){case 7->volumeCurve;case 10->panCurve;default->{if(!StudioAutomation.supported(cc))throw new IllegalArgumentException("Unsupported controller");yield extraCurves.getOrDefault(cc,StudioAutomation.Curve.STEP);}};}
        void curve(int cc,StudioAutomation.Curve curve){Objects.requireNonNull(curve);if(cc==7)volumeCurve=curve;else if(cc==10)panCurve=curve;else if(!StudioAutomation.supported(cc))throw new IllegalArgumentException("Unsupported controller");else if(curve==StudioAutomation.Curve.STEP)extraCurves.remove(cc);else extraCurves.put(cc,curve);}
        int initialControl(int cc){return cc==7?level:cc==10?pan:StudioAutomation.initial(cc);}
        public int controlAt(int cc,long tick){return StudioAutomation.value(automation(cc),initialControl(cc),curve(cc),tick,StudioAutomation.max(cc));}
        NavigableMap<Long,Integer> renderedAutomation(int cc,long end){return StudioAutomation.events(automation(cc),initialControl(cc),curve(cc),end,StudioAutomation.max(cc));}
        public void automationPoint(int cc,long tick,int value){
            if(tick<0||tick>MAX_TICK||value<0||value>StudioAutomation.max(cc))throw new IllegalArgumentException("Invalid automation point");
            automation(cc).put(tick,value);
        }
        Track(String name, int color) { this.name=name;this.color=color; }
        public List<EditableNote> notes() {
            return clips.stream().flatMap(c->c.notes.stream())
                .sorted(Comparator.comparingLong(EditableNote::start)).toList();
        }
        public LotroInstrument instrument() { return LotroInstrument.valueOf(lotro); }
        @Override public String toString(){return name;}
    }
    public static final class Clip {
        public UUID id=UUID.randomUUID();
        public String name;
        public long start,end;
        private final StudioNoteList indexedNotes=new StudioNoteList();
        public final List<EditableNote> notes=indexedNotes;
        List<EditableNote> notesIn(long from,long to){return indexedNotes.overlapping(from,to);}
        int lowPitch(){return indexedNotes.lowPitch();}
        int highPitch(){return indexedNotes.highPitch();}
        int peakVelocity(){return indexedNotes.peakVelocity();}
        Clip(String name,long start,long end){this.name=name;this.start=start;this.end=end;}
        @Override public String toString(){return name;}
    }
    public long bar(){return PPQ*4L*numerator/denominator;}
    public long length(){
        return Math.max(bar()*8,songEnd());
    }
    public long songEnd(){
        long clipsEnd=-1,automationEnd=0;
        for(var t:tracks){for(var c:t.clips)clipsEnd=Math.max(clipsEnd,c.end);automationEnd=Math.max(automationEnd,t.automationEnd());}
        return Math.max(clipsEnd<0?bar():clipsEnd,automationEnd);
    }
    public int bpm(long tick){
        int mpq=500_000;
        for(Tempo t:tempos){if(t.tick()>tick)break;mpq=t.mpq();}
        return (int)Math.round(60_000_000.0/mpq);
    }
    public void tempo(long tick,int bpm){
        if(tick<0||tick>MAX_TICK||bpm<10||bpm>600)throw new IllegalArgumentException("Invalid tempo");
        tempos.removeIf(t->t.tick()==tick);tempos.add(new Tempo(tick,(int)Math.round(60_000_000.0/bpm)));
        tempos.sort(Comparator.comparingLong(Tempo::tick));
    }
    public double secondsAt(long tick){
        long last=0;int mpq=500_000;double us=0;
        for(Tempo t:tempos){if(t.tick()>tick)break;us+=(t.tick()-last)*(double)mpq/PPQ;last=t.tick();mpq=t.mpq();}
        return (us+(tick-last)*(double)mpq/PPQ)/1_000_000;
    }
    public Track addTrack(String name,boolean drums){
        if(tracks.size()>=MAX_TRACKS)throw new IllegalStateException("Composer supports up to "+MAX_TRACKS+" independent tracks.");
        Track track=new Track(name,tracks.size()%8);track.drums=drums;
        var instrument=drums?LotroInstrument.BASIC_DRUM:LotroInstrument.DEFAULT_INSTRUMENT;
        track.lotro=instrument.name();track.program=instrument.midi.id();tracks.add(track);renameTrack(track,name);return track;
    }
    /** Track numbers are project ordinals, independent of MIDI channel allocation. */
    public int trackNumber(Track track){return tracks.indexOf(track)+1;}
    /** Preserve unique names and number duplicate groups without colliding with existing suffixes. */
    public void renameTrack(Track target,String requested){
        if(!tracks.contains(target))throw new IllegalArgumentException("Track is not in project");
        String base=requested.strip();if(base.isEmpty())throw new IllegalArgumentException("Empty track name");
        if(tracks.stream().anyMatch(t->t!=target&&t.name.equalsIgnoreCase(requested.strip())))
            base=base.replaceFirst(" [1-9][0-9]*$","");
        Set<String> used=new HashSet<>();
        List<Track> plain=new ArrayList<>();
        boolean numbered=false;
        for(Track t:tracks)if(t!=target){
            String name=t.name;
            used.add(name.toLowerCase(Locale.ROOT));
            if(name.equalsIgnoreCase(base))plain.add(t);
            else if(name.regionMatches(true,0,base+" ",0,base.length()+1)&&name.substring(base.length()+1).matches("[1-9][0-9]*"))numbered=true;
        }
        if(plain.isEmpty()&&!numbered){target.name=base;return;}
        int next=1;
        for(Track t:plain){while(used.contains((base+" "+next).toLowerCase(Locale.ROOT)))next++;t.name=base+" "+next;used.add(t.name.toLowerCase(Locale.ROOT));next++;}
        while(used.contains((base+" "+next).toLowerCase(Locale.ROOT)))next++;
        target.name=base+" "+next;
    }
    /** Keep GM percussion on channel 10 of each logical MIDI port. */
    public int route(Track track){
        int melodic=0,drums=0;
        for(var t:tracks){if(t==track){if(t.drums)return drums*16+9;int ch=melodic%15;return melodic/15*16+(ch>=9?ch+1:ch);}if(t.drums)drums++;else melodic++;}
        throw new IllegalArgumentException("Track is not in project");
    }
    public int channel(Track track){return route(track)%16;}
    public int port(Track track){return route(track)/16;}
    public int portCount(){return tracks.stream().mapToInt(this::port).max().orElse(0)+1;}
    public boolean audible(Track track) {
        var bus=bus(track);
        boolean anySolo=tracks.stream().anyMatch(t->t.solo||bus(t)!=null&&bus(t).solo);
        return !track.mute&&(bus==null||!bus.mute)&&(!anySolo||track.solo||bus!=null&&bus.solo);
    }
    public Clip addClip(Track track,String name,long start,long end){
        if(start<0||end<=start||end>MAX_TICK)throw new IllegalArgumentException("Invalid clip range");
        Clip c=new Clip(name,start,end);track.clips.add(c);sort(track);return c;
    }
    public static void sort(Track track){track.clips.sort(Comparator.comparingLong(c->c.start));}
    public void move(Track track,Clip clip,long start){
        long d=start-clip.start;if(start<0||clip.end+d>MAX_TICK)throw new IllegalArgumentException("Invalid clip position");
        clip.start+=d;clip.end+=d;
        clip.notes.replaceAll(n->n.move(0,d));sort(track);
    }
    public void moveTo(Track from,Track to,Clip clip,long start){
        if(!from.clips.contains(clip)||!tracks.contains(to)||start<0||start>MAX_TICK-(clip.end-clip.start))throw new IllegalArgumentException("Invalid track or clip position");
        if(from!=to){from.clips.remove(clip);to.clips.add(clip);}
        move(to,clip,start);
        if(from!=to)clip.notes.replaceAll(n->new EditableNote(n.id(),n.pitch(),n.velocity(),channel(to),n.start(),n.end()));
    }
    public Clip copyTo(Track to,Clip source,long start){
        return pasteClip(to,source.name+" copy",source.start,source.end,List.copyOf(source.notes),start);
    }
    public Clip pasteClip(Track to,String name,long sourceStart,long sourceEnd,List<EditableNote> notes,long start){
        long length=sourceEnd-sourceStart;Clip copy=addClip(to,name,start,start+length);
        for(var n:notes)copy.notes.add(EditableNote.create(n.pitch(),n.velocity(),channel(to),start+n.start()-sourceStart,start+n.end()-sourceStart));
        return copy;
    }
    public Track duplicateTrack(Track from){
        Track t=addTrack(from.name.replaceFirst(" [1-9][0-9]*$",""),from.drums);
        t.busId=from.busId;t.program=from.program;t.lotro=from.lotro;t.color=from.color;t.customColor=from.customColor;t.level=from.level;t.pan=from.pan;t.mute=from.mute;t.copyAutomation(from);
        for(var c:from.clips)pasteClip(t,c.name,c.start,c.end,List.copyOf(c.notes),c.start);
        tracks.remove(t);tracks.add(tracks.indexOf(from)+1,t);return t;
    }
    public void reorder(Track t,int direction){
        int a=tracks.indexOf(t),b=a+direction;if(a>=0&&b>=0&&b<tracks.size())Collections.swap(tracks,a,b);
    }
    public void moveTrack(Track t,int index){
        if(!tracks.contains(t)||index<0||index>=tracks.size())throw new IllegalArgumentException("Invalid track position");
        tracks.remove(t);tracks.add(index,t);
    }
    public Clip mergeNext(Track t,Clip c){
        int index=t.clips.indexOf(c);
        if(index<0||index+1>=t.clips.size())throw new IllegalArgumentException("No next clip on this track.");
        Clip other=t.clips.get(index+1);c.end=Math.max(c.end,other.end);c.notes.addAll(other.notes);
        t.clips.remove(other);pruneGroups();return c;
    }
    /** Non-destructive edge resize: never retime or truncate authored notes. */
    public void resizeBounds(Track track,Clip clip,long start,long end){
        if(!track.clips.contains(clip)||start<0||end<=start||end>MAX_TICK||clip.notes.stream().anyMatch(n->n.start()<start||n.end()>end))throw new IllegalArgumentException("Clip bounds must contain all existing notes.");
        clip.start=start;clip.end=end;sort(track);
    }
    static long slipDelta(Clip c,long desired,StudioSnapGrid grid){
        if(c.notes.isEmpty())return 0;
        long min=c.start-c.notes.stream().mapToLong(EditableNote::start).min().orElse(c.start);
        long max=c.end-c.notes.stream().mapToLong(EditableNote::end).max().orElse(c.end);
        if(desired==0)return 0;
        long first=c.notes.stream().mapToLong(EditableNote::start).min().orElse(c.start);
        return grid.nearestInRange(first+desired,first+min,first+max)-first;
    }
    public void slip(Clip c,long delta){
        if(c.notes.stream().anyMatch(n->n.start()+delta<c.start||n.end()+delta>c.end))throw new IllegalArgumentException("Slip would cut a note at the clip edge.");
        c.notes.replaceAll(n->n.move(0,delta));
    }
    public void stretch(Clip c,long length){
        if(length<1||c.start+length>MAX_TICK)throw new IllegalArgumentException("Invalid target length");
        double ratio=length/(double)(c.end-c.start);long newEnd=c.start+length;
        c.notes.replaceAll(n->{
            long start=Math.clamp(c.start+Math.round((n.start()-c.start)*ratio),c.start,newEnd-1);
            long end=Math.clamp(c.start+Math.round((n.end()-c.start)*ratio),start+1,newEnd);
            return new EditableNote(n.id(),n.pitch(),n.velocity(),n.channel(),start,end);
        });c.end=newEnd;
    }
    public Clip duplicate(Track track,Clip clip){
        long len=clip.end-clip.start;
        Clip next=addClip(track,clip.name+" copy",clip.end,clip.end+len);
        for(var n:clip.notes)next.notes.add(EditableNote.create(n.pitch(),n.velocity(),n.channel(),n.start()+len,n.end()+len));
        return next;
    }
    /** Split crossing notes into two attacks, as explicitly described by the UI. */
    public Clip split(Track track,Clip clip,long tick){
        if(tick<=clip.start||tick>=clip.end)throw new IllegalArgumentException("Place the playhead inside the selected clip.");
        Clip right=addClip(track,clip.name+" B",tick,clip.end);clip.end=tick;
        List<EditableNote> left=new ArrayList<>();
        for(var n:clip.notes){
            if(n.start()>=tick)right.notes.add(n);
            else if(n.end()<=tick)left.add(n);
            else {left.add(n.resize(tick));right.notes.add(EditableNote.create(n.pitch(),n.velocity(),n.channel(),tick,n.end()));}
        }
        clip.notes.clear();clip.notes.addAll(left);
        var group=groupFor(clip.id);if(group!=null){var ids=new LinkedHashSet<>(group.members());ids.add(right.id);clipGroups.set(clipGroups.indexOf(group),new ClipGroup(group.id(),group.name(),ids));}return right;
    }
    public void validate(){
        if(numerator<1||numerator>32||denominator<1||denominator>32||Integer.bitCount(denominator)!=1||
           masterLevel<0||masterLevel>127||tempos.isEmpty()||tempos.getFirst().tick()!=0)
            throw new IllegalArgumentException("Invalid project settings");
        long meterPrev=0;for(var m:meterChanges){if(m.tick()<=meterPrev||m.tick()>MAX_TICK||!validMeter(m.numerator(),m.denominator()))throw new IllegalArgumentException("Invalid meter map");meterPrev=m.tick();}
        long prev=-1;for(Tempo t:tempos){if(t.tick()<=prev||t.tick()>MAX_TICK||t.mpq()<1||t.mpq()>0xFFFFFF)throw new IllegalArgumentException("Invalid tempo map");prev=t.tick();}
        if(tracks.size()>MAX_TRACKS)throw new IllegalArgumentException("Too many independent tracks");
        Set<UUID> ids=new HashSet<>();
        if(buses.size()>64)throw new IllegalArgumentException("Too many buses");
        Set<String> names=new HashSet<>();for(var b:buses)if(b.id==null||!ids.add(b.id)||b.name==null||b.name.isBlank()||b.name.length()>120||!names.add(b.name.toLowerCase(Locale.ROOT))||b.level<0||b.level>127)throw new IllegalArgumentException("Invalid mixer bus");
        for(Marker m:markers)if(m.tick()<0||m.tick()>MAX_TICK)throw new IllegalArgumentException("Invalid marker");
        for(Track t:tracks){
            if(!ids.add(t.id)||t.program<0||t.program>127||t.pan<0||t.pan>127||t.level<0||t.level>127||t.color<0||t.color>7||t.customColor< -1||t.customColor>0xffffff)throw new IllegalArgumentException("Invalid track");
            if(t.busId!=null&&bus(t)==null)throw new IllegalArgumentException("Unknown track bus");
            t.instrument();
            for(int cc:t.automationLanes())for(var point:t.automation(cc).entrySet())
                if(point.getKey()<0||point.getKey()>MAX_TICK||point.getValue()<0||point.getValue()>StudioAutomation.max(cc))throw new IllegalArgumentException("Invalid automation point");
            for(Clip c:t.clips){
                if(!ids.add(c.id)||c.start<0||c.end<=c.start||c.end>MAX_TICK)throw new IllegalArgumentException("Invalid clip");
                for(var n:c.notes)if(!ids.add(n.id())||n.start()<c.start||n.end()>c.end)throw new IllegalArgumentException("Invalid note or duplicate identifier");
            }
        }
        Set<UUID> clipIds=new HashSet<>(),grouped=new HashSet<>();for(var t:tracks)for(var c:t.clips)clipIds.add(c.id);
        for(var g:clipGroups){if(!ids.add(g.id())||g.name().isBlank()||g.members().size()<2)throw new IllegalArgumentException("Invalid clip group");for(UUID id:g.members())if(!clipIds.contains(id)||!grouped.add(id))throw new IllegalArgumentException("Invalid or overlapping clip group membership");}
    }
    public static StudioProject blank(){
        StudioProject p=new StudioProject();Track t=p.addTrack("Lute of Ages",false);p.addClip(t,"New phrase",0,p.bar()*4);return p;
    }
    public static StudioProject demo(){
        StudioProject p=new StudioProject();p.title="Lanterns at dusk";
        p.tempo(0,108);p.markers.add(new Marker(0,"Opening"));p.markers.add(new Marker(p.bar()*4,"Variation"));
        int[] programs={24,42,73,0};String[] names={"Lute","Strings","Flute","Piano"};
        String[] instruments={"LUTE_OF_AGES","BARDIC_FIDDLE","BASIC_FLUTE","BASIC_HARP"};
        int[][] chord={{48,52,55},{45,48,52},{50,53,57},{43,47,50}};
        for(int i=0;i<4;i++){
            Track t=p.addTrack(names[i],false);t.program=programs[i];t.lotro=instruments[i];t.pan=40+16*i;t.level=100-i*9;
            for(int c=0;c<2;c++){
                Clip clip=p.addClip(t,c==0?"Opening":"Variation",c*p.bar()*4,(c+1)*p.bar()*4);
                for(int bar=0;bar<4;bar++){
                    long s=clip.start+bar*p.bar();
                    for(int j=0;j<(i==1?2:8);j++){
                        long at=s+j*(i==1?PPQ*2L:PPQ/2L);
                        int pitch=chord[bar][(j+c)%3]+(i==2?24:i==3?12:0);
                        if(i==1)pitch+=12;
                        clip.notes.add(EditableNote.create(pitch,65+(j*7+i*9)%36,i,at,at+(i==1?PPQ*2L-80:PPQ/2L-70)));
                    }
                }
            }
        }
        return p;
    }
}

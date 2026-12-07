package com.digero.maestro.noteedit;

import com.digero.common.abc.LotroInstrument;
import com.digero.common.abctomidi.AbcInfo;
import com.digero.common.abctomidi.AbcToMidi;
import com.digero.maestro.abc.ChordLimitReport;
import javax.sound.midi.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class StudioIO {
    private StudioIO(){}
    public record Imported(StudioProject project,List<String> warnings){}
    public record AbcExport(String text,List<String> warnings){}
    private static final String MAGIC="COMPOSER/7", V6_MAGIC="COMPOSER/6", V5_MAGIC="COMPOSER/5", V4_MAGIC="COMPOSER/4", V3_MAGIC="MAESTRO-STUDIO/3", V2_MAGIC="MAESTRO-STUDIO/2", LEGACY_MAGIC="MAESTRO-STUDIO/1", PHRASE_MAGIC="MAESTRO-PHRASE/1";
    private static final int MAX_ITEMS=2_000_000;
    private static void uuid(DataOutputStream o,UUID id)throws IOException{o.writeLong(id.getMostSignificantBits());o.writeLong(id.getLeastSignificantBits());}
    private static UUID uuid(DataInputStream i)throws IOException{return new UUID(i.readLong(),i.readLong());}
    private static int count(DataInputStream i,int max)throws IOException{int n=i.readInt();if(n<0||n>max)throw new IOException("Invalid item count");return n;}
    private static void writeAutomation(DataOutputStream o,StudioProject.Track t)throws IOException{
        for(int cc:new int[]{7,10}){var points=t.automation(cc);o.writeInt(points.size());for(var e:points.entrySet()){o.writeLong(e.getKey());o.writeInt(e.getValue());}}
    }
    private static void readAutomation(DataInputStream i,StudioProject.Track t)throws IOException{
        for(int cc:new int[]{7,10})for(int n=count(i,MAX_ITEMS);n>0;n--)t.automationPoint(cc,i.readLong(),i.readInt());
    }
    private static void writePhrase(DataOutputStream o,StudioPhrase p)throws IOException{
        o.writeUTF(p.name());o.writeLong(p.length());o.writeInt(p.notes().size());
        for(var n:p.notes()){o.writeInt(n.pitch());o.writeInt(n.velocity());o.writeLong(n.start());o.writeLong(n.end());}
    }
    private static StudioPhrase readPhrase(DataInputStream i)throws IOException{
        String name=i.readUTF();long length=i.readLong();List<StudioPhrase.Note> notes=new ArrayList<>();
        for(int n=count(i,MAX_ITEMS);n>0;n--)notes.add(new StudioPhrase.Note(i.readInt(),i.readInt(),i.readLong(),i.readLong()));
        return new StudioPhrase(name,length,notes);
    }
    public static void savePhrase(StudioProject project,StudioPhrase phrase,Path path)throws IOException{
        protect(project,path);ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try(DataOutputStream o=new DataOutputStream(buffer)){o.writeUTF(PHRASE_MAGIC);writePhrase(o,phrase);}
        atomic(path,buffer.toByteArray());
    }
    public static StudioPhrase openPhrase(Path path)throws IOException{
        if(Files.size(path)>128*1024*1024)throw new IOException("Phrase file too large");
        try(DataInputStream i=new DataInputStream(Files.newInputStream(path))){
            if(!PHRASE_MAGIC.equals(i.readUTF()))throw new IOException("Not a Composer phrase file");
            var phrase=readPhrase(i);if(i.read()!=-1)throw new IOException("Unexpected phrase data");return phrase;
        }catch(IllegalArgumentException e){throw new IOException("Invalid phrase",e);}
    }
    public static byte[] bytes(StudioProject p)throws IOException{
        p.validate();ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try(DataOutputStream o=new DataOutputStream(buffer)){
            o.writeUTF(MAGIC);o.writeUTF(p.title);o.writeUTF(p.composer);o.writeUTF(p.transcriber);o.writeInt(p.numerator);o.writeInt(p.denominator);o.writeInt(p.masterLevel);
            o.writeInt(p.tempos.size());for(var t:p.tempos){o.writeLong(t.tick());o.writeInt(t.mpq());}
            o.writeInt(p.markers.size());for(var m:p.markers){o.writeLong(m.tick());o.writeUTF(m.name());}
            o.writeInt(p.sourcePaths.size());for(String s:p.sourcePaths)o.writeUTF(s);
            o.writeInt(p.tracks.size());for(var t:p.tracks){
                uuid(o,t.id);o.writeUTF(t.name);o.writeInt(t.program);o.writeInt(t.level);o.writeInt(t.pan);o.writeInt(t.color);o.writeInt(t.customColor);
                o.writeBoolean(t.mute);o.writeBoolean(t.solo);o.writeBoolean(t.armed);o.writeBoolean(t.drums);o.writeUTF(t.lotro);writeAutomation(o,t);o.writeUTF(t.volumeCurve.name());o.writeUTF(t.panCurve.name());o.writeBoolean(t.busId!=null);if(t.busId!=null)uuid(o,t.busId);
                var extra=t.automationLanes().stream().filter(cc->cc!=7&&cc!=10).toList();o.writeInt(extra.size());
                for(int cc:extra){o.writeInt(cc);o.writeUTF(t.curve(cc).name());var points=t.automation(cc);o.writeInt(points.size());for(var point:points.entrySet()){o.writeLong(point.getKey());o.writeInt(point.getValue());}}
                o.writeInt(t.clips.size());for(var c:t.clips){
                    uuid(o,c.id);o.writeUTF(c.name);o.writeLong(c.start);o.writeLong(c.end);o.writeInt(c.notes.size());
                    for(var n:c.notes){uuid(o,n.id());o.writeInt(n.pitch());o.writeInt(n.velocity());o.writeInt(n.channel());o.writeLong(n.start());o.writeLong(n.end());}
                }
            }
            o.writeInt(p.phrases.size());for(var phrase:p.phrases)writePhrase(o,phrase);
            o.writeInt(p.meterChanges.size());for(var m:p.meterChanges){o.writeLong(m.tick());o.writeInt(m.numerator());o.writeInt(m.denominator());}
            o.writeInt(p.clipGroups.size());for(var g:p.clipGroups){uuid(o,g.id());o.writeUTF(g.name());o.writeInt(g.members().size());for(var id:g.members())uuid(o,id);}
            o.writeInt(p.buses.size());for(var b:p.buses){uuid(o,b.id);o.writeUTF(b.name);o.writeInt(b.level);o.writeBoolean(b.mute);o.writeBoolean(b.solo);}
        }
        return buffer.toByteArray();
    }
    public static StudioProject decode(byte[] bytes)throws IOException{
        try(DataInputStream i=new DataInputStream(new ByteArrayInputStream(bytes))){
            String format=i.readUTF();boolean legacy=LEGACY_MAGIC.equals(format),v7=MAGIC.equals(format),v6=v7||V6_MAGIC.equals(format),v5=v6||V5_MAGIC.equals(format),v4=v5||V4_MAGIC.equals(format),v3=v4||V3_MAGIC.equals(format);if(!legacy&&!v3&&!V2_MAGIC.equals(format))throw new IOException("Not a supported Composer project");
            StudioProject p=new StudioProject();p.title=i.readUTF();if(v3){p.composer=i.readUTF();p.transcriber=i.readUTF();}p.numerator=i.readInt();p.denominator=i.readInt();p.masterLevel=i.readInt();
            p.tempos.clear();for(int n=count(i,MAX_ITEMS);n>0;n--)p.tempos.add(new StudioProject.Tempo(i.readLong(),i.readInt()));
            for(int n=count(i,MAX_ITEMS);n>0;n--)p.markers.add(new StudioProject.Marker(i.readLong(),i.readUTF()));
            for(int n=count(i,4096);n>0;n--)p.sourcePaths.add(i.readUTF());
            for(int n=count(i,StudioProject.MAX_TRACKS);n>0;n--){
                UUID id=uuid(i);var t=new StudioProject.Track(i.readUTF(),0);t.id=id;t.program=i.readInt();t.level=i.readInt();t.pan=i.readInt();t.color=i.readInt();if(v3)t.customColor=i.readInt();
                t.mute=i.readBoolean();t.solo=i.readBoolean();t.armed=i.readBoolean();t.drums=i.readBoolean();t.lotro=i.readUTF();p.tracks.add(t);if(!legacy)readAutomation(i,t);if(v5){t.volumeCurve=StudioAutomation.Curve.valueOf(i.readUTF());t.panCurve=StudioAutomation.Curve.valueOf(i.readUTF());}if(v6&&i.readBoolean())t.busId=uuid(i);
                if(v7){Set<Integer> seen=new HashSet<>();for(int count=count(i,130);count>0;count--){int cc=i.readInt();if(cc==7||cc==10||!StudioAutomation.supported(cc)||!seen.add(cc))throw new IOException("Invalid controller lane");t.curve(cc,StudioAutomation.Curve.valueOf(i.readUTF()));for(int point=count(i,MAX_ITEMS);point>0;point--)t.automationPoint(cc,i.readLong(),i.readInt());}}
                for(int k=count(i,MAX_ITEMS);k>0;k--){
                    UUID cid=uuid(i);var c=new StudioProject.Clip(i.readUTF(),i.readLong(),i.readLong());c.id=cid;t.clips.add(c);
                    for(int j=count(i,MAX_ITEMS);j>0;j--)c.notes.add(new EditableNote(uuid(i),i.readInt(),i.readInt(),i.readInt(),i.readLong(),i.readLong()));
                }
            }
            if(!legacy)for(int n=count(i,MAX_ITEMS);n>0;n--)p.phrases.add(readPhrase(i));
            if(v4){
                for(int n=count(i,MAX_ITEMS);n>0;n--)p.meterChanges.add(new StudioProject.Meter(i.readLong(),i.readInt(),i.readInt()));
                for(int n=count(i,MAX_ITEMS);n>0;n--){UUID id=uuid(i);String name=i.readUTF();Set<UUID> members=new LinkedHashSet<>();for(int k=count(i,MAX_ITEMS);k>0;k--)if(!members.add(uuid(i)))throw new IOException("Duplicate group member");p.clipGroups.add(new StudioProject.ClipGroup(id,name,members));}
            }
            if(v6)for(int n=count(i,64);n>0;n--){var b=new StudioProject.Bus(uuid(i),i.readUTF());b.level=i.readInt();b.mute=i.readBoolean();b.solo=i.readBoolean();p.buses.add(b);}
            if(i.read()!=-1)throw new IOException("Unexpected project data");p.validate();return p;
        }catch(IllegalArgumentException ex){throw new IOException("Invalid project: "+ex.getMessage(),ex);}
    }
    public static StudioProject open(Path path)throws IOException{
        if(Files.size(path)>128*1024*1024)throw new IOException("Project exceeds 128 MiB");
        return decode(Files.readAllBytes(path));
    }
    public static void protect(StudioProject p,Path target)throws IOException{protect(p.sourcePaths,target);}
    static void protect(List<String> sources,Path target)throws IOException{
        Path absolute=target.toFile().getCanonicalFile().toPath();
        for(String raw:sources){
            Path src=Path.of(raw);
            if(src.toFile().getCanonicalFile().toPath().equals(absolute)||
               (Files.exists(src)&&Files.exists(target)&&Files.isSameFile(src,target)))
                throw new IOException("Imported source files are read-only. Choose another destination.");
        }
    }
    public static void atomic(Path target,byte[] bytes)throws IOException{
        StudioProjectStore.writeAtomic(target,bytes,()->{});
    }
    public static void save(StudioProject p,Path file)throws IOException{protect(p,file);atomic(file,bytes(p));}
    static void meta(javax.sound.midi.Track track,int kind,byte[] value,long tick)throws InvalidMidiDataException{
        MetaMessage m=new MetaMessage();m.setMessage(kind,value,value.length);track.add(new MidiEvent(m,tick));
    }
    static void shortMsg(javax.sound.midi.Track track,int cmd,int channel,int a,int b,long tick)throws InvalidMidiDataException{
        track.add(new MidiEvent(new ShortMessage(cmd,channel,a,b),tick));
    }
    public static int lotroPitch(StudioProject.Track t,int sounding){return sounding-12*t.instrument().octaveDelta;}
    public static boolean playable(StudioProject.Track t,int sounding){
        return LotroPatch.isPlayableSoundingPitch(t.instrument().friendlyName,sounding,12*t.instrument().octaveDelta);
    }
    public static LotroInstrument mapProgram(int program){
        for(var i:LotroInstrument.values())if(i.midi.id()==program)return i;
        if(program<16)return LotroInstrument.BASIC_HARP;
        if(program<24)return LotroInstrument.LUTE_OF_AGES;
        if(program<32)return LotroInstrument.BASIC_LUTE;
        if(program<40)return LotroInstrument.BASIC_THEORBO;
        if(program<56)return LotroInstrument.BARDIC_FIDDLE;
        if(program<64)return LotroInstrument.LONELY_MOUNTAIN_BASSOON;
        if(program<72)return LotroInstrument.BASIC_HORN;
        if(program<80)return LotroInstrument.BASIC_FLUTE;
        if(program<96)return LotroInstrument.BASIC_CLARINET;
        if(program<112)return LotroInstrument.LUTE_OF_AGES;
        return LotroInstrument.BASIC_DRUM;
    }
    /** Studio channels remain independent; playback applies mute and solo dynamically. */
    public static Sequence sequence(StudioProject p,boolean audibleOnly,boolean keepRawLevels,boolean lotroPatches)throws Exception{
        return buildSequence(p,audibleOnly,keepRawLevels,lotroPatches,false,false,0,0);
    }
    /** Build each MIDI lane in timestamp order. Java Sound Track.add scans
     * backwards for out-of-order events; appending all automation first and
     * then inserting notes (or removing/reinserting routed messages) was
     * quadratic on long, automation-heavy compositions. Preserve the old
     * stable ordering at equal ticks: loop setup, controls, note offs, ons. */
    private static Sequence buildSequence(StudioProject p,boolean audibleOnly,boolean keepRawLevels,boolean lotroPatches,boolean routed,boolean loop,long loopStart,long loopEnd)throws Exception{
        p.validate();Sequence seq=new Sequence(Sequence.PPQ,StudioProject.PPQ);var conductor=seq.createTrack();
        long songEnd=p.songEnd();boolean multiPort=p.portCount()>1;
        meta(conductor,3,p.title.getBytes(StandardCharsets.UTF_8),0);
        for(var t:p.tempos){int v=t.mpq();meta(conductor,0x51,new byte[]{(byte)(v>>16),(byte)(v>>8),(byte)v},t.tick());}
        meta(conductor,0x58,new byte[]{(byte)p.numerator,(byte)Integer.numberOfTrailingZeros(p.denominator),24,8},0);
        for(var m:p.meterChanges)meta(conductor,0x58,new byte[]{(byte)m.numerator(),(byte)Integer.numberOfTrailingZeros(m.denominator()),24,8},m.tick());
        for(var m:p.markers)meta(conductor,6,m.name().getBytes(StandardCharsets.UTF_8),m.tick());
        for(var t:p.tracks){
            if(audibleOnly&&!p.audible(t))continue;
            var mt=seq.createTrack();int route=p.route(t),ch=route%16,bus=p.busLevel(t),program=lotroPatches?t.instrument().midi.id():t.program;
            meta(mt,3,t.name.getBytes(StandardCharsets.UTF_8),0);
            if(multiPort)meta(mt,0x21,new byte[]{(byte)(route/16)},0);
            List<MidiEvent> events=new ArrayList<>();
            var lanes=t.automationLanes();
            if(loop&&loopEnd>loopStart){
                if(routed){
                    addEvent(events,ShortMessage.CONTROL_CHANGE,ch,123,0,loopStart);
                    addEvent(events,ShortMessage.PROGRAM_CHANGE,ch,program,0,loopStart);
                }
                for(int cc:lanes)if(routed||cc!=7&&cc!=10)
                    events.add(new MidiEvent(StudioAutomation.message(ch,cc,t.controlAt(cc,loopStart)),loopStart));
            }
            addEvent(events,ShortMessage.PROGRAM_CHANGE,ch,program,0,0);
            addEvent(events,ShortMessage.CONTROL_CHANGE,ch,7,keepRawLevels?t.controlAt(7,0):effectiveLevel(p,t,0),0);
            addEvent(events,ShortMessage.CONTROL_CHANGE,ch,10,t.controlAt(10,0),0);
            for(int cc:lanes)for(var point:t.renderedAutomation(cc,songEnd).tailMap(0L,cc!=7&&cc!=10).entrySet()){
                if(point.getKey()>songEnd)continue;
                int value=cc==7&&!keepRawLevels?scaleLevel(point.getValue(),bus,p.masterLevel):point.getValue();
                events.add(new MidiEvent(StudioAutomation.message(ch,cc,value),point.getKey()));
            }
            record Edge(long tick,boolean on,EditableNote note){}
            List<Edge> edges=new ArrayList<>();
            for(var n:t.notes()){if(lotroPatches&&!playable(t,n.pitch()))continue;edges.add(new Edge(n.start(),true,n));edges.add(new Edge(n.end(),false,n));}
            edges.sort(Comparator.comparingLong(Edge::tick).thenComparing(Edge::on));
            for(var e:edges)addEvent(events,e.on?ShortMessage.NOTE_ON:ShortMessage.NOTE_OFF,ch,lotroPatches?lotroPitch(t,e.note.pitch()):e.note.pitch(),e.on?e.note.velocity():0,e.tick);
            events.sort(Comparator.comparingLong(MidiEvent::getTick)); // stable, same-tick ordering retained
            for(var e:events)mt.add(routed?new MidiEvent(StudioMidiRouting.encode(route,(ShortMessage)e.getMessage()),e.getTick()):e);
            meta(mt,0x2f,new byte[0],t.clips.stream().mapToLong(c->c.end).max().orElse(0));
        }
        meta(conductor,0x2f,new byte[0],songEnd);return seq;
    }
    private static void addEvent(List<MidiEvent> events,int cmd,int ch,int a,int b,long tick)throws InvalidMidiDataException{
        events.add(new MidiEvent(new ShortMessage(cmd,ch,a,b),tick));
    }
    /** Route multiple logical ports through one clock. Single-port playback
     * keeps the existing Java Sound channel-message path. */
    static Sequence playbackSequence(StudioProject p,boolean lotro,boolean loop,long loopStart,long loopEnd)throws Exception{
        return buildSequence(p,false,true,lotro,p.portCount()>1,loop,loopStart,loopEnd);
    }
    /** Private sequencer meta events; never included in exported MIDI or ABC. */
    public static void addMetronome(StudioProject p,Sequence seq)throws InvalidMidiDataException{
        var map=p.meterMap();long end=seq.getTickLength();
        for(long tick=0;tick<end;){var bar=map.at(tick);meta(seq.getTracks()[0],0x7f,StudioMetronome.event(tick==bar.start()),tick);tick=Math.min(bar.end(),tick+bar.beat());}
    }
    public static int scaleLevel(int level,int master){return Math.min(127,Math.round(level*master/100f));}
    static int scaleLevel(int level,int bus,int master){return Math.clamp(Math.round(level*bus*master/10000f),0,127);}
    public static int effectiveLevel(StudioProject p,StudioProject.Track t){return effectiveLevel(p,t,0);}
    public static int effectiveLevel(StudioProject p,StudioProject.Track t,long tick){return scaleLevel(t.controlAt(7,tick),p.busLevel(t),p.masterLevel);}
    static boolean audibleAtOnset(StudioProject p,StudioProject.Track t){return p.audible(t)&&t.notes().stream().anyMatch(n->effectiveLevel(p,t,n.start())>0);}
    public static void exportMidi(StudioProject p,Path target)throws Exception{
        protect(p,target);ByteArrayOutputStream o=new ByteArrayOutputStream();
        if(MidiSystem.write(sequence(p,true,false,false),1,o)<=0)throw new IOException("No type 1 MIDI writer");
        atomic(target,o.toByteArray());
    }
    public static Imported importFile(Path file)throws Exception{
        String name=file.getFileName().toString(),lower=name.toLowerCase(Locale.ROOT);
        if(lower.endsWith(".msx"))return StudioMsxImport.open(file);
        if(lower.endsWith(".abc")){
            com.digero.common.i18n.LocaleManager.init(true); com.digero.common.i18n.UIText.init();
            var params=new AbcToMidi.Params(file.toFile());boolean lotro=Boolean.TRUE.equals(AbcToMidi.isMadeForLotro(params.filesData));
            params.abcInfo=new AbcInfo();params.standardPitch=!lotro;params.standard2011=!lotro;params.specTempo=!lotro;
            params.useLotroInstruments=lotro;params.expandRepeats=true;
            Sequence seq=AbcToMidi.convert(params);
            return fromSequence(seq,file,params.abcInfo,lotro);
        }
        return fromSequence(MidiSystem.getSequence(file.toFile()),file,null,false);
    }
    private record Pending(long tick,int velocity){}
    private static long scale(long tick,int res){return Math.round(tick*(double)StudioProject.PPQ/res);}
    public static Imported fromSequence(Sequence seq,Path source,AbcInfo abc,boolean lotro)throws Exception{
        if(seq.getDivisionType()!=Sequence.PPQ)throw new IOException("SMPTE MIDI is not supported by this musical-grid editor.");
        StudioProject p=new StudioProject();p.title=source.getFileName().toString().replaceFirst("\\.[^.]+$","");
        if(abc!=null){
            if(!abc.getTitle().isBlank())p.title=abc.getTitle();
            p.composer=abc.getComposer();p.transcriber=abc.getTranscriber();
        }
        p.sourcePaths.add(source.toFile().getCanonicalPath());
        LinkedHashSet<String> warnings=new LinkedHashSet<>();int res=seq.getResolution();
        TreeMap<Long,Integer> tempos=new TreeMap<>();tempos.put(0L,500000);
        var tracks=seq.getTracks();int unmatched=0;
        TreeMap<Long,StudioProject.Meter> signatures=new TreeMap<>();
        for(var src:tracks)for(int j=0;j<src.size();j++){var e=src.get(j);if(e.getMessage() instanceof MetaMessage m&&m.getType()==0x58){byte[] b=m.getData();long tick=scale(e.getTick(),res);
            if(b.length<2||b[0]<=0||b[0]>32||(b[1]&255)>5||tick>StudioProject.MAX_TICK){warnings.add("Unsupported MIDI time signature ignored.");continue;}
            var meter=new StudioProject.Meter(tick,b[0],1<<b[1]);var prior=signatures.put(tick,meter);if(prior!=null&&!prior.equals(meter))warnings.add("Conflicting meter events at the same tick; last event used.");
        }}
        signatures.forEach((tick,m)->p.meter(tick,m.numerator(),m.denominator()));
        var meterMap=p.meterMap();
        // MIDI controller state belongs to a port/channel, not a file's
        // track chunk. Merge controller-only chunks into their musical lanes.
        // ABC conversion has part-specific metadata and keeps local streams.
        Map<Integer,NavigableMap<Long,Integer>> channelAutomation=new HashMap<>();
        Map<Integer,Integer> automationOwner=new HashMap<>();Set<Integer> musicalRoutes=new HashSet<>();
        if(abc==null)for(int index=0;index<tracks.length;index++){
            int port=0;var src=tracks[index];
            for(int j=0;j<src.size();j++){
                var e=src.get(j);
                if(e.getMessage() instanceof MetaMessage m&&m.getType()==0x21&&m.getData().length==1)port=m.getData()[0]&127;
                else if(e.getMessage() instanceof ShortMessage m){
                    int route=port*16+m.getChannel(),cc=StudioAutomation.laneFor(m);long tick=scale(e.getTick(),res);
                    if(m.getCommand()==ShortMessage.NOTE_ON&&m.getData2()>0)musicalRoutes.add(route);
                    if(cc>=0){var points=channelAutomation.computeIfAbsent(route*130+cc,k->new TreeMap<>());
                        var old=points.put(tick,StudioAutomation.input(m));if(old!=null&&old!=StudioAutomation.input(m))warnings.add("Conflicting controller events at the same MIDI port/channel and tick; last event used.");
                        if(cc!=7&&cc!=10||tick>0)automationOwner.putIfAbsent(route,index);
                    }
                }
            }
        }
        for(int index=0;index<tracks.length;index++){
            var src=tracks[index];String trackName="Track "+(index+1);
            Map<Integer,Integer> program=new HashMap<>(),pan=new HashMap<>(),level=new HashMap<>();int port=0;
            Set<Integer> noteSeen=new HashSet<>();Map<Integer,ArrayDeque<Pending>> active=new HashMap<>();Map<Integer,NavigableMap<Long,Integer>> automation=new HashMap<>();
            Map<Integer,List<EditableNote>> byChannel=new TreeMap<>();
            for(int j=0;j<src.size();j++){
                MidiEvent e=src.get(j);long tick=scale(e.getTick(),res);if(tick>StudioProject.MAX_TICK)throw new IOException("MIDI timeline exceeds project limit");
                if(e.getMessage() instanceof MetaMessage m){
                    byte[] b=m.getData();
                    switch(m.getType()){
                        case 3 -> trackName=new String(b,StandardCharsets.UTF_8).strip();
                        case 0x51 -> {if(b.length==3){int mpq=((b[0]&255)<<16)|((b[1]&255)<<8)|(b[2]&255);if(mpq>0)tempos.put(tick,mpq);}}
                        case 0x58 -> {}
                        case 0x21 -> {if(b.length==1)port=b[0]&127;}
                        case 6 -> p.markers.add(new StudioProject.Marker(tick,new String(b,StandardCharsets.UTF_8)));
                        case 0x2f -> {}
                        default -> {if(abc==null)warnings.add("Some non-note metadata (lyrics, key signatures, etc.) is not imported.");}
                    }
                }else if(e.getMessage() instanceof ShortMessage m){
                    int ch=port*16+m.getChannel(),cmd=m.getCommand(),key=ch*128+m.getData1();
                    if(ch<0||ch>=2048)throw new IOException("Unsupported MIDI port/channel.");
                    if(cmd==ShortMessage.NOTE_ON&&m.getData2()>0){
                        active.computeIfAbsent(key,k->new ArrayDeque<>()).add(new Pending(tick,m.getData2()));noteSeen.add(ch);
                    }else if(cmd==ShortMessage.NOTE_OFF||cmd==ShortMessage.NOTE_ON){
                        var q=active.get(key);if(q==null||q.isEmpty()){unmatched++;continue;}
                        var on=q.removeFirst();long end=Math.max(on.tick()+1,tick);
                        byChannel.computeIfAbsent(ch,k->new ArrayList<>()).add(EditableNote.create(m.getData1(),on.velocity(),ch%16,on.tick(),end));
                    }else if(cmd==ShortMessage.PROGRAM_CHANGE){
                        if(!noteSeen.contains(ch))program.put(ch,m.getData1());else warnings.add("Mid-track program changes are not imported.");
                    }else if(cmd==ShortMessage.CONTROL_CHANGE&&(m.getData1()==7||m.getData1()==10)){
                        if(tick==0){if(m.getData1()==7)level.put(ch,m.getData2());else pan.put(ch,m.getData2());}
                        else automation.computeIfAbsent(ch*130+m.getData1(),k->new TreeMap<>()).put(tick,m.getData2());
                    }else if(StudioAutomation.laneFor(m)>=0){
                        int cc=StudioAutomation.laneFor(m);automation.computeIfAbsent(ch*130+cc,k->new TreeMap<>()).put(tick,StudioAutomation.input(m));
                    }else warnings.add("Bank/parameter changes, polyphonic pressure or other unsupported MIDI messages are not imported.");
                }else warnings.add("System-exclusive MIDI messages are not imported.");
            }
            for(var q:active.values())unmatched+=q.size();
            if(abc==null){
                for(var owner:automationOwner.entrySet())if(owner.getValue()==index&&!musicalRoutes.contains(owner.getKey()))byChannel.computeIfAbsent(owner.getKey(),k->new ArrayList<>());
            }else for(int key:automation.keySet())if(key%130!=7&&key%130!=10)byChannel.computeIfAbsent(key/130,k->new ArrayList<>());
            for(var lane:byChannel.entrySet()){
                int ch=lane.getKey();boolean drums=ch%16==9&&!lotro;
                var inst=abc==null?null:abc.getPartInstrument(index);
                String tname=trackName.isBlank()?"Track "+(index+1):trackName;
                if(abc!=null&&!abc.getPartName(index).isBlank())tname=abc.getPartName(index);
                if(byChannel.size()>1)tname+=" · ch "+(ch+1);
                var t=p.addTrack(tname,drums);t.program=program.getOrDefault(ch,0);t.pan=pan.getOrDefault(ch,64);t.level=level.getOrDefault(ch,100);
                if(inst!=null)t.lotro=inst.name();else if(drums)t.lotro=LotroInstrument.BASIC_DRUM.name();
                else {var mapped=mapProgram(t.program);t.lotro=mapped.name();
                    if(mapped.midi.id()!=t.program)warnings.add(tname+": GM program mapped to "+mapped.friendlyName+" for LOTRO preview; GM program retained for MIDI export.");}
                for(int cc:StudioAutomation.LANES){
                    var points=(abc==null?channelAutomation:automation).get(ch*130+cc);if(points==null)continue;
                    if(abc==null&&(cc==7||cc==10)){
                        if(points.containsKey(0L)){if(cc==7)t.level=points.get(0L);else t.pan=points.get(0L);}
                        t.automation(cc).putAll(points.tailMap(0L,false));
                    }else t.automation(cc).putAll(points);
                }
                long end=Math.max(t.automationEnd(),lane.getValue().stream().mapToLong(EditableNote::end).max().orElse(1));
                long start=lane.getValue().stream().mapToLong(EditableNote::start).min().orElse(0);
                // Import each channel as a clip rounded to a bar where possible.
                start=meterMap.at(start).start();var endBar=meterMap.at(end);long clipEnd=Math.min(StudioProject.MAX_TICK,endBar.start()==end?end:endBar.end());
                var c=p.addClip(t,tname,start,Math.max(end,clipEnd));for(var n:lane.getValue()){
                    int pitch=n.pitch()+(lotro?12*t.instrument().octaveDelta:0);
                    if(pitch<0||pitch>127){warnings.add(tname+": note outside MIDI pitch range omitted.");continue;}
                    c.notes.add(new EditableNote(n.id(),pitch,n.velocity(),n.channel(),n.start(),n.end()));
                }
            }
        }
        if(unmatched>0)warnings.add(unmatched+" unmatched note events were skipped.");
        p.tempos.clear();tempos.forEach((tick,mpq)->p.tempos.add(new StudioProject.Tempo(tick,mpq)));
        if(p.tracks.isEmpty())throw new IOException("No editable notes found.");
        if(abc!=null&&lotro)warnings.add("LOTRO ABC import uses Maestro's sounding-pitch and dynamics conversion.");
        p.validate();return new Imported(p,List.copyOf(warnings));
    }
    private static String line(String s){return s.replaceAll("[\\r\\n]+"," ").strip();}
    public static AbcExport prepareAbc(StudioProject p)throws Exception{return prepareAbc(p,StudioOrganic.Mode.DIRECT);}
    public static AbcExport prepareAbc(StudioProject p,StudioOrganic.Mode mode,boolean flattenTempo)throws Exception{
        if(!flattenTempo||p.tempos.size()==1)return prepareAbc(p,mode);
        var converted=StudioTempoFlatten.convert(p,p.bpm(0));var result=prepareAbc(converted,mode);
        var warnings=new ArrayList<String>();warnings.add("Tempo map converted to a constant "+converted.bpm(0)+" BPM in the export snapshot. Elapsed timing is preserved to the nearest tick before ABC timing adaptation; bar placement may change. Original tempo map is unchanged.");warnings.addAll(result.warnings());return new AbcExport(result.text(),List.copyOf(warnings));
    }
    public static AbcExport prepareAbc(StudioProject p,StudioOrganic.Mode mode)throws Exception{
        if(!p.meterChanges.isEmpty())throw new IOException("LOTRO ABC export currently requires one time signature. MIDI and Composer projects preserve meter changes; remove them in the meter map before ABC export.");
        p.validate();
        if(p.tempos.size()!=1)throw new IOException("LOTRO ABC export currently requires a single tempo. Export MIDI to retain the tempo map.");
        if(p.tracks.stream().noneMatch(t->audibleAtOnset(p,t)))throw new IOException("There are no audible notes to export.");
        NoteDocument doc=new NoteDocument(NoteDocument.Kind.ABC,StudioProject.PPQ,Sequence.PPQ,new File("studio.abc"));
        doc.measureTicks=p.bar();
        doc.abcPreamble="%abc-2.1\n%%song-title "+line(p.title)+"\n%%song-duration 0:00\n";
        if(!p.composer.isBlank())doc.abcPreamble+="%%song-composer "+line(p.composer)+"\n";
        if(!p.transcriber.isBlank())doc.abcPreamble+="%%song-transcriber "+line(p.transcriber)+"\n";
        List<String> warnings=new ArrayList<>();int part=0;
        for(var t:p.tracks){
            if(!audibleAtOnset(p,t))continue;
            var ins=t.instrument();var layer=new NoteDocument.Layer(t.name);
            layer.partNumber=++part;layer.instrumentName=ins.friendlyName;layer.lotroProgram=ins.midi.id();
            layer.abcPitchShift=ins.octaveDelta*12;layer.abcTempo=p.bpm(0);layer.measureTicks=p.bar();
            // Maestro's ABC writer takes the meter's denominator as the tempo beat.
            // Restrict to quarter-note denominator to prevent temporal reinterpretation.
            if(p.denominator!=4)throw new IOException("LOTRO ABC export in Composer currently requires a /4 meter; MIDI retains the original meter.");
            layer.abcHeader="X: "+part+"\nT: "+line(t.name)+"\n%%made-for "+ins.friendlyName+
                    "\n%%user-pan "+t.controlAt(10,0)+"\nM: "+p.numerator+"/"+p.denominator+"\nQ: "+layer.abcTempo+"\nL: 1/8\nK: C maj\n";
            layer.edited=true;
            int invalid=0;
            for(var n:t.notes()){
                int level=effectiveLevel(p,t,n.start());if(level==0)continue;int v=Math.clamp(Math.round(n.velocity()*level/100f),1,127);
                var scaled=new EditableNote(n.id(),n.pitch(),v,0,n.start(),n.end());
                if(!AbcDocumentIO.isPlayableForExport(layer,scaled))invalid++;
                layer.notes.add(scaled);
            }
            if(invalid>0)warnings.add(t.name+": "+invalid+" notes outside the "+ins.friendlyName+" playable range will be omitted.");
            if(!t.volumeAutomation.isEmpty())warnings.add(t.name+": volume automation is approximated at note attacks; changes during held notes cannot be expressed in ABC.");
            if(!t.panAutomation.isEmpty())warnings.add(t.name+": ABC stores only initial pan; later pan automation is retained in Composer/MIDI.");
            if(t.automationLanes().stream().anyMatch(cc->cc!=7&&cc!=10&&!t.automation(cc).isEmpty()))warnings.add(t.name+": pitch bend, channel pressure and other controller automation cannot be represented in LOTRO ABC; retained in Composer/MIDI.");
            if(t.drums)warnings.add(t.name+": GM percussion pitches require checking against LOTRO percussion mapping.");
            doc.layers.add(layer);
        }
        ChordLimitReport.find(doc).forEach(i->warnings.add(i.label()));
        for(var layer:doc.layers){
            // The direct organic writer already enforces 60,000 microseconds on
            // each encoded event. A 960-PPQ round trip can lose up to one tick.
            var notes=layer.notes.stream().filter(n->AbcDocumentIO.isPlayableForExport(layer,n)).toList();
            StudioDiagnostics.timing(layer.name,notes,p.bar(),tick->tick*60_000_000.0/(StudioProject.PPQ*layer.abcTempo),null)
                .forEach(i->warnings.add(i.description()));
        }
        if(p.markers.size()>0)warnings.add("Timeline markers are retained in the project and MIDI export, not LOTRO ABC.");
        int voices=StudioStats.audible(p).peak();if(voices>64)warnings.add("Estimated audible polyphony reaches "+voices+" voices (LOTRO limit 64). Notes may be cut off in game.");
        warnings.add("LOTRO dynamics are quantized; overlapping unisons and very short events may be adapted.");
        if(mode!=StudioOrganic.Mode.DIRECT){
            var converted=StudioOrganic.render(p,mode);warnings.addAll(converted.warnings());return new AbcExport(converted.text(),List.copyOf(warnings));
        }
        return new AbcExport(AbcDocumentIO.toText(doc),List.copyOf(warnings));
    }
}

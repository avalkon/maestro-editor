package com.digero.maestro.noteedit;

import com.digero.common.abc.LotroInstrument;
import com.digero.maestro.abc.*;
import com.digero.maestro.view.*;
import javax.sound.midi.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.prefs.Preferences;

/** Adapter to the original Maestro timing algorithms. Only an independent temporary
 * MIDI snapshot is given to the converter; the composition is never mutated. */
final class StudioOrganic {
    enum Mode {
        DIRECT("Direct authored timing"), SINGLE("Organic Single-Stage"), MULTI2("Organic Multi-Stage 2");
        final String label;Mode(String label){this.label=label;}@Override public String toString(){return label;}
    }
    private StudioOrganic(){}
    record Result(String text,List<String> warnings){}
    record Routed(StudioProject.Track track,int number){}

    static Result render(StudioProject p,Mode mode)throws Exception{
        if(p.portCount()>1)throw new IOException("Organic timing uses Maestro’s single-port MIDI adapter. Select Direct authored timing for multi-port projects.");
        if(mode==Mode.DIRECT)throw new IllegalArgumentException("Direct timing uses the authored renderer");
        Path midi=Files.createTempFile("composer-export-",".mid");Preferences prefs=null;AbcSong song=null;
        try{
            // Locale setup is also required when running the standalone export tests.
            com.digero.common.i18n.LocaleManager.init(true);com.digero.common.i18n.UIText.init();
            prefs=Preferences.userRoot().node("composer/organic-temporary-"+UUID.randomUUID());
            Sequence seq=new Sequence(Sequence.PPQ,StudioProject.PPQ);var conductor=seq.createTrack();
            StudioIO.meta(conductor,3,"Composer export".getBytes(StandardCharsets.UTF_8),0);
            int mpq=p.tempos.getFirst().mpq();StudioIO.meta(conductor,0x51,new byte[]{(byte)(mpq>>16),(byte)(mpq>>8),(byte)mpq},0);
            StudioIO.meta(conductor,0x58,new byte[]{(byte)p.numerator,(byte)Integer.numberOfTrailingZeros(p.denominator),24,8},0);
            Map<String,Routed> routing=new LinkedHashMap<>();
            record Edge(long at,boolean on,EditableNote note,int velocity){}
            for(var t:p.tracks){
                if(!StudioIO.audibleAtOnset(p,t))continue;
                List<Edge> events=new ArrayList<>();
                for(var n:t.notes()){
                    int level=StudioIO.effectiveLevel(p,t,n.start());
                    if(level==0||!StudioIO.playable(t,n.pitch()))continue;
                    int v=Math.clamp(Math.round(n.velocity()*level/100f),1,127);
                    events.add(new Edge(n.start(),true,n,v));events.add(new Edge(n.end(),false,n,0));
                }
                if(events.isEmpty())continue;
                String id="ComposerPart"+(routing.size()+1)+"_"+t.id.toString().replace("-","");
                routing.put(id,new Routed(t,routing.size()+1));
                var mt=seq.createTrack();int channel=p.channel(t);
                StudioIO.meta(mt,3,id.getBytes(StandardCharsets.UTF_8),0);
                StudioIO.shortMsg(mt,ShortMessage.PROGRAM_CHANGE,channel,t.program,0,0);
                // All level/automation scaling is already applied to the velocity. Keep
                // legacy converter controls neutral to avoid applying the mixer twice.
                StudioIO.shortMsg(mt,ShortMessage.CONTROL_CHANGE,channel,7,100,0);
                StudioIO.shortMsg(mt,ShortMessage.CONTROL_CHANGE,channel,10,t.controlAt(10,0),0);
                events.sort(Comparator.comparingLong(Edge::at).thenComparing(Edge::on));
                for(var e:events)StudioIO.shortMsg(mt,e.on()?ShortMessage.NOTE_ON:ShortMessage.NOTE_OFF,channel,e.note().pitch(),e.velocity(),e.at());
            }
            if(routing.isEmpty())throw new IOException("No playable audible notes for organic export.");
            if(MidiSystem.write(seq,1,midi.toFile())<=0)throw new IOException("Could not create temporary timing snapshot");
            var save=new SaveAndExportSettings(prefs.node("export"));save.skipSilenceAtStart=false;save.deleteMinimalNotes=false;save.useRestsInChords=false;
            var misc=new MiscSettings(null,false);misc.ignoreExpressionMessages=true;
            song=new AbcSong(midi.toFile(),new PartAutoNumberer(prefs.node("numbers")),new PartNameTemplate(prefs.node("names")),new ExportFilenameTemplate(prefs.node("filename")),new InstrNameSettings(prefs.node("instruments")),null,misc,false,save,true,null);
            song.setTitle(p.title);song.setComposer(p.composer);song.setTranscriber(p.transcriber);
            song.setTranspose(0);song.setSkipSilenceAtStart(false);song.setDeleteMinimalNotes(false);song.setUseRestsInChords(false);
            boolean multi=mode==Mode.MULTI2;song.setTimings(true,multi,false,false,false,multi);
            Map<Integer,AbcPart> parts=new TreeMap<>();Set<String> seen=new HashSet<>();
            for(var ti:song.getSequenceInfo().getTrackList()){
                if(!ti.hasEvents())continue;
                String id=ti.getName();var route=routing.get(id);
                if(route==null||!seen.add(id))throw new IOException("Organic converter changed track routing; use direct timing for this song.");
                var t=route.track();int lane=ti.getTrackNumber();
                var part=song.createNewPart();part.setInstrument(t.instrument());part.setTitle(t.name);
                part.setTrackEnabled(lane,true);part.setTrackTranspose(lane,0);part.setUserPan(t.controlAt(10,0));
                if(t.instrument()==LotroInstrument.STUDENT_FIDDLE)part.setStudentFromABC(true);
                if(t.instrument()==LotroInstrument.BASIC_DRUM){
                    // Studio's pitch data already represents the target drum IDs;
                    // never apply a default GM-to-LOTRO remapping in this adapter.
                    for(int note:t.notes().stream().mapToInt(EditableNote::pitch).distinct().toArray())
                        if(StudioIO.playable(t,note))part.getDrumMap(lane).set(note,note);
                }
                parts.put(route.number(),part);
            }
            if(seen.size()!=routing.size())throw new IOException("Organic converter omitted an input track; use direct timing for this song.");
            // Assign stable project ordinals after all parts have been created.
            for(var e:parts.entrySet()){e.getValue().setPartNumberManuallyAssigned(true,false);e.getValue().setPartNumber(e.getKey());}
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            var exporter=song.getAbcExporter();exporter.exportToAbc(bytes,false,"Composer",0);
            String abc=projectOrder(bytes.toString(StandardCharsets.UTF_8),routing.size());
            abc=abc.replaceAll("(?im)^K:[ \\t]*C(?:[ \\t]*(?:maj|major))?[ \\t]*$", "K: C maj");
            if(java.util.regex.Pattern.compile("(?m)^K:(?! C maj$).*").matcher(abc).find())throw new IOException("Unexpected non-C-major organic key signature.");
            if(!abc.contains("%%organic"))throw new IOException("Organic exporter failed to produce organic ABC.");
            List<String> warnings=new ArrayList<>();
            warnings.add(mode.label+": Maestro may move, lengthen, merge or omit events to fit LOTRO timing/polyphony constraints. Audition the resulting ABC; the Composer project is unchanged.");
            for(var issue:exporter.getChordLimitIssues())warnings.add(issue.label());
            try{
                var rendered=AbcDocumentIO.readText(abc);
                for(var route:routing.values()){
                    long entered=route.track.notes().stream().filter(n->StudioIO.playable(route.track,n.pitch())&&StudioIO.effectiveLevel(p,route.track,n.start())>0).count();
                    long emitted=rendered.layers.stream().filter(l->l.partNumber==route.number).mapToLong(l->l.notes.size()).sum();
                    if(entered!=emitted)warnings.add(route.track.name+": "+entered+" playable written notes, "+emitted+" ABC notes after organic timing adjustments.");
                }
            }catch(IOException ex){warnings.add("Could not count emitted notes with Composer's authored ABC reader; verify the output in ABC Player.");}
            for(var t:p.tracks)if(StudioIO.audibleAtOnset(p,t)&&t.instrument().isPercussion)
                warnings.add(t.name+": Maestro's organic percussion rules may alter repeated attacks or pitches; compare in ABC Player.");
            return new Result(abc,List.copyOf(warnings));
        }finally{
            try{if(song!=null)song.discard();}finally{
                try{Files.deleteIfExists(midi);}finally{if(prefs!=null)try{prefs.removeNode();}catch(Exception ignored){}}
            }
        }
    }
    /** Maestro's part list is instrument-sorted. Keep its exact rendered
     * sections but present them in Composer's stable project order. */
    static String projectOrder(String abc,int expected)throws IOException{
        var matcher=java.util.regex.Pattern.compile("(?m)^X:[ \t]*(\\d+)[ \t]*$").matcher(abc);
        List<Integer> numbers=new ArrayList<>(),starts=new ArrayList<>();
        while(matcher.find()){numbers.add(Integer.parseInt(matcher.group(1)));starts.add(matcher.start());}
        if(numbers.size()!=expected||new HashSet<>(numbers).size()!=expected||numbers.stream().anyMatch(n->n<1||n>expected))
            throw new IOException("Organic exporter changed part numbering; use direct timing for this song.");
        var sections=new TreeMap<Integer,String>();
        for(int i=0;i<starts.size();i++)sections.put(numbers.get(i),abc.substring(starts.get(i),i+1<starts.size()?starts.get(i+1):abc.length()));
        StringBuilder ordered=new StringBuilder(abc.substring(0,starts.getFirst()));
        // Ensure a final section moved earlier still has a separator.
        for(var section:sections.values())ordered.append(section.stripTrailing()).append("\n\n");
        return ordered.toString();
    }

}

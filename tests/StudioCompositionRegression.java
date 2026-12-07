package com.digero.maestro.noteedit;
import com.digero.common.abc.LotroInstrument;
import java.nio.file.*;
import java.util.*;
public class StudioCompositionRegression{
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        var p=StudioProject.blank();var t=p.tracks.getFirst();var c=t.clips.getFirst();
        var n=EditableNote.create(48,80,0,240,720);c.notes.add(n);
        var other=p.addTrack("Second",false);
        p.moveTo(t,other,c,960);check(t.clips.isEmpty()&&c.notes.getFirst().start()==1200&&c.notes.getFirst().id().equals(n.id()),"cross-track move");
        var cp=p.copyTo(t,c,0);check(cp.notes.getFirst().start()==240&&!cp.notes.getFirst().id().equals(n.id()),"cross-track copy");
        long old=cp.end-cp.start;p.stretch(cp,old*2);check(cp.notes.getFirst().start()==480&&cp.notes.getFirst().end()==1440,"stretch scale");
        var n2=p.copyTo(t,cp,cp.end);p.mergeNext(t,cp);check(t.clips.size()==1&&cp.notes.size()==2&&cp.end==n2.end,"merge");
        StudioNoteTools.transpose(cp,Set.of(),12);check(cp.notes.getFirst().pitch()==60,"transpose");
        StudioNoteTools.scaleVelocity(cp,Set.of(),50);check(cp.notes.getFirst().velocity()==40,"velocity scale");
        long duration=cp.notes.getFirst().end()-cp.notes.getFirst().start();
        StudioNoteTools.humanize(cp,Set.of(),40,6,123);check(cp.notes.getFirst().end()-cp.notes.getFirst().start()==duration,"humanize preserves duration");
        StudioNoteTools.transpose(cp,Set.of(),24);StudioNoteTools.fitRange(t,cp,Set.of());check(cp.notes.stream().allMatch(x->StudioIO.playable(t,x.pitch())),"range fold");
        var chord=StudioNoteTools.chord(cp,p.channel(t),48,new int[]{0,4,7},0,480,90);
        check(chord.stream().map(EditableNote::pitch).toList().equals(List.of(48,52,55)),"major chord");
        var duplicate=p.duplicateTrack(t);check(duplicate.notes().size()==t.notes().size()&&!duplicate.notes().getFirst().id().equals(t.notes().getFirst().id()),"duplicate independent notes");
        p.reorder(duplicate,-1);check(p.tracks.getFirst()==duplicate,"track reorder");
        p.validate();check(Arrays.equals(StudioIO.bytes(p),StudioIO.bytes(StudioIO.decode(StudioIO.bytes(p)))),"project roundtrip");
        var flute=StudioProject.blank();var ft=flute.tracks.getFirst();ft.lotro=LotroInstrument.BASIC_FLUTE.name();ft.program=73;
        ft.clips.getFirst().notes.add(EditableNote.create(84,80,0,0,960));
        var path=Files.createTempFile("studio-flute-", ".abc");
        try{Files.writeString(path,StudioIO.prepareAbc(flute).text());var imported=StudioIO.importFile(path).project();check(imported.tracks.getFirst().notes().getFirst().pitch()==84,"LOTRO flute ABC sounding pitch roundtrip");}finally{Files.deleteIfExists(path);}
        System.out.println("PASS: cross-track move/copy, timing stretch, merge, transpose, velocity scale, humanize, fit range, chords, track duplicate/reorder, project data and octave-shifted ABC roundtrip.");
    }
}

package com.digero.maestro.noteedit;

import java.util.*;
import javax.swing.SwingUtilities;
import static com.digero.maestro.noteedit.StudioNavigationRegression.*;

public class StudioClipPasteRegression {
    static StudioProject.Track find(StudioFrame s,UUID id){
        return s.project.tracks.stream().filter(t->t.id.equals(id)).findFirst().orElseThrow();
    }
    static void verifyCopy(StudioFrame s,StudioProject.Track dest,StudioProject.Clip source,long offset){
        var copies=dest.clips.stream().filter(c->c.name.equals(source.name+" copy")&&c.start==source.start+offset).toList();
        check(copies.size()==1,"Exactly one copy of "+source.name+" on "+dest.name);
        var copy=copies.getFirst();
        check(copy.end==source.end+offset&&!copy.id.equals(source.id)&&s.selectedClips.contains(copy.id),"Clip length, independent identity and paste selection");
        check(copy.notes.size()==source.notes.size(),"Note count preserved");
        for(int i=0;i<source.notes.size();i++){
            var a=source.notes.get(i);var b=copy.notes.get(i);
            check(b.pitch()==a.pitch()&&b.velocity()==a.velocity()&&b.channel()==s.project.channel(dest)
                &&b.start()==a.start()+offset&&b.end()==a.end()+offset&&!b.id().equals(a.id()),"Notes retain relative timing, pitch and velocity with destination channel");
        }
    }
    static void ui()throws Exception {
        var s=StudioTestPreferences.frame();
        try{
            s.project=new StudioProject();
            for(int i=0;i<6;i++)s.project.addTrack("Part "+(i+1),false);
            var a=s.project.tracks.get(0);var b=s.project.tracks.get(2);var c=s.project.tracks.get(4);
            var ac=s.project.addClip(a,"A",0,1920);var ad=s.project.addClip(a,"A second",3840,5760);
            var bc=s.project.addClip(b,"B",960,3840);var cc=s.project.addClip(c,"C",1920,3840);
            for(var ref:List.of(ac,ad,bc,cc))ref.notes.add(EditableNote.create(60+(int)(ref.start/960),83,0,ref.start+240,ref.start+720));
            var ids=List.of(ac.id,ad.id,bc.id,cc.id);
            s.project.groupClips("Verse",ids);
            UUID aid=a.id,bid=b.id,cid=c.id;
            invoke(s,"selectFirst");invoke(s,"refreshAll");s.snap.setSelectedItem(16);
            s.select(c,cc);check(s.selectedClips.equals(Set.copyOf(ids)),"Clicking lower member selects original group");
            invoke(s,"copyClip");s.playhead=7680;invoke(s,"pasteClip");
            check(a.clips.size()==4&&b.clips.size()==2&&c.clips.size()==2,"Copy from lower group member pastes to all original lanes");
            verifyCopy(s,a,ac,7680);verifyCopy(s,a,ad,7680);verifyCopy(s,b,bc,7680);verifyCopy(s,c,cc,7680);
            check(s.selectedClips.size()==4&&s.project.clipGroups.size()==1&&s.project.groupFor(cc.id).members().equals(Set.copyOf(ids)),"Pasted clips selected independently, original group unchanged");
            invoke(s,"undo");a=find(s,aid);b=find(s,bid);c=find(s,cid);
            check(a.clips.size()==2&&b.clips.size()==1&&c.clips.size()==1,"Group paste undone atomically");
            invoke(s,"redo");a=find(s,aid);b=find(s,bid);c=find(s,cid);
            check(a.clips.size()==4&&b.clips.size()==2&&c.clips.size()==2,"Group paste redone atomically");
            invoke(s,"undo");a=find(s,aid);b=find(s,bid);c=find(s,cid);

            // A different track in the original group, including an empty lane selection, must not shift the offsets.
            s.select(b,null);s.playhead=11520;invoke(s,"pasteClip");
            verifyCopy(s,a,ac,11520);verifyCopy(s,a,ad,11520);verifyCopy(s,b,bc,11520);verifyCopy(s,c,cc,11520);
            invoke(s,"undo");a=find(s,aid);b=find(s,bid);c=find(s,cid);

            // Selecting a track outside the source lanes retains the intentional relative-track paste behavior.
            s.select(s.project.tracks.get(1),null);s.playhead=15360;invoke(s,"pasteClip");
            verifyCopy(s,s.project.tracks.get(1),ac,15360);verifyCopy(s,s.project.tracks.get(1),ad,15360);
            verifyCopy(s,s.project.tracks.get(3),bc,15360);verifyCopy(s,s.project.tracks.get(5),cc,15360);
            invoke(s,"undo");a=find(s,aid);b=find(s,bid);c=find(s,cid);

            s.select(s.project.tracks.getLast(),null);byte[] before=StudioIO.bytes(s.project);int history=s.undo.size();
            invoke(s,"pasteClip");
            check(Arrays.equals(before,StudioIO.bytes(s.project))&&s.undo.size()==history
                &&s.status.getText().contains("Not enough destination tracks"),"Invalid shifted paste rejected before any edits");

            // Original track identities survive changes of order after copy.
            s.project.reorder(c,-1);s.select(c,null);s.playhead=19200;invoke(s,"pasteClip");
            verifyCopy(s,a,ac,19200);verifyCopy(s,a,ad,19200);verifyCopy(s,b,bc,19200);verifyCopy(s,c,cc,19200);
            invoke(s,"undo");a=find(s,aid);b=find(s,bid);c=find(s,cid);
            s.project.tracks.remove(b);s.project.pruneGroups();s.select(c,null);
            before=StudioIO.bytes(s.project);history=s.undo.size();
            invoke(s,"pasteClip");
            check(Arrays.equals(before,StudioIO.bytes(s.project))&&s.undo.size()==history
                &&s.status.getText().contains("original tracks"),"Missing source lane cannot silently reroute or partially paste");

            // Single clips still paste into the selected destination.
            s.project.ungroupClips(List.of(cc.id));
            s.select(c,c.clips.getFirst());invoke(s,"copyClip");
            s.select(a,null);s.playhead=23040;invoke(s,"pasteClip");verifyCopy(s,a,cc,23040-cc.start);
        }finally{s.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: clip-group paste from any original lane, sparse lanes, note offsets, undo/redo, intentional shifted paste, bounds checks, track reorder and source removal, single-clip paste.");
    }
}

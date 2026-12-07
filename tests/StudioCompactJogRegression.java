package com.digero.maestro.noteedit;

import java.util.*;
import javax.sound.midi.ShortMessage;
import javax.swing.SwingUtilities;
import static com.digero.maestro.noteedit.StudioMidiSurfaceRegression.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Target.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Mode.*;
import static com.digero.maestro.noteedit.StudioMidiProfiles.CompactEncoder.*;

public class StudioCompactJogRegression {
    static StudioMidiProfiles.Config config(StudioMidiProfiles.CompactEncoder encoder,boolean overrides){
        return new StudioMidiProfiles.Config(StudioMidiProfiles.Type.COMPACT_MC,1,SIGNED_PITCH_BEND,true,overrides,false,false,encoder);
    }
    static void model()throws Exception{
        var prefs=StudioTestPreferences.fresh();
        prefs.node("surfaceProfiles").put("compact","COMPACT_MC|1|SIGNED_PITCH_BEND|true|false|false|false");
        var profiles=new StudioMidiProfiles(prefs);var learn=new StudioMidiLearn(prefs);
        var right=source("compact",note(0,47,127));var left=source("compact",note(0,46,127));
        check(profiles.config("compact").compactEncoder()==BANK&&profiles.binding(right,learn.bindings).target()==BANK_RIGHT&&profiles.binding(left,learn.bindings).target()==BANK_LEFT,"Legacy profile keeps old bank actions");
        profiles.configure("compact",config(JOG_BARS,false));
        check(profiles.binding(right,learn.bindings).target()==JOG_BAR_FORWARD&&profiles.binding(left,learn.bindings).target()==JOG_BAR_BACKWARD,"Observed Compact direction");
        check(profiles.binding(source("compact",note(0,48,127)),learn.bindings).target()==CHANNEL_LEFT&&profiles.binding(source("compact",note(0,49,127)),learn.bindings).target()==CHANNEL_RIGHT,"Other encoder unchanged");
        var layerA=source("compact",note(0,84,127));var layerB=source("compact",note(0,85,127));
        check(profiles.binding(layerA,learn.bindings).target()==BANK_LEFT&&profiles.binding(layerB,learn.bindings).target()==BANK_RIGHT,"Layer A/B bank defaults in jog mode");
        var customLayer=new StudioMidiLearn.Binding(layerA,PREVIOUS_MARKER,0,BUTTON,false);learn.bind(customLayer);
        check(profiles.binding(layerA,learn.bindings)==customLayer&&profiles.effective(learn.bindings).get(layerA)==customLayer,"Preserve explicit Layer A mapping even when general overrides disabled");
        check(profiles.effective(learn.bindings).get(layerB).target()==BANK_RIGHT,"Unassigned Layer B stays default");
        check(new StudioMidiProfiles(prefs).config("compact").compactEncoder()==JOG_BARS,"Jog option persists");
        var backup=StudioSurfaceConfig.decode(StudioSurfaceConfig.encode(learn,profiles));
        check(backup.profiles().get("compact").compactEncoder()==JOG_BARS,"Jog option included in backup");
        profiles.configure("compact",config(JOG_BEATS,true));
        var override=new StudioMidiLearn.Binding(right,NEXT_MARKER,0,BUTTON,false);learn.bind(override);
        check(profiles.binding(right,learn.bindings)==override&&profiles.binding(left,learn.bindings).target()==JOG_BEAT_BACKWARD,"Existing custom precedence unchanged");
        var port=new StudioMidiPorts.Port("compact","X-TOUCH COMPACT",null);
        var capture=new StudioMidiCapture(port,false,null);capture.target.setSelectedItem(JOG_BEAT_FORWARD);capture.accept(note(0,47,127));capture.accept(note(0,47,0));
        var learned=capture.binding();check(learned.target()==JOG_BEAT_FORWARD&&learned.source().equals(right)&&learned.mode()==BUTTON&&!learned.hasFeedback(),"Learn pulse from real press/release pair");
        learn.bind(learned);learn.save();check(new StudioMidiLearn(prefs).bindings.get(right).equals(learned),"Learned pulse mapping persists");
        try{new StudioMidiLearn.Binding(right,JOG_BEAT_FORWARD,0,BUTTON,true);throw new AssertionError("Jog feedback accepted");}catch(IllegalArgumentException expected){}
    }
    static void event(StudioFrame f,int number,int velocity)throws Exception{
        check(f.surfaceInput("compact","X-TOUCH COMPACT",note(0,number,velocity),0,null),"Consume Compact pulse");
    }
    static void pulse(StudioFrame f,int number)throws Exception{event(f,number,127);event(f,number,0);}
    static void ui()throws Exception{
        var f=new StudioFrame(new StudioOptions(StudioTestPreferences.fresh()));
        try{
            f.project=new StudioProject();f.project.meter(7680,3,4);f.project.meter(12000,5,8);
            for(int i=0;i<20;i++){var t=f.project.addTrack("Track "+(i+1),false);f.project.addClip(t,"Clip",0,24000);}
            f.track=f.project.tracks.getFirst();f.clip=f.track.clips.getFirst();StudioComposerRegression.invoke(f,"refreshAll");
            int undo=f.undo.size();
            f.midiProfiles.configure("compact",config(JOG_BARS,false));
            f.playhead=7680;
            event(f,47,127);check(f.playhead==10560,"Clockwise one bar");event(f,47,0);check(f.playhead==10560,"Zero-velocity release does not jog");
            pulse(f,47);check(f.playhead==12000,"Next pulse shortened measure");
            pulse(f,46);check(f.playhead==10560,"Counterclockwise previous bar");
            check(f.midiProfiles.offset()==0,"Jog does not bank");
            long jogAt=f.playhead;event(f,85,127);check(f.midiProfiles.offset()==8,"Layer B moves to next bank");event(f,85,0);check(f.midiProfiles.offset()==8,"Layer B release ignored");
            pulse(f,84);check(f.midiProfiles.offset()==0&&f.playhead==jogAt,"Layer A moves previous bank without seeking");
            pulse(f,49);check(f.midiProfiles.offset()==1,"Other channel encoder still banks");
            f.midiProfiles.configure("compact",config(JOG_BEATS,false));f.playhead=11520;
            pulse(f,47);check(f.playhead==12000,"Forward beat at shortened measure boundary");
            pulse(f,47);check(f.playhead==12480,"Forward beat in 5/8");
            event(f,46,127);check(f.playhead==12000,"Backward beat");
            check(f.surfaceInput("compact","X-TOUCH COMPACT",new ShortMessage(ShortMessage.NOTE_OFF,0,46,64),0,null)&&f.playhead==12000,"Note-off release does not jog");
            pulse(f,46);check(f.playhead==11520,"Backward across time signature");
            f.playhead=0;pulse(f,46);check(f.playhead==0,"Beginning clamped");
            f.recording=true;pulse(f,47);check(f.playhead==0,"No jog while recording");f.recording=false;
            // A rapid series of complete pulses must never collapse into one.
            f.playhead=0;for(int i=0;i<4;i++)pulse(f,47);check(f.playhead==3840,"Rapid note pulses each move one beat");
            check(f.undo.size()==undo,"Jog has no project edits");
            f.midiProfiles.configure("compact",config(BANK,false));int bank=f.midiProfiles.offset();
            long at=f.playhead;pulse(f,47);check(f.playhead==at&&f.midiProfiles.offset()>bank,"Returning to Bank restores existing navigation");
            f.midiLearn.bind(new StudioMidiLearn.Binding(source("compact",note(0,84,127)),HOME,0,BUTTON,false));int oldBank=f.midiProfiles.offset();
            pulse(f,84);check(f.playhead==0&&f.midiProfiles.offset()==oldBank,"Custom Layer A mapping wins in real input path");
        }finally{f.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        model();SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: Compact note 46/47 directional jog pulses, beat/bar boundaries, rapid press/release, Layer A/B bank defaults and custom precedence, legacy bank behavior, learn, saved profile and backup.");
    }
}

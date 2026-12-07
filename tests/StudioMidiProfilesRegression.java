package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import javax.swing.*;
import java.awt.Color;
import java.util.*;
import static com.digero.maestro.noteedit.StudioMidiSurfaceRegression.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Target.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Mode.*;

public class StudioMidiProfilesRegression {
    static StudioMidiProfiles.Config config(StudioMidiProfiles.Type type,int order,boolean custom){
        return new StudioMidiProfiles.Config(type,order,SIGNED_PITCH_BEND,true,custom,true,true);
    }
    static void model()throws Exception{
        var prefs=StudioTestPreferences.fresh();var profiles=new StudioMidiProfiles(prefs);
        var a=config(StudioMidiProfiles.Type.COMPACT_MC,1,false);
        var b=config(StudioMidiProfiles.Type.EXTENDER_MC,2,false);
        profiles.configure("a",a);profiles.configure("b",b);
        var custom=binding("a",bend(0,0),LEVEL,4,ABSOLUTE,true);
        var user=new LinkedHashMap<StudioMidiLearn.Source,StudioMidiLearn.Binding>();user.put(custom.source(),custom);
        var built=profiles.binding(custom.source(),user);
        check(built!=custom&&built.mode()==SIGNED_PITCH_BEND&&profiles.trackIndex(built)==0,"Profile precedence, signed input, strip 1");
        var ext=profiles.binding(source("b",bend(7,0)),user);
        check(profiles.trackIndex(ext)==15&&profiles.width()==16,"Consecutive two-surface layout");
        check(profiles.step(1,true,34)&&profiles.offset()==16&&profiles.trackIndex(built)==16&&profiles.trackIndex(ext)==31,"Two units bank together");
        check(profiles.step(1,true,34)&&profiles.offset()==32&&!profiles.step(1,true,34),"Last partial bank bounded");
        check(profiles.step(-1,false,34)&&profiles.offset()==31,"Single channel scroll");
        check(profiles.follow(2,34)&&profiles.offset()==0,"Mouse selection outside bank follows");
        profiles.configure("a",config(StudioMidiProfiles.Type.COMPACT_MC,1,true));
        check(profiles.binding(custom.source(),user)==custom&&profiles.trackIndex(custom)==3,"Retained fixed custom map can override");
        try{profiles.configure("c",config(StudioMidiProfiles.Type.NANO_MC,2,false));throw new AssertionError("Duplicate bank accepted");}catch(IllegalArgumentException expected){}
        profiles.configure("c",config(StudioMidiProfiles.Type.NANO_MC,3,false));
        var k=profiles.binding(source("c",bend(2,0)),user);
        check(!k.hasFeedback()&&profiles.trackIndex(k)==18,"Korg faders input only and third bank unit");
        check(profiles.binding(source("c",cc(0,16,65)),user).mode()==SIGNED_BIT,"Korg observed relative encoder");
        var reloaded=new StudioMidiProfiles(prefs);
        check(reloaded.config("b").equals(b)&&reloaded.width()==24,"Profiles persist and remember disconnected positions");
        profiles.configure("a",config(StudioMidiProfiles.Type.NONE,1,false));
        check(profiles.binding(custom.source(),user)==custom&&user.size()==1,"Disable preset without deleting custom maps");
        profiles.configure("c",config(StudioMidiProfiles.Type.NANO_CC,3,false));
        check(profiles.binding(source("c",cc(0,0,20)),user).mode()==ABSOLUTE&&profiles.binding(source("c",cc(0,48,127)),user).target()==MUTE,"CC factory profile");
        check(StudioMidiDisplay.colorCode(Color.RED)==1&&StudioMidiDisplay.colorCode(Color.CYAN)==6&&StudioMidiDisplay.colorCode(Color.WHITE)==7,"Hardware palette");
        var packet=StudioMidiDisplay.colorPacket(StudioMidiDisplay.Mode.EXTENDER,new byte[]{1,2,3,4,5,6,7,0}).getMessage();
        check(packet.length==15&&packet[4]==0x15&&packet[5]==0x72&&packet[6]==1&&packet[13]==0&&packet[14]==(byte)0xf7,"Extender color SysEx");
        check(StudioMidiDisplay.meterPacket(7,127).getStatus()==0xd0&&StudioMidiDisplay.meterPacket(7,127).getData1()==0x7c&&StudioMidiDisplay.meterPacket(2,0).getData1()==0x20,"MCU activity packet");
    }
    static void display()throws Exception{
        var prefs=StudioTestPreferences.fresh();var profiles=new StudioMidiProfiles(prefs);
        var x=new Device("X-TOUCH EXTENDER");var k=new Device("X-TOUCH COMPACT");
        var ext=new StudioMidiPorts.Port("ext","Extender",x.info);var compact=new StudioMidiPorts.Port("compact","Compact",k.info);
        profiles.configure("ext",config(StudioMidiProfiles.Type.EXTENDER_MC,1,false));
        profiles.configure("compact",config(StudioMidiProfiles.Type.COMPACT_MC,2,false));
        var monitor=new StudioMidiMonitor();var display=new StudioMidiDisplay(prefs,monitor);
        var project=new StudioProject();
        String[] names={"Basic Lute 1","basic flute 2","Misty Mountain Harp","Lonely Mountain Fiddle 2","Brusque Bassoon","Sprightly Fiddle","Lute of Ages","Traveller’s Trusty Fiddle 3"};
        String[] labels={"B Lute1","Bflute2","MM Harp","LMFidd2","Br Soon","SprFidd","LoALute","TrvFid3"};
        for(int i=0;i<names.length;i++){
            var t=project.addTrack(names[i],false);t.customColor=0xff0000;
            check(StudioMidiDisplay.label(names[i]).stripTrailing().equals(labels[i]),"Compact display name "+names[i]+": "+StudioMidiDisplay.label(names[i]));
        }
        check(StudioMidiDisplay.label("Basicity").equals("Basicit"),"Do not abbreviate a substring");
        check(StudioMidiDisplay.label("Basic Clarinet 12").endsWith("12"),"Preserve multi-digit track suffix");
        check(StudioMidiDisplay.label("Basic Flute 1").endsWith("1"),"Distinct numbered instrument label");
        check(project.tracks.getFirst().name.equals(names[0]),"Labels do not rename tracks");
        try(var ports=new StudioMidiPorts(p->p.id().equals("ext")?x:k)){
            ports.connect(ext,ext,false,e->{});ports.connect(compact,compact,false,e->{});
            long now=1_000_000_000L;
            display.sync(ports,project,profiles,now);
            check(x.received.size()==1&&x.received.getLast().getMessage()[5]==0x72,"Send color separately from text");
            display.sync(ports,project,profiles,now+40_000_000L);
            byte[] text=x.received.getLast().getMessage();
            check(x.received.size()==2&&text[5]==0x12&&new String(text,7,56,java.nio.charset.StandardCharsets.US_ASCII).equals(String.join("",labels)),"Next tick sends eight abbreviated labels");
            display.sync(ports,project,profiles,now+199_000_000L);check(x.received.size()==2,"No early retry");
            display.sync(ports,project,profiles,now+200_000_000L);check(x.received.size()==3&&x.received.getLast().getMessage()[5]==0x72,"One delayed color retry");
            display.sync(ports,project,profiles,now+400_000_000L);check(x.received.size()==3,"No continuous resend");
            project.tracks.getFirst().customColor=0x00ff00;
            display.sync(ports,project,profiles,now+500_000_000L);check(x.received.getLast().getMessage()[6]==2,"Changing track color refreshes");
            display.sync(ports,project,profiles,now+700_000_000L);
            check(Arrays.equals(x.received.getLast().getMessage(),StudioMidiDisplay.colorPacket(StudioMidiDisplay.Mode.EXTENDER,StudioMidiDisplay.colors(project,1)).getMessage()),"Retry assigned colors");
            check(monitor.text().contains("F0 00 00 66 15 72 02 01 01 01 01 01 01 01 F7"),"Log exact outgoing track color SysEx");
            var t=project.tracks.getFirst();var c=project.addClip(t,"Test",0,3840);c.notes.add(EditableNote.create(60,90,0,0,960));
            display.sync(ports,project,profiles,now+800_000_000L,Set.of(t.id));
            check(StudioMidiDisplay.text(project,1,Set.of(t.id)).substring(56,63).equals("01R 90 "), "REL display uses written peak");
            check(new String(x.received.getLast().getMessage(),63,7,java.nio.charset.StandardCharsets.US_ASCII).equals("01R 90 "), "Send REL indication to display");
            check(k.received.isEmpty(),"Color feedback never sent to other surface");
            int before=x.received.size();
            profiles.configure("ext",new StudioMidiProfiles.Config(StudioMidiProfiles.Type.EXTENDER_MC,1,SIGNED_PITCH_BEND,true,false,false,true));
            display.sync(ports,project,profiles,now+7_000_000_000L,Set.of(t.id));check(x.received.size()==before,"No color retry when disabled");
        }
    }
    static void restore()throws Exception{
        var prefs=StudioTestPreferences.fresh();var remember=new StudioMidiConnections(prefs);
        var x=new Device("X-TOUCH EXTENDER");var k=new Device("Keyboard");
        var ext=new StudioMidiPorts.Port("ext","Extender",x.info);var piano=new StudioMidiPorts.Port("keys","Piano",k.info);
        remember.remember(ext,ext,false);remember.remember(piano,null,true);
        var copy=new StudioMidiConnections(prefs);
        try(var ports=new StudioMidiPorts(p->p.id().equals("ext")?x:k)){
            var missing=copy.restore(ports,List.of(ext,piano),List.of(new StudioMidiPorts.Port("ext","Different endpoint",x.info)),ev->{});
            check(missing.restored()==1&&missing.unavailable()==1&&ports.hasKeyboard()&&!ports.hasSurfaces(),"Do not guess paired output identity");
            var ready=copy.restore(ports,List.of(ext,piano),List.of(ext),ev->{});
            check(ready.restored()==1&&ready.unavailable()==0&&ports.hasSurfaces(),"Restore matching saved surface and keep piano");
        }
        copy.forgetAll();check(new StudioMidiConnections(prefs).empty(),"Explicit disconnect clears remembered endpoints");
    }
    static ShortMessage lastPosition(Device d,int channel){
        return d.received.stream().filter(m->m instanceof ShortMessage s&&s.getCommand()==ShortMessage.PITCH_BEND&&s.getChannel()==channel).map(m->(ShortMessage)m).reduce((a,b)->b).orElseThrow();
    }
    static boolean lamp(Device d,int n,int v){return d.received.stream().anyMatch(m->m instanceof ShortMessage s&&s.getCommand()==ShortMessage.NOTE_ON&&s.getData1()==n&&s.getData2()==v);}
    static void ui()throws Exception{
        var compact=new Device("X-TOUCH COMPACT");var extender=new Device("X-TOUCH EXTENDER");
        var a=new StudioMidiPorts.Port("a","X-TOUCH COMPACT",compact.info);var b=new StudioMidiPorts.Port("b","X-TOUCH EXTENDER",extender.info);
        var ports=new StudioMidiPorts(p->p.id().equals("a")?compact:extender);
        var f=new StudioFrame(new StudioOptions(StudioTestPreferences.fresh()),new StudioAudio(ports));
        try{
            f.uiTimer.stop();f.autosaveTimer.stop();
            f.project=new StudioProject();for(int i=1;i<=20;i++){var t=f.project.addTrack("Track "+i,false);t.level=i+30;t.pan=20;}
            f.track=f.project.tracks.getFirst();f.project.tracks.get(8).customColor=0xff0000;
            ports.connect(a,a,false,e->{});ports.connect(b,b,false,e->{});
            f.midiProfiles.configure("a",config(StudioMidiProfiles.Type.COMPACT_MC,1,false));
            f.midiProfiles.configure("b",config(StudioMidiProfiles.Type.EXTENDER_MC,2,false));
            f.syncMidiFeedback();
            check(lamp(compact,24,127)&&lamp(extender,24,0),"Initial selected-track lamps");
            check(extender.received.stream().anyMatch(m->m instanceof SysexMessage&&m.getMessage()[5]==0x72&&m.getMessage()[6]==1),"Color follows assigned track");
            f.surfaceInput("b",b.name(),note(0,24,127),0,null);f.surfaceInput("b",b.name(),note(0,24,0),0,null);
            check(f.track==f.project.tracks.get(8),"Extender select chooses track nine");
            f.syncMidiFeedback();check(lamp(extender,24,127)&&lamp(compact,24,0),"Select lamps follow software selection");
            var original=RepaintManager.currentManager(f.mixer);int[] repaints={0};
            RepaintManager.setCurrentManager(new RepaintManager(){
                @Override public void addDirtyRegion(JComponent c,int x,int y,int w,int h){
                    if(c==f.mixer)repaints[0]++;super.addDirtyRegion(c,x,y,w,h);
                }
            });
            try{
                f.surfaceInput("b",b.name(),note(0,32,127),0,null);f.surfaceInput("b",b.name(),note(0,32,0),0,null);
                check(f.project.tracks.get(8).pan==64&&f.project.tracks.get(0).pan==20&&repaints[0]>0,"Push pan centers mapped strip and repaints immediately");
                for(int i=0;i<13;i++){
                    var port=i<8?a:b;f.project.tracks.get(i).pan=20;int beforePaint=repaints[0];
                    f.surfaceInput(port.id(),port.name(),note(0,32+i%8,127),0,null);
                    f.surfaceInput(port.id(),port.name(),note(0,32+i%8,0),0,null);
                    check(f.project.tracks.get(i).pan==64&&repaints[0]>beforePaint,"Immediate mixer repaint for track "+(i+1));
                }
            }finally{RepaintManager.setCurrentManager(original);}
            f.surfaceInput("a",a.name(),note(0,104,127),0,null);
            f.surfaceInput("a",a.name(),note(0,47,127),0,null);f.surfaceInput("a",a.name(),note(0,47,0),0,null);
            check(f.midiProfiles.offset()==0,"No bank change while fader held");
            f.surfaceInput("a",a.name(),note(0,104,0),0,null);
            f.surfaceInput("a",a.name(),note(0,47,127),0,null);f.surfaceInput("a",a.name(),note(0,47,0),0,null);
            check(f.midiProfiles.offset()==16,"Bank encoder note advances both devices");
            check(StudioMidiLearn.raw(lastPosition(extender,0))==0,"Unused Extender strip motor at minimum");
            f.surfaceInput("a",a.name(),note(0,104,127),0,null);
            f.surfaceInput("a",a.name(),bend(0,(99*129)^8192),0,null);
            f.surfaceInput("a",a.name(),note(0,104,0),0,null);
            check(f.project.tracks.get(16).level==99&&f.project.tracks.get(0).level==31&&StudioMidiLearn.raw(lastPosition(compact,0))==99*129,"Banked fader and immediate release ack pollute no other track");
            f.select(f.project.tracks.get(2),null);check(f.midiProfiles.offset()==0&&f.track==f.project.tracks.get(2),"Mouse selection banks back");
            int before=extender.received.size();
            f.midiDisplay.activity(ports,f.midiProfiles,20,n->n==8?100:0,1_000_000_000L);
            check(extender.received.size()==before+8,"Eight activity meters update");
            f.midiDisplay.activity(ports,f.midiProfiles,20,n->n==8?100:0,1_010_000_000L);
            check(extender.received.size()==before+8,"Unchanged activity rate limited");
            f.midiDisplay.activity(ports,f.midiProfiles,20,n->0,1_020_000_000L);
            check(extender.received.size()==before+9&&((ShortMessage)extender.received.getLast()).getData1()==0,"Meter clears on silence");
        }finally{f.uiTimer.stop();f.autosaveTimer.stop();f.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        model();display();restore();SwingUtilities.invokeAndWait(()->{try{ui();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: MIDI profiles, saved exact-port connections, shared bank, immediate 13-track pan-center repaint and select buttons, touch lockout, banked motor release, Extender compact labels, spaced track color retry and Level/REL labels, velocity meters and custom overrides.");
    }
}

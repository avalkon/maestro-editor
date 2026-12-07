package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import javax.swing.*;
import java.util.*;

public class StudioMidiSurfaceRegression {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static ShortMessage cc(int channel,int number,int value)throws Exception{return new ShortMessage(ShortMessage.CONTROL_CHANGE,channel,number,value);}
    static ShortMessage note(int channel,int n,int v)throws Exception{return new ShortMessage(ShortMessage.NOTE_ON,channel,n,v);}
    static ShortMessage bend(int channel,int value)throws Exception{return new ShortMessage(ShortMessage.PITCH_BEND,channel,value&127,value>>7);}
    static StudioMidiLearn.Source source(String p,ShortMessage m){return StudioMidiLearn.source(p,m);}
    static StudioMidiLearn.Binding binding(String port,ShortMessage m,StudioMidiLearn.Target t,int slot,StudioMidiLearn.Mode mode,boolean feedback){
        return new StudioMidiLearn.Binding(source(port,m),t,slot,mode,feedback);
    }
    static void model()throws Exception{
        var prefs=StudioTestPreferences.fresh();prefs.put("learn.LEVEL","0:16");var learn=new StudioMidiLearn(prefs);
        check(learn.hasLegacy()&&learn.bindings.isEmpty(),"Ambiguous old bindings aren't applied to new devices");
        var a=binding("X1",cc(0,16,1),StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.SIGNED_BIT,false);
        check(StudioMidiLearn.value(a,1,64)==65&&StudioMidiLearn.value(a,67,65)==62&&StudioMidiLearn.value(a,0,62)==62,"Mackie increments, not absolute 0/67");
        check(StudioMidiLearn.value(a,63,120)==127&&StudioMidiLearn.value(a,127,3)==0,"Relative clamping");
        check(StudioMidiLearn.delta(StudioMidiLearn.Mode.TWOS_COMPLEMENT,127)==-1&&StudioMidiLearn.delta(StudioMidiLearn.Mode.BINARY_OFFSET,63)==-1,"Other relative formats");
        var b=binding("X2",bend(8,8192),StudioMidiLearn.Target.MASTER,0,StudioMidiLearn.Mode.ABSOLUTE,true);
        check(StudioMidiLearn.raw(bend(8,8192))==8192&&StudioMidiLearn.value(b,0,100)==0&&StudioMidiLearn.value(b,8192,0)==64&&StudioMidiLearn.value(b,16383,0)==127,"Full travel of 14-bit fader");
        for(int i=0;i<=127;i++){var packet=StudioMidiLearn.feedback(b,i);check(packet.getChannel()==8&&StudioMidiLearn.value(b,StudioMidiLearn.raw(packet),0)==i,"Pitch bend feedback round trip "+i);}
        // Reproduce the two captured ALSA position ramps without storing user logs.
        for(String device:List.of("X2","Korg")){
            var wrapped=binding(device,bend(device.equals("X2")?8:0,8192),StudioMidiLearn.Target.MASTER,0,StudioMidiLearn.Mode.SIGNED_PITCH_BEND,device.equals("X2"));
            var candidate=new StudioMidiLearn.Candidate(wrapped.source());var ordinary=new StudioMidiLearn.Candidate(wrapped.source());
            for(int i=0;i<=127;i++){
                int normal=device.equals("X2")?(i==127?16383:i*128):i*129;
                int raw=normal^0x2000;candidate.accept(raw);ordinary.accept(normal);
                check(StudioMidiLearn.value(wrapped,StudioMidiLearn.raw(bend(wrapped.source().channel(),raw)),0)==i,"Signed fader monotonic: "+device+" "+i);
                var packet=StudioMidiLearn.feedback(wrapped,i);
                check(StudioMidiLearn.value(wrapped,StudioMidiLearn.raw(packet)^0x2000,0)==i,"Output stays standard, signed input only");
            }
            check(candidate.suggest()==StudioMidiLearn.Mode.SIGNED_PITCH_BEND&&ordinary.suggest()==StudioMidiLearn.Mode.ABSOLUTE,"Detect midpoint wrap, not normal pitch bend");
            learn.bind(wrapped);
            var signedFeedback=new StudioMidiFeedback();signedFeedback.sent(wrapped,64,100);
            if(wrapped.feedback())check(signedFeedback.echo(wrapped,StudioMidiLearn.raw(StudioMidiLearn.feedback(wrapped,64))^0x2000,101,false),"Signed echo comparison");
        }
        var korgEncoder=new StudioMidiLearn.Candidate(a.source());int position=0;
        int[] values={1,63,65,127},counts={99,8,125,8};
        for(int i=0;i<values.length;i++)for(int j=0;j<counts[i];j++){korgEncoder.accept(values[i]);position=StudioMidiLearn.value(a,values[i],position);}
        check(korgEncoder.suggest()==StudioMidiLearn.Mode.SIGNED_BIT&&position==0,"Korg repeated step and endpoint burst trace");
        learn.bindings.clear();
        var x=binding("X2",cc(0,16,1),StudioMidiLearn.Target.PAN,2,StudioMidiLearn.Mode.SIGNED_BIT,false);
        var k=binding("Korg",cc(0,0,70),StudioMidiLearn.Target.LEVEL,3,StudioMidiLearn.Mode.ABSOLUTE,false);
        var button=binding("X1",note(0,94,127),StudioMidiLearn.Target.PLAY,0,StudioMidiLearn.Mode.BUTTON,false);
        check(source("X1",new ShortMessage(ShortMessage.NOTE_OFF,0,94,64)).equals(button.source()),"Note-off matches button source");
        check(learn.pressed(button,1)&&!learn.pressed(button,127)&&!learn.pressed(button,0)&&learn.pressed(button,127),"Note buttons press once even low velocity");
        var latch=binding("Korg",cc(0,42,127),StudioMidiLearn.Target.STOP,0,StudioMidiLearn.Mode.TOGGLE,false);
        check(learn.pressed(latch,127)&&!learn.pressed(latch,127)&&learn.pressed(latch,0),"Latching CC");
        for(var item:List.of(a,b,x,k,button,latch))learn.bind(item);
        learn.save();learn=new StudioMidiLearn(prefs);check(learn.bindings.size()==6&&learn.bindings.get(a.source()).equals(a)&&learn.bindings.get(x.source()).equals(x),"Device-separated persisted maps");
        check(!a.source().equals(x.source()),"Same CC/channel on two surfaces is independent");
        var enc=new StudioMidiLearn.Candidate(a.source());for(int v:new int[]{1,1,3,65,67,0})enc.accept(v);
        check(enc.suggest()==StudioMidiLearn.Mode.SIGNED_BIT,"Relative suggestion based on both directions");
        var twos=new StudioMidiLearn.Candidate(a.source());for(int v:new int[]{1,2,127,126})twos.accept(v);
        check(twos.suggest()==StudioMidiLearn.Mode.TWOS_COMPLEMENT,"Two's complement suggestion");
        var abs=new StudioMidiLearn.Candidate(k.source());for(int v:new int[]{0,12,27,55,70,105,127})abs.accept(v);
        check(abs.suggest()==StudioMidiLearn.Mode.ABSOLUTE,"Absolute sweep");
        var standard=binding("X1",cc(0,1,25),StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.ABSOLUTE,true);
        var layerB=binding("X1",cc(0,28,25),StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.ABSOLUTE,true);
        check(StudioMidiFeedback.touchedPosition("X-TOUCH COMPACT",source("X1",cc(0,101,127))).equals(standard.source()),"Factory CC touch maps to fader");
        check(StudioMidiFeedback.touchedPosition("X-TOUCH COMPACT",source("X2",note(0,112,127))).equals(b.source()),"MC touch maps to bend channel");
        check(StudioMidiFeedback.packet(layerB,"X-TOUCH COMPACT",51).getData1()==1,"Factory layer B motor receiver address");
        var feedback=new StudioMidiFeedback();long now=1_000_000_000L;
        check(feedback.due(standard,70,now),"Initial motor sync");feedback.sent(standard,70,now);
        check(!feedback.due(standard,70,now+1)&&feedback.echo(standard,70,now+10,false)&&feedback.echo(standard,31,now+10,true),"No feedback flooding or motor echo");
        feedback.touch(standard.source(),true,now+100);
        check(!feedback.echo(standard,31,now+120,true)&&!feedback.due(standard,77,now+300_000_000L),"Manual touch overrides echo and prevents motor fighting");
        feedback.input(standard,31,now+150);
        check(feedback.touch(standard.source(),false,now+200),"Genuine touch release");
        check(feedback.due(standard,31,now+200),"Release acknowledges even the matching measured position immediately");
        check(feedback.echo(standard,70,now+201,true),"Stale return packet ignored even before successful acknowledgement");
        check(feedback.due(standard,31,now+1000),"Pending acknowledgement retried if output unavailable");
        feedback.sent(standard,31,now+1000);
        check(!feedback.due(standard,31,now+1001)&&feedback.due(standard,77,now+1001),"Acknowledged once, mouse edits can resume immediately");
        check(!feedback.touch(standard.source(),false,now+1002)&&!feedback.due(standard,31,now+1003),"Duplicate release does not resend");
        feedback.touch(standard.source(),true,now+1010);
        check(!feedback.echo(standard,70,now+1011,true)&&!feedback.due(standard,77,now+1011),"New touch overrides release guard and suspends motor");
        feedback.touch(standard.source(),false,now+1012);feedback.sent(standard,31,now+1012);
        check(!feedback.echo(standard,70,now+StudioMidiFeedback.ECHO+2000,true),"Release guard expires");
        // A real Extender can briefly report touch-up mid-fade. The old
        // 700 ms general-purpose guard must not drop its subsequent positions.
        var extWrite=binding("Ext",bend(0,8192),StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.SIGNED_PITCH_BEND,true);
        var wf=new StudioMidiFeedback();wf.sent(extWrite,127,now);wf.suspendMotor(extWrite,true);
        wf.touch(extWrite.source(),true,now+10);int physical=12345;
        wf.input(extWrite,physical>>>7,physical^0x2000,now+20);
        check(wf.touch(extWrite.source(),false,now+30)&&wf.writeReleasePosition(extWrite)==physical,"Write release latches exact physical raw rather than prior curve target");
        check(!wf.due(extWrite,10,now+30),"Curve motor commands remain suspended during write");
        check(StudioMidiLearn.raw(StudioMidiFeedback.rawPositionPacket(extWrite,"X-TOUCH EXTENDER",physical))==physical,"Exact 14-bit unsigned hardware acknowledgement");
        wf.writeReleaseSent(extWrite,physical,now+30);
        check(wf.writeReleasePosition(extWrite)==null,"One release acknowledgement");
        check(wf.writeEcho(extWrite,physical^0x2000,now+31)&&wf.writeEcho(extWrite,16383^0x2000,now+31),"Exact recent acknowledgement and old target filtered");
        check(!wf.writeEcho(extWrite,physical^0x2000,now+29),"Queued input received before output cannot be its echo");
        check(!wf.writeEcho(extWrite,(physical-130)^0x2000,now+32)&&!wf.writeEcho(extWrite,(physical-260)^0x2000,now+500_000_000L),"Continued movement accepted immediately and throughout old 700 ms window without touch");
        check(!wf.writeEcho(extWrite,physical^0x2000,now+StudioMidiFeedback.WRITE_ECHO+31),"Exact echo guard expires after 50 ms");
        wf.suspendMotor(extWrite,false);check(wf.due(extWrite,62,now+500_000_001L),"Motor following resumes at stop");
        var generic=binding("generic",cc(0,1,31),StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.ABSOLUTE,true);
        feedback.input(generic,31,now);
        check(!feedback.due(generic,77,now+1000)&&feedback.due(generic,77,now+StudioMidiFeedback.QUIET)&&!feedback.due(generic,31,now+StudioMidiFeedback.QUIET),"No-touch control retains quiet interval and skips redundant feedback");
        check(!feedback.due(k,70,now),"Nonmotor has no output");
        var mcRing=new StudioMidiLearn.Binding(x.source(),x.target(),x.slot(),x.mode(),StudioMidiLearn.Feedback.MC_RING);
        var ring=StudioMidiFeedback.packet(mcRing,"X-TOUCH COMPACT",64);
        check(ring.getCommand()==ShortMessage.CONTROL_CHANGE&&ring.getData1()==48&&ring.getData2()==0x56,"Mackie pan ring center");
        var nativeRing=new StudioMidiLearn.Binding(source("X2",cc(0,52,20)),StudioMidiLearn.Target.PAN,2,StudioMidiLearn.Mode.ABSOLUTE,StudioMidiLearn.Feedback.COMPACT_RING);
        check(StudioMidiFeedback.packet(nativeRing,"X-TOUCH COMPACT",127).getData1()==41&&StudioMidiFeedback.packet(nativeRing,"X-TOUCH COMPACT",127).getData2()==13,"Compact B ring 16");
        var mcLamp=new StudioMidiLearn.Binding(button.source(),button.target(),button.slot(),button.mode(),StudioMidiLearn.Feedback.MC_BUTTON);
        var on=StudioMidiFeedback.packet(mcLamp,"X-TOUCH COMPACT",127);var off=StudioMidiFeedback.packet(mcLamp,"X-TOUCH COMPACT",0);
        check(on.getData1()==94&&on.getData2()==127&&off.getData2()==0,"Mackie button on/off");
        var standardLamp=new StudioMidiLearn.Binding(source("X1",note(0,71,127)),StudioMidiLearn.Target.MUTE,1,StudioMidiLearn.Mode.BUTTON,StudioMidiLearn.Feedback.COMPACT_BUTTON);
        check(StudioMidiFeedback.packet(standardLamp,"X-TOUCH COMPACT",127).getData1()==0&&StudioMidiFeedback.packet(standardLamp,"X-TOUCH COMPACT",127).getData2()==1,"Compact B lamp fixed remote address");
        var otherLamp=new StudioMidiLearn.Binding(latch.source(),latch.target(),latch.slot(),latch.mode(),StudioMidiLearn.Feedback.BUTTON);
        check(StudioMidiFeedback.packet(otherLamp,"Korg",127).getData1()==42&&StudioMidiFeedback.packet(otherLamp,"Korg",127).getData2()==127,"Generic Korg CC lamp");
        check(feedback.indicatorDue(mcLamp,on),"Initial button LED");feedback.indicatorSent(mcLamp,on,now);
        check(!feedback.indicatorDue(mcLamp,on)&&feedback.indicatorDue(mcLamp,off)&&feedback.indicatorEcho("X1",on,now+1)&&!feedback.indicatorEcho("X2",on,now+1)&&!feedback.indicatorEcho("X1",on,now+200_000_000),"Lamp change-only and short port-local echo guard");
        learn.bind(mcRing);learn.bind(mcLamp);learn.bind(standardLamp);learn.bind(otherLamp);learn.save();
        var reloaded=new StudioMidiLearn(prefs);check(reloaded.bindings.get(mcRing.source()).equals(mcRing)&&reloaded.bindings.get(mcLamp.source()).equals(mcLamp),"Feedback type stored locally");
        var old=java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("Old".getBytes(java.nio.charset.StandardCharsets.UTF_8))+"|PITCH_BEND|8|0|MASTER|0|ABSOLUTE|true";
        prefs.put("midiMap.0",old);prefs.putInt("midiMap.count",1);
        check(new StudioMidiLearn(prefs).bindings.values().iterator().next().output()==StudioMidiLearn.Feedback.MOTOR,"0.8.1 boolean mapping migration");
        var monitor=new StudioMidiMonitor();monitor.accept("X1",false,bend(0,8192));monitor.accept("K",true,note(0,60,90));
        monitor.output("X1",on);check(monitor.text().contains("Output")&&monitor.text().contains("E0 00 40")&&monitor.text().contains("Pitch bend")&&monitor.text().contains("Keyboard"),"Raw MIDI monitor");
    }
    static class Device implements MidiDevice {
        final Info info;boolean open;int opens,closes;final List<Receiver> outputs=new ArrayList<>();final List<Tx> inputs=new ArrayList<>();final List<MidiMessage> received=new ArrayList<>();
        Device(String name){info=new Info(name,"test","test","1"){};}
        class Tx implements Transmitter{Receiver receiver;public void setReceiver(Receiver r){receiver=r;}public Receiver getReceiver(){return receiver;}public void close(){inputs.remove(this);}}
        public Info getDeviceInfo(){return info;}public void open(){open=true;opens++;}public void close(){open=false;closes++;}public boolean isOpen(){return open;}
        public long getMicrosecondPosition(){return -1;}public int getMaxReceivers(){return -1;}public int getMaxTransmitters(){return -1;}
        public Receiver getReceiver(){var r=new Receiver(){public void send(MidiMessage m,long time){received.add(m);}public void close(){}};outputs.add(r);return r;}
        public List<Receiver> getReceivers(){return outputs;}public Transmitter getTransmitter(){Tx t=new Tx();inputs.add(t);return t;}
        public List<Transmitter> getTransmitters(){return new ArrayList<>(inputs);}
        void send(ShortMessage m){for(var t:List.copyOf(inputs))t.receiver.send(m,-1);}
    }
    static void devices()throws Exception{
        var piano=new Device("piano");var x1=new Device("X-TOUCH COMPACT");var x2=new Device("X-TOUCH COMPACT");var k=new Device("nanoKONTROL2");
        var p=new StudioMidiPorts.Port("p","Piano",piano.info);var a=new StudioMidiPorts.Port("a","X-TOUCH COMPACT [1]",x1.info);var b=new StudioMidiPorts.Port("b","X-TOUCH COMPACT [2]",x2.info);var c=new StudioMidiPorts.Port("c","nanoKONTROL2",k.info);
        var lookup=Map.of(p.id(),piano,a.id(),x1,b.id(),x2,c.id(),k);
        var events=new ArrayList<StudioMidiPorts.Event>();
        try(var ports=new StudioMidiPorts(port->lookup.get(port.id()))){
            ports.connect(p,null,true,events::add);ports.connect(a,a,false,events::add);ports.connect(b,b,false,events::add);ports.connect(c,null,false,events::add);
            check(ports.hasKeyboard()&&ports.hasSurfaces()&&ports.connections().size()==4&&x1.opens==1,"Four independent ports; duplex device opens once");
            piano.send(note(0,60,99));x1.send(note(0,60,127));x2.send(cc(0,16,67));k.send(bend(0,5000));
            check(events.size()==4&&events.getFirst().keyboard()&&!events.get(1).keyboard()&&events.get(2).port().id().equals("b"),"Keyboard/surface role and device ID");
            check(ports.send("b",bend(0,8192))&&x2.received.size()==1&&x1.received.isEmpty()&&piano.received.isEmpty()&&!ports.send("c",cc(0,1,64)),"Feedback addressed only to paired surface");
            var project=new StudioProject();project.addTrack("Étoile flute",false).level=100;project.addTrack("Second",false);
            var display=new StudioMidiDisplay(StudioTestPreferences.fresh());
            display.sync(ports,project);check(x2.received.size()==1,"Displays off by default");
            display.configure("b",new StudioMidiDisplay.Config(StudioMidiDisplay.Mode.EXTENDER,1));
            display.sync(ports,project);display.sync(ports,project);
            check(x2.received.size()==2&&x2.received.getLast() instanceof SysexMessage,"Only paired display, change-only");
            byte[] sysex=x2.received.getLast().getMessage();
            check(sysex.length==120&&(sysex[0]&255)==240&&sysex[3]==0x66&&sysex[4]==0x15&&sysex[5]==0x12&&(sysex[119]&255)==247,"MCU extender text packet");
            check(new String(sysex,7,7,java.nio.charset.StandardCharsets.US_ASCII).equals("Etoile "),"Seven-character ASCII name");
            project.tracks.getFirst().level=90;display.sync(ports,project);check(x2.received.size()==3,"Display refresh after level change");
            display.configure("c",new StudioMidiDisplay.Config(StudioMidiDisplay.Mode.MCU,1));display.sync(ports,project);check(k.received.isEmpty(),"Unpaired display produces no output");
            ports.connect(a,null,false,events::add);check(x1.opens==1&&!ports.send("a",cc(0,1,64))&&ports.active(events.get(1)),"Change output without reopening input");
            ports.disconnect("a");check(!ports.active(events.get(1))&&ports.active(events.getFirst())&&piano.isOpen()&&x2.isOpen()&&x1.closes==1,"Disconnect invalidates queued events only for that surface");
        }check(!piano.isOpen()&&!x2.isOpen()&&!k.isOpen(),"Cleanup all devices");
    }
    static void ui()throws Exception{
        var port=new StudioMidiPorts.Port("xt","X-TOUCH COMPACT",null);
        var capture=new StudioMidiCapture(port,true,null);
        capture.accept(cc(0,101,127));capture.accept(cc(0,1,30));capture.accept(cc(0,1,45));capture.accept(cc(0,1,63));capture.accept(cc(0,101,0));
        capture.slot.setValue(2);capture.feedback.setSelectedItem(StudioMidiLearn.Feedback.MOTOR);var learned=capture.binding();
        check(learned.source().number()==1&&learned.slot()==2&&learned.feedback(),"Learn position, ignore touch sensor");
        var edit=new StudioMidiCapture(port,true,learned);check(edit.binding().equals(learned),"Edit mapping preserves feedback");
        var enc=new StudioMidiCapture(port,false,null);enc.accept(cc(0,16,1));enc.accept(cc(0,16,67));check(enc.binding().mode()==StudioMidiLearn.Mode.SIGNED_BIT,"Learn relative mode");
        var wrapped=new StudioMidiCapture(port,true,null);
        for(int i=0;i<=127;i++)wrapped.accept(bend(8,(i==127?16383:i*128)^8192));
        wrapped.target.setSelectedItem(StudioMidiLearn.Target.MASTER);wrapped.feedback.setSelectedItem(StudioMidiLearn.Feedback.MOTOR);
        check(wrapped.binding().mode()==StudioMidiLearn.Mode.SIGNED_PITCH_BEND&&wrapped.binding().feedback(),"Signed learn plus motor pairing");
        enc.feedback.setSelectedItem(StudioMidiLearn.Feedback.MC_RING);
        check(enc.binding().output()==StudioMidiLearn.Feedback.MC_RING,"Ring selectable independently of relative input");
        var btn=new StudioMidiCapture(port,false,null);btn.target.setSelectedItem(StudioMidiLearn.Target.PLAY);btn.accept(note(0,94,127));btn.accept(new ShortMessage(ShortMessage.NOTE_OFF,0,94,64));
        check(btn.binding().source().kind()==StudioMidiLearn.Kind.NOTE,"Learn note button");
        var f=StudioTestPreferences.frame();try{
            f.project=new StudioProject();var t1=f.project.addTrack("First",false);var t2=f.project.addTrack("Second",false);f.track=t1;
            t1.level=64;t2.level=95;t2.pan=64;
            f.midiLearn.bind(binding("X1",cc(0,16,1),StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.SIGNED_BIT,false));
            f.midiLearn.bind(binding("X2",cc(0,16,1),StudioMidiLearn.Target.PAN,2,StudioMidiLearn.Mode.SIGNED_BIT,false));
            f.midiLearn.bind(binding("K",bend(0,8192),StudioMidiLearn.Target.LEVEL,2,StudioMidiLearn.Mode.ABSOLUTE,false));
            f.midiLearn.bind(binding("X1",note(0,95,127),StudioMidiLearn.Target.HOME,0,StudioMidiLearn.Mode.BUTTON,false));
            f.surfaceInput("X1","X1",cc(0,16,1),0,null);f.surfaceInput("X1","X1",cc(0,16,67),0,null);
            f.surfaceInput("X2","X2",cc(0,16,2),0,null);f.surfaceInput("K","Korg",bend(0,8192),0,null);
            check(t1.level==62&&t2.pan==66&&t2.level==64,"Actual frame mixer handles independent CC, relative and pitch bend");
            var signed=binding("K",bend(0,8192),StudioMidiLearn.Target.LEVEL,2,StudioMidiLearn.Mode.SIGNED_PITCH_BEND,false);
            f.midiLearn.bind(signed);
            f.surfaceInput("K","Korg",bend(0,8192),0,null);check(t2.level==0,"Frame signed bottom");
            f.surfaceInput("K","Korg",bend(0,0),0,null);check(t2.level==64,"Frame signed midpoint");
            f.surfaceInput("K","Korg",bend(0,8191),0,null);check(t2.level==127,"Frame signed top");
            var lamp=new StudioMidiLearn.Binding(source("X1",note(0,16,127)),StudioMidiLearn.Target.MUTE,1,StudioMidiLearn.Mode.BUTTON,StudioMidiLearn.Feedback.MC_BUTTON);
            f.midiLearn.bind(lamp);check(f.midiIndicatorValue(lamp,t1)==0,"Lamp initially off");
            f.surfaceInput("X1","X1",note(0,16,127),0,null);check(f.midiIndicatorValue(lamp,t1)==127,"Lamp tracks real software mute");
            f.midiLearn.bind(binding("K",bend(0,8192),StudioMidiLearn.Target.LEVEL,2,StudioMidiLearn.Mode.ABSOLUTE,false));
            f.surfaceInput("K","Korg",bend(0,8192),0,null);
            int undo=f.undo.size();f.surfaceInput("K","Korg",bend(0,8192),0,null);
            check(f.undo.size()==undo,"No-op fader updates do not dirty history");
            f.playhead=960;f.surfaceInput("X1","X1",note(0,95,127),0,null);
            check(f.playhead==0,"Note transport button triggers frame action");
            f.playhead=960;f.surfaceInput("X1","X1",note(0,95,0),0,null);check(f.playhead==960,"Button release does not trigger playback action");
            check(!f.surfaceInput("X2","X2",note(0,60,127),0,null),"Unmapped surface notes are ignored instead of recorded");
        }finally{f.uiTimer.stop();f.autosaveTimer.stop();f.audio.close();}
    }
    /** Exercise the real frame release handler with a paired fake Extender.
     * Before the fix, no packet was emitted when the held position and level matched. */
    static void motorRelease()throws Exception{
        var extender=new Device("X-TOUCH EXTENDER");var port=new StudioMidiPorts.Port("ext","X-TOUCH EXTENDER",extender.info);
        var ports=new StudioMidiPorts(p->extender);
        var f=new StudioFrame(new StudioOptions(StudioTestPreferences.fresh()),new StudioAudio(ports));
        try{
            f.uiTimer.stop();f.autosaveTimer.stop();
            f.project=new StudioProject();var t=f.project.addTrack("Extender test",false);f.track=t;t.level=28;
            ports.connect(port,port,false,e->{});
            var motor=binding(port.id(),bend(0,0),StudioMidiLearn.Target.LEVEL,1,StudioMidiLearn.Mode.SIGNED_PITCH_BEND,true);
            f.midiLearn.bind(motor);
            f.syncMidiFeedback();
            check(extender.received.size()==1&&StudioMidiLearn.raw((ShortMessage)extender.received.getLast())==StudioMidiLearn.raw(StudioMidiLearn.feedback(motor,28)),"Initial Extender follows software");
            t.level=40;f.syncMidiFeedback();
            check(extender.received.size()==2,"Mouse/software mix edit sends the new motor position");
            f.surfaceInput(port.id(),port.name(),note(0,104,127),0,null);
            f.surfaceInput(port.id(),port.name(),bend(0,(90*129)^8192),0,null);
            f.syncMidiFeedback();
            check(t.level==90&&extender.received.size()==2,"Physical move controls mixer, motor not commanded while touched");
            f.surfaceInput(port.id(),port.name(),note(0,104,0),0,null);
            check(extender.received.size()==3&&StudioMidiLearn.raw((ShortMessage)extender.received.getLast())==StudioMidiLearn.raw(StudioMidiLearn.feedback(motor,90)),"Release immediately sends final unsigned position, not previous motor target");
            f.surfaceInput(port.id(),port.name(),bend(0,(40*129)^8192),0,null);
            f.syncMidiFeedback();
            check(t.level==90&&extender.received.size()==3,"Stale return echo cannot revert software or cause feedback loop");
            f.surfaceInput(port.id(),port.name(),note(0,104,0),0,null);
            check(extender.received.size()==3,"Duplicate Extender release ignored");
            t.level=70;f.syncMidiFeedback();check(extender.received.size()==4,"Subsequent mouse edit commands motor immediately");
            f.surfaceInput(port.id(),port.name(),note(0,104,127),0,null);
            f.surfaceInput(port.id(),port.name(),bend(0,(10*129)^8192),0,null);
            check(t.level==10&&extender.received.size()==4,"Rapid legitimate re-touch bypasses echo suppression");
            f.surfaceInput(port.id(),port.name(),new ShortMessage(ShortMessage.NOTE_OFF,0,104,64),0,null);
            check(extender.received.size()==5&&StudioMidiLearn.raw((ShortMessage)extender.received.getLast())==StudioMidiLearn.raw(StudioMidiLearn.feedback(motor,10)),"NOTE OFF also acknowledges release");
            f.syncMidiFeedback();check(extender.received.size()==5,"Timer does not duplicate release acknowledgement");
        }finally{f.uiTimer.stop();f.autosaveTimer.stop();f.audio.close();}
    }
    public static void main(String[] args)throws Exception{
        model();devices();SwingUtilities.invokeAndWait(()->{try{ui();motorRelease();}catch(Exception e){throw new RuntimeException(e);}});
        System.out.println("PASS: multidevice MIDI roles, 14-bit faders, relative CC encoders, note/CC buttons, learn capture, signed ALSA wrap, Korg endpoint steps, motor/ring/lamp/display feedback, echo/touch guards, immediate motor release acknowledgement, original piano routing and raw monitor.");
    }
}

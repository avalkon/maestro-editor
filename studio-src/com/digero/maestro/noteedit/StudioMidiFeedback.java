package com.digero.maestro.noteedit;

import javax.sound.midi.ShortMessage;
import java.util.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Feedback.*;

/** Opt-in position feedback; no MIDI thru, no synth output forwarding.
 * The surface may echo a motor move. Keep its return traffic out of the song. */
final class StudioMidiFeedback {
    static final long QUIET=250_000_000L, ECHO=700_000_000L, WRITE_ECHO=50_000_000L;
    private static final class State{
        Integer position, sent, physicalRaw, commandRaw, previousCommandRaw;
        long inputAt=Long.MIN_VALUE, sentAt=Long.MIN_VALUE, releasedAt=Long.MIN_VALUE;
        boolean touched, releasePending, suspended;
    }
    private final Map<StudioMidiLearn.Source,State> states=new HashMap<>();
    private record Indicator(int bytes,long sentAt){}
    private final Map<StudioMidiLearn.Source,Indicator> indicators=new HashMap<>();
    private static int bytes(ShortMessage m){return m.getStatus()|(m.getData1()<<8)|(m.getData2()<<16);}
    boolean indicatorDue(StudioMidiLearn.Binding b,ShortMessage packet){var previous=indicators.get(b.source());return previous==null||previous.bytes!=bytes(packet);}
    void indicatorSent(StudioMidiLearn.Binding b,ShortMessage packet,long now){indicators.put(b.source(),new Indicator(bytes(packet),now));}
    /** Identify immediate identical output echoes; the caller retains momentary release handling. */
    boolean indicatorEcho(String port,ShortMessage packet,long now){
        return indicators.entrySet().stream().anyMatch(e->e.getKey().port().equals(port)
            &&e.getValue().bytes==bytes(packet)&&now-e.getValue().sentAt<100_000_000L);
    }
    private State state(StudioMidiLearn.Source s){return states.computeIfAbsent(s,k->new State());}
    boolean touched(StudioMidiLearn.Source s){var st=states.get(s);return st!=null&&st.touched;}
    /** A mode switch changes the meaning of the position, not the echo/touch state. */
    void invalidatePosition(StudioMidiLearn.Source source){
        var st=state(source);if(!st.touched){st.position=null;st.physicalRaw=null;st.inputAt=Long.MIN_VALUE;}
    }
    /** Suspend curve-following motor commands while writing. Only a release
     * acknowledgement of the latest exact physical position may be allowed
     * by the caller, depending on the surface.
     * Reacquire the software position immediately when returning to Read/stop. */
    void suspendMotor(StudioMidiLearn.Binding b,boolean suspend){
        if(!b.feedback())return;var st=state(b.source());
        if(st.suspended&&!suspend){st.position=null;st.inputAt=Long.MIN_VALUE;}
        st.suspended=suspend;
    }
    boolean anyTouched(){return states.values().stream().anyMatch(s->s.touched);}
    boolean anyTouchedExcept(String missingPort){return states.entrySet().stream().anyMatch(e->e.getValue().touched&&!e.getKey().port().equals(missingPort));}
    void clear(String port){states.keySet().removeIf(s->s.port().equals(port));indicators.keySet().removeIf(s->s.port().equals(port));}
    void reset(StudioMidiLearn.Source s){states.remove(s);indicators.remove(s);}
    static boolean xTouch(String name){return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","").contains("xtouchcompact");}
    static boolean xTouchFamily(String name){String n=name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");return n.contains("xtouch")&&!n.contains("xtouchmini")&&!n.contains("xtouchone");}
    /** Factory X-Touch Compact standard and MC touch messages. */
    static StudioMidiLearn.Source touchedPosition(String name,StudioMidiLearn.Source s){
        if(!xTouchFamily(name))return null;
        if(xTouch(name)&&s.kind()==StudioMidiLearn.Kind.CC){
            if(s.number()>=101&&s.number()<=109)return new StudioMidiLearn.Source(s.port(),s.kind(),s.channel(),s.number()-100);
            if(s.number()>=111&&s.number()<=119)return new StudioMidiLearn.Source(s.port(),s.kind(),s.channel(),s.number()-83);
        }
        if(s.kind()==StudioMidiLearn.Kind.NOTE&&s.channel()==0&&s.number()>=104&&s.number()<=112)
            return new StudioMidiLearn.Source(s.port(),StudioMidiLearn.Kind.PITCH_BEND,s.number()-104,0);
        return null;
    }
    static boolean hasFactoryTouch(String name,StudioMidiLearn.Source s){
        return xTouchFamily(name)&&(s.kind()==StudioMidiLearn.Kind.PITCH_BEND&&s.channel()<=8
            ||xTouch(name)&&s.kind()==StudioMidiLearn.Kind.CC&&(s.number()>=1&&s.number()<=9||s.number()>=28&&s.number()<=36));
    }
    /** A physical move is not a motor command. Latch a release acknowledgement
     * even when the measured fader position already equals the software value. */
    boolean touch(StudioMidiLearn.Source position,boolean down,long now){
        var st=state(position);
        if(down){
            if(!st.touched){st.physicalRaw=null;st.previousCommandRaw=null;}
            st.touched=true;st.releasePending=false;st.releasedAt=Long.MIN_VALUE;st.inputAt=now;
            return false;
        }
        if(!st.touched)return false; // Duplicate note-off is not another release.
        st.touched=false;st.inputAt=now;st.releasedAt=now;st.releasePending=true;
        return true;
    }
    boolean echo(StudioMidiLearn.Binding b,int raw,long now,boolean knownTouch){
        if(!b.feedback())return false;var st=state(b.source());
        if(st.touched)return false;
        // Some surfaces briefly resume their old target on release, even
        // before the acknowledgement has made it back over USB MIDI.
        if(knownTouch&&st.releasedAt!=Long.MIN_VALUE&&now-st.releasedAt<=ECHO)return true;
        if(st.sent==null||now-st.sentAt>ECHO)return false;
        return knownTouch||StudioMidiLearn.value(b,raw,0)==st.sent;
    }
    static int normalizedRaw(StudioMidiLearn.Binding b,int raw){
        return b.mode()==StudioMidiLearn.Mode.SIGNED_PITCH_BEND?raw^0x2000:raw;
    }
    /** No blanket release guard while writing: a touch-sensor flicker must
     * not hide the next 700 ms of a physical fade. Ignore only an exact
     * recent motor target (including the old target during a release ack). */
    boolean writeEcho(StudioMidiLearn.Binding b,int raw,long now){
        if(!b.feedback())return false;var st=state(b.source());
        if(st.touched||st.sentAt==Long.MIN_VALUE||now<st.sentAt||now-st.sentAt>WRITE_ECHO)return false;
        int position=normalizedRaw(b,raw);
        return Objects.equals(st.commandRaw,position)||Objects.equals(st.previousCommandRaw,position);
    }
    void input(StudioMidiLearn.Binding b,int value,long now){
        if(!b.feedback())return;var st=state(b.source());st.position=value;st.inputAt=now;st.sent=null;
    }
    void input(StudioMidiLearn.Binding b,int value,int raw,long now){
        input(b,value,now);if(!b.feedback())return;var st=state(b.source());
        st.physicalRaw=normalizedRaw(b,raw);
        // If movement resumes before a pending ack could be sent, never
        // issue an obsolete release command during the resumed gesture.
        if(st.suspended&&!st.touched)st.releasePending=false;
    }
    Integer writeReleasePosition(StudioMidiLearn.Binding b){
        if(!b.feedback())return null;var st=state(b.source());
        return st.suspended&&!st.touched&&st.releasePending?st.physicalRaw:null;
    }
    void writeReleaseSent(StudioMidiLearn.Binding b,int raw,long now){
        var st=state(b.source());st.previousCommandRaw=st.commandRaw;st.commandRaw=raw;st.sentAt=now;
        st.releasePending=false;
    }
    static ShortMessage rawPositionPacket(StudioMidiLearn.Binding b,String portName,int raw)throws Exception{
        if(b.source().kind()==StudioMidiLearn.Kind.PITCH_BEND){
            int v=Math.clamp(raw,0,16383);
            return new ShortMessage(ShortMessage.PITCH_BEND,b.source().channel(),v&127,v>>7);
        }
        return packet(b,portName,Math.clamp(raw,0,127));
    }
    boolean due(StudioMidiLearn.Binding b,int value,long now){
        if(!b.feedback())return false;var st=state(b.source());
        return !st.suspended&&!st.touched&&(st.releasePending||(st.inputAt==Long.MIN_VALUE||now-st.inputAt>=QUIET)&&!Objects.equals(st.position,value));
    }
    void sent(StudioMidiLearn.Binding b,int value,long now){
        var st=state(b.source());
        if(st.releasePending)st.inputAt=Long.MIN_VALUE; // Mouse edits can resume immediately.
        st.position=value;st.sent=value;st.sentAt=now;st.releasePending=false;
        st.commandRaw=b.source().kind()==StudioMidiLearn.Kind.PITCH_BEND?(int)Math.round(Math.clamp(value,0,127)*16383.0/127):Math.clamp(value,0,127);st.previousCommandRaw=null;
    }
    static ShortMessage packet(StudioMidiLearn.Binding b,String portName,int value)throws Exception{
        // The factory standard-mode layer B sends CC28..36 but the Compact
        // receives motor positions on CC1..9 in either standard layer.
        var s=b.source();
        int v=Math.clamp(value,0,127);
        switch(b.output()){
            case MC_RING:{
                int position=1+(int)Math.round(v*10.0/127);
                int mode=b.target()==StudioMidiLearn.Target.PAN?0x10:0;
                return new ShortMessage(ShortMessage.CONTROL_CHANGE,0,0x30+s.number()-16,mode|position|(b.target()==StudioMidiLearn.Target.PAN&&v==64?0x40:0));
            }
            case MC_BUTTON:return new ShortMessage(ShortMessage.NOTE_ON,0,s.number(),v==0?0:127);
            case COMPACT_RING:{
                int n=s.number()>=37?s.number()-37:s.number()-10;
                return new ShortMessage(ShortMessage.CONTROL_CHANGE,s.channel(),26+n,1+(int)Math.round(v*12.0/127));
            }
            case COMPACT_BUTTON:{
                int n=s.number()>=71?s.number()-71:s.number()-16;
                return new ShortMessage(ShortMessage.NOTE_ON,s.channel(),n,v==0?0:1);
            }
            case BUTTON:return new ShortMessage(s.kind()==StudioMidiLearn.Kind.NOTE?ShortMessage.NOTE_ON:ShortMessage.CONTROL_CHANGE,s.channel(),s.number(),v==0?0:127);
            case NONE:throw new IllegalArgumentException("Feedback is disabled");
            default:break;
        }
        if(xTouch(portName)&&s.kind()==StudioMidiLearn.Kind.CC&&s.number()>=28&&s.number()<=36)
            return new ShortMessage(ShortMessage.CONTROL_CHANGE,s.channel(),s.number()-27,Math.clamp(value,0,127));
        return StudioMidiLearn.feedback(b,value);
    }
}

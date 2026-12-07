package com.digero.maestro.noteedit;

import javax.sound.midi.ShortMessage;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.prefs.Preferences;

/** Hardware MIDI mappings live in local preferences, never in the song. */
final class StudioMidiLearn {
    enum Target {
        LEVEL("Track fader (Level / REL)"), PAN("Track pan (CC10)"), MASTER("Master fader (Level / REL)"),
        PLAY("Play / pause"), STOP("Stop"), RECORD("Record / stop"), HOME("Go to start"),
        MUTE("Track mute"), SOLO("Track solo"), ARM("Track record arm"),
        SELECT("Select track"), PAN_CENTER("Center track pan"),
        BANK_LEFT("Previous surface bank"), BANK_RIGHT("Next surface bank"),
        CHANNEL_LEFT("Shift surface bank left one track"), CHANNEL_RIGHT("Shift surface bank right one track"),
        BAR_START("Previous / current bar start"), BACK_5_BARS("Back 5 bars"), FORWARD_5_BARS("Forward 5 bars"),
        BACK_10_BARS("Back 10 bars"), FORWARD_10_BARS("Forward 10 bars"),
        TRACK_REL("Toggle track Level / REL"), MASTER_REL("Toggle master Level / REL"),
        NEXT_BAR("Next bar start"), PREVIOUS_MARKER("Previous timeline marker"), NEXT_MARKER("Next timeline marker"),
        JOG_BAR("Jog playhead by bars (relative CC)"), JOG_BEAT("Jog playhead by beats (relative CC)"),
        JOG_BAR_FORWARD("Jog forward one bar (pulse)"), JOG_BAR_BACKWARD("Jog backward one bar (pulse)"),
        JOG_BEAT_FORWARD("Jog forward one beat (pulse)"), JOG_BEAT_BACKWARD("Jog backward one beat (pulse)"),
        LOOP("Toggle clip loop"), PUNCH("Toggle punch recording"), AUTOMATION_LAYER("Toggle mixer / automation layer"),
        AUTO_READ("Automation Read"), AUTO_WRITE("Automation Write"), AUTO_TOUCH("Automation Touch"), AUTO_LATCH("Automation Latch");
        final String label;Target(String label){this.label=label;}
        boolean continuous(){return this==LEVEL||this==PAN||this==MASTER||jog();}
        boolean jog(){return this==JOG_BAR||this==JOG_BEAT;}
        boolean automationCommand(){return this==AUTOMATION_LAYER||this==AUTO_READ||this==AUTO_WRITE||this==AUTO_TOUCH||this==AUTO_LATCH;}
        boolean jogPulse(){return this==JOG_BAR_FORWARD||this==JOG_BAR_BACKWARD||this==JOG_BEAT_FORWARD||this==JOG_BEAT_BACKWARD;}
        boolean track(){return this==LEVEL||this==PAN||this==MUTE||this==SOLO||this==ARM||this==SELECT||this==PAN_CENTER||this==TRACK_REL;}
        public String toString(){return label;}
    }
    enum Kind { CC, NOTE, PITCH_BEND }
    enum Mode {
        ABSOLUTE("Absolute position"), SIGNED_PITCH_BEND("Absolute pitch bend (signed / ALSA wrap)"), SIGNED_BIT("Relative: 1 / 65 (Mackie)"),
        TWOS_COMPLEMENT("Relative: 1 / 127"), BINARY_OFFSET("Relative: 65 / 63"),
        BUTTON("Momentary button (nonzero press)"), TOGGLE("Latching CC button (every change)");
        final String label;Mode(String label){this.label=label;}
        boolean absolute(){return this==ABSOLUTE||this==SIGNED_PITCH_BEND;}
        boolean relative(){return this==SIGNED_BIT||this==TWOS_COMPLEMENT||this==BINARY_OFFSET;}
        public String toString(){return label;}
    }
    record Source(String port,Kind kind,int channel,int number){
        Source{
            Objects.requireNonNull(port);Objects.requireNonNull(kind);
            if(port.isBlank()||channel<0||channel>15||number<0||number>127||kind==Kind.PITCH_BEND&&number!=0||kind==Kind.CC&&number>=120)
                throw new IllegalArgumentException("Unsupported MIDI source");
        }
        String description(){return "CH "+(channel+1)+" · "+switch(kind){case CC->"CC "+number;case NOTE->"Note "+number;case PITCH_BEND->"Pitch bend (14-bit)";};}
        public String toString(){return description();}
    }
    enum Feedback {
        NONE("None"), MOTOR("Motorized fader"), MC_RING("Mackie encoder ring"), MC_BUTTON("Mackie button lamp"),
        COMPACT_RING("Compact standard encoder ring"), COMPACT_BUTTON("Compact standard button lamp"),
        BUTTON("CC / note button lamp (127 / 0)");
        final String label;Feedback(String label){this.label=label;}
        public String toString(){return label;}
    }
    record Binding(Source source,Target target,int slot,Mode mode,Feedback output,boolean banked,String surfacePort){
        Binding(Source source,Target target,int slot,Mode mode,Feedback output,boolean banked){this(source,target,slot,mode,output,banked,"");}
        /** Empty destination preserves legacy behavior: operate the sending surface. */
        String layerPort(){return surfacePort.isEmpty()?source.port():surfacePort;}
        Binding(Source source,Target target,int slot,Mode mode,Feedback output){this(source,target,slot,mode,output,false);}
        Binding(Source source,Target target,int slot,Mode mode,boolean feedback){this(source,target,slot,mode,feedback?Feedback.MOTOR:Feedback.NONE);}
        boolean feedback(){return output==Feedback.MOTOR;}
        boolean hasFeedback(){return output!=Feedback.NONE;}

        Binding{
            Objects.requireNonNull(source);Objects.requireNonNull(target);Objects.requireNonNull(mode);Objects.requireNonNull(output);Objects.requireNonNull(surfacePort);
            if(surfacePort.equals(source.port()))surfacePort="";
            if(!surfacePort.isEmpty()&&(target!=Target.AUTOMATION_LAYER||surfacePort.isBlank()||surfacePort.length()>80))
                throw new IllegalArgumentException("Select a destination surface only for the automation layer toggle.");
            if(slot<0||slot>64||!target.track()&&slot!=0||banked&&(!target.track()||slot<1||slot>8))throw new IllegalArgumentException("Invalid track slot");
            if(target.jogPulse()&&(source.kind==Kind.PITCH_BEND||mode!=Mode.BUTTON||output!=Feedback.NONE))throw new IllegalArgumentException("Jog pulse requires a momentary CC or note without feedback.");
            if(target.jog()&&(source.kind!=Kind.CC||!mode.relative()||output!=Feedback.NONE))throw new IllegalArgumentException("Jog requires a relative CC encoder without position feedback.");
            if(target.continuous()){
                if(source.kind==Kind.NOTE||mode==Mode.BUTTON||mode==Mode.TOGGLE||source.kind==Kind.PITCH_BEND&&mode.relative()||mode==Mode.SIGNED_PITCH_BEND&&source.kind!=Kind.PITCH_BEND)throw new IllegalArgumentException("Select an absolute fader or relative CC encoder.");
            }else if(source.kind==Kind.PITCH_BEND||mode!=Mode.BUTTON&&mode!=Mode.TOGGLE||mode==Mode.TOGGLE&&source.kind!=Kind.CC)
                throw new IllegalArgumentException("Select a CC or note button.");
            if(output==Feedback.MOTOR&&(!target.continuous()||!mode.absolute()))throw new IllegalArgumentException("Motor feedback requires an absolute fader.");
            if(output==Feedback.MC_RING&&(!target.continuous()||source.kind!=Kind.CC||source.channel!=0||source.number<16||source.number>23))throw new IllegalArgumentException("Mackie rings use channel 1, CC16–23.");
            if(output==Feedback.COMPACT_RING&&(!target.continuous()||source.kind!=Kind.CC||!(source.number>=10&&source.number<=25||source.number>=37&&source.number<=52)))throw new IllegalArgumentException("Compact factory rings use CC10–25 or CC37–52.");
            if(output==Feedback.MC_BUTTON&&(target.continuous()||source.kind!=Kind.NOTE||source.channel!=0||source.number>=104))throw new IllegalArgumentException("Select a Mackie note button, not a fader touch switch.");
            if(output==Feedback.COMPACT_BUTTON&&(target.continuous()||source.kind!=Kind.NOTE||!(source.number>=16&&source.number<=54||source.number>=71&&source.number<=109)))throw new IllegalArgumentException("Select a Compact standard-mode illuminated button.");
            if(output==Feedback.BUTTON&&target.continuous())throw new IllegalArgumentException("Button feedback requires a button action.");
        }
        String destination(){return (target.track()?(slot==0?"Selected track · ":banked?"Bank strip "+slot+" · ":"Track "+slot+" · "):"")+target.label;}
        @Override public String toString(){return destination()+" ← "+source.description()+" · "+mode+(hasFeedback()?" · "+output:"");}
    }
    static Source source(String port,ShortMessage m){
        if(m.getStatus()>=0xf0)return null;
        try{return switch(m.getCommand()){
            case ShortMessage.CONTROL_CHANGE->new Source(port,Kind.CC,m.getChannel(),m.getData1());
            case ShortMessage.NOTE_ON,ShortMessage.NOTE_OFF->new Source(port,Kind.NOTE,m.getChannel(),m.getData1());
            case ShortMessage.PITCH_BEND->new Source(port,Kind.PITCH_BEND,m.getChannel(),0);
            default->null;
        };}catch(IllegalArgumentException e){return null;}
    }
    static int raw(ShortMessage m){
        return switch(m.getCommand()){
            case ShortMessage.PITCH_BEND->m.getData1()|(m.getData2()<<7);
            case ShortMessage.NOTE_OFF->0;
            default->m.getData2();
        };
    }
    static int absolute(Source source,int raw){return source.kind==Kind.PITCH_BEND?Math.clamp(raw,0,16383)>>>7:Math.clamp(raw,0,127);}
    static int delta(Mode mode,int raw){
        return switch(mode){
            case SIGNED_BIT->(raw&64)==0?raw&63:-(raw&63);
            case TWOS_COMPLEMENT->raw<64?raw:raw-128;
            case BINARY_OFFSET->raw-64;
            default->0;
        };
    }
    static int value(Binding b,int raw,int current){return b.mode.relative()?Math.clamp(current+delta(b.mode,raw),0,127):absolute(b.source,b.mode==Mode.SIGNED_PITCH_BEND?raw^0x2000:raw);}
    static ShortMessage feedback(Binding b,int value)throws Exception{
        int v=Math.clamp(value,0,127);var s=b.source;
        if(s.kind==Kind.PITCH_BEND){int raw=(int)Math.round(v*16383.0/127);return new ShortMessage(ShortMessage.PITCH_BEND,s.channel,raw&127,raw>>7);}
        return new ShortMessage(ShortMessage.CONTROL_CHANGE,s.channel,s.number,v);
    }
    final LinkedHashMap<Source,Binding> bindings=new LinkedHashMap<>();
    private final Map<Source,Integer> buttonValues=new HashMap<>();
    final Preferences prefs;
    StudioMidiLearn(Preferences prefs){
        this.prefs=prefs;
        int count=Math.clamp(prefs.getInt("midiMap.count",0),0,512);
        for(int i=0;i<count;i++)try{
            bind(decode(prefs.get("midiMap."+i,"")));
        }catch(Exception ignored){}
        // Old mappings lacked device ownership and encoder semantics. Leave them
        // untouched in preferences, but never apply them to an arbitrary keyboard.
    }
    boolean hasLegacy(){return Arrays.stream(Target.values()).anyMatch(t->!prefs.get("learn."+t.name(),"").isBlank());}
    void bind(Binding b){if(bindings.size()>=512&&!bindings.containsKey(b.source))throw new IllegalArgumentException("Too many MIDI assignments");bindings.put(b.source,b);buttonValues.remove(b.source);}
    void clear(Source s){bindings.remove(s);buttonValues.remove(s);}
    void clearState(String port){buttonValues.keySet().removeIf(s->s.port.equals(port));}
    boolean pressed(Binding b,int raw){
        Integer prior=buttonValues.put(b.source,raw);
        return b.mode==Mode.TOGGLE?prior==null?raw!=0:prior!=raw:raw!=0&&(prior==null||prior==0);
    }
    void save(){
        int old=Math.clamp(prefs.getInt("midiMap.count",0),0,512),i=0;
        for(var b:bindings.values()){
            prefs.put("midiMap."+i++,encode(b));
        }
        for(int j=i;j<old;j++)prefs.remove("midiMap."+j);
        prefs.putInt("midiMap.count",i);
    }
    static Binding decode(String text){
        String[] a=text.split("\\|",-1);
        String port=new String(Base64.getUrlDecoder().decode(a[0]),StandardCharsets.UTF_8);
        var source=new Source(port,Kind.valueOf(a[1]),Integer.parseInt(a[2]),Integer.parseInt(a[3]));
        return new Binding(source,Target.valueOf(a[4]),Integer.parseInt(a[5]),Mode.valueOf(a[6]),a.length>8?Feedback.valueOf(a[8]):Boolean.parseBoolean(a[7])?Feedback.MOTOR:Feedback.NONE,a.length>9&&Boolean.parseBoolean(a[9]),a.length>10?new String(Base64.getUrlDecoder().decode(a[10]),StandardCharsets.UTF_8):"");
    }
    static String encode(Binding b){
        var s=b.source;String port=Base64.getUrlEncoder().withoutPadding().encodeToString(s.port.getBytes(StandardCharsets.UTF_8));
        String basic=String.join("|",port,s.kind.name(),""+s.channel,""+s.number,b.target.name(),""+b.slot,b.mode.name(),""+b.feedback(),b.output.name(),""+b.banked);
        return b.surfacePort.isEmpty()?basic:basic+"|"+Base64.getUrlEncoder().withoutPadding().encodeToString(b.surfacePort.getBytes(StandardCharsets.UTF_8));
    }
    void replace(Collection<Binding> next){bindings.clear();buttonValues.clear();next.forEach(this::bind);save();}
    /** Capture all candidates instead of claiming the first MIDI packet (which
     * is often a fader-touch switch). Explicit mode selection resolves ambiguity. */
    static final class Candidate {
        final Source source;final BitSet values=new BitSet(16384);int count,last;int forwardWraps,reverseWraps,wrapSteps;
        Candidate(Source source){this.source=source;}
        void accept(int value){
            if(count>0&&source.kind==Kind.PITCH_BEND){
                int diff=value-last,normalized=(value^0x2000)-(last^0x2000);
                if(Math.abs(diff)>12000&&Math.abs(normalized)<=2048){if(normalized>0)forwardWraps++;else reverseWraps++;}
                if(Math.abs(normalized)>0&&Math.abs(normalized)<=2048)wrapSteps++;
            }
            values.set(value);count++;last=value;
        }
        boolean looksSignedPitchBend(){return source.kind==Kind.PITCH_BEND&&values.cardinality()>=4&&wrapSteps>=3&&forwardWraps+reverseWraps>0;}

        boolean looksSignedBit(){
            if(source.kind!=Kind.CC)return false;
            boolean low=values.nextSetBit(1)>=1&&values.nextSetBit(1)<=8;
            boolean high=values.nextSetBit(65)>=65&&values.nextSetBit(65)<=72;
            // Some relative devices send large catch-up steps (e.g. 63/127)
            // at the ends of travel. Accept sparse, repeated step streams,
            // not an ordinary continuous absolute sweep.
            return low&&high&&(values.stream().allMatch(v->v<=8||v>=65&&v<=72)
                ||values.get(1)&&values.get(65)&&values.cardinality()<=12&&count>=values.cardinality()*3
                  &&values.stream().allMatch(v->v<=8||v==63||v>=65&&v<=72||v==127));
        }
        boolean looksTwosComplement(){return source.kind==Kind.CC&&values.nextSetBit(1)>=1&&values.nextSetBit(1)<=8&&values.nextSetBit(120)>=120&&values.stream().allMatch(v->v<=8||v>=120);}
        Mode suggest(){return source.kind==Kind.NOTE?Mode.BUTTON:looksSignedPitchBend()?Mode.SIGNED_PITCH_BEND:looksSignedBit()?Mode.SIGNED_BIT:looksTwosComplement()?Mode.TWOS_COMPLEMENT:Mode.ABSOLUTE;}
        @Override public String toString(){return source.description()+" · last "+last+" · "+values.cardinality()+" distinct / "+count+" messages";}
    }
}

package com.digero.maestro.noteedit;

import java.util.*;
import java.util.prefs.Preferences;
import static com.digero.maestro.noteedit.StudioMidiLearn.Target.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Kind.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Mode.*;
import static com.digero.maestro.noteedit.StudioMidiLearn.Feedback.*;

/** Device-local, opt-in factory map. Generated strip bindings stay independent
 * of MIDI Learn; the shared bank moves all configured eight-strip units together. */
final class StudioMidiProfiles {
    enum Type {
        NONE("Custom MIDI Learn only"), COMPACT_MC("X-Touch Compact — Mackie Control"),
        EXTENDER_MC("X-Touch Extender — Mackie Control"), NANO_MC("nanoKONTROL2 — Mackie / DAW mode"),
        NANO_CC("nanoKONTROL2 — factory CC mode");
        final String label;Type(String label){this.label=label;}
        public String toString(){return label;}
        boolean motor(){return this==COMPACT_MC||this==EXTENDER_MC;}
        boolean display(){return this==EXTENDER_MC;}
        boolean pitchBend(){return this!=NONE&&this!=NANO_CC;}
    }
    enum CompactEncoder {
        BANK("Bank navigation (existing default)"),
        JOG_BARS("Jog by bars (46 backward / 47 forward)"),
        JOG_BEATS("Jog by beats (46 backward / 47 forward)");
        final String label;CompactEncoder(String label){this.label=label;}public String toString(){return label;}
    }
    record Config(Type type,int order,StudioMidiLearn.Mode bend,boolean feedback,boolean customOverrides,boolean colors,boolean meters,CompactEncoder compactEncoder){
        Config(Type type,int order,StudioMidiLearn.Mode bend,boolean feedback,boolean customOverrides,boolean colors,boolean meters){
            this(type,order,bend,feedback,customOverrides,colors,meters,CompactEncoder.BANK);
        }
        Config{
            Objects.requireNonNull(type);Objects.requireNonNull(compactEncoder);
            if(order<1||order>8||!bend.absolute())throw new IllegalArgumentException("Invalid surface bank configuration.");
            if(!type.display()){colors=false;meters=false;}if(type!=Type.COMPACT_MC)compactEncoder=CompactEncoder.BANK;
        }
    }
    private final Preferences prefs;
    private final Map<String,Config> configs=new LinkedHashMap<>();
    private final Map<StudioMidiLearn.Source,StudioMidiLearn.Binding> generated=new LinkedHashMap<>();
    private int offset;
    private Map<StudioMidiLearn.Source,StudioMidiLearn.Binding> cachedCustom=Map.of(),cachedEffective;
    StudioMidiProfiles(Preferences prefs){
        this.prefs=prefs.node("surfaceProfiles");
        try{for(String port:this.prefs.keys())try{
            String[] a=this.prefs.get(port,"").split("\\|");
            var c=new Config(Type.valueOf(a[0]),Integer.parseInt(a[1]),StudioMidiLearn.Mode.valueOf(a[2]),Boolean.parseBoolean(a[3]),Boolean.parseBoolean(a[4]),Boolean.parseBoolean(a[5]),Boolean.parseBoolean(a[6]),a.length>7?CompactEncoder.valueOf(a[7]):CompactEncoder.BANK);
            if(c.type!=Type.NONE&&!orderInUse(port,c.order))configs.put(port,c);
        }catch(Exception ignored){}}catch(Exception ignored){}
        rebuild();
    }
    static Type suggested(String name){
        String n=name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");
        if(n.contains("xtouchcompact"))return Type.COMPACT_MC;
        if(n.contains("xtouchextender")||n.contains("xtouchext"))return Type.EXTENDER_MC;
        if(n.contains("nanokontrol2"))return Type.NANO_MC;
        return Type.NONE;
    }
    Config config(String port){
        return configs.getOrDefault(port,new Config(Type.NONE,1,ABSOLUTE,false,false,false,false));
    }
    private boolean orderInUse(String port,int order){return configs.entrySet().stream().anyMatch(e->!e.getKey().equals(port)&&e.getValue().order==order);}
    int availableOrder(String port){for(int i=1;i<=8;i++)if(!orderInUse(port,i))return i;return 8;}
    void configure(String port,Config c){
        if(c.type!=Type.NONE&&orderInUse(port,c.order))throw new IllegalArgumentException("Another profile occupies surface position "+c.order+". Choose a different position.");
        if(c.type==Type.NONE){configs.remove(port);prefs.remove(port);}
        else{configs.put(port,c);prefs.put(port,String.join("|",c.type.name(),""+c.order,c.bend.name(),""+c.feedback,""+c.customOverrides,""+c.colors,""+c.meters,c.compactEncoder.name()));}
        rebuild();
    }
    Map<String,Config> snapshot(){return Map.copyOf(configs);}
    void replace(Map<String,Config> next){
        for(String port:List.copyOf(configs.keySet()))configure(port,new Config(Type.NONE,1,ABSOLUTE,false,false,false,false));
        next.forEach(this::configure);offset=0;
    }
    Set<String> configuredPorts(){return Set.copyOf(configs.keySet());}
    boolean enabled(String port){return configs.containsKey(port);}
    int width(){return configs.values().stream().mapToInt(c->c.order*8).max().orElse(8);}
    int offset(){return offset;}
    int firstTrack(String port){return offset+(config(port).order-1)*8+1;}
    boolean clamp(int count){int next=Math.clamp(offset,0,Math.max(0,count-1));if(next==offset)return false;offset=next;return true;}
    boolean step(int direction,boolean page,int count){
        int next=offset+direction*(page?width():1);
        if(next>=count)return false;
        next=Math.max(0,next);
        if(offset==next)return false;offset=next;return true;
    }
    boolean follow(int zeroBasedTrack,int count){
        if(zeroBasedTrack<0||zeroBasedTrack>=count)return false;
        if(zeroBasedTrack>=offset&&zeroBasedTrack<offset+width())return false;
        offset=(zeroBasedTrack/width())*width();return true;
    }
    boolean generated(StudioMidiLearn.Binding b){return generated.get(b.source())==b;}
    int trackIndex(StudioMidiLearn.Binding b){return generated(b)||b.banked()?firstTrack(b.source().port())+b.slot()-2:b.slot()-1;}
    /** Explicit automation commands must work even with factory strip
     * mappings enabled. Preserve the existing Compact A/B exception too.
     * Other learned mappings retain the user's general profile preference. */
    private boolean customWins(StudioMidiLearn.Binding custom,StudioMidiLearn.Binding factory){
        var source=custom.source();var c=config(source.port());
        return c.customOverrides||!factory.target().continuous()&&custom.target().automationCommand()
            ||c.type==Type.COMPACT_MC&&source.kind()==NOTE&&source.channel()==0&&(source.number()==84||source.number()==85);
    }
    StudioMidiLearn.Binding binding(StudioMidiLearn.Source source,Map<StudioMidiLearn.Source,StudioMidiLearn.Binding> custom){
        var p=generated.get(source);var c=custom.get(source);
        return p==null?c:c!=null&&customWins(c,p)?c:p;
    }
    Map<StudioMidiLearn.Source,StudioMidiLearn.Binding> effective(Map<StudioMidiLearn.Source,StudioMidiLearn.Binding> custom){
        if(cachedEffective!=null&&custom.size()==cachedCustom.size()){
            boolean same=true;for(var entry:custom.entrySet())if(cachedCustom.get(entry.getKey())!=entry.getValue()){same=false;break;}
            if(same)return cachedEffective;
        }
        var out=new LinkedHashMap<>(custom);
        for(var b:generated.values()){
            var c=custom.get(b.source());if(c==null||!customWins(c,b))out.put(b.source(),b);
        }
        cachedCustom=new LinkedHashMap<>(custom);cachedEffective=Collections.unmodifiableMap(out);return cachedEffective;
    }
    private void add(String port,StudioMidiLearn.Kind kind,int channel,int number,StudioMidiLearn.Target target,int slot,StudioMidiLearn.Mode mode,StudioMidiLearn.Feedback output){
        var s=new StudioMidiLearn.Source(port,kind,channel,number);generated.put(s,new StudioMidiLearn.Binding(s,target,slot,mode,output));
    }
    private void note(String port,int n,StudioMidiLearn.Target target,int slot,StudioMidiLearn.Feedback output){add(port,NOTE,0,n,target,slot,StudioMidiLearn.Mode.BUTTON,output);}
    private void ccButton(String port,int n,StudioMidiLearn.Target target,int slot,StudioMidiLearn.Feedback output){add(port,CC,0,n,target,slot,StudioMidiLearn.Mode.BUTTON,output);}
    private void rebuild(){
        cachedEffective=null;generated.clear();
        for(var entry:configs.entrySet()){
            String port=entry.getKey();var c=entry.getValue();var type=c.type;
            var motor=c.feedback&&type.motor()?MOTOR:NONE;
            var ring=c.feedback&&type.motor()?MC_RING:NONE;
            var lamp=c.feedback?MC_BUTTON:NONE;
            if(type==Type.NANO_CC){
                var ccLamp=c.feedback?StudioMidiLearn.Feedback.BUTTON:NONE;
                for(int i=0;i<8;i++){
                    add(port,CC,0,i,LEVEL,i+1,ABSOLUTE,NONE);
                    add(port,CC,0,16+i,PAN,i+1,ABSOLUTE,NONE);
                    ccButton(port,32+i,SOLO,i+1,ccLamp);ccButton(port,48+i,MUTE,i+1,ccLamp);ccButton(port,64+i,ARM,i+1,ccLamp);
                }
                ccButton(port,41,PLAY,0,ccLamp);ccButton(port,42,STOP,0,ccLamp);ccButton(port,45,RECORD,0,ccLamp);ccButton(port,43,HOME,0,NONE);
                ccButton(port,58,BANK_LEFT,0,NONE);ccButton(port,59,BANK_RIGHT,0,NONE);
                continue;
            }
            for(int i=0;i<8;i++){
                add(port,PITCH_BEND,i,0,LEVEL,i+1,c.bend,motor);
                add(port,CC,0,16+i,PAN,i+1,SIGNED_BIT,ring);
                note(port,i,ARM,i+1,lamp);note(port,8+i,SOLO,i+1,lamp);note(port,16+i,MUTE,i+1,lamp);
                if(type.motor()){
                    note(port,24+i,SELECT,i+1,lamp);
                    note(port,32+i,PAN_CENTER,i+1,NONE);
                }
            }
            if(type==Type.COMPACT_MC)add(port,PITCH_BEND,8,0,MASTER,0,c.bend,motor);
            if(type!=Type.EXTENDER_MC){
                // Compact encoder: corrected hardware observation, 46 left
                // (backwards), 47 right (forwards), each a press/release pair.
                // Keep the legacy bank assignment unless explicitly switched.
                switch(c.compactEncoder){
                    case BANK->{note(port,46,BANK_LEFT,0,NONE);note(port,47,BANK_RIGHT,0,NONE);}
                    case JOG_BARS->{note(port,46,JOG_BAR_BACKWARD,0,NONE);note(port,47,JOG_BAR_FORWARD,0,NONE);}
                    case JOG_BEATS->{note(port,46,JOG_BEAT_BACKWARD,0,NONE);note(port,47,JOG_BEAT_FORWARD,0,NONE);}
                }
                // Behringer MC map labels Layer A/B as Marker/Nudge,
                // standard MCU notes 0x54 and 0x55 (verify on hardware).
                if(type==Type.COMPACT_MC){note(port,84,BANK_LEFT,0,NONE);note(port,85,BANK_RIGHT,0,NONE);}
                note(port,48,CHANNEL_LEFT,0,NONE);note(port,49,CHANNEL_RIGHT,0,NONE);
                note(port,91,HOME,0,NONE);note(port,93,STOP,0,lamp);note(port,94,PLAY,0,lamp);note(port,95,RECORD,0,lamp);
            }
        }
    }
}

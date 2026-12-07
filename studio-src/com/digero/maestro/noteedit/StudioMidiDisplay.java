package com.digero.maestro.noteedit;

import javax.sound.midi.SysexMessage;
import javax.sound.midi.ShortMessage;
import java.awt.Color;
import java.util.function.IntUnaryOperator;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.prefs.Preferences;
import java.util.regex.Pattern;

/** Optional MCU-compatible two-row, eight-strip text feedback.
 * Not a full MCU handshake/banking driver. Never send to an unpaired port. */
final class StudioMidiDisplay {
    enum Mode {
        OFF("Off",0), MCU("Mackie Control / X-Touch (0x14)",0x14), EXTENDER("Mackie Extender / X-Touch Extender (0x15)",0x15);
        final String label;final int address;
        Mode(String label,int address){this.label=label;this.address=address;}
        public String toString(){return label;}
    }
    record Config(Mode mode,int firstTrack){
        Config{Objects.requireNonNull(mode);if(firstTrack<1||firstTrack>64)throw new IllegalArgumentException("Invalid first track");}
    }
    private static final long COLOR_RETRY_NS=200_000_000L;
    private static final Pattern NUMBER_SUFFIX=Pattern.compile("^(.*?)([0-9]+)$");
    private final Preferences prefs;
    private final StudioMidiMonitor monitor;
    private final Map<String,Config> configs=new HashMap<>();
    private final Map<String,String> sent=new HashMap<>();
    // Bounded cache prevents repeated regex/Unicode normalization for every
    // scribble strip on every 40 ms UI tick, even across track renames.
    private final Map<String,String> labels=new LinkedHashMap<>(128,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,String> entry){return size()>128;}
    };
    private final Map<String,byte[]> sentColors=new HashMap<>();
    private final Map<String,Long> colorRetries=new HashMap<>();
    private final Map<String,int[]> sentMeters=new HashMap<>();
    private final Map<String,long[]> meterTimes=new HashMap<>();
    StudioMidiDisplay(Preferences prefs){this(prefs,null);}
    StudioMidiDisplay(Preferences prefs,StudioMidiMonitor monitor){this.prefs=prefs;this.monitor=monitor;}
    Config config(String port){return configs.computeIfAbsent(port,p->{
        try{String[] parts=prefs.get("display."+p,"OFF:1").split(":");return new Config(Mode.valueOf(parts[0]),Integer.parseInt(parts[1]));}
        catch(Exception ex){return new Config(Mode.OFF,1);}
    });}
    void configure(String port,Config config){configs.put(port,config);prefs.put("display."+port,config.mode.name()+":"+config.firstTrack);clear(port);}
    Set<String> configuredPorts(){
        Set<String> ports=new LinkedHashSet<>();
        try{for(String key:prefs.keys())if(key.startsWith("display."))ports.add(key.substring(8));}
        catch(java.util.prefs.BackingStoreException ignored){}
        return ports;
    }
    boolean configured(String port){return prefs.get("display."+port,null)!=null;}
    void forget(String port){configs.remove(port);prefs.remove("display."+port);clear(port);}
    void clear(String port){sent.remove(port);sentColors.remove(port);colorRetries.remove(port);sentMeters.remove(port);meterTimes.remove(port);}
    private static String ascii(String text){
        if(text==null)return "";
        boolean plain=true;for(int i=0;i<text.length();i++)if(text.charAt(i)<32||text.charAt(i)>126){plain=false;break;}
        if(plain)return text;
        return Normalizer.normalize(text,Normalizer.Form.NFKD).replaceAll("\\p{M}","").replaceAll("[^ -~]","?");
    }
    static String field(String text){
        String ascii=ascii(text);
        return ascii.length()>=7?ascii.substring(0,7):ascii+" ".repeat(7-ascii.length());
    }
    /** Seven characters per strip. Preserve a numbered track's suffix rather than
     * displaying identical truncated names for every copy of an instrument. */
    static String label(String name){
        String shortName=ascii(StudioTrackNames.compact(name,true));
        if(shortName.length()<=7)return field(shortName);
        var numbered=NUMBER_SUFFIX.matcher(shortName);
        if(numbered.matches()){
            String suffix=numbered.group(2),body=numbered.group(1).stripTrailing();
            if(suffix.length()<7&&!body.isEmpty()){
                int space=7-suffix.length();
                if(body.length()>space)body=body.replace(" ","");
                return field(body.substring(0,Math.min(body.length(),space))+suffix);
            }
        }
        String joined=shortName.replace(" ","");
        return field(joined.length()<=7?joined:shortName);
    }
    static String text(StudioProject project,int firstTrack){return text(project,firstTrack,Set.of());}
    static String text(StudioProject project,int firstTrack,Set<UUID> relativeTracks){return text(project,firstTrack,relativeTracks,-1,0);}
    static String text(StudioProject project,int firstTrack,Set<UUID> relativeTracks,int automationLane,long tick){
        return text(project,firstTrack,relativeTracks,automationLane,tick,StudioMidiDisplay::label);
    }
    private static String text(StudioProject project,int firstTrack,Set<UUID> relativeTracks,int automationLane,long tick,java.util.function.Function<String,String> stripLabel){
        StringBuilder top=new StringBuilder(56),bottom=new StringBuilder(56);
        for(int i=0;i<8;i++){
            int index=firstTrack+i-1;var t=index<project.tracks.size()?project.tracks.get(index):null;
            top.append(stripLabel.apply(t==null?"":t.name));
            boolean rel=t!=null&&relativeTracks.contains(t.id);
            int value=t==null?0:automationLane>=0?(int)Math.round(t.controlAt(automationLane,tick)*127.0/StudioAutomation.max(automationLane)):rel?StudioVelocity.peak(List.of(t)):t.level;
            if(t==null)bottom.append("       ");
            else{StudioText.number(bottom,index+1,2,'0').append(automationLane>=0?'A':rel?'R':' ');StudioText.number(bottom,value,3,' ').append(' ');}
        }
        return top.append(bottom).toString();
    }
    static SysexMessage packet(Mode mode,String text)throws Exception{
        if(mode==Mode.OFF||text.length()!=112)throw new IllegalArgumentException("MCU display requires 112 ASCII characters.");
        byte[] data=text.getBytes(StandardCharsets.US_ASCII);byte[] bytes=new byte[120];
        byte[] header={(byte)0xf0,0,0,0x66,(byte)mode.address,0x12,0};
        System.arraycopy(header,0,bytes,0,header.length);System.arraycopy(data,0,bytes,7,data.length);bytes[119]=(byte)0xf7;
        return new SysexMessage(bytes,bytes.length);
    }
    // X-Touch has seven lit RGB combinations, plus off for unused strips.
    static int colorCode(Color color){
        float[] hsb=Color.RGBtoHSB(color.getRed(),color.getGreen(),color.getBlue(),null);
        if(hsb[1]<.18f||hsb[2]<.05f)return 7;
        int[] hues={1,3,2,6,4,5};
        return hues[Math.floorMod(Math.round(hsb[0]*6),6)];
    }
    static byte[] colors(StudioProject project,int first){
        byte[] colors=new byte[8];for(int i=0;i<8;i++){
            int n=first+i-1;if(n>=0&&n<project.tracks.size())colors[i]=(byte)colorCode(StudioFrame.trackColor(project.tracks.get(n)));
        }return colors;
    }
    static SysexMessage colorPacket(Mode mode,byte[] colors)throws Exception{
        if(mode==Mode.OFF||colors.length!=8)throw new IllegalArgumentException("Eight display colors required.");
        byte[] data={(byte)0xf0,0,0,0x66,(byte)mode.address,0x72,0,0,0,0,0,0,0,0,(byte)0xf7};
        System.arraycopy(colors,0,data,6,8);return new SysexMessage(data,data.length);
    }
    static ShortMessage meterPacket(int strip,int velocity)throws Exception{
        int level=Math.clamp((int)Math.ceil(Math.clamp(velocity,0,127)*12.0/127),0,12);
        return new ShortMessage(ShortMessage.CHANNEL_PRESSURE,0,(strip<<4)|level,0);
    }
    void sync(StudioMidiPorts ports,StudioProject project){sync(ports,project,null);}
    void sync(StudioMidiPorts ports,StudioProject project,StudioMidiProfiles profiles){sync(ports,project,profiles,System.nanoTime());}
    void sync(StudioMidiPorts ports,StudioProject project,StudioMidiProfiles profiles,long now){sync(ports,project,profiles,now,Set.of());}
    void sync(StudioMidiPorts ports,StudioProject project,StudioMidiProfiles profiles,long now,Set<UUID> relativeTracks){sync(ports,project,profiles,now,relativeTracks,Map.of(),0);}
    void sync(StudioMidiPorts ports,StudioProject project,StudioMidiProfiles profiles,long now,Set<UUID> relativeTracks,Map<String,Integer> automationLanes,long tick){
        for(var c:ports.connections())if(!c.keyboard()&&c.output()!=null){
            String p=c.input().id();var config=config(p);
            boolean color=false;
            if(profiles!=null&&profiles.enabled(p)){
                var profile=profiles.config(p);
                if(!profile.feedback()||!profile.type().display())continue;
                config=new Config(Mode.EXTENDER,Math.min(64,profiles.firstTrack(p)));color=profile.colors();
            }
            if(config.mode==Mode.OFF)continue;
            int first=profiles!=null&&profiles.enabled(p)?profiles.firstTrack(p):config.firstTrack;
            String text=text(project,first,relativeTracks,automationLanes.getOrDefault(p,-1),tick,name->labels.computeIfAbsent(name,StudioMidiDisplay::label));
            try{
                if(color){
                    byte[] next=colors(project,first);
                    boolean changed=!Arrays.equals(next,sentColors.get(p));
                    Long retry=colorRetries.get(p);
                    if(changed||retry!=null&&now>=retry){
                        var packet=colorPacket(config.mode,next);
                        if(ports.send(p,packet)){
                            sentColors.put(p,next);
                            if(changed)colorRetries.put(p,now+COLOR_RETRY_NS);else colorRetries.remove(p);
                            if(monitor!=null)monitor.output(c.output().name(),packet,"Extender track colors (SysEx)");
                            // Don't burst a display-text SysEx and color SysEx together.
                            // Retry once on a later tick; MIDI has no acknowledgement here.
                            continue;
                        }
                    }
                }else{colorRetries.remove(p);sentColors.remove(p);}
                if(!text.equals(sent.get(p))&&ports.send(p,packet(config.mode,text)))sent.put(p,text);
            }catch(Exception ignored){}
        }
    }
    // Hardware meters decay autonomously. Refresh nonzero activity at 10 Hz
    // and send changed levels/zero promptly; never drain the audio peak twice.
    void activity(StudioMidiPorts ports,StudioMidiProfiles profiles,int trackCount,IntUnaryOperator velocity,long now){
        for(var c:ports.connections())if(!c.keyboard()&&c.output()!=null){
            String p=c.input().id();var profile=profiles.config(p);
            if(!profile.feedback()||!profile.meters()||!profile.type().display())continue;
            int[] last=sentMeters.computeIfAbsent(p,k->{int[] a=new int[8];Arrays.fill(a,-1);return a;});
            long[] times=meterTimes.computeIfAbsent(p,k->new long[8]);int first=profiles.firstTrack(p);
            for(int i=0;i<8;i++){
                int track=first+i-1;
                try{
                    var packet=meterPacket(i,track>=0&&track<trackCount?velocity.applyAsInt(track):0);
                    int value=packet.getData1()&15;
                    if((value!=last[i]||value>0&&now-times[i]>=100_000_000L)&&ports.send(p,packet)){last[i]=value;times[i]=now;}
                }catch(Exception ignored){}
            }
        }
    }
}

package com.digero.maestro.noteedit;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

/** Remember explicitly selected endpoints, never guess an output for a motor. */
final class StudioMidiConnections {
    record Saved(String inputId,String inputName,String outputId,String outputName,boolean keyboard){}
    record Result(int restored,int unavailable){}
    private final Preferences prefs;
    private final LinkedHashMap<String,Saved> saved=new LinkedHashMap<>();
    StudioMidiConnections(Preferences prefs){
        this.prefs=prefs.node("midiConnections");
        try{for(String k:this.prefs.keys())if(k.startsWith("port."))try{
            String[] a=this.prefs.get(k,"").split("\\|",-1);
            var x=new Saved(decode(a[0]),decode(a[1]),decode(a[2]),decode(a[3]),Boolean.parseBoolean(a[4]));
            saved.put(x.inputId,x);
        }catch(Exception ignored){}}catch(Exception ignored){}
    }
    private static String encode(String s){return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));}
    private static String decode(String s){return new String(Base64.getUrlDecoder().decode(s),StandardCharsets.UTF_8);}
    boolean auto(){return prefs.getBoolean("startup",true);}
    void auto(boolean enable){prefs.putBoolean("startup",enable);}
    boolean empty(){return saved.isEmpty();}
    List<Saved> entries(){return List.copyOf(saved.values());}
    Saved get(String port){return saved.get(port);}
    void remember(StudioMidiPorts.Port input,StudioMidiPorts.Port output,boolean keyboard){
        if(keyboard)for(var x:List.copyOf(saved.values()))if(x.keyboard&&!x.inputId.equals(input.id()))forget(x.inputId);
        var x=new Saved(input.id(),input.name(),output==null?"":output.id(),output==null?"":output.name(),keyboard);
        saved.put(input.id(),x);
        prefs.put("port."+input.id(),String.join("|",encode(x.inputId),encode(x.inputName),encode(x.outputId),encode(x.outputName),""+x.keyboard));
    }
    void forget(String port){saved.remove(port);prefs.remove("port."+port);}
    void forgetAll(){for(String port:List.copyOf(saved.keySet()))forget(port);}
    private static StudioMidiPorts.Port exact(List<StudioMidiPorts.Port> ports,String id,String name){
        return ports.stream().filter(p->p.id().equals(id)&&p.name().equals(name)).findFirst().orElse(null);
    }
    Result restore(StudioMidiPorts ports,List<StudioMidiPorts.Port> inputs,List<StudioMidiPorts.Port> outputs,Consumer<StudioMidiPorts.Event> listen){
        int restored=0,unavailable=0;
        for(var x:List.copyOf(saved.values())){
            if(ports.get(x.inputId)!=null)continue;
            var in=exact(inputs,x.inputId,x.inputName);
            var out=x.outputId.isEmpty()?null:exact(outputs,x.outputId,x.outputName);
            if(in==null||!x.outputId.isEmpty()&&out==null||x.keyboard&&ports.keyboard()!=null){unavailable++;continue;}
            try{ports.connect(in,out,x.keyboard,listen);restored++;}catch(Exception ex){unavailable++;}
        }
        return new Result(restored,unavailable);
    }
}

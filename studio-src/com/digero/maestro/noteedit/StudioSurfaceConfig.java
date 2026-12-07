package com.digero.maestro.noteedit;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Portable mapping/profile backups; physical output pairing is deliberately
 * excluded. Import is validated in memory before changing preferences. */
final class StudioSurfaceConfig {
    record Data(List<StudioMidiLearn.Binding> bindings,Map<String,StudioMidiProfiles.Config> profiles){}
    static byte[] encode(StudioMidiLearn learn,StudioMidiProfiles profiles)throws IOException{
        Properties prop=new Properties();prop.setProperty("format",learn.bindings.values().stream().anyMatch(b->!b.surfacePort().isEmpty())?"Composer Surface 2":"Composer Surface 1");
        int i=0;for(var b:learn.bindings.values())prop.setProperty("mapping."+i++,StudioMidiLearn.encode(b));
        prop.setProperty("mapping.count",Integer.toString(i));i=0;
        for(var e:new TreeMap<>(profiles.snapshot()).entrySet()){
            var p=e.getValue();String port=Base64.getUrlEncoder().withoutPadding().encodeToString(e.getKey().getBytes(StandardCharsets.UTF_8));
            prop.setProperty("profile."+i++,String.join("|",port,p.type().name(),""+p.order(),p.bend().name(),""+p.feedback(),""+p.customOverrides(),""+p.colors(),""+p.meters(),p.compactEncoder().name()));
        }
        prop.setProperty("profile.count",Integer.toString(i));
        var out=new ByteArrayOutputStream();prop.store(out,"Composer control surface mappings and profiles; reconnect physical ports explicitly.");return out.toByteArray();
    }
    static Data decode(byte[] bytes)throws IOException{
        if(bytes.length>1024*1024)throw new IOException("Surface backup too large.");
        try{
            Properties p=new Properties();p.load(new ByteArrayInputStream(bytes));
            if(!Set.of("Composer Surface 1","Composer Surface 2").contains(p.getProperty("format")))throw new IOException("Not a Composer surface backup.");
            int mappings=count(p,"mapping.count",512),profiles=count(p,"profile.count",8);
            var bindings=new ArrayList<StudioMidiLearn.Binding>();Set<StudioMidiLearn.Source> sources=new HashSet<>();
            for(int i=0;i<mappings;i++){
                var b=StudioMidiLearn.decode(p.getProperty("mapping."+i));
                if(!sources.add(b.source())||StudioMidiLearn.encode(b).length()>8192)throw new IOException("Duplicate or invalid mapping.");
                bindings.add(b);
            }
            var config=new LinkedHashMap<String,StudioMidiProfiles.Config>();Set<Integer> orders=new HashSet<>();
            for(int i=0;i<profiles;i++){
                String[] a=p.getProperty("profile."+i).split("\\|",-1);String port=new String(Base64.getUrlDecoder().decode(a[0]),StandardCharsets.UTF_8);
                var c=new StudioMidiProfiles.Config(StudioMidiProfiles.Type.valueOf(a[1]),Integer.parseInt(a[2]),StudioMidiLearn.Mode.valueOf(a[3]),bool(a[4]),bool(a[5]),bool(a[6]),bool(a[7]),a.length>8?StudioMidiProfiles.CompactEncoder.valueOf(a[8]):StudioMidiProfiles.CompactEncoder.BANK);
                if(port.isBlank()||port.length()>80||c.type()==StudioMidiProfiles.Type.NONE||!orders.add(c.order())||config.putIfAbsent(port,c)!=null)throw new IOException("Duplicate or invalid device profile.");
            }
            return new Data(List.copyOf(bindings),Map.copyOf(config));
        }catch(RuntimeException e){throw new IOException("Invalid surface backup.",e);}
    }
    private static int count(Properties p,String key,int max){int n=Integer.parseInt(p.getProperty(key));if(n<0||n>max)throw new IllegalArgumentException("Invalid count");return n;}
    private static boolean bool(String s){if(!s.equals("true")&&!s.equals("false"))throw new IllegalArgumentException("Invalid boolean");return Boolean.parseBoolean(s);}
    static Data open(Path path)throws IOException{if(Files.size(path)>1024*1024)throw new IOException("Surface backup too large.");return decode(Files.readAllBytes(path));}
    private StudioSurfaceConfig(){}
}

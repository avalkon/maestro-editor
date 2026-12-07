package com.digero.maestro.noteedit;

import java.util.*;
import java.util.prefs.Preferences;

/** Reusable pitch mappings live in Composer options, not in imported files. */
final class StudioPercussionPresets {
    private final Preferences prefs;
    StudioPercussionPresets(Preferences prefs){this.prefs=prefs.node("percussionPresets");}
    List<String> names(){try{return Arrays.stream(prefs.keys()).sorted(String.CASE_INSENSITIVE_ORDER).toList();}catch(Exception e){throw new IllegalStateException("Could not read drum presets",e);}}
    void save(String name,Map<Integer,Integer> mapping){
        name=name.strip();if(name.isEmpty()||name.length()>Preferences.MAX_KEY_LENGTH)throw new IllegalArgumentException("Enter a preset name (1–80 characters).");
        var list=new ArrayList<String>();new TreeMap<>(mapping).forEach((a,b)->{if(a<0||a>127||b<0||b>127)throw new IllegalArgumentException("Invalid drum pitch");list.add(a+":"+b);});
        prefs.put(name,String.join(",",list));
    }
    Map<Integer,Integer> load(String name){
        var out=new TreeMap<Integer,Integer>();String raw=prefs.get(name,"");
        if(!raw.isEmpty())for(String entry:raw.split(",")){String[] a=entry.split(":");if(a.length!=2)throw new IllegalArgumentException("Invalid percussion preset");int x=Integer.parseInt(a[0]),y=Integer.parseInt(a[1]);if(x<0||x>127||y<0||y>127)throw new IllegalArgumentException("Invalid percussion preset");out.put(x,y);}
        return Collections.unmodifiableMap(out);
    }
    void delete(String name){prefs.remove(name);}
}

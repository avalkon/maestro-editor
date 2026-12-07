package com.digero.maestro.noteedit;

import java.nio.file.*;
import java.util.*;
import java.util.prefs.Preferences;

/** Only explicit successful project opens/saves enter this list, not imports
 * or recovery snapshots. Keep missing paths until the user removes them. */
final class StudioRecentProjects {
    static final int LIMIT=12;
    private final Preferences prefs;
    StudioRecentProjects(Preferences prefs){this.prefs=prefs.node("recentProjects");}
    List<Path> paths(){
        var files=new LinkedHashSet<Path>();
        for(int i=0;i<Math.clamp(prefs.getInt("count",0),0,LIMIT);i++){
            String raw=prefs.get("file."+i,"");if(raw.isBlank())continue;
            try{files.add(Path.of(raw));}catch(InvalidPathException ignored){}
        }
        return List.copyOf(files);
    }
    void remember(Path file){
        Path target=file.toAbsolutePath().normalize();
        if(target.toString().length()>Preferences.MAX_VALUE_LENGTH)return;
        var files=new ArrayList<>(paths());files.remove(target);files.addFirst(target);write(files.stream().limit(LIMIT).toList());
    }
    void remove(Path file){var files=new ArrayList<>(paths());files.remove(file);write(files);}
    void clear(){write(List.of());}
    private void write(List<Path> files){
        for(int i=0;i<LIMIT;i++)if(i<files.size())prefs.put("file."+i,files.get(i).toString());else prefs.remove("file."+i);
        prefs.putInt("count",files.size());
    }
}

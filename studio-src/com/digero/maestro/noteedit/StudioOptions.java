package com.digero.maestro.noteedit;

import javax.swing.KeyStroke;
import java.awt.event.KeyEvent;
import java.util.*;
import java.util.prefs.Preferences;

/** User preferences are deliberately separate from song data and the legacy Maestro profile. */
final class StudioOptions {
    final Preferences prefs;
    int peakMillis=1200, placementKey=KeyEvent.VK_F4, recordingLatencyMillis=0, recordingCountIn=0;
    StudioRecording.Mode recordingMode=StudioRecording.Mode.OVERDUB;
    boolean pcmMonitor,perTrackPcm,audition=true,flattenTempo,recordControllers;
    String abcPlayer="";
    StudioOrganic.Mode timing=StudioOrganic.Mode.DIRECT;
    boolean holdSustain=true, edgeScroll=true, totalPolyphony=true, audiblePolyphony=true;
    boolean automationControls=false;
    int autosaveSeconds=60,backupCount=5;
    boolean recoveryOnStartup=true;
    boolean range=true,ghosts=false,mutedGhosts=true,multi=false,follow=false,trackVel=false,trackPoly=false,diagnostics=true;
    final LinkedHashMap<String,String> shortcuts=new LinkedHashMap<>();
    StudioOptions(){this(Preferences.userRoot().node("composer/options"));}
    StudioOptions(Preferences prefs){
        this.prefs=prefs;
        try{timing=StudioOrganic.Mode.valueOf(prefs.get("timing",StudioOrganic.Mode.DIRECT.name()));}catch(IllegalArgumentException ignored){}
        recordingLatencyMillis=Math.clamp(prefs.getInt("recordingLatencyMillis",0),-250,500);
        recordingCountIn=Math.clamp(prefs.getInt("recordingCountIn",0),0,2);
        try{recordingMode=StudioRecording.Mode.valueOf(prefs.get("recordingMode","OVERDUB"));}catch(IllegalArgumentException ignored){}
        pcmMonitor=prefs.getBoolean("pcmMonitor",false);perTrackPcm=prefs.getBoolean("perTrackPcm",false);flattenTempo=prefs.getBoolean("flattenTempo",false);recordControllers=prefs.getBoolean("recordControllers",false);audition=prefs.getBoolean("audition",true);abcPlayer=prefs.get("abcPlayer","");
        peakMillis=Math.clamp(prefs.getInt("peakMillis",1200),0,10000);
        placementKey=Math.clamp(prefs.getInt("placementKey",KeyEvent.VK_F4),KeyEvent.VK_F1,KeyEvent.VK_F12);
        holdSustain=prefs.getBoolean("holdSustain",true);edgeScroll=prefs.getBoolean("edgeScroll",true);
        totalPolyphony=prefs.getBoolean("totalPolyphony",true);audiblePolyphony=true;
        automationControls=prefs.getBoolean("automationControls",false);
        autosaveSeconds=Math.clamp(prefs.getInt("autosaveSeconds",60),0,3600);
        backupCount=Math.clamp(prefs.getInt("backupCount",5),0,20);
        recoveryOnStartup=prefs.getBoolean("recoveryOnStartup",true);
        range=prefs.getBoolean("range",true);ghosts=prefs.getBoolean("ghosts",false);mutedGhosts=prefs.getBoolean("mutedGhosts",true);
        multi=prefs.getBoolean("multi",false);follow=prefs.getBoolean("follow",false);
        trackVel=prefs.getBoolean("trackVel",false);trackPoly=prefs.getBoolean("trackPoly",false);diagnostics=prefs.getBoolean("diagnostics",true);
    }
    String shortcut(String name,String defaultKey){return shortcuts.computeIfAbsent(name,n->prefs.get("shortcut."+n,defaultKey));}
    static KeyStroke stroke(String text){try{var chord=StudioShortcut.parse(text);return chord==null?null:chord.stroke();}catch(IllegalArgumentException e){return null;}}
    static void validate(Map<String,String> keys,int placement){
        Set<KeyStroke> used=new HashSet<>();used.add(KeyStroke.getKeyStroke(placement,0));
        for(var e:keys.entrySet()){
            if(e.getValue().isBlank())continue;
            KeyStroke k=stroke(e.getValue());
            if(k==null||k.getKeyCode()==0||k.isOnKeyRelease())throw new IllegalArgumentException("Invalid shortcut for "+e.getKey()+": "+e.getValue());
            if(!used.add(k))throw new IllegalArgumentException("Shortcut conflict: "+e.getKey()+" ("+e.getValue()+")");
        }
    }
    void save(){
        prefs.put("timing",timing.name());prefs.putInt("recordingLatencyMillis",recordingLatencyMillis);prefs.putInt("recordingCountIn",recordingCountIn);prefs.put("recordingMode",recordingMode.name());prefs.putBoolean("pcmMonitor",pcmMonitor);prefs.putBoolean("perTrackPcm",perTrackPcm);prefs.putBoolean("flattenTempo",flattenTempo);prefs.putBoolean("recordControllers",recordControllers);prefs.putBoolean("audition",audition);prefs.put("abcPlayer",abcPlayer);prefs.putInt("peakMillis",peakMillis);prefs.putInt("placementKey",placementKey);prefs.putBoolean("holdSustain",holdSustain);prefs.putBoolean("edgeScroll",edgeScroll);
        prefs.putBoolean("totalPolyphony",totalPolyphony);prefs.putBoolean("audiblePolyphony",audiblePolyphony);
        prefs.putBoolean("automationControls",automationControls);
        prefs.putInt("autosaveSeconds",autosaveSeconds);prefs.putInt("backupCount",backupCount);prefs.putBoolean("recoveryOnStartup",recoveryOnStartup);
        prefs.putBoolean("range",range);prefs.putBoolean("ghosts",ghosts);prefs.putBoolean("mutedGhosts",mutedGhosts);prefs.putBoolean("multi",multi);
        prefs.putBoolean("follow",follow);prefs.putBoolean("trackVel",trackVel);prefs.putBoolean("trackPoly",trackPoly);prefs.putBoolean("diagnostics",diagnostics);
        for(var e:shortcuts.entrySet())prefs.put("shortcut."+e.getKey(),e.getValue());
    }
}

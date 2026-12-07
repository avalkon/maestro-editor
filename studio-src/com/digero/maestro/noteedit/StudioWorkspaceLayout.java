package com.digero.maestro.noteedit;

import java.awt.Rectangle;
import java.util.*;
import java.util.prefs.Preferences;

/** User workspace preferences, intentionally not part of the composition. */
final class StudioWorkspaceLayout {
    final Preferences prefs;
    final List<String> order=new ArrayList<>(List.of("tracks","roll","mixer"));
    final Set<String> folded=new HashSet<>();
    final Map<String,Double> weights=new HashMap<>(Map.of("tracks",.36,"roll",.3264,"mixer",.3136));
    boolean right,visible=true,maximized;
    int sidebarWidth=215,tab,snap=16;
    double trackZoom=110,rollZoom=84;
    int noteHeight=12;
    Rectangle bounds;
    StudioWorkspaceLayout(Preferences prefs){
        this.prefs=prefs;
        var items=Arrays.asList(prefs.get("order","tracks,roll,mixer").split(","));
        if(items.size()==3&&new HashSet<>(items).equals(Set.copyOf(order))){order.clear();order.addAll(items);}
        for(var id:order){if(prefs.getBoolean("fold."+id,false))folded.add(id);double w=prefs.getDouble("weight."+id,weights.get(id));if(Double.isFinite(w)&&w>0&&w<=1)weights.put(id,w);}
        right=prefs.getBoolean("right",false);visible=prefs.getBoolean("sidebar",true);sidebarWidth=Math.clamp(prefs.getInt("sidebarWidth",215),150,1000);
        tab=Math.clamp(prefs.getInt("tab",0),0,2);snap=prefs.getInt("snap",16);
        trackZoom=bounded(prefs.getDouble("trackZoom",110),24,900,110);rollZoom=bounded(prefs.getDouble("rollZoom",84),16,640,84);noteHeight=Math.clamp(prefs.getInt("noteHeight",12),7,34);
        maximized=prefs.getBoolean("maximized",false);int w=prefs.getInt("w",0),h=prefs.getInt("h",0);
        if(w>=640&&h>=480)bounds=new Rectangle(prefs.getInt("x",0),prefs.getInt("y",0),w,h);
    }
    static double bounded(double v,double min,double max,double def){return Double.isFinite(v)?Math.clamp(v,min,max):def;}
    void save(){
        prefs.put("order",String.join(",",order));for(var id:order){prefs.putBoolean("fold."+id,folded.contains(id));prefs.putDouble("weight."+id,weights.get(id));}
        prefs.putBoolean("right",right);prefs.putBoolean("sidebar",visible);prefs.putInt("sidebarWidth",sidebarWidth);prefs.putInt("tab",tab);
        prefs.putInt("snap",snap);prefs.putDouble("trackZoom",trackZoom);prefs.putDouble("rollZoom",rollZoom);prefs.putInt("noteHeight",noteHeight);prefs.putBoolean("maximized",maximized);
        if(bounds!=null){prefs.putInt("x",bounds.x);prefs.putInt("y",bounds.y);prefs.putInt("w",bounds.width);prefs.putInt("h",bounds.height);}
    }
    void move(String from,String to){if(!from.equals(to)&&order.contains(from)&&order.contains(to)){int at=order.indexOf(to);order.remove(from);order.add(at,from);}}
}

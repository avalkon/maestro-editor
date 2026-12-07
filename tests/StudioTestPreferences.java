package com.digero.maestro.noteedit;

import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;

/** Isolated preference store for UI fixtures; no writes to the user's Composer profile. */
final class StudioTestPreferences extends AbstractPreferences {
    private final Map<String,String> values=new HashMap<>();
    private final Map<String,StudioTestPreferences> children=new HashMap<>();

    private StudioTestPreferences(StudioTestPreferences parent,String name){super(parent,name);}

    static Preferences fresh(){return new StudioTestPreferences(null,"").node("composer/options");}

    static StudioFrame frame(){return new StudioFrame(new StudioOptions(fresh()));}

    @Override protected void putSpi(String key,String value){values.put(key,value);}
    @Override protected String getSpi(String key){return values.get(key);}
    @Override protected void removeSpi(String key){values.remove(key);}
    @Override protected void removeNodeSpi(){
        if(parent() instanceof StudioTestPreferences p)p.children.remove(name());
        values.clear();children.clear();
    }
    @Override protected String[] keysSpi(){return values.keySet().toArray(String[]::new);}
    @Override protected String[] childrenNamesSpi(){return children.keySet().toArray(String[]::new);}
    @Override protected AbstractPreferences childSpi(String name){
        return children.computeIfAbsent(name,n->new StudioTestPreferences(this,n));
    }
    @Override protected void syncSpi(){}
    @Override protected void flushSpi(){}
}

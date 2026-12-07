package com.digero.maestro.noteedit;

import java.awt.event.*;
import java.lang.reflect.Field;
import java.util.*;
import javax.swing.KeyStroke;

/** Unordered held-key chords, with an optional mouse trigger. */
record StudioShortcut(Set<Integer> keys,String trigger) {
    static final String KEY="Key",CLICK="Click",DRAG="Drag",WHEEL="Wheel",RIGHT="RightClick";
    StudioShortcut { keys=Set.copyOf(keys); }
    static int modifier(int k){return switch(k){case KeyEvent.VK_CONTROL->InputEvent.CTRL_DOWN_MASK;case KeyEvent.VK_SHIFT->InputEvent.SHIFT_DOWN_MASK;case KeyEvent.VK_ALT->InputEvent.ALT_DOWN_MASK;case KeyEvent.VK_META->InputEvent.META_DOWN_MASK;case KeyEvent.VK_ALT_GRAPH->InputEvent.ALT_GRAPH_DOWN_MASK;default->0;};}
    static Set<Integer> withModifiers(Set<Integer> pressed,int mask){
        Set<Integer> result=new HashSet<>(pressed);
        for(int k:new int[]{KeyEvent.VK_CONTROL,KeyEvent.VK_SHIFT,KeyEvent.VK_ALT,KeyEvent.VK_META,KeyEvent.VK_ALT_GRAPH}){
            if((mask&modifier(k))!=0)result.add(k);else result.remove(k);
        }
        return result;
    }
    static StudioShortcut parse(String value){
        if(value==null||value.isBlank())return null;
        Set<Integer> keys=new HashSet<>();String trigger=KEY;
        for(String token:value.strip().split("[+\\s]+")){
            String s=token.toUpperCase(Locale.ROOT);
            if(s.equals("PRESSED"))continue;
            String t=switch(s){case "CLICK","LEFTCLICK"->CLICK;case "DRAG"->DRAG;case "WHEEL","SCROLL"->WHEEL;case "RIGHTCLICK"->RIGHT;default->null;};
            if(t!=null){if(!trigger.equals(KEY))throw new IllegalArgumentException("Only one mouse trigger is allowed");trigger=t;continue;}
            if(s.equals("CTRL"))s="CONTROL";if(s.equals("CMD"))s="META";if(s.equals("ESC"))s="ESCAPE";
            try{Field f=KeyEvent.class.getField("VK_"+s.replace('-','_'));int k=f.getInt(null);if(k==KeyEvent.VK_UNDEFINED)throw new IllegalArgumentException();keys.add(k);}
            catch(Exception ex){throw new IllegalArgumentException("Unknown shortcut key: "+token);}
        }
        if(keys.isEmpty()&&trigger.equals(KEY))throw new IllegalArgumentException("Empty keyboard shortcut");
        return new StudioShortcut(keys,trigger);
    }
    static String name(int code){
        return switch(code){case KeyEvent.VK_CONTROL->"Ctrl";case KeyEvent.VK_SHIFT->"Shift";case KeyEvent.VK_ALT->"Alt";case KeyEvent.VK_META->"Meta";case KeyEvent.VK_ALT_GRAPH->"Alt_Graph";default->{
            String n=KeyEvent.getKeyText(code).replace(' ','_');
            try{if(KeyEvent.class.getField("VK_"+n.toUpperCase(Locale.ROOT)).getInt(null)==code)yield n;}catch(Exception ignored){}
            for(Field f:KeyEvent.class.getFields())try{if(f.getName().startsWith("VK_")&&f.getInt(null)==code)yield f.getName().substring(3);}catch(Exception ignored){}
            yield n;
        }};
    }
    String text(){
        List<Integer> sorted=new ArrayList<>(keys);
        sorted.sort(Comparator.comparingInt((Integer k)->modifier(k)!=0?0:1).thenComparingInt(Integer::intValue));
        List<String> parts=new ArrayList<>(sorted.stream().map(StudioShortcut::name).toList());
        if(!trigger.equals(KEY))parts.add(trigger);return String.join("+",parts);
    }
    boolean matches(Set<Integer> pressed,int modifiers,String kind){return trigger.equals(kind)&&keys.equals(withModifiers(pressed,modifiers));}
    Set<Integer> modifiers(){return keys.stream().filter(k->modifier(k)!=0).collect(java.util.stream.Collectors.toSet());}
    KeyStroke stroke(){
        if(!trigger.equals(KEY))return null;int mods=0,code=0;
        for(int k:keys){int m=modifier(k);if(m!=0)mods|=m;else if(code==0)code=k;else return null;}
        return code==0?null:KeyStroke.getKeyStroke(code,mods);
    }
}

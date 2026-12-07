package com.digero.maestro.noteedit;

import java.util.regex.Pattern;

/** Shared display-only LOTRO instrument abbreviations; never rename a track. */
final class StudioTrackNames {
    private StudioTrackNames(){}
    private static final String[][] WORDS={
        {"Misty Mountain","MM"},{"Lonely Mountain","LM"},{"Traveller['’]s Trusty","Trv"},
        {"Sprightly","Spr"},{"Brusque","Br"},{"Lute of Ages","LoA Lute"},{"Fiddle","Fidd"},
        {"Bassoon","Soon"},{"Bardic","Bard"},{"Student['’]s","Stud"},{"Hand-knells","Knells"}
    };
    private static Pattern word(String s){return Pattern.compile("(?iu)\\b"+s+"\\b");}
    private static final Pattern[] RULES=new Pattern[WORDS.length];
    private static final Pattern BASIC=word("Basic");
    static{for(int i=0;i<WORDS.length;i++)RULES[i]=word(WORDS[i][0]);}
    static String compact(String name,boolean showBasic){
        if(name==null)return "";
        for(int i=0;i<RULES.length;i++)name=RULES[i].matcher(name).replaceAll(WORDS[i][1]);
        return BASIC.matcher(name).replaceAll(showBasic?"B":"").replaceAll("\\s{2,}"," ").strip();
    }
}

package com.digero.maestro.noteedit;

/** Hot-path fixed-width decimal formatting without creating a Formatter or
 * regular expression on each playback and control-surface update. */
final class StudioText {
    private StudioText(){}
    static StringBuilder number(StringBuilder out,long value,int width,char pad){
        String digits=Long.toString(value);
        if(pad=='0'&&value<0){
            out.append('-');for(int n=digits.length();n<width;n++)out.append(pad);
            return out.append(digits,1,digits.length());
        }
        for(int n=digits.length();n<width;n++)out.append(pad);
        return out.append(digits);
    }
}

package com.digero.maestro.noteedit;

import java.util.*;
import javax.sound.midi.*;

/** Track automation with quantized MIDI events generated at value transitions,
 * not at a fixed sampling interval. Long curves therefore remain compact. */
final class StudioAutomation {
    enum Curve { STEP("Step"), LINEAR("Linear"), SMOOTH("Smooth (S-curve)");
        final String label;Curve(String label){this.label=label;}public String toString(){return label;}
    }
    static final int BEND=128, PRESSURE=129;
    // Bank/program selection and paired RPN/NRPN parameter messages are not
    // independent controller lanes; leave those for a dedicated event model.
    static boolean supported(int cc){return cc==BEND||cc==PRESSURE||cc>0&&cc<120&&cc!=6&&cc!=32&&cc!=38&&(cc<96||cc>101);}
    static int max(int cc){return cc==BEND?16383:127;}
    static int initial(int cc){return cc==BEND?8192:cc==8||cc==10?64:cc==11?127:0;}
    static String label(int cc){return switch(cc){
        case BEND->"Pitch bend";case PRESSURE->"Channel pressure";case 7->"Volume CC7";case 10->"Pan CC10";case 1->"Modulation CC1";
        case 2->"Breath CC2";case 4->"Foot CC4";case 11->"Expression CC11";case 64->"Sustain CC64";default->"CC "+cc;};}
    static final int[] LANES=java.util.stream.IntStream.concat(java.util.stream.IntStream.of(7,10,1,11,BEND,PRESSURE),java.util.stream.IntStream.range(1,120).filter(cc->supported(cc)&&cc!=7&&cc!=10&&cc!=1&&cc!=11)).toArray();
    static String[] laneNames(){var names=new ArrayList<String>();names.add("Velocity");for(int cc:LANES)names.add(label(cc));return names.toArray(String[]::new);}
    static int laneFor(ShortMessage m){return switch(m.getCommand()){
        case ShortMessage.PITCH_BEND->BEND;case ShortMessage.CHANNEL_PRESSURE->PRESSURE;
        case ShortMessage.CONTROL_CHANGE->supported(m.getData1())?m.getData1():-1;
        default->-1;};}
    static int input(ShortMessage m){return switch(m.getCommand()){
        case ShortMessage.PITCH_BEND->m.getData1()|(m.getData2()<<7);case ShortMessage.CHANNEL_PRESSURE->m.getData1();default->m.getData2();};}
    static ShortMessage message(int channel,int cc,int value)throws InvalidMidiDataException{
        if(cc==BEND)return new ShortMessage(ShortMessage.PITCH_BEND,channel,value&127,value>>7);
        if(cc==PRESSURE)return new ShortMessage(ShortMessage.CHANNEL_PRESSURE,channel,value,0);
        return new ShortMessage(ShortMessage.CONTROL_CHANGE,channel,cc,value);
    }
    static int value(NavigableMap<Long,Integer> points,int initial,Curve curve,long tick){return value(points,initial,curve,tick,127);}
    static int value(NavigableMap<Long,Integer> points,int initial,Curve curve,long tick,int max){
        var prior=points.floorEntry(tick);
        if(prior==null&&curve==Curve.STEP)return initial;
        long a=prior==null?0:prior.getKey();int v=prior==null?initial:prior.getValue();
        var next=points.higherEntry(tick);
        if(curve==Curve.STEP||next==null||next.getKey()<=a)return v;
        double f=Math.clamp((tick-a)/(double)(next.getKey()-a),0,1);
        if(curve==Curve.SMOOTH)f=f*f*(3-2*f);
        return Math.clamp((int)Math.round(v+(next.getValue()-v)*f),0,max);
    }
    static NavigableMap<Long,Integer> events(NavigableMap<Long,Integer> points,int initial,Curve curve,long end){return events(points,initial,curve,end,127);}
    static NavigableMap<Long,Integer> events(NavigableMap<Long,Integer> points,int initial,Curve curve,long end,int max){
        var out=new TreeMap<Long,Integer>();
        if(curve==Curve.STEP){out.putAll(points.headMap(end,true));return out;}
        long a=0;int v=value(points,initial,curve,0,max);
        if(points.containsKey(0L))out.put(0L,v);
        for(var next:points.tailMap(0L,false).entrySet()){
            long b=next.getKey(),limit=Math.min(b,end);
            if(limit<=a)break;
            int dest=value(points,initial,curve,limit,max);
            int d=Integer.compare(dest,v);
            if(max>127){
                // Preserve 14-bit values at nodes; limit generated pitch-bend
                // samples per curve segment, independent of its magnitude.
                int steps=(int)Math.min(128,limit-a);
                if(d!=0)for(int step=1;step<=steps;step++){long tick=a+(limit-a)*step/steps;out.put(tick,value(points,initial,curve,tick,max));}
                if(b<=end)out.put(b,next.getValue());
            }else if(d!=0)for(int target=v+d;;target+=d){
                long lo=a+1,hi=limit;
                while(lo<hi){long mid=lo+(hi-lo)/2;int at=value(points,initial,curve,mid,max);
                    if(d>0?at>=target:at<=target)hi=mid;else lo=mid+1;}
                out.put(lo,value(points,initial,curve,lo,max));
                if(target==dest)break;
            }
            a=b;v=next.getValue();if(a>=end)break;
        }
        return out;
    }
    private StudioAutomation(){}
}

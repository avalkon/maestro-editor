package com.digero.maestro.noteedit;

import com.digero.common.abc.LotroInstrument;
import javax.sound.midi.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Playback-only one-shot gate for verified Studio SF2 banks. Never modifies MIDI sequences. */
final class StudioRingOut {
    private StudioRingOut(){}
    static boolean oneShot(LotroInstrument instrument,int pitch){
        return instrument!=null && (!instrument.sustainable ||
            instrument==LotroInstrument.STUDENT_FIDDLE && pitch<LotroInstrument.STUDENT_CHROMATIC_LOWEST.id);
    }

    // Normal releases must reach sustained voices. A one-shot WAV does not need a
    // note-off to finish: its nonlooping oscillator ends at the sample boundary.
    // Also intercept the sequencer's All Notes Off (song end / loop wrap), which
    // otherwise releases every held voice, including the low Student fiddle FX.
    static void send(Receiver receiver,MidiMessage message,long timestamp,LotroInstrument instrument,boolean enabled){
        if(enabled && instrument!=null && message instanceof ShortMessage m){
            int command=m.getCommand(), pitch=m.getData1(), channel=m.getChannel();
            if((command==ShortMessage.NOTE_OFF || command==ShortMessage.NOTE_ON && m.getData2()==0)
                && oneShot(instrument,pitch))return;
            if(command==ShortMessage.CONTROL_CHANGE && m.getData1()==123){
                if(!instrument.sustainable)return;
                if(instrument==LotroInstrument.STUDENT_FIDDLE){
                    for(int key=LotroInstrument.STUDENT_CHROMATIC_LOWEST.id;key<128;key++)
                        try{receiver.send(new ShortMessage(ShortMessage.NOTE_OFF,channel,key,0),timestamp);}
                        catch(InvalidMidiDataException impossible){throw new IllegalStateException(impossible);}
                    return;
                }
            }
        }
        receiver.send(message,timestamp);
    }

    /**
     * Never suppress releases for an arbitrary custom soundbank: verify the
     * generated Studio layer/key layout and the actual nonlooping samples.
     * Only small SF2 tables are read; the hundreds of MB of PCM are not copied.
     */
    static boolean supports(File file,Soundbank bank){
        if(file==null||bank==null||!"LOTRO Instruments - Studio".equals(bank.getName()))return false;
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            if(!"RIFF".equals(id(in)))return false;
            long end=uint(in)+8;
            if(end!=in.length()||!"sfbk".equals(id(in)))return false;
            Map<String,ByteBuffer> tables=new HashMap<>();
            for(long pos=12;pos+8<=end;){
                in.seek(pos);String kind=id(in);long size=uint(in),data=pos+8,next=data+size+(size&1);
                if(next>end)return false;
                if("LIST".equals(kind)&&size>=4&&"pdta".equals(id(in))){
                    for(long child=data+4,limit=data+size;child+8<=limit;){
                        in.seek(child);String name=id(in);long len=uint(in),offset=child+8,after=offset+len+(len&1);
                        if(after>limit)return false;
                        if(Set.of("phdr","pbag","pgen","inst","ibag","igen").contains(name)){
                            if(len>2_000_000||tables.containsKey(name))return false;
                            byte[] bytes=new byte[(int)len];in.readFully(bytes);
                            tables.put(name,ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN));
                        }
                        child=after;
                    }
                }
                pos=next;
            }
            if(tables.size()!=6)return false;
            var registry=LotroInstrument.values();int count=registry.length;
            var inst=tables.get("inst");var bags=tables.get("ibag");var gens=tables.get("igen");
            if(inst.capacity()!=(count+1)*22||bags.capacity()!=(count*37+1)*4||
                gens.capacity()%4!=0||u16(inst,count*22+20)!=count*37)return false;
            for(int layer=0;layer<count;layer++){
                var instrument=registry[layer];
                if(!sfName(inst,layer*22).equals(truncatedName(instrument.friendlyName))
                    ||u16(inst,layer*22+20)!=layer*37)return false;
                for(int pitch=36;pitch<=72;pitch++){
                    int bag=layer*37+pitch-36,start=u16(bags,bag*4),finish=u16(bags,(bag+1)*4);
                    if(start>=finish||finish*4>=gens.capacity()||u16(gens,start*4)!=43||
                       u16(gens,start*4+2)!=(pitch|(pitch<<8))||u16(gens,(finish-1)*4)!=53)return false;
                    if(oneShot(instrument,pitch)){
                        for(int g=start;g<finish;g++)if(u16(gens,g*4)==54&&u16(gens,g*4+2)!=0)return false;
                    }
                }
            }
            // Generated presets each select exactly one instrument layer, and cannot
            // introduce loop modes or other preset generators. Verify their aliases too.
            var phdr=tables.get("phdr");var pbag=tables.get("pbag");var pgen=tables.get("pgen");
            int presetCount=count+3;
            if(phdr.capacity()!=(presetCount+1)*38||pbag.capacity()!=(presetCount+1)*4||
                pgen.capacity()!=(presetCount+1)*4||u16(phdr,presetCount*38+24)!=presetCount)return false;
            Set<Integer> seen=new HashSet<>();
            for(int i=0;i<presetCount;i++){
                int program=u16(phdr,i*38+20),bankNumber=u16(phdr,i*38+22),bag=u16(phdr,i*38+24);
                if(bag!=i||u16(pbag,i*4)!=i||u16(pgen,i*4)!=41)return false;
                int layer=u16(pgen,i*4+2);if(layer>=count)return false;
                var instrument=registry[layer];
                boolean alias=bankNumber==0&&program==0&&instrument==LotroInstrument.LUTE_OF_AGES
                    ||bankNumber==128&&(program==0||program==instrument.midi.id())&&instrument==LotroInstrument.BASIC_DRUM;
                if(!alias&&(bankNumber!=0||program!=instrument.midi.id()))return false;
                if(!seen.add(bankNumber*128+program))return false;
            }
            for(var instrument:registry)if(!seen.contains(instrument.midi.id()))return false;
            return true;
        }catch(IOException|RuntimeException invalid){return false;}
    }
    private static int u16(ByteBuffer b,int offset){return Short.toUnsignedInt(b.getShort(offset));}
    private static long uint(RandomAccessFile in)throws IOException{return Integer.toUnsignedLong(Integer.reverseBytes(in.readInt()));}
    private static String id(RandomAccessFile in)throws IOException{byte[] b=new byte[4];in.readFully(b);return new String(b,StandardCharsets.US_ASCII);}
    private static String sfName(ByteBuffer b,int offset){
        byte[] bytes=new byte[20];for(int i=0;i<20;i++)bytes[i]=b.get(offset+i);
        int len=0;while(len<20&&bytes[len]!=0)len++;return new String(bytes,0,len,StandardCharsets.US_ASCII);
    }
    private static String truncatedName(String s){return s.substring(0,Math.min(s.length(),19));}
}

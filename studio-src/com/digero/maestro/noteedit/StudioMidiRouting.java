package com.digero.maestro.noteedit;

import javax.sound.midi.*;

/** Private playback-only envelope: Java's sequencer has no MIDI-port routing.
 * Standard MIDI exports use ordinary channel messages plus MIDI Port metadata.
 * An envelope uses manufacturer ID 0x7d (non-commercial) and is never exported. */
final class StudioMidiRouting {
    static final int MAX_ROUTES=StudioProject.MAX_TRACKS*16;
    record Routed(int route,ShortMessage message){}
    static SysexMessage encode(int route,ShortMessage m)throws InvalidMidiDataException{
        if(route<0||route>=MAX_ROUTES||route%16!=m.getChannel())throw new InvalidMidiDataException("Invalid internal MIDI route");
        byte[] data={(byte)0xf0,0x7d,0x43,0x50,(byte)(route>>7),(byte)(route&127),(byte)(m.getCommand()>>4),(byte)m.getData1(),(byte)m.getData2(),(byte)0xf7};
        return new SysexMessage(data,data.length);
    }
    static Routed decode(MidiMessage message){
        if(!(message instanceof SysexMessage))return null;byte[] b=message.getMessage();
        if(b.length!=10||(b[0]&255)!=0xf0||b[1]!=0x7d||b[2]!=0x43||b[3]!=0x50||(b[9]&255)!=0xf7)return null;
        int route=(b[4]&127)*128+(b[5]&127);if(route>=MAX_ROUTES)return null;
        try{return new Routed(route,new ShortMessage((b[6]&15)<<4,route%16,b[7]&127,b[8]&127));}catch(InvalidMidiDataException e){return null;}
    }
    private StudioMidiRouting(){}
}

package com.digero.maestro.noteedit;

import javax.sound.midi.*;
import java.util.*;

/** A shared file-backed bank, with only the programs each synth needs loaded.
 * The plan includes muted and empty tracks, so unmuting and audition work
 * without loading samples on the sequencer or audio thread. */
final class StudioSoundbank {
    private StudioSoundbank(){}
    static List<Set<Integer>> programs(StudioProject p,boolean lotro,boolean isolated){
        int count=isolated?Math.max(1,p.tracks.size()):p.portCount();
        var result=new ArrayList<Set<Integer>>(count);
        for(int i=0;i<count;i++)result.add(new HashSet<>());
        for(int i=0;i<p.tracks.size();i++){
            var t=p.tracks.get(i);var programs=result.get(isolated?i:p.port(t));
            programs.add(lotro?t.instrument().midi.id():t.program);
            // Some SF2s expose percussion as kit zero rather than the
            // written program. Include both, including actual percussion
            // ModelPatch variants returned by the bank, not synthetic Patches.
            if(t.drums)programs.add(0);
        }
        return result.stream().map(Set::copyOf).toList();
    }
    static void load(Synthesizer synth,Soundbank bank,Set<Integer> programs)throws MidiUnavailableException{
        if(bank==null)return;
        if(!synth.isSoundbankSupported(bank))throw new MidiUnavailableException("Soundbank not supported.");
        if(programs==null){
            if(!synth.loadAllInstruments(bank))throw new MidiUnavailableException("Could not load every SoundFont instrument.");
            return;
        }
        var patches=new ArrayList<Patch>();var found=new HashSet<Integer>();
        for(var instrument:bank.getInstruments()){
            Patch patch=instrument.getPatch();
            if(programs.contains(patch.getProgram())){patches.add(patch);found.add(patch.getProgram());}
        }
        // Custom banks can have a different kit/program fallback scheme;
        // keep the previous full-bank behavior if no exact plan is possible.
        if(!found.containsAll(programs)){load(synth,bank,null);return;}
        if(!patches.isEmpty()&&!synth.loadInstruments(bank,patches.toArray(Patch[]::new)))
            throw new MidiUnavailableException("Could not load the requested SoundFont instruments.");
    }
}

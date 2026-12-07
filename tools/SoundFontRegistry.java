import com.digero.common.abc.LotroInstrument;
class SoundFontRegistry {
    public static void main(String[] args) {
        for(var i:LotroInstrument.values())
            System.out.println(i.name()+"\t"+i.midi.id()+"\t"+i.octaveDelta+"\t"+i.dBVolumeAdjust+"\t"+i.friendlyName);
    }
}

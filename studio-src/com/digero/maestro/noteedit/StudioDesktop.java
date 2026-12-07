package com.digero.maestro.noteedit;

import java.awt.Image;
import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Desktop resources and launch paths; independent of Swing, audio devices and user preferences. */
final class StudioDesktop {
    private static final Path BANK = Path.of("soundfonts","LotroInstruments.sf2");
    private static final int[] ICON_SIZES = {16,32,48,64,128,256};

    private StudioDesktop(){}

    static boolean projectPath(Path path){
        String name=path.toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".cmpsr")||name.endsWith(".mstudio");
    }
    static boolean musicPath(Path path){
        String name=path.toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".mid")||name.endsWith(".midi")||name.endsWith(".kar")||name.endsWith(".abc")||name.endsWith(".msx");
    }
    /** A launch opens exactly one document; reject unsupported or ambiguous input explicitly. */
    static Path launchPath(String[] args){
        int start=args.length>0&&args[0].equals("--")?1:0;
        if(args.length==start)return null;
        if(args.length-start!=1)throw new IllegalArgumentException("Open one project or music file at a time.");
        Path path=Path.of(args[start]).toAbsolutePath().normalize();
        if(!projectPath(path)&&!musicPath(path))throw new IllegalArgumentException("Unsupported file type: "+path);
        if(!Files.isRegularFile(path))throw new IllegalArgumentException("File not found: "+path);
        return path;
    }

    static boolean isSoundfontFile(File file){
        if(file==null||!file.isFile())return false;
        try(var in=Files.newInputStream(file.toPath())){
            byte[] h=in.readNBytes(12);
            if(h.length!=12||h[0]!='R'||h[1]!='I'||h[2]!='F'||h[3]!='F'||h[8]!='s'||h[9]!='f'||h[10]!='b'||h[11]!='k')return false;
            long riffSize=(h[4]&255L)|((h[5]&255L)<<8)|((h[6]&255L)<<16)|((h[7]&255L)<<24);
            long size=Files.size(file.toPath());
            return size>12&&size==riffSize+8;
        }catch(IOException e){return false;}
    }

    static Path userSoundfont(Path home){return home.toAbsolutePath().normalize().resolve(".maestro-studio").resolve(BANK);}
    static Path userSoundfont(){return userSoundfont(Path.of(System.getProperty("user.home")));}

    /** Resolve relative to the application's actual code location, not the native launcher's cwd.
     * Ignore LFS pointers and invalid headers, so they cannot mask a user-installed bank. */
    static File soundfont(Path codeLocation,Path home,Path cwd){
        Set<Path> candidates=new LinkedHashSet<>();
        if(codeLocation!=null){
            Path base=codeLocation.toAbsolutePath().normalize();
            if(Files.isRegularFile(base))base=base.getParent();
            for(int i=0;base!=null&&i<4;i++,base=base.getParent())candidates.add(base.resolve(BANK));
        }
        Path user=userSoundfont(home);
        candidates.add(user);
        candidates.add(cwd.toAbsolutePath().normalize().resolve(BANK));
        for(Path candidate:candidates)if(isSoundfontFile(candidate.toFile()))return candidate.toFile();
        return user.toFile();
    }

    static File soundfont(){
        Path code=null;
        try{code=Path.of(StudioDesktop.class.getProtectionDomain().getCodeSource().getLocation().toURI());}
        catch(Exception ignored){}
        return soundfont(code,Path.of(System.getProperty("user.home")),Path.of(""));
    }

    static List<Image> icons()throws IOException{
        List<Image> icons=new ArrayList<>();
        for(int size:ICON_SIZES){
            String resource="/icons/composer-"+size+".png";
            try(var in=StudioDesktop.class.getResourceAsStream(resource)){
                if(in==null)throw new IOException("Missing resource: "+resource);
                // Icons are tiny; avoid filesystem image caches on locked-down desktops.
                var icon=ImageIO.read(new MemoryCacheImageInputStream(in));
                if(icon==null||icon.getWidth()!=size||icon.getHeight()!=size)throw new IOException("Invalid icon: "+resource);
                icons.add(icon);
            }
        }
        return List.copyOf(icons);
    }
}

package com.digero.maestro.noteedit;

import java.nio.file.*;
import java.util.Comparator;
import java.util.Locale;

/** No engine, native GUI, MIDI device or user preferences required. */
public final class StudioDesktopRegression {
    private static final Path BANK=Path.of("soundfonts","LotroInstruments.sf2");
    private static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    private static void rejects(String... args){
        try{StudioDesktop.launchPath(args);throw new AssertionError("Accepted invalid launch args");}
        catch(IllegalArgumentException expected){}
    }
    private static void bank(Path path)throws Exception{
        Files.createDirectories(path.getParent());
        Files.write(path,new byte[]{'R','I','F','F',8,0,0,0,'s','f','b','k',0,0,0,0});
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("composer desktop ");
        try{
            Path home=root.resolve("home"),cwd=root.resolve("cwd"),application=root.resolve("Installed Composer");
            Files.createDirectories(home);Files.createDirectories(cwd);Files.createDirectories(application.resolve("app/launcher"));
            Path jar=Files.createFile(application.resolve("app/launcher/Composer.jar"));
            Path bundled=application.resolve("app").resolve(BANK),user=home.resolve(".maestro-studio").resolve(BANK);
            check(StudioDesktop.soundfont(jar,home,cwd).toPath().equals(user),"Missing bank points at writable user folder");
            bank(user);Files.createDirectories(bundled.getParent());Files.writeString(bundled,"version https://git-lfs.github.com/spec/v1");
            check(StudioDesktop.soundfont(jar,home,cwd).toPath().equals(user),"LFS pointer cannot mask user bank");
            bank(bundled);
            check(StudioDesktop.soundfont(jar,home,cwd).toPath().equals(bundled),"Valid bank beside app takes precedence");
            Files.delete(bundled);Files.delete(user);
            Path relative=cwd.resolve(BANK);bank(relative);
            check(StudioDesktop.soundfont(jar,home,cwd).toPath().equals(relative),"Development cwd fallback");
            Path project=Files.createFile(root.resolve("A tune ü.CMPSR"));
            check(StudioDesktop.launchPath(new String[0])==null,"No launch path starts blank");
            check(StudioDesktop.launchPath(new String[]{"--",project.toString()}).equals(project),"Preserve spaces, Unicode and case");
            for(String ext:new String[]{"mstudio","mid","midi","kar","abc","msx"}){
                Path file=Files.createFile(root.resolve("Song."+ext.toUpperCase(Locale.ROOT)));
                check(StudioDesktop.launchPath(new String[]{file.toString()}).equals(file),"Accepted "+ext);
            }
            Path unsupported=Files.createFile(root.resolve("not-music.txt"));
            rejects(unsupported.toString());rejects(project.toString(),project.toString());rejects(root.resolve("missing.cmpsr").toString());
            check(StudioDesktop.icons().size()==6,"Six valid window icon sizes");
        }finally{try(var walk=Files.walk(root)){for(Path file:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(file);}}
        System.out.println("PASS: desktop launch path validation, installed/user SoundFont precedence, invalid-pointer fallback and six icons.");
    }
}

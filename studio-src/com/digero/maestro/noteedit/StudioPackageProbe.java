package com.digero.maestro.noteedit;

import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;

/** A non-interactive, device-independent check run through the real native launcher.
 * No Composer preferences, audio device, GUI, project files or installed Java are required. */
final class StudioPackageProbe {
    private StudioPackageProbe(){}

    static void run(Path result,Path runtime)throws Exception{
        if(!Files.isSameFile(runtime,Path.of(System.getProperty("java.home"))))
            throw new IOException("Native launcher did not use its bundled runtime");
        var report=new Properties();
        String version=StudioFrame.class.getPackage().getImplementationVersion();
        if(version==null)throw new IOException("Packaged implementation version missing");
        if(com.digero.common.abc.LotroInstrument.values().length==0)throw new IOException("Engine registry unavailable");
        Class.forName("com.formdev.flatlaf.FlatDarkLaf",false,StudioFrame.class.getClassLoader());
        try(var manual=StudioFrame.class.getResourceAsStream("/docs/Composer-User-Manual.pdf")){
            if(manual==null||!java.util.Arrays.equals(manual.readNBytes(5),new byte[]{'%', 'P', 'D', 'F', '-'}))
                throw new IOException("Bundled user manual missing or invalid");
        }
        var icons=StudioDesktop.icons();
        var original=StudioProject.blank();original.title="Composer package check";
        var project=StudioIO.decode(StudioIO.bytes(original));
        if(!original.title.equals(project.title)||original.tracks.size()!=project.tracks.size())
            throw new IOException("Project codec round-trip failed");
        report.setProperty("version",version);
        report.setProperty("runtime","bundled");
        report.setProperty("engine","ok");
        report.setProperty("manual","ok");
        report.setProperty("icons",Integer.toString(icons.size()));
        report.setProperty("codec","ok");
        var distribution=StudioSoundfontInstaller.distribution();
        report.setProperty("soundfontSetup","ok");
        report.setProperty("soundfontDownload",distribution.url()==null?"pending":"configured");
        var bank=StudioDesktop.soundfont();
        report.setProperty("soundfont",StudioDesktop.isSoundfontFile(bank)?"present":"missing");
        // CREATE_NEW rather than replacing any existing user file.
        try(var out=Files.newOutputStream(result,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
            report.store(out,"Composer native package check");
        }
    }
}

package com.digero.maestro.noteedit;

import java.nio.file.*;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;

/** Validate the actual external-file dispatch uses the guarded project opener. */
public final class StudioExternalOpenRegression {
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("composer external ");
        var holder=new StudioFrame[1];
        try{
            Path external=root.resolve("Composition ü.cmpsr");
            var project=StudioProject.blank();project.title="External project";
            StudioIO.save(project,external);byte[] original=Files.readAllBytes(external);
            var path=StudioDesktop.launchPath(new String[]{external.toString()});
            var canonical=external.toRealPath();
            SwingUtilities.invokeAndWait(()->{
                var studio=new StudioFrame(new StudioOptions(StudioTestPreferences.fresh()),new StudioAudio(),new StudioRecovery(root.resolve("recovery")));
                holder[0]=studio;
                studio.openExternalPath(path);
                if(!"External project".equals(studio.project.title)||studio.dirty||!canonical.equals(studio.projectFile)
                        ||studio.projectStamp==null||!studio.recentProjects.paths().contains(canonical))
                    throw new AssertionError("External launch must open a real guarded, clean .cmpsr project and remember it");
            });
            if(!Arrays.equals(original,Files.readAllBytes(external)))throw new AssertionError("Opening modified source");
        }finally{
            if(holder[0]!=null){
                var studio=holder[0];studio.fileJobs.shutdown();
                studio.fileJobs.awaitTermination(5,TimeUnit.SECONDS);
                studio.recovery.clear();SwingUtilities.invokeAndWait(studio.audio::close);
            }
            try(var walk=Files.walk(root)){for(Path file:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(file);}
        }
        System.out.println("PASS: external .cmpsr launch opens the guarded project, updates recents and leaves source unchanged.");
    }
}

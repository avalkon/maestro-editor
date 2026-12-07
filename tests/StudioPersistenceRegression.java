package com.digero.maestro.noteedit;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import static com.digero.maestro.noteedit.StudioNavigationRegression.*;

public class StudioPersistenceRegression {
    interface Checked {void run()throws Exception;}
    static void fails(Checked action,String why)throws Exception{
        try{action.run();throw new AssertionError("Expected failure: "+why);}catch(IOException expected){}
    }
    static StudioProject song(String title){var p=StudioProject.blank();p.title=title;return p;}
    static StudioProjectStore.Snapshot snapshot(String title)throws IOException{return StudioProjectStore.Snapshot.capture(song(title));}
    static StudioProjectStore.Result save(String title,Path path,int count)throws IOException{return StudioProjectStore.save(snapshot(title),path,StudioProjectStore.Stamp.read(path),count);}
    static String title(Path path)throws IOException{return StudioIO.open(path).title;}
    static void storage(Path root)throws Exception{
        Path file=root.resolve("Song.cmpsr");
        var one=save("One",file,2);check(one.backup()==null&&title(file).equals("One"),"First save has no previous version");
        var two=save("Two",file,2);check(title(two.backup()).equals("One"),"Backup preserves previous exact file");
        save("Three",file,2);save("Four",file,2);
        var b=StudioProjectStore.backups(file);check(b.size()==2&&title(b.get(0)).equals("Three")&&title(b.get(1)).equals("Two"),"Rotation keeps newest previous versions");
        byte[] good=Files.readAllBytes(file);
        fails(()->StudioProjectStore.save(snapshot("Uncommitted"),file,StudioProjectStore.Stamp.read(file),2,()->{throw new IOException("Simulated interruption before replacement");}),"Interrupted commit");
        check(Arrays.equals(good,Files.readAllBytes(file)),"Failed commit leaves original exact bytes");
        try(var files=Files.list(root)){check(files.noneMatch(p->p.getFileName().toString().endsWith(".tmp")),"Temporary file cleaned");}
        var expected=StudioProjectStore.Stamp.read(file);
        fails(()->StudioProjectStore.save(snapshot("Stale edit"),file,expected,2,()->StudioIO.save(song("Externally updated"),file)),"Concurrent replacement during staging");
        check(title(file).equals("Externally updated"),"Externally changed project never replaced by stale save");
        fails(()->StudioProjectStore.save(snapshot("Stale edit"),file,expected,2),"External alteration detected before backup");
        Path blocked=root.resolve("Blocked.cmpsr");save("Old",blocked,0);Files.writeString(StudioProjectStore.backupDirectory(blocked),"not a directory");
        fails(()->save("New",blocked,3),"Backup creation failure");
        check(title(blocked).equals("Old"),"Backup failure prevents overwriting previous project");
        var protectedSong=song("Imported original");protectedSong.sourcePaths.add(blocked.toString());
        fails(()->StudioProjectStore.save(StudioProjectStore.Snapshot.capture(protectedSong),blocked,StudioProjectStore.Stamp.read(blocked),0),"Source protection");
        check(title(blocked).equals("Old"),"Source file unchanged");
        var loaded=StudioProjectStore.open(file);check(loaded.path().equals(file.toRealPath())&&loaded.project().title.equals("Externally updated"),"Open returns checked file stamp");
        save("New without backup",blocked,0);check(title(blocked).equals("New without backup"),"Explicit backup count zero disables backup creation");
    }
    static void recovery(Path root)throws Exception{
        Path dir=root.resolve("recovery");var a=new StudioRecovery(dir);var b=new StudioRecovery(dir);
        Path original=root.resolve("Original.cmpsr");save("Original",original,0);
        var p=song("Unsaved changes");var image=StudioProjectStore.Snapshot.capture(p);a.save(image,original);
        check(title(a.path()).equals("Unsaved changes")&&StudioRecovery.origin(a.path()).equals(original.toString()),"Recovery and origin metadata");
        var stamp=StudioProjectStore.Stamp.read(a.path());a.save(image,original);check(stamp.equals(StudioProjectStore.Stamp.read(a.path())),"Repeated identical autosave does not rewrite file");
        check(b.recoverable().isEmpty()&&StudioRecovery.active(a.path()),"Active instance recovery excluded");
        fails(()->b.removeCandidate(a.path()),"Active recovery cannot be deleted");
        a.release();check(b.recoverable().equals(List.of(a.path())),"Crashed/released instance appears in recovery browser");
        var info=StudioProjectBrowser.preview(a.path(),StudioIO.open(a.path()),true);
        check(info.contains("Unsaved changes")&&info.contains("1 tracks")&&info.contains(original.toString())&&info.contains("unsaved copy"),"Recovery preview describes content and origin");
        fails(()->b.removeCandidate(original),"Cannot remove arbitrary source file");
        b.removeCandidate(a.path());check(b.recoverable().isEmpty()&&title(original).equals("Original"),"Discard snapshot does not delete or change original");
        a.save(image,original);a.clear();check(!Files.exists(a.path())&&!Files.exists(StudioRecovery.originPath(a.path()))&&!Files.exists(StudioRecovery.lockPath(a.path())),"Clean shutdown removes recovery sidecars");
    }
    static void preferences(Path root)throws Exception{
        var prefs=StudioTestPreferences.fresh();var opts=new StudioOptions(prefs);
        check(opts.autosaveSeconds==60&&opts.backupCount==5&&opts.recoveryOnStartup,"Safe defaults");
        opts.autosaveSeconds=15;opts.backupCount=2;opts.recoveryOnStartup=false;opts.save();var reload=new StudioOptions(prefs);
        check(reload.autosaveSeconds==15&&reload.backupCount==2&&!reload.recoveryOnStartup,"Settings round-trip");
        var recents=new StudioRecentProjects(prefs);for(int i=0;i<16;i++)recents.remember(root.resolve(i+".cmpsr"));
        recents.remember(root.resolve("10.cmpsr"));var reopened=new StudioRecentProjects(prefs);
        check(reopened.paths().size()==12&&reopened.paths().getFirst().equals(root.resolve("10.cmpsr"))&&new HashSet<>(reopened.paths()).size()==12,"Recent list ordered, deduplicated and capped");
        reopened.remove(root.resolve("10.cmpsr"));check(reopened.paths().size()==11,"Remove missing recent entry");reopened.clear();check(new StudioRecentProjects(prefs).paths().isEmpty(),"Clear recent projects");
    }
    static void edt(Checked task)throws Exception{
        SwingUtilities.invokeAndWait(()->{try{task.run();}catch(Exception e){throw new RuntimeException(e);}});
    }
    static boolean onEdt(BooleanSupplier test)throws Exception{
        boolean[] result={false};edt(()->result[0]=test.getAsBoolean());return result[0];
    }
    static void await(BooleanSupplier test)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(!onEdt(test)&&System.nanoTime()<deadline)Thread.sleep(20);
        check(onEdt(test),"Background Swing operation completed");
    }
    static void ui(Path root)throws Exception{
        var frames=new StudioFrame[1];
        edt(()->frames[0]=new StudioFrame(new StudioOptions(StudioTestPreferences.fresh()),new StudioAudio(),new StudioRecovery(root.resolve("ui-recovery"))));
        var s=frames[0];Path file=root.resolve("Background.cmpsr");
        try{
            var gate=new CountDownLatch(1);s.fileJobs.submit(()->{try{gate.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            edt(()->{
                s.project.title="Snapshot";s.dirty=true;
                s.startProjectSave(file,StudioProjectStore.Stamp.read(file));
                var confirm=StudioFrame.class.getDeclaredMethod("confirmDiscard");confirm.setAccessible(true);
                check(!(Boolean)confirm.invoke(s),"Cannot switch or close over pending save");
                s.project.title="Newer edits"; // deliberately edit after capture and before disk write
            });
            gate.countDown();await(()->s.projectSave==null&&!s.autosaving);
            check(title(file).equals("Snapshot")&&title(s.recovery.path()).equals("Newer edits"),"Background result immutable, newer edits immediately recoverable");
            check(onEdt(()->s.dirty&&s.project.title.equals("Newer edits")&&s.projectFile.equals(file)&&s.lastSaveSucceeded),"New edits remain dirty despite successful earlier snapshot");
            edt(()->s.startProjectSave(file,s.projectStamp));await(()->s.projectSave==null);
            s.fileJobs.submit(()->{}).get(10,TimeUnit.SECONDS);
            check(title(file).equals("Newer edits")&&!Files.exists(s.recovery.path())&&onEdt(()->!s.dirty&&s.recentProjects.paths().getFirst().equals(file)),"Clean save clears recovery after queued work, updates recent list");
            check(title(StudioProjectStore.backups(file).getFirst()).equals("Snapshot"),"Background save backs up old version");
            StudioIO.save(song("Other process"),file);
            edt(()->{s.project.title="Local edit";s.dirty=true;s.startProjectSave(file,s.projectStamp);});await(()->s.projectSave==null);
            check(title(file).equals("Other process")&&onEdt(()->s.dirty&&!s.lastSaveSucceeded),"Background stale-file rejection retains dirty state");
            // An autosave queued before switching projects must be completed
            // before cleanup, never resurrecting a discarded document.
            var gate2=new CountDownLatch(1);s.fileJobs.submit(()->{try{gate2.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            edt(()->{
                invoke(s,"autosave");
                var load=StudioFrame.class.getDeclaredMethod("load",StudioProject.class,Path.class);load.setAccessible(true);load.invoke(s,song("Different document"),null);
            });
            gate2.countDown();await(()->!s.autosaving);s.fileJobs.submit(()->{}).get(10,TimeUnit.SECONDS);
            check(!Files.exists(s.recovery.path())&&onEdt(()->!s.dirty&&s.projectFile==null&&s.project.title.equals("Different document")),"Serialized cleanup after project switch");
            edt(()->{s.options.autosaveSeconds=0;s.configureAutosave();s.dirty=true;invoke(s,"autosave");check(!s.autosaving&&!s.autosaveTimer.isRunning(),"Autosave disabled");});
        }finally{
            s.fileJobs.shutdownNow();s.fileJobs.awaitTermination(5,TimeUnit.SECONDS);s.recovery.clear();edt(()->s.audio.close());
        }
    }
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("composer-persistence-").toRealPath();
        try{storage(dir);recovery(dir);preferences(dir);ui(dir);}
        finally{try(var walk=Files.walk(dir)){for(var file:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(file);}}
        System.out.println("PASS: guarded and durable saves, rotating backups, interrupted and external writes, recovery preview and active-session isolation, persistent preferences and recents, asynchronous dirty state and cleanup ordering.");
    }
}

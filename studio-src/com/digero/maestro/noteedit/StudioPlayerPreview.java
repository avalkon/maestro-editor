package com.digero.maestro.noteedit;
import java.nio.file.*;
import java.util.*;

/** Launch a separate process so the original player cannot exit Composer. */
final class StudioPlayerPreview {
    static List<String> command(String configured,Path abc)throws Exception{
        String java=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString();
        var command=new ArrayList<String>();
        if(configured.isBlank()){
            var player=Class.forName("com.digero.abcplayer.AbcPlayer",false,StudioPlayerPreview.class.getClassLoader());
            command.addAll(List.of(java,"--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED","-cp",Path.of(player.getProtectionDomain().getCodeSource().getLocation().toURI()).toString(),player.getName()));
        }else if(configured.toLowerCase(Locale.ROOT).endsWith(".jar"))command.addAll(List.of(java,"--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED","-jar",configured));
        else command.add(configured);
        command.add(abc.toAbsolutePath().toString());return List.copyOf(command);
    }
    static void launch(String configured,String abc)throws Exception{
        Path file=Files.createTempFile("composer-preview-",".abc");file.toFile().deleteOnExit();
        Files.writeString(file,abc);new ProcessBuilder(command(configured,file)).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }
}

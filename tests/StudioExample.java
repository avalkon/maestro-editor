package com.digero.maestro.noteedit;
import java.nio.file.Path;
public class StudioExample {
    public static void main(String[] args)throws Exception {
        StudioIO.save(StudioProject.demo(),Path.of(args[0]));
    }
}

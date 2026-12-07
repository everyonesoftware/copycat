package org.everyonesoftware.copycat;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;

final class ScanFiles {
    private ScanFiles() { }

    private static File directory(Context context) { return new File(context.getNoBackupFilesDir(),"models"); }
    private static boolean isModel(String name) { return name.matches("[0-9a-f-]{36}\\.ccm"); }

    static File[] list(Context context) {
        var files=directory(context).listFiles((dir,name)->isModel(name));
        if(files==null) return new File[0];
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
        return files;
    }

    static String save(Context context,float[] triangles) throws IOException {
        File folder=directory(context);
        if(!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) throw new IOException("Model directory unavailable");
        String name=UUID.randomUUID()+".ccm";
        File pending=File.createTempFile("model-",".tmp",folder);
        try {
            try(var out=new FileOutputStream(pending)) {
                ScanMesh.write(out,triangles);
                out.getFD().sync();
            }
            Files.move(pending.toPath(),new File(folder,name).toPath(),StandardCopyOption.ATOMIC_MOVE);
        } catch(IOException ex) {
            try { Files.deleteIfExists(pending.toPath()); } catch(IOException cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }
        return name;
    }

    static float[] load(Context context,String name) throws IOException {
        if(name==null || !isModel(name)) throw new IOException("Invalid model name");
        try(var in=new FileInputStream(new File(directory(context),name))) {
            return ScanMesh.read(in);
        }
    }
}

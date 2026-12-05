package org.everyonesoftware.copycat;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

final class CaptureStore {
    private static final String SESSION = "(object|room|exterior)-[0-9a-f-]{36}";
    private final File root;
    private final Predicate<File> decodes;
    CaptureStore(File root, Predicate<File> decodes) { this.root = root; this.decodes = decodes; }

    File create(String mode) throws IOException {
        if (!mode.matches("object|room|exterior")) throw new IOException("Unknown scan type");
        Files.createDirectories(root.toPath());
        return Files.createDirectory(new File(root, mode + "-" + UUID.randomUUID()).toPath()).toFile();
    }

    File resolve(String name) throws IOException { return checked(new File(root, name)); }

    File pending(File session) throws IOException {
        File directory=checked(session);
        cleanPending(directory);
        return new File(directory, "pending-"+UUID.randomUUID()+".jpg");
    }

    boolean finish(File session, String name, boolean accepted) throws IOException {
        File directory=checked(session);
        if(!isPending(name)) throw new IOException("Invalid pending photo");
        File staged=new File(directory,name);
        try {
            if(!accepted || !isJpeg(staged) || !decodes.test(staged)) return false;
            File destination=new File(directory,"frame-"+UUID.randomUUID()+".jpg");
            Files.move(staged.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE);
            return true;
        } finally {
            Files.deleteIfExists(staged.toPath());
        }
    }

    private static boolean isPending(String name) { return name.matches("pending-[0-9a-f-]{36}\\.jpg"); }

    private static void cleanPending(File directory) throws IOException {
        File[] files=directory.listFiles(f->isPending(f.getName()));
        if(files==null) throw new IOException("Could not list session directory");
        for(File f:files) Files.deleteIfExists(f.toPath());
    }

    List<File> frames(File session) {
        try { return sorted(checked(session).listFiles(f -> f.isFile() && f.getName().matches("frame-[0-9a-f-]{36}\\.jpg"))); }
        catch (IOException e) { return Collections.emptyList(); }
    }

    List<File> sessions() {
        return sorted(root.listFiles(f -> f.isDirectory() && f.getName().matches(SESSION) && !frames(f).isEmpty()));
    }

    void discardEmpty(File session) throws IOException {
        if (frames(session).isEmpty()) {
            cleanPending(checked(session));
            Files.deleteIfExists(session.toPath());
        }
    }

    static String mode(File folder) { return folder.getName().split("-", 2)[0]; }

    private File checked(File f) throws IOException {
        if (!f.getName().matches(SESSION) || !f.isDirectory() || Files.isSymbolicLink(f.toPath()) || !root.getCanonicalFile().equals(f.getCanonicalFile().getParentFile()))
            throw new IOException("Invalid session directory");
        return f;
    }

    private static boolean isJpeg(File f) throws IOException {
        if (Files.isSymbolicLink(f.toPath()) || !f.isFile() || f.length() < 4 || f.length() > 100L*1024*1024) return false;
        try (RandomAccessFile bytes = new RandomAccessFile(f, "r")) {
            if (bytes.readUnsignedShort() != 0xffd8) return false;
            bytes.seek(bytes.length() - 2);
            return bytes.readUnsignedShort() == 0xffd9;
        }
    }

    private static List<File> sorted(File[] files) {
        if (files == null) return Collections.emptyList();
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
        return Arrays.asList(files);
    }
}
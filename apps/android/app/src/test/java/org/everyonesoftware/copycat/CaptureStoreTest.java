package org.everyonesoftware.copycat;

import static org.junit.Assert.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class CaptureStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private CaptureStore store() {
        return new CaptureStore(tmp.getRoot(), f -> {
            // The native decoder itself is exercised by capturing on an Android device.
            try { return Arrays.equals(jpeg(),Files.readAllBytes(f.toPath())); }
            catch(IOException e) { return false; }
        });
    }
    private static byte[] jpeg() throws IOException {
        try(var input=CaptureStoreTest.class.getResourceAsStream("/sample.jpg")) {
            assertNotNull(input);
            return input.readAllBytes();
        }
    }

    @Test public void committedPhotosSurviveReopeningAndPendingDoesNotCount() throws Exception {
        CaptureStore first = store();
        File folder = first.create("room");
        assertTrue(first.sessions().isEmpty());
        File pending = first.pending(folder);
        byte[] sample=jpeg();
        Files.write(pending.toPath(), sample);
        assertTrue(first.frames(folder).isEmpty());
        assertTrue(first.finish(folder, pending.getName(), true));
        CaptureStore reopened = store();
        assertEquals(1, reopened.sessions().size());
        assertArrayEquals(sample, Files.readAllBytes(reopened.frames(folder).get(0).toPath()));
        File second=reopened.pending(folder);
        Files.write(second.toPath(), sample);
        assertTrue(reopened.finish(folder, second.getName(), true));
        assertEquals(2, reopened.frames(folder).size());
    }

    @Test public void canceledOrInvalidCaptureIsNotPublished() throws Exception {
        CaptureStore store = store();
        File folder = store.create("object");
        File canceled=store.pending(folder);
        Files.write(canceled.toPath(), jpeg());
        assertFalse(store.finish(folder, canceled.getName(), false));
        assertFalse(canceled.exists());
        File malformed=store.pending(folder);
        Files.write(malformed.toPath(),new byte[]{(byte)255,(byte)216,(byte)255,(byte)217});
        assertFalse(store.finish(folder, malformed.getName(), true));
        assertTrue(store.sessions().isEmpty());
    }

    @Test public void rejectsOtherModesAndExternalPaths() throws Exception {
        CaptureStore store = store();
        assertThrows(IOException.class, () -> store.create("../escape"));
        assertThrows(IOException.class, () -> store.pending(tmp.getRoot()));
    }

    @Test public void aRetryCannotReuseAnAbandonedCapture() throws Exception {
        CaptureStore store=store();
        File session=store.create("exterior");
        File old=store.pending(session);
        Files.write(old.toPath(),jpeg());
        File next=store.pending(session);
        assertNotEquals(old,next);
        assertFalse(old.exists());
        assertFalse(store.finish(session,next.getName(),true));
        assertTrue(store.frames(session).isEmpty());
    }
}
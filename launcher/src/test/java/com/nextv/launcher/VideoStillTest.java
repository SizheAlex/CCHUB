package com.nextv.launcher;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class VideoStillTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void missingOrIncompleteCoverMustBeRegenerated() throws IOException {
        File video = folder.newFile("background.mp4");
        File still = new File(video + ".jpg");
        Files.write(new File(still + ".part").toPath(), new byte[]{1});
        assertFalse(VideoStill.fresh(video, still));
        assertTrue(still.createNewFile());
        assertFalse(VideoStill.fresh(video, still));
    }

    @Test public void reuseCoverOnlyWhileItMatchesTheVideo() throws IOException {
        File video = folder.newFile("background.mp4");
        File still = folder.newFile("background.mp4.jpg");
        Files.write(still.toPath(), new byte[]{1});
        long timestamp = still.lastModified();
        assertTrue(video.setLastModified(timestamp));
        assertTrue(VideoStill.fresh(video, still));
        assertTrue(video.setLastModified(timestamp + 5000));
        assertFalse(VideoStill.fresh(video, still));
    }

    @Test public void orphanedCoverIsNotUsedAfterVideoRemoval() throws IOException {
        File original = new File(folder.getRoot(), "old.mp4");
        Files.write(new File(original + ".jpg").toPath(), new byte[]{1});
        assertNull(VideoStill.load(original.getAbsolutePath()));
    }
}

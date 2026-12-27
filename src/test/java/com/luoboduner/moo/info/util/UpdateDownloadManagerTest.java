package com.luoboduner.moo.info.util;

import com.luoboduner.moo.info.ui.UiConsts;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class UpdateDownloadManagerTest {
    @Test void invalidAndNonNewerVersionNeverStartsDownload() {
        var manager = UpdateDownloadManager.getInstance();
        manager.startSilentDownload("https://example.invalid/unsafe", null);
        manager.startSilentDownload(UiConsts.APP_VERSION, null);
        assertEquals(UpdateDownloadManager.Status.IDLE, manager.getStatus());
        assertNull(manager.getDownloadedFile());
        manager.installAndExit();
        assertEquals(UpdateDownloadManager.Status.IDLE, manager.getStatus());
    }
}

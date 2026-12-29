package com.nextv.launcher;

import android.content.pm.ActivityInfo;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class HomeModeTest {
    private static final String PACKAGE = "com.nextv.launcher";

    @Rule public final TemporaryFolder files = new TemporaryFolder();

    @Test public void upgradePreservesAuthorizedHomeKeyService() {
        FakeContext context = new FakeContext(files.getRoot());
        assertTrue(HomeMode.handlesKey(context));
    }

    @Test public void switchingOffAndBackOnDoesNotChangeRememberedSection() {
        FakeContext context = new FakeContext(files.getRoot());
        LauncherContent.init(context);
        LauncherContent.rememberedSection(context);
        LauncherContent.rememberSection(context, LauncherContent.APPLICATIONS);
        HomeMode.setKeyHandling(context, false);
        assertFalse(HomeMode.handlesKey(context));
        HomeMode.setKeyHandling(context, false);
        assertFalse(HomeMode.handlesKey(context));
        HomeMode.setKeyHandling(context, true);
        assertTrue(HomeMode.handlesKey(context));
        assertEquals(LauncherContent.APPLICATIONS, LauncherContent.rememberedSection(context));
    }

    @Test public void onlyUsAndTemporaryHomeMustNotAllowDisablingTheLastDesktop() {
        assertFalse(HomeMode.isAlternative(null, PACKAGE));
        assertFalse(HomeMode.isAlternative(home(PACKAGE, "HomeActivity"), PACKAGE));
        assertFalse(HomeMode.isAlternative(home("android", "ResolverActivity"), PACKAGE));
        assertFalse(HomeMode.isAlternative(home("com.android.settings",
                "com.android.settings.FallbackHome"), PACKAGE));
    }

    @Test public void missingSettingsPageMustNotCountAsOpened() {
        assertFalse(HomeMode.canLaunch(null, null));
    }

    @Test public void originalHomeMustBePresentAndEnabled() {
        ActivityInfo home = home("com.mitv.tvhome", "com.mitv.tvhome.MainActivityUserMode");
        assertTrue(HomeMode.isAlternative(home, PACKAGE));
        home.enabled = false;
        assertFalse(HomeMode.isAlternative(home, PACKAGE));
        home.enabled = true;
        home.exported = false;
        assertFalse(HomeMode.isAlternative(home, PACKAGE));
    }

    private static ActivityInfo home(String pkg, String name) {
        ActivityInfo info = new ActivityInfo();
        info.packageName = pkg;
        info.name = name;
        info.enabled = true;
        info.exported = true;
        return info;
    }
}

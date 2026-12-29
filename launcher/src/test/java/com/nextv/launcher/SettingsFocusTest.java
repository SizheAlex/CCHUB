package com.nextv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SettingsFocusTest {
    @Test
    public void stepSkipsDisabledEthernet() {
        boolean[] enabled = {true, false, true, true};
        assertEquals(2, SettingsFocus.step(0, 1, 4, enabled));
        assertEquals(0, SettingsFocus.step(2, -1, 4, enabled));
        assertEquals(3, SettingsFocus.step(2, 1, 4, enabled));
        assertEquals(3, SettingsFocus.step(3, 1, 4, enabled));
    }

    @Test
    public void clampMovesOffDisabledRow() {
        boolean[] enabled = {true, false, true, true};
        assertEquals(2, SettingsFocus.clamp(1, 4, enabled));
        assertEquals(0, SettingsFocus.clamp(-3, 4, enabled));
    }
}

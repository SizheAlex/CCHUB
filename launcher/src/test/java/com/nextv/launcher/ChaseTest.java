package com.nextv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ChaseTest {
    @Test
    public void settlesOnTargetWithoutOvershoot() {
        Chase chase = new Chase();
        chase.snap(0f);
        chase.aim(100f);
        float previous = 0f;
        for (int i = 0; i < 90; i++) {
            chase.step(0.016f, Chase.FOCUS);
            assertTrue(chase.value + 0.01f >= previous);
            assertTrue(chase.value <= 100.4f);
            previous = chase.value;
        }
        assertTrue(chase.settled());
        assertEquals(100f, chase.value, 0.01f);
    }

    @Test
    public void retargetKeepsVelocity() {
        Chase chase = new Chase();
        chase.snap(0f);
        chase.aim(100f);
        for (int i = 0; i < 8; i++) {
            chase.step(0.016f, Chase.FOCUS);
        }
        float speed = chase.velocity;
        assertTrue(speed > 0f);
        chase.aim(200f);
        assertEquals(speed, chase.velocity, 0.001f);
        chase.step(0.016f, Chase.FOCUS);
        assertTrue(chase.value > 0f);
        assertFalse(chase.settled());
    }
}

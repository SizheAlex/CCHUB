package com.nextv.launcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Calendar;

public class ClockFaceTest {
    @Test
    public void greetingFollowsTheDay() {
        assertEquals("午夜时分", ClockFace.greeting(0));
        assertEquals("午夜时分", ClockFace.greeting(4));
        assertEquals("清晨", ClockFace.greeting(5));
        assertEquals("早安", ClockFace.greeting(7));
        assertEquals("上午好", ClockFace.greeting(9));
        assertEquals("中午好", ClockFace.greeting(11));
        assertEquals("下午好", ClockFace.greeting(13));
        assertEquals("晚上好", ClockFace.greeting(18));
        assertEquals("晚上好", ClockFace.greeting(23));
    }

    @Test
    public void dateLineMatchesTheReference() {
        assertEquals("11月9日 星期一", ClockFace.dateLine(11, 9, Calendar.MONDAY));
        assertEquals("23:45", ClockFace.timeText(23, 45));
    }

    @Test
    public void lunarLineNamesMonthsAndDays() {
        assertEquals("农历 十月初一", ClockFace.lunarLine(10, false, 1));
        assertEquals("农历 正月初十", ClockFace.lunarLine(1, false, 10));
        assertEquals("农历 闰六月十五", ClockFace.lunarLine(6, true, 15));
        assertEquals("农历 冬月二十", ClockFace.lunarLine(11, false, 20));
        assertEquals("农历 腊月廿一", ClockFace.lunarLine(12, false, 21));
        assertEquals("农历 十月三十", ClockFace.lunarLine(10, false, 30));
    }
}

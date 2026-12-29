package com.nextv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.Calendar;

/**
 * 左上角时间块（问候、时刻、日期、农历）。
 */
final class StatusBar {
    private final LauncherScreen screen;
    private final Fonts fonts;
    private ClockReadout clock;

    StatusBar(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    void addStatus() {
        clock = new ClockReadout(screen.getContext(), fonts);
        clock.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        screen.addView(clock, LauncherScreen.params(MenuColumn.LABEL_LEFT, 104, 860, 220));
        setClock(System.currentTimeMillis());
    }

    void setClock(long nowMillis) {
        if (clock == null) {
            return;
        }
        Calendar civil = Calendar.getInstance();
        civil.setTimeInMillis(nowMillis);
        android.icu.util.ChineseCalendar lunar = new android.icu.util.ChineseCalendar();
        lunar.setTimeInMillis(nowMillis);
        clock.show(new ClockFace(
                ClockFace.greeting(civil.get(Calendar.HOUR_OF_DAY)),
                ClockFace.timeText(civil.get(Calendar.HOUR_OF_DAY), civil.get(Calendar.MINUTE)),
                ClockFace.dateLine(civil.get(Calendar.MONTH) + 1, civil.get(Calendar.DAY_OF_MONTH),
                        civil.get(Calendar.DAY_OF_WEEK)),
                ClockFace.lunarLine(
                        lunar.get(android.icu.util.ChineseCalendar.MONTH) + 1,
                        lunar.get(android.icu.util.ChineseCalendar.IS_LEAP_MONTH) == 1,
                        lunar.get(android.icu.util.ChineseCalendar.DAY_OF_MONTH))));
    }

    void setClockVisible(boolean visible) {
        if (clock != null) {
            clock.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    void setStatusVisible(boolean visible) {
        setClockVisible(visible);
    }

    /** Brings the clock above whatever was raised last. */
    void raise() {
        if (clock != null) {
            clock.bringToFront();
        }
    }

    private static final class ClockReadout extends View {
        private final Paint greeting = textPaint();
        private final Paint time = textPaint();
        private final Paint date = textPaint();
        private final Paint lunar = textPaint();
        private final Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ClockFace face = new ClockFace("", "", "", "");

        ClockReadout(Context context, Fonts fonts) {
            super(context);
            greeting.setTypeface(fonts.light);
            greeting.setTextSize(28f);
            greeting.setColor(0xF2FFFFFF);
            time.setTypeface(fonts.light);
            time.setTextSize(88f);
            time.setColor(fonts.primary);
            date.setTypeface(fonts.regular);
            date.setTextSize(30f);
            date.setColor(0xF5FFFFFF);
            lunar.setTypeface(fonts.regular);
            lunar.setTextSize(26f);
            lunar.setColor(0xE8FFFFFF);
            rule.setColor(0x80FFFFFF);
            for (Paint paint : new Paint[]{greeting, time, date, lunar}) {
                paint.setShadowLayer(8f, 0f, 2f, 0xB0000000);
            }
        }

        void show(ClockFace next) {
            face = next;
            setContentDescription(next.greeting + " " + next.time + " " + next.date + " " + next.lunar);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float greetingBaseline = -greeting.ascent();
            canvas.drawText(face.greeting, 0f, greetingBaseline, greeting);
            float timeTop = greetingBaseline + greeting.descent() + 8f;
            float timeBaseline = timeTop - time.ascent();
            canvas.drawText(face.time, 0f, timeBaseline, time);
            float timeWidth = time.measureText(face.time);
            float timeBottom = timeBaseline + time.descent();
            float ruleHeight = 36f;
            float ruleTop = timeTop + ((timeBottom - timeTop) - ruleHeight) / 2f;
            canvas.drawRoundRect(timeWidth + 20f, ruleTop, timeWidth + 22.5f, ruleTop + ruleHeight, 1f, 1f, rule);
            float dateBaseline = (timeTop + timeBottom) / 2f - (date.ascent() + date.descent()) / 2f;
            canvas.drawText(face.date, timeWidth + 40f, dateBaseline, date);
            float lunarBaseline = timeBottom + 16f - lunar.ascent();
            canvas.drawText(face.lunar, 0f, lunarBaseline, lunar);
        }

        private static Paint textPaint() {
            return new Paint(Paint.ANTI_ALIAS_FLAG);
        }
    }
}

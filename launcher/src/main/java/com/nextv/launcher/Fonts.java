package com.nextv.launcher;

import android.content.Context;
import android.graphics.Typeface;

/**
 * Typefaces and text colours shared by the launcher chrome. Built once by
 * {@link LauncherScreen} and handed to each helper, so no helper has to reach
 * back into the screen for a font.
 */
final class Fonts {
    final Typeface light;
    final Typeface regular;
    final Typeface medium;
    final Typeface thin;
    /** Main text colour (R.color.text_primary). */
    final int primary;
    /** Colour of the English half of an idle menu label (R.color.text_english). */
    final int english;
    /** Colour of the source tag on a card (R.color.text_source). */
    final int sourceColor;
    /** Default card plate colour (R.color.card). */
    final int cardColor;

    Fonts(Context context) {
        light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        regular = Typeface.create("sans-serif", Typeface.NORMAL);
        medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        thin = Typeface.create("sans-serif-thin", Typeface.NORMAL);
        primary = context.getColor(R.color.text_primary);
        english = context.getColor(R.color.text_english);
        sourceColor = context.getColor(R.color.text_source);
        cardColor = context.getColor(R.color.card);
    }
}

package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

/**
 * Picks a backdrop color from an app icon the way Palette does: quantize the
 * pixels, then prefer a populated color that is saturated and near mid lightness.
 */
final class IconPalette {
    private static final int SAMPLE = 32;

    private IconPalette() {
    }

    static int background(Drawable drawable) {
        if (drawable == null) {
            return 0;
        }
        Drawable sample = copy(drawable);
        Bitmap bitmap = Bitmap.createBitmap(SAMPLE, SAMPLE, Bitmap.Config.ARGB_8888);
        try {
            sample.setBounds(0, 0, SAMPLE, SAMPLE);
            sample.draw(new Canvas(bitmap));
            int[] pixels = new int[SAMPLE * SAMPLE];
            bitmap.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE);
            return pick(pixels);
        } catch (RuntimeException ignored) {
            return 0;
        } finally {
            bitmap.recycle();
        }
    }

    private static Drawable copy(Drawable drawable) {
        Drawable.ConstantState state = drawable.getConstantState();
        if (state == null) {
            return drawable;
        }
        return state.newDrawable().mutate();
    }

    private static int pick(int[] pixels) {
        int[] color = new int[pixels.length];
        int[] count = new int[pixels.length];
        int used = 0;
        for (int i = 0; i < pixels.length; i++) {
            int pixel = pixels[i];
            if (Color.alpha(pixel) < 160) {
                continue;
            }
            int quantized = 0xFF000000
                    | (pixel & 0x00F80000)
                    | (pixel & 0x0000F800)
                    | (pixel & 0x000000F8);
            int slot = -1;
            for (int j = 0; j < used; j++) {
                if (color[j] == quantized) {
                    slot = j;
                    break;
                }
            }
            if (slot < 0) {
                color[used] = quantized;
                count[used] = 1;
                used++;
            } else {
                count[slot]++;
            }
        }
        if (used == 0) {
            return 0;
        }
        int best = -1;
        float bestScore = -1f;
        int dominant = 0;
        int dominantCount = -1;
        float[] hsl = new float[3];
        for (int i = 0; i < used; i++) {
            if (count[i] > dominantCount) {
                dominantCount = count[i];
                dominant = color[i];
            }
            rgbToHsl(color[i], hsl);
            if (hsl[1] < 0.18f || hsl[2] < 0.12f || hsl[2] > 0.9f) {
                continue;
            }
            float lightnessFit = 1f - Math.abs(hsl[2] - 0.46f) / 0.46f;
            float score = count[i] * hsl[1] * (0.25f + 0.75f * lightnessFit);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        int chosen = best >= 0 ? color[best] : dominant;
        rgbToHsl(chosen, hsl);
        if (hsl[2] < 0.34f) {
            hsl[2] = 0.34f;
        } else if (hsl[2] > 0.62f) {
            hsl[2] = 0.62f;
        }
        if (hsl[1] > 0.82f) {
            hsl[1] = 0.82f;
        }
        return hslToRgb(hsl);
    }

    private static void rgbToHsl(int color, float[] hsl) {
        float r = Color.red(color) / 255f;
        float g = Color.green(color) / 255f;
        float b = Color.blue(color) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float lightness = (max + min) / 2f;
        float delta = max - min;
        float hue = 0f;
        float saturation = 0f;
        if (delta > 0f) {
            saturation = lightness > 0.5f ? delta / (2f - max - min) : delta / (max + min);
            if (max == r) {
                hue = (g - b) / delta + (g < b ? 6f : 0f);
            } else if (max == g) {
                hue = (b - r) / delta + 2f;
            } else {
                hue = (r - g) / delta + 4f;
            }
            hue /= 6f;
        }
        hsl[0] = hue;
        hsl[1] = saturation;
        hsl[2] = lightness;
    }

    private static int hslToRgb(float[] hsl) {
        float hue = hsl[0];
        float saturation = hsl[1];
        float lightness = hsl[2];
        float r, g, b;
        if (saturation == 0f) {
            r = g = b = lightness;
        } else {
            float q = lightness < 0.5f
                    ? lightness * (1f + saturation)
                    : lightness + saturation - lightness * saturation;
            float p = 2f * lightness - q;
            r = hueChannel(p, q, hue + 1f / 3f);
            g = hueChannel(p, q, hue);
            b = hueChannel(p, q, hue - 1f / 3f);
        }
        return Color.rgb(Math.round(r * 255f), Math.round(g * 255f), Math.round(b * 255f));
    }

    private static float hueChannel(float p, float q, float t) {
        if (t < 0f) {
            t += 1f;
        } else if (t > 1f) {
            t -= 1f;
        }
        if (t < 1f / 6f) {
            return p + (q - p) * 6f * t;
        }
        if (t < 1f / 2f) {
            return q;
        }
        if (t < 2f / 3f) {
            return p + (q - p) * (2f / 3f - t) * 6f;
        }
        return p;
    }
}

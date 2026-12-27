package com.nextv.launcher;

import android.graphics.Bitmap;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 字节模式、纠错 L、掩码 0 的二维码。只覆盖版本 1 到 5，局域网地址用得到。
 * 模块生成不依赖图形库，画成位图只在最后一步。
 */
final class QrCode {
    private static final int LEVEL_L = 1;
    private static final int[] DATA_CODEWORDS = {0, 19, 34, 55, 80, 108};
    private static final int[] ECC_CODEWORDS = {0, 7, 10, 15, 20, 26};
    private static final int[][] ALIGNMENT = {
            {},
            {},
            {6, 18},
            {6, 22},
            {6, 26},
            {6, 30}
    };
    private static final int[] EXP = new int[512];
    private static final int[] LOG = new int[256];

    static {
        int value = 1;
        for (int i = 0; i < 255; i++) {
            EXP[i] = value;
            LOG[value] = i;
            value <<= 1;
            if (value >= 256) {
                value ^= 0x11d;
            }
        }
        System.arraycopy(EXP, 0, EXP, 255, 255);
    }

    private QrCode() {
    }

    /** 黑模块为 true，不含静区。放不下时返回 null。 */
    static boolean[][] modules(String text) {
        byte[] raw = text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
        int version = versionFor(raw.length);
        if (version < 0) {
            return null;
        }
        int size = 17 + version * 4;
        boolean[][] dark = new boolean[size][size];
        boolean[][] function = new boolean[size][size];
        drawFinders(dark, function, size);
        drawAlignment(dark, function, version);
        drawTiming(dark, function, size);
        reserveFormat(function, size);
        dark[version * 4 + 9][8] = true;
        function[version * 4 + 9][8] = true;
        byte[] coded = codewords(raw, version);
        place(dark, function, coded, size);
        drawFormat(dark, size);
        return dark;
    }

    static Bitmap bitmap(String text, int pixels) {
        boolean[][] modules = modules(text);
        if (modules == null || pixels < 1) {
            return null;
        }
        int count = modules.length;
        int span = count + 8;
        int scale = Math.max(1, pixels / span);
        int side = span * scale;
        int[] pixelsOut = new int[side * side];
        Arrays.fill(pixelsOut, 0xFFFFFFFF);
        for (int y = 0; y < count; y++) {
            for (int x = 0; x < count; x++) {
                if (!modules[y][x]) {
                    continue;
                }
                int origin = ((y + 4) * scale) * side + (x + 4) * scale;
                for (int dy = 0; dy < scale; dy++) {
                    int row = origin + dy * side;
                    for (int dx = 0; dx < scale; dx++) {
                        pixelsOut[row + dx] = 0xFF000000;
                    }
                }
            }
        }
        Bitmap bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixelsOut, 0, side, 0, 0, side, side);
        return bitmap;
    }

    private static int versionFor(int length) {
        int bits = 12 + length * 8;
        for (int version = 1; version <= 5; version++) {
            if (bits <= DATA_CODEWORDS[version] * 8) {
                return version;
            }
        }
        return -1;
    }

    private static byte[] codewords(byte[] raw, int version) {
        int capacity = DATA_CODEWORDS[version];
        boolean[] bits = new boolean[capacity * 8];
        int cursor = 0;
        cursor = put(bits, cursor, 0x4, 4);
        cursor = put(bits, cursor, raw.length, 8);
        for (byte value : raw) {
            cursor = put(bits, cursor, value & 0xff, 8);
        }
        int terminator = Math.min(4, bits.length - cursor);
        cursor += terminator;
        cursor = (cursor + 7) & ~7;
        int pad = 0;
        while (cursor < bits.length) {
            cursor = put(bits, cursor, (pad++ % 2 == 0) ? 0xEC : 0x11, 8);
        }
        byte[] data = new byte[capacity];
        for (int i = 0; i < capacity; i++) {
            int value = 0;
            for (int bit = 0; bit < 8; bit++) {
                if (bits[i * 8 + bit]) {
                    value |= 1 << (7 - bit);
                }
            }
            data[i] = (byte) value;
        }
        byte[] ecc = remainder(data, ECC_CODEWORDS[version]);
        byte[] coded = new byte[data.length + ecc.length];
        System.arraycopy(data, 0, coded, 0, data.length);
        System.arraycopy(ecc, 0, coded, data.length, ecc.length);
        return coded;
    }

    private static int put(boolean[] bits, int cursor, int value, int width) {
        for (int i = width - 1; i >= 0; i--) {
            if (cursor < bits.length) {
                bits[cursor] = ((value >>> i) & 1) != 0;
            }
            cursor++;
        }
        return cursor;
    }

    private static void place(boolean[][] dark, boolean[][] function, byte[] coded, int size) {
        int index = 0;
        int total = coded.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            boolean upward = ((right + 1) & 2) == 0;
            for (int vert = 0; vert < size; vert++) {
                for (int column = 0; column < 2; column++) {
                    int x = right - column;
                    int y = upward ? size - 1 - vert : vert;
                    if (function[y][x]) {
                        continue;
                    }
                    boolean bit = false;
                    if (index < total) {
                        bit = ((coded[index >>> 3] >>> (7 - (index & 7))) & 1) != 0;
                        index++;
                    }
                    if (((x + y) & 1) == 0) {
                        bit = !bit;
                    }
                    dark[y][x] = bit;
                }
            }
        }
    }

    private static void drawFinders(boolean[][] dark, boolean[][] function, int size) {
        finder(dark, function, 0, 0);
        finder(dark, function, size - 7, 0);
        finder(dark, function, 0, size - 7);
    }

    private static void finder(boolean[][] dark, boolean[][] function, int x, int y) {
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int row = y + dy;
                int column = x + dx;
                if (row < 0 || column < 0 || row >= dark.length || column >= dark.length) {
                    continue;
                }
                boolean inside = dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6;
                boolean edge = dx == 0 || dx == 6 || dy == 0 || dy == 6;
                boolean core = dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4;
                function[row][column] = true;
                dark[row][column] = inside && (edge || core);
            }
        }
    }

    private static void drawAlignment(boolean[][] dark, boolean[][] function, int version) {
        int[] centers = ALIGNMENT[version];
        for (int rowCenter : centers) {
            for (int columnCenter : centers) {
                if (function[rowCenter][columnCenter]) {
                    continue;
                }
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int distance = Math.max(Math.abs(dx), Math.abs(dy));
                        function[rowCenter + dy][columnCenter + dx] = true;
                        dark[rowCenter + dy][columnCenter + dx] = distance != 1;
                    }
                }
            }
        }
    }

    private static void drawTiming(boolean[][] dark, boolean[][] function, int size) {
        for (int i = 0; i < size; i++) {
            if (!function[6][i]) {
                function[6][i] = true;
                dark[6][i] = (i & 1) == 0;
            }
            if (!function[i][6]) {
                function[i][6] = true;
                dark[i][6] = (i & 1) == 0;
            }
        }
    }

    private static void reserveFormat(boolean[][] function, int size) {
        for (int i = 0; i < 9; i++) {
            function[8][i] = true;
            function[i][8] = true;
        }
        for (int i = 0; i < 8; i++) {
            function[8][size - 1 - i] = true;
            function[size - 1 - i][8] = true;
        }
    }

    private static void drawFormat(boolean[][] dark, int size) {
        int bits = formatBits(LEVEL_L, 0);
        for (int i = 0; i <= 5; i++) {
            dark[8][i] = formatBit(bits, i);
        }
        dark[8][7] = formatBit(bits, 6);
        dark[8][8] = formatBit(bits, 7);
        dark[7][8] = formatBit(bits, 8);
        for (int i = 9; i < 15; i++) {
            dark[14 - i][8] = formatBit(bits, i);
        }
        for (int i = 0; i < 8; i++) {
            dark[8][size - 8 + i] = formatBit(bits, 7 + i);
        }
        for (int i = 0; i < 7; i++) {
            dark[size - 7 + i][8] = formatBit(bits, i);
        }
        dark[size - 8][8] = true;
    }

    private static boolean formatBit(int bits, int index) {
        return ((bits >>> (14 - index)) & 1) != 0;
    }

    private static int formatBits(int level, int mask) {
        int data = (level << 3) | mask;
        int remainder = data << 10;
        for (int i = 14; i >= 10; i--) {
            if (((remainder >>> i) & 1) != 0) {
                remainder ^= 0x537 << (i - 10);
            }
        }
        return ((data << 10) | (remainder & 0x3ff)) ^ 0x5412;
    }

    private static byte[] remainder(byte[] data, int eccLength) {
        int[] generator = {1};
        for (int i = 0; i < eccLength; i++) {
            int[] next = new int[generator.length + 1];
            for (int j = 0; j < generator.length; j++) {
                next[j] ^= mul(generator[j], EXP[i]);
                next[j + 1] ^= generator[j];
            }
            generator = next;
        }
        int[] buffer = new int[data.length + eccLength];
        for (int i = 0; i < data.length; i++) {
            buffer[i] = data[i] & 0xff;
        }
        int degree = generator.length - 1;
        for (int i = 0; i < data.length; i++) {
            int lead = buffer[i];
            if (lead == 0) {
                continue;
            }
            for (int j = 0; j <= degree; j++) {
                buffer[i + degree - j] ^= mul(generator[j], lead);
            }
        }
        byte[] out = new byte[eccLength];
        for (int i = 0; i < eccLength; i++) {
            out[i] = (byte) buffer[data.length + i];
        }
        return out;
    }

    private static int mul(int left, int right) {
        if (left == 0 || right == 0) {
            return 0;
        }
        return EXP[LOG[left] + LOG[right]];
    }
}

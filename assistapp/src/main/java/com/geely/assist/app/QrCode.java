package com.geely.assist.app;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.nio.charset.StandardCharsets;

/**
 * Self-contained QR Code generator (Byte mode, ECC Level L, Versions 1..4, up to 78 bytes).
 * Zero external dependencies — renders a crisp black-on-white Bitmap for local Wi-Fi URLs.
 */
final class QrCode {
    private static final int[] DATA_CODEWORDS = { 0, 19, 34, 55, 80 };
    private static final int[] ECC_CODEWORDS = { 0, 7, 10, 15, 20 };
    private static final int[] ALIGN_POS = { 0, 0, 18, 22, 26 };

    private QrCode() { }

    static Bitmap render(String text, int sizePx) {
        if (text == null) return null;
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        int version = pickVersion(bytes.length);
        if (version < 0) return null;

        boolean[][] modules = encode(bytes, version);
        int n = modules.length;
        int quiet = 3;
        int total = n + quiet * 2;
        int scale = Math.max(1, sizePx / total);
        int imgSize = total * scale;

        Bitmap bmp = Bitmap.createBitmap(imgSize, imgSize, Bitmap.Config.ARGB_8888);
        int[] row = new int[imgSize];
        for (int y = 0; y < imgSize; y++) {
            int my = (y / scale) - quiet;
            for (int x = 0; x < imgSize; x++) {
                int mx = (x / scale) - quiet;
                boolean dark = my >= 0 && my < n && mx >= 0 && mx < n && modules[my][mx];
                row[x] = dark ? Color.BLACK : Color.WHITE;
            }
            bmp.setPixels(row, 0, imgSize, 0, y, imgSize, 1);
        }
        return bmp;
    }

    private static int pickVersion(int byteLen) {
        for (int v = 1; v <= 4; v++) {
            // Byte mode overhead: 4 bits mode + 8 bits len + 4 bits terminator = 2 bytes max
            if (byteLen + 2 <= DATA_CODEWORDS[v]) return v;
        }
        return -1;
    }

    private static boolean[][] encode(byte[] data, int version) {
        int dataCw = DATA_CODEWORDS[version];
        int eccCw = ECC_CODEWORDS[version];

        // 1. Build bit stream: Byte mode (0100), 8-bit length, data, terminator, pad bytes
        byte[] buf = new byte[dataCw];
        int bitPos = 0;
        bitPos = appendBits(buf, bitPos, 0b0100, 4);
        bitPos = appendBits(buf, bitPos, data.length, 8);
        for (byte b : data) {
            bitPos = appendBits(buf, bitPos, b & 0xFF, 8);
        }
        int remBits = dataCw * 8 - bitPos;
        if (remBits > 0) {
            bitPos = appendBits(buf, bitPos, 0, Math.min(4, remBits));
        }
        if ((bitPos & 7) != 0) {
            bitPos += 8 - (bitPos & 7);
        }
        int bytePos = bitPos / 8;
        int padIdx = 0;
        while (bytePos < dataCw) {
            buf[bytePos++] = (byte) ((padIdx++ & 1) == 0 ? 0xEC : 0x11);
        }

        // 2. Reed-Solomon ECC (single block for Versions 1..4 Level L)
        byte[] ecc = reedSolomon(buf, eccCw);
        byte[] all = new byte[dataCw + eccCw];
        System.arraycopy(buf, 0, all, 0, dataCw);
        System.arraycopy(ecc, 0, all, dataCw, eccCw);

        // 3. Place function patterns
        int size = 17 + 4 * version;
        boolean[][] grid = new boolean[size][size];
        boolean[][] isFunc = new boolean[size][size];

        drawFinder(grid, isFunc, 0, 0);
        drawFinder(grid, isFunc, size - 7, 0);
        drawFinder(grid, isFunc, 0, size - 7);

        // Timing patterns
        for (int i = 8; i < size - 8; i++) {
            boolean dark = (i & 1) == 0;
            setFunc(grid, isFunc, i, 6, dark);
            setFunc(grid, isFunc, 6, i, dark);
        }
        // Dark module
        setFunc(grid, isFunc, 8, 4 * version + 9, true);

        // Alignment pattern (Versions 2..4)
        if (version >= 2) {
            int c = ALIGN_POS[version];
            for (int dy = -2; dy <= 2; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    setFunc(grid, isFunc, c + dx, c + dy, dist != 1);
                }
            }
        }

        // Reserve format info strips
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                isFunc[8][i] = true;
                isFunc[i][8] = true;
            }
        }
        for (int i = 0; i < 8; i++) {
            isFunc[8][size - 1 - i] = true;
            if (i < 7) isFunc[size - 1 - i][8] = true;
        }

        // 4. Place data + ECC bits in zigzag columns
        int bitIdx = 0;
        int totalBits = all.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            boolean upward = ((right + 1) & 2) == 0;
            for (int step = 0; step < size; step++) {
                int y = upward ? (size - 1 - step) : step;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (isFunc[y][x]) continue;
                    boolean dark = false;
                    if (bitIdx < totalBits) {
                        dark = ((all[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                        bitIdx++;
                    }
                    // Apply mask pattern 0: (x + y) % 2 == 0
                    if (((x + y) & 1) == 0) dark = !dark;
                    grid[y][x] = dark;
                }
            }
        }

        // 5. Write format info for ECC Level L (01) + Mask 0 (000) -> 15-bit BCH + XOR 0x5412 = 0x77C4
        int fmt = 0x77C4;
        for (int i = 0; i <= 5; i++) setFunc(grid, isFunc, 8, i, ((fmt >>> i) & 1) != 0);
        setFunc(grid, isFunc, 8, 7, ((fmt >>> 6) & 1) != 0);
        setFunc(grid, isFunc, 8, 8, ((fmt >>> 7) & 1) != 0);
        setFunc(grid, isFunc, 7, 8, ((fmt >>> 8) & 1) != 0);
        for (int i = 9; i < 15; i++) setFunc(grid, isFunc, 14 - i, 8, ((fmt >>> i) & 1) != 0);

        for (int i = 0; i < 8; i++) setFunc(grid, isFunc, size - 1 - i, 8, ((fmt >>> i) & 1) != 0);
        for (int i = 8; i < 15; i++) setFunc(grid, isFunc, 8, size - 15 + i, ((fmt >>> i) & 1) != 0);

        return grid;
    }

    private static void drawFinder(boolean[][] grid, boolean[][] isFunc, int x0, int y0) {
        int size = grid.length;
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int x = x0 + dx, y = y0 + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                boolean dark = dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6
                        && (dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4));
                setFunc(grid, isFunc, x, y, dark);
            }
        }
    }

    private static void setFunc(boolean[][] grid, boolean[][] isFunc, int x, int y, boolean dark) {
        grid[y][x] = dark;
        isFunc[y][x] = true;
    }

    private static int appendBits(byte[] buf, int bitPos, int val, int count) {
        for (int i = count - 1; i >= 0; i--) {
            if (((val >>> i) & 1) != 0) {
                buf[bitPos >>> 3] |= (byte) (1 << (7 - (bitPos & 7)));
            }
            bitPos++;
        }
        return bitPos;
    }

    private static byte[] reedSolomon(byte[] data, int degree) {
        byte[] gen = new byte[degree];
        gen[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                gen[j] = (byte) gfMul(gen[j] & 0xFF, root);
                if (j + 1 < degree) gen[j] ^= gen[j + 1];
            }
            root = gfMul(root, 0x02);
        }
        byte[] rem = new byte[degree];
        for (byte b : data) {
            int factor = (b ^ rem[0]) & 0xFF;
            System.arraycopy(rem, 1, rem, 0, degree - 1);
            rem[degree - 1] = 0;
            for (int j = 0; j < degree; j++) {
                rem[j] ^= (byte) gfMul(gen[j] & 0xFF, factor);
            }
        }
        return rem;
    }

    private static int gfMul(int a, int b) {
        int r = 0;
        for (int i = 7; i >= 0; i--) {
            r = (r << 1) ^ ((r >>> 7) * 0x11D);
            if (((b >>> i) & 1) != 0) r ^= a;
        }
        return r & 0xFF;
    }
}

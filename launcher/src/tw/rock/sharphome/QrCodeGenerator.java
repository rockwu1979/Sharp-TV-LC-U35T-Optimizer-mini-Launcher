package tw.rock.sharphome;

import java.nio.charset.StandardCharsets;

/**
 * Zero-dependency offline ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level M).
 * Automatically selects Version 3 (29x29, up to 42 UTF-8 bytes) or Version 4 (33x33, up to 62 UTF-8 bytes),
 * evaluates all 8 standard masks with ISO penalty scoring, and renders a crisp inline SVG path
 * with standard 4-module quiet zone.
 */
public final class QrCodeGenerator {
    private QrCodeGenerator() {}

    // Format info 15-bit BCH strings for ECC Level M (indicator 00) and masks 0..7 (already XORed with 0x5412)
    private static final int[] FORMAT_INFO_M = {
            0x5412, 0x5125, 0x5E7C, 0x5B4B, 0x45F9, 0x40CE, 0x4F97, 0x4AA0
    };

    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) {
                x ^= 0x11D;
            }
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    /**
     * Generates a boolean QR module matrix (true = dark module, false = light module).
     * Supports up to 62 UTF-8 bytes (Version 3-M <= 42 bytes, Version 4-M <= 62 bytes).
     */
    public static boolean[][] encode(String text) {
        if (text == null) {
            throw new IllegalArgumentException("QR text must not be null");
        }
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        int version;
        int totalDataCodewords;
        int ecPerBlock;
        int numBlocks;

        if (payload.length <= 42) {
            version = 3;
            totalDataCodewords = 44;
            ecPerBlock = 26;
            numBlocks = 1;
        } else if (payload.length <= 62) {
            version = 4;
            totalDataCodewords = 64;
            ecPerBlock = 18;
            numBlocks = 2;
        } else {
            throw new IllegalArgumentException("QR payload too long (" + payload.length + " > 62 bytes)");
        }

        // 1. Build data codeword stream (Byte mode: 0100 + 8-bit length + bytes + terminator + pad)
        byte[] dataCw = new byte[totalDataCodewords];
        BitBuffer bb = new BitBuffer(totalDataCodewords * 8);
        bb.appendBits(0x4, 4); // Byte mode indicator
        bb.appendBits(payload.length, 8);
        for (byte b : payload) {
            bb.appendBits(b & 0xFF, 8);
        }
        int remainingBits = totalDataCodewords * 8 - bb.bitLength;
        bb.appendBits(0, Math.min(4, remainingBits));
        while (bb.bitLength % 8 != 0) {
            bb.appendBits(0, 1);
        }
        int cwIdx = bb.bitLength / 8;
        System.arraycopy(bb.bytes, 0, dataCw, 0, cwIdx);
        boolean togglePad = true;
        while (cwIdx < totalDataCodewords) {
            dataCw[cwIdx++] = (byte) (togglePad ? 0xEC : 0x11);
            togglePad = !togglePad;
        }

        // 2. Split into RS blocks, compute ECC, and interleave
        int blockDataLen = totalDataCodewords / numBlocks;
        byte[][] dataBlocks = new byte[numBlocks][blockDataLen];
        byte[][] ecBlocks = new byte[numBlocks][ecPerBlock];
        int[] genPoly = buildRsGenerator(ecPerBlock);

        for (int b = 0; b < numBlocks; b++) {
            System.arraycopy(dataCw, b * blockDataLen, dataBlocks[b], 0, blockDataLen);
            ecBlocks[b] = computeRsRemainder(dataBlocks[b], genPoly, ecPerBlock);
        }

        byte[] finalCodewords = new byte[totalDataCodewords + numBlocks * ecPerBlock];
        int outPos = 0;
        for (int i = 0; i < blockDataLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                finalCodewords[outPos++] = dataBlocks[b][i];
            }
        }
        for (int i = 0; i < ecPerBlock; i++) {
            for (int b = 0; b < numBlocks; b++) {
                finalCodewords[outPos++] = ecBlocks[b][i];
            }
        }

        // 3. Build function patterns and place data bits
        int size = 17 + 4 * version;
        boolean[][] isFunc = new boolean[size][size];
        boolean[][] base = new boolean[size][size];
        drawFunctionPatterns(base, isFunc, version);
        placeDataBits(base, isFunc, finalCodewords);

        // 4. Evaluate masks 0..7 and choose lowest penalty
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestMatrix = null;

        for (int mask = 0; mask < 8; mask++) {
            boolean[][] cand = applyMaskAndFormat(base, isFunc, mask);
            int penalty = computePenalty(cand);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                bestMatrix = cand;
            }
        }
        return bestMatrix != null ? bestMatrix : applyMaskAndFormat(base, isFunc, bestMask);
    }

    /**
     * Renders the QR code into a compact, crisp SVG string with a 4-module white quiet zone.
     */
    public static String toSvg(String text) {
        boolean[][] m = encode(text);
        int size = m.length;
        int quiet = 4;
        int full = size + quiet * 2;
        StringBuilder sb = new StringBuilder(size * size * 2);
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ")
                .append(full).append(' ').append(full)
                .append("\" shape-rendering=\"crispEdges\">")
                .append("<rect width=\"").append(full).append("\" height=\"").append(full)
                .append("\" fill=\"#ffffff\"/>")
                .append("<path fill=\"#000000\" d=\"");
        for (int y = 0; y < size; y++) {
            int x = 0;
            while (x < size) {
                if (!m[y][x]) {
                    x++;
                    continue;
                }
                int runStart = x;
                while (x < size && m[y][x]) {
                    x++;
                }
                int runLen = x - runStart;
                sb.append('M').append(runStart + quiet).append(' ').append(y + quiet)
                        .append('h').append(runLen).append("v1h-").append(runLen).append('z');
            }
        }
        sb.append("\"/></svg>");
        return sb.toString();
    }

    private static void drawFunctionPatterns(boolean[][] m, boolean[][] isFunc, int version) {
        int size = m.length;

        // Finder patterns + separators at top-left, top-right, bottom-left
        drawFinder(m, isFunc, 0, 0);
        drawFinder(m, isFunc, size - 7, 0);
        drawFinder(m, isFunc, 0, size - 7);

        // Alignment pattern (Version 3 -> (22,22), Version 4 -> (26,26))
        int alignCenter = (version == 3) ? 22 : 26;
        drawAlignment(m, isFunc, alignCenter, alignCenter);

        // Timing patterns
        for (int i = 8; i < size - 8; i++) {
            boolean dark = (i % 2 == 0);
            setFunc(m, isFunc, i, 6, dark);
            setFunc(m, isFunc, 6, i, dark);
        }

        // Reserve format info areas around finders + dark module
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                isFunc[8][i] = true;
                isFunc[i][8] = true;
            }
        }
        for (int i = size - 8; i < size; i++) {
            isFunc[8][i] = true;
            isFunc[i][8] = true;
        }
        setFunc(m, isFunc, 8, size - 8, true); // Fixed dark module at (x=8, y=4*ver+9)
    }

    private static void drawFinder(boolean[][] m, boolean[][] isFunc, int left, int top) {
        int size = m.length;
        for (int dy = -1; dy <= 7; dy++) {
            int y = top + dy;
            if (y < 0 || y >= size) continue;
            for (int dx = -1; dx <= 7; dx++) {
                int x = left + dx;
                if (x < 0 || x >= size) continue;
                boolean dark;
                if (dx == -1 || dx == 7 || dy == -1 || dy == 7) {
                    dark = false; // White separator
                } else if (dx == 0 || dx == 6 || dy == 0 || dy == 6) {
                    dark = true;
                } else if (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4) {
                    dark = true;
                } else {
                    dark = false;
                }
                setFunc(m, isFunc, x, y, dark);
            }
        }
    }

    private static void drawAlignment(boolean[][] m, boolean[][] isFunc, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunc(m, isFunc, cx + dx, cy + dy, dist != 1);
            }
        }
    }

    private static void setFunc(boolean[][] m, boolean[][] isFunc, int x, int y, boolean dark) {
        m[y][x] = dark;
        isFunc[y][x] = true;
    }

    private static void placeDataBits(boolean[][] m, boolean[][] isFunc, byte[] codewords) {
        int size = m.length;
        int totalBits = codewords.length * 8;
        int bitIdx = 0;
        boolean upward = true;

        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5; // Skip vertical timing column
            for (int vert = 0; vert < size; vert++) {
                int y = upward ? (size - 1 - vert) : vert;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!isFunc[y][x]) {
                        boolean bit = false;
                        if (bitIdx < totalBits) {
                            int b = codewords[bitIdx >>> 3] & 0xFF;
                            bit = ((b >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        }
                        m[y][x] = bit;
                    }
                }
            }
            upward = !upward;
        }
    }

    private static boolean[][] applyMaskAndFormat(boolean[][] base, boolean[][] isFunc, int mask) {
        int size = base.length;
        boolean[][] out = new boolean[size][size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean v = base[y][x];
                if (!isFunc[y][x] && isMasked(mask, x, y)) {
                    v = !v;
                }
                out[y][x] = v;
            }
        }

        // Write 15-bit format info (bit 14 = MSB placed first at (0,8) and (8,size-1))
        int fmt = FORMAT_INFO_M[mask];
        for (int i = 0; i <= 5; i++) {
            out[8][i] = ((fmt >>> (14 - i)) & 1) != 0;
        }
        out[8][7] = ((fmt >>> (14 - 6)) & 1) != 0;
        out[8][8] = ((fmt >>> (14 - 7)) & 1) != 0;
        out[7][8] = ((fmt >>> (14 - 8)) & 1) != 0;
        for (int i = 9; i < 15; i++) {
            out[14 - i][8] = ((fmt >>> (14 - i)) & 1) != 0;
        }

        // Second copy of format info
        for (int i = 0; i < 7; i++) {
            out[size - 1 - i][8] = ((fmt >>> (14 - i)) & 1) != 0;
        }
        for (int i = 7; i < 15; i++) {
            out[8][size - 15 + i] = ((fmt >>> (14 - i)) & 1) != 0;
        }
        out[size - 8][8] = true; // Dark module
        return out;
    }

    private static boolean isMasked(int mask, int x, int y) {
        switch (mask) {
            case 0: return ((x + y) & 1) == 0;
            case 1: return (y & 1) == 0;
            case 2: return (x % 3) == 0;
            case 3: return ((x + y) % 3) == 0;
            case 4: return (((y / 2) + (x / 3)) & 1) == 0;
            case 5: return ((x * y) % 2) + ((x * y) % 3) == 0;
            case 6: return ((((x * y) % 2) + ((x * y) % 3)) & 1) == 0;
            case 7: return ((((x + y) % 2) + ((x * y) % 3)) & 1) == 0;
            default: return false;
        }
    }

    private static int computePenalty(boolean[][] m) {
        int size = m.length;
        int penalty = 0;

        // Rule 1: 5+ consecutive same-color modules in row or column
        for (int y = 0; y < size; y++) {
            int run = 1;
            for (int x = 1; x < size; x++) {
                if (m[y][x] == m[y][x - 1]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty += 1;
                } else {
                    run = 1;
                }
            }
        }
        for (int x = 0; x < size; x++) {
            int run = 1;
            for (int y = 1; y < size; y++) {
                if (m[y][x] == m[y - 1][x]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty += 1;
                } else {
                    run = 1;
                }
            }
        }

        // Rule 2: 2x2 blocks of same color
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) {
                    penalty += 3;
                }
            }
        }

        // Rule 4: Dark module balance
        int dark = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (m[y][x]) dark++;
            }
        }
        int total = size * size;
        int k = Math.abs(dark * 20 - total * 10) / total;
        penalty += k * 10;
        return penalty;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static int[] buildRsGenerator(int degree) {
        int[] poly = new int[degree + 1];
        poly[0] = 1;
        for (int i = 0; i < degree; i++) {
            int factor = GF_EXP[i];
            for (int j = i + 1; j >= 1; j--) {
                poly[j] = poly[j] ^ gfMul(poly[j - 1], factor);
            }
        }
        return poly;
    }

    private static byte[] computeRsRemainder(byte[] data, int[] genPoly, int ecLen) {
        int[] rem = new int[ecLen];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            if (factor != 0) {
                for (int i = 0; i < ecLen; i++) {
                    rem[i] ^= gfMul(genPoly[i + 1], factor);
                }
            }
        }
        byte[] out = new byte[ecLen];
        for (int i = 0; i < ecLen; i++) {
            out[i] = (byte) rem[i];
        }
        return out;
    }

    private static final class BitBuffer {
        final byte[] bytes;
        int bitLength = 0;

        BitBuffer(int capacityBits) {
            this.bytes = new byte[(capacityBits + 7) / 8];
        }

        void appendBits(int value, int count) {
            for (int i = count - 1; i >= 0; i--) {
                if (((value >>> i) & 1) != 0) {
                    bytes[bitLength >>> 3] |= (byte) (1 << (7 - (bitLength & 7)));
                }
                bitLength++;
            }
        }
    }
}

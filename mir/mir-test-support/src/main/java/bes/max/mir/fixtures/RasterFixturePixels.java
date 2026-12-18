/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.fixtures;

final class RasterFixturePixels {
    private static final int TRANSPARENT = 0x00000000;
    private static final int GRID_INTERVAL = 20;
    private static final int LABEL_LEFT = 58;
    private static final int LABEL_TOP = 20;
    private static final int LABEL_SCALE = 2;

    private static final String[] LABEL = {
            "10001 11111 11110",
            "11011 00100 10001",
            "10101 00100 10001",
            "10001 00100 11110",
            "10001 00100 10100",
            "10001 00100 10010",
            "10001 11111 10001"
    };

    private RasterFixturePixels() {
    }

    static int landscape(int x, int y) {
        if (y >= 44 && x >= 48 - (y - 44) && x < 56 + (y - 44)) {
            return 0xffd5bb8c;
        }
        if (y >= 40) {
            return 0xff4d7947;
        }
        if (y >= 24 && Math.abs(x - 32) <= 2 * (y - 24)) {
            return 0xff426579;
        }
        if (x >= 70 && x < 80 && y >= 9 && y < 19) {
            return 0xfff7d477;
        }
        return 0xff82b9de;
    }

    static int grid(int x, int y) {
        return x % GRID_INTERVAL == 0 || y % GRID_INTERVAL == 0 ? 0xff141414 : 0xfffafafa;
    }

    static int tint(int x, int y) {
        return x >= 48 && x < 80 && y >= 16 && y < 32 ? 0x8040a0ff : TRANSPARENT;
    }

    static int label(int x, int y) {
        int dx = x - LABEL_LEFT;
        int dy = y - LABEL_TOP;
        if (dx < 0 || dy < 0 || dx >= LABEL[0].length() * LABEL_SCALE || dy >= LABEL.length * LABEL_SCALE) {
            return TRANSPARENT;
        }
        return LABEL[dy / LABEL_SCALE].charAt(dx / LABEL_SCALE) == '1' ? 0xff161616 : TRANSPARENT;
    }

    static int sparse(int zoom, int tileX, int x, int y) {
        if (x == y || x + y == 63) {
            return 0xffffffff;
        }
        int blue = tileX % 2 == 0 ? 0x60 : 0xb0;
        return 0xff004800 | ((zoom * 12) << 16) | blue;
    }

    static int dateLine(int x, int tileY, int worldWidth) {
        if (x < 2 || x >= worldWidth - 2) {
            return 0xffff5030;
        }
        return tileY < 32 ? 0xff25778d : 0xff174b67;
    }
}

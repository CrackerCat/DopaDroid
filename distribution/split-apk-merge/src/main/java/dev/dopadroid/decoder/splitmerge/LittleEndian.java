package dev.dopadroid.decoder.splitmerge;

final class LittleEndian {
    private LittleEndian() {
    }

    static int u16(byte[] data, int off) {
        return (data[off] & 0xff) | ((data[off + 1] & 0xff) << 8);
    }

    static int s32(byte[] data, int off) {
        return (data[off] & 0xff)
                | ((data[off + 1] & 0xff) << 8)
                | ((data[off + 2] & 0xff) << 16)
                | ((data[off + 3] & 0xff) << 24);
    }

    static long u32(byte[] data, int off) {
        return s32(data, off) & 0xffffffffL;
    }

    static void putU16(byte[] data, int off, int value) {
        data[off] = (byte) (value & 0xff);
        data[off + 1] = (byte) ((value >>> 8) & 0xff);
    }

    static void putS32(byte[] data, int off, int value) {
        data[off] = (byte) (value & 0xff);
        data[off + 1] = (byte) ((value >>> 8) & 0xff);
        data[off + 2] = (byte) ((value >>> 16) & 0xff);
        data[off + 3] = (byte) ((value >>> 24) & 0xff);
    }

    static void putU16(java.io.ByteArrayOutputStream out, int value) {
        out.write(value & 0xff);
        out.write((value >>> 8) & 0xff);
    }

    static void putS32(java.io.ByteArrayOutputStream out, int value) {
        out.write(value & 0xff);
        out.write((value >>> 8) & 0xff);
        out.write((value >>> 16) & 0xff);
        out.write((value >>> 24) & 0xff);
    }
}

package dev.dopadroid.decoder.splitmerge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * ResStringPool reader/writer (UTF-8 or UTF-16).
 */
final class StringPool {
    static final int RES_STRING_POOL_TYPE = 0x0001;
    static final int UTF8_FLAG = 1 << 8;
    static final int SORTED_FLAG = 1 << 0;

    private final List<String> strings = new ArrayList<String>();
    private final List<byte[]> styles = new ArrayList<byte[]>();
    private boolean utf8;
    private boolean sorted;

    static StringPool parse(byte[] data, int offset) {
        int type = LittleEndian.u16(data, offset);
        if (type != RES_STRING_POOL_TYPE) {
            throw new IllegalArgumentException("Not a string pool chunk at " + offset);
        }
        int headerSize = LittleEndian.u16(data, offset + 2);
        int chunkSize = LittleEndian.s32(data, offset + 4);
        int stringCount = LittleEndian.s32(data, offset + 8);
        int styleCount = LittleEndian.s32(data, offset + 12);
        int flags = LittleEndian.s32(data, offset + 16);
        int stringsStart = LittleEndian.s32(data, offset + 20);
        int stylesStart = LittleEndian.s32(data, offset + 24);

        StringPool pool = new StringPool();
        pool.utf8 = (flags & UTF8_FLAG) != 0;
        pool.sorted = (flags & SORTED_FLAG) != 0;

        int offsetsBase = offset + headerSize;
        for (int i = 0; i < stringCount; i++) {
            int strOff = LittleEndian.s32(data, offsetsBase + i * 4);
            int abs = offset + stringsStart + strOff;
            pool.strings.add(pool.utf8 ? readUtf8(data, abs) : readUtf16(data, abs));
        }
        // styles are preserved as raw spans if present; for XML we usually have none
        if (styleCount > 0 && stylesStart > 0) {
            // Keep empty placeholders; style rewriting is not required for manifest edits.
            for (int i = 0; i < styleCount; i++) {
                pool.styles.add(new byte[0]);
            }
        }
        pool.chunkSizeHint = chunkSize;
        return pool;
    }

    private int chunkSizeHint;

    int size() {
        return strings.size();
    }

    String get(int index) {
        if (index < 0 || index >= strings.size()) {
            return null;
        }
        return strings.get(index);
    }

    int indexOf(String value) {
        if (value == null) {
            return -1;
        }
        for (int i = 0; i < strings.size(); i++) {
            if (value.equals(strings.get(i))) {
                return i;
            }
        }
        return -1;
    }

    int add(String value) {
        if (value == null) {
            value = "";
        }
        int existing = indexOf(value);
        if (existing >= 0) {
            return existing;
        }
        strings.add(value);
        sorted = false;
        return strings.size() - 1;
    }

    byte[] toBytes() {
        // Always write UTF-16 for simplicity and wide tool compatibility.
        boolean writeUtf8 = false;
        int stringCount = strings.size();
        int styleCount = 0;
        int headerSize = 28;
        int offsetsSize = stringCount * 4;
        ByteArrayOutputStream stringData = new ByteArrayOutputStream();
        int[] offsets = new int[stringCount];
        for (int i = 0; i < stringCount; i++) {
            offsets[i] = stringData.size();
            writeUtf16(stringData, strings.get(i));
        }
        // 4-byte align string data
        while ((stringData.size() & 3) != 0) {
            stringData.write(0);
        }
        int stringsStart = headerSize + offsetsSize;
        int chunkSize = stringsStart + stringData.size();
        ByteArrayOutputStream out = new ByteArrayOutputStream(chunkSize);
        LittleEndian.putU16(out, RES_STRING_POOL_TYPE);
        LittleEndian.putU16(out, headerSize);
        LittleEndian.putS32(out, chunkSize);
        LittleEndian.putS32(out, stringCount);
        LittleEndian.putS32(out, styleCount);
        LittleEndian.putS32(out, writeUtf8 ? UTF8_FLAG : 0);
        LittleEndian.putS32(out, stringsStart);
        LittleEndian.putS32(out, 0);
        for (int i = 0; i < stringCount; i++) {
            LittleEndian.putS32(out, offsets[i]);
        }
        try {
            out.write(stringData.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static String readUtf16(byte[] data, int abs) {
        int charCount = LittleEndian.u16(data, abs);
        // high bit means length uses 32-bit form (rare for short strings)
        if ((charCount & 0x8000) != 0) {
            charCount = ((charCount & 0x7fff) << 16) | LittleEndian.u16(data, abs + 2);
            abs += 4;
        } else {
            abs += 2;
        }
        char[] chars = new char[charCount];
        for (int i = 0; i < charCount; i++) {
            chars[i] = (char) LittleEndian.u16(data, abs + i * 2);
        }
        return new String(chars);
    }

    private static String readUtf8(byte[] data, int abs) {
        int charLen = data[abs] & 0xff;
        if ((charLen & 0x80) != 0) {
            charLen = ((charLen & 0x7f) << 8) | (data[abs + 1] & 0xff);
            abs += 2;
        } else {
            abs += 1;
        }
        int byteLen = data[abs] & 0xff;
        if ((byteLen & 0x80) != 0) {
            byteLen = ((byteLen & 0x7f) << 8) | (data[abs + 1] & 0xff);
            abs += 2;
        } else {
            abs += 1;
        }
        return new String(data, abs, byteLen, Charset.forName("UTF-8"));
    }

    private static void writeUtf16(ByteArrayOutputStream out, String s) {
        int len = s.length();
        if (len > 0x7fff) {
            LittleEndian.putU16(out, 0x8000 | ((len >> 16) & 0x7fff));
            LittleEndian.putU16(out, len & 0xffff);
        } else {
            LittleEndian.putU16(out, len);
        }
        for (int i = 0; i < len; i++) {
            LittleEndian.putU16(out, s.charAt(i));
        }
        LittleEndian.putU16(out, 0); // null terminator
    }
}

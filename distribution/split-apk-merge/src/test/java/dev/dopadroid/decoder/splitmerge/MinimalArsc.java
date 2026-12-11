package dev.dopadroid.decoder.splitmerge;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Tiny resources.arsc builders for tests.
 */
final class MinimalArsc {
    private MinimalArsc() {
    }

    static byte[] minimal(String packageName) {
        StringPool global = new StringPool();
        global.add("placeholder");
        byte[] pool = global.toBytes();

        StringPool typePool = new StringPool();
        typePool.add("raw");
        StringPool keyPool = new StringPool();
        keyPool.add("keep");
        byte[] typeBytes = typePool.toBytes();
        byte[] keyBytes = keyPool.toBytes();

        int headerSize = 288;
        int typeOff = headerSize;
        int keyOff = typeOff + typeBytes.length;
        int pkgSize = keyOff + keyBytes.length;
        byte[] pkg = new byte[pkgSize];
        LittleEndian.putU16(pkg, 0, ResourceTableMerger.ArscTable.RES_TABLE_PACKAGE_TYPE);
        LittleEndian.putU16(pkg, 2, headerSize);
        LittleEndian.putS32(pkg, 4, pkgSize);
        LittleEndian.putS32(pkg, 8, 0x7f);
        // package name utf16
        for (int i = 0; i < packageName.length() && i < 127; i++) {
            LittleEndian.putU16(pkg, 12 + i * 2, packageName.charAt(i));
        }
        LittleEndian.putS32(pkg, 268, typeOff);
        LittleEndian.putS32(pkg, 272, 1);
        LittleEndian.putS32(pkg, 276, keyOff);
        LittleEndian.putS32(pkg, 280, 1);
        LittleEndian.putS32(pkg, 284, 0);
        System.arraycopy(typeBytes, 0, pkg, typeOff, typeBytes.length);
        System.arraycopy(keyBytes, 0, pkg, keyOff, keyBytes.length);

        int tableHeader = 12;
        int total = tableHeader + pool.length + pkg.length;
        byte[] out = new byte[total];
        LittleEndian.putU16(out, 0, ResourceTableMerger.ArscTable.RES_TABLE_TYPE);
        LittleEndian.putU16(out, 2, tableHeader);
        LittleEndian.putS32(out, 4, total);
        LittleEndian.putS32(out, 8, 1);
        System.arraycopy(pool, 0, out, tableHeader, pool.length);
        System.arraycopy(pkg, 0, out, tableHeader + pool.length, pkg.length);
        return out;
    }

    /** One entry value: either a string or a reference to another resource id. */
    static final class Value {
        final int dataType;
        final String string;
        final int ref;

        private Value(int dataType, String string, int ref) {
            this.dataType = dataType;
            this.string = string;
            this.ref = ref;
        }

        static Value string(String s) {
            return new Value(0x03, s, 0);
        }

        static Value reference(int id) {
            return new Value(0x01, null, id);
        }
    }

    /** One type (e.g. "xml") with one default configuration listing entries 0..n-1. */
    static final class Type {
        final String name;
        final List<String> keys = new ArrayList<String>();
        final List<Value> values = new ArrayList<Value>();

        Type(String name) {
            this.name = name;
        }

        Type add(String key, Value v) {
            keys.add(key);
            values.add(v);
            return this;
        }
    }

    static int resId(int typeId, int entry) {
        return 0x7f000000 | (typeId << 16) | entry;
    }

    /**
     * Builds a resources.arsc with package id 0x7f and the given types
     * (type ids are assigned 1..n in order).
     */
    static byte[] withTypes(String packageName, Type... types) {
        StringPool global = new StringPool();
        StringPool typePool = new StringPool();
        StringPool keyPool = new StringPool();
        for (Type t : types) {
            typePool.add(t.name);
            for (int i = 0; i < t.keys.size(); i++) {
                keyPool.add(t.keys.get(i));
                if (t.values.get(i).string != null) {
                    global.add(t.values.get(i).string);
                }
            }
        }
        byte[] pool = global.toBytes();
        byte[] typeBytes = typePool.toBytes();
        byte[] keyBytes = keyPool.toBytes();

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int ti = 0; ti < types.length; ti++) {
            Type t = types[ti];
            int typeId = ti + 1;
            int n = t.keys.size();
            // type spec
            byte[] spec = new byte[16 + n * 4];
            LittleEndian.putU16(spec, 0, ResourceTableMerger.ArscTable.RES_TABLE_TYPE_SPEC_TYPE);
            LittleEndian.putU16(spec, 2, 16);
            LittleEndian.putS32(spec, 4, spec.length);
            spec[8] = (byte) typeId;
            LittleEndian.putS32(spec, 12, n);
            body.write(spec, 0, spec.length);

            // type (default config, 64-byte config block)
            int configSize = 64;
            int headerSize = 20 + configSize;
            int entriesStart = headerSize + n * 4;
            int entryLen = 16;
            byte[] tc = new byte[entriesStart + n * entryLen];
            LittleEndian.putU16(tc, 0, ResourceTableMerger.ArscTable.RES_TABLE_TYPE_TYPE);
            LittleEndian.putU16(tc, 2, headerSize);
            LittleEndian.putS32(tc, 4, tc.length);
            tc[8] = (byte) typeId;
            LittleEndian.putS32(tc, 12, n);
            LittleEndian.putS32(tc, 16, entriesStart);
            LittleEndian.putS32(tc, 20, configSize);
            for (int i = 0; i < n; i++) {
                LittleEndian.putS32(tc, headerSize + i * 4, i * entryLen);
                int e = entriesStart + i * entryLen;
                LittleEndian.putU16(tc, e, 8); // entry size
                LittleEndian.putU16(tc, e + 2, 0); // flags
                LittleEndian.putS32(tc, e + 4, keyPool.indexOf(t.keys.get(i)));
                Value v = t.values.get(i);
                LittleEndian.putU16(tc, e + 8, 8); // Res_value size
                tc[e + 10] = 0;
                tc[e + 11] = (byte) v.dataType;
                int data = v.dataType == 0x03 ? global.indexOf(v.string) : v.ref;
                LittleEndian.putS32(tc, e + 12, data);
            }
            body.write(tc, 0, tc.length);
        }
        byte[] bodyBytes = body.toByteArray();

        int headerSize = 288;
        int typeOff = headerSize;
        int keyOff = typeOff + typeBytes.length;
        int pkgSize = keyOff + keyBytes.length + bodyBytes.length;
        byte[] pkg = new byte[pkgSize];
        LittleEndian.putU16(pkg, 0, ResourceTableMerger.ArscTable.RES_TABLE_PACKAGE_TYPE);
        LittleEndian.putU16(pkg, 2, headerSize);
        LittleEndian.putS32(pkg, 4, pkgSize);
        LittleEndian.putS32(pkg, 8, 0x7f);
        for (int i = 0; i < packageName.length() && i < 127; i++) {
            LittleEndian.putU16(pkg, 12 + i * 2, packageName.charAt(i));
        }
        LittleEndian.putS32(pkg, 268, typeOff);
        LittleEndian.putS32(pkg, 272, typePool.size());
        LittleEndian.putS32(pkg, 276, keyOff);
        LittleEndian.putS32(pkg, 280, keyPool.size());
        LittleEndian.putS32(pkg, 284, 0);
        System.arraycopy(typeBytes, 0, pkg, typeOff, typeBytes.length);
        System.arraycopy(keyBytes, 0, pkg, keyOff, keyBytes.length);
        System.arraycopy(bodyBytes, 0, pkg, keyOff + keyBytes.length, bodyBytes.length);

        int tableHeader = 12;
        int total = tableHeader + pool.length + pkg.length;
        byte[] out = new byte[total];
        LittleEndian.putU16(out, 0, ResourceTableMerger.ArscTable.RES_TABLE_TYPE);
        LittleEndian.putU16(out, 2, tableHeader);
        LittleEndian.putS32(out, 4, total);
        LittleEndian.putS32(out, 8, 1);
        System.arraycopy(pool, 0, out, tableHeader, pool.length);
        System.arraycopy(pkg, 0, out, tableHeader + pool.length, pkg.length);
        return out;
    }
}

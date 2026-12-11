package dev.dopadroid.decoder.splitmerge;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Merges {@code resources.arsc} tables from split APKs into the base table.
 * <p>
 * Supported now:
 * <ul>
 *   <li>Keep base when the split has no table</li>
 *   <li>Reject mismatched package ids</li>
 *   <li>Append type configurations that are missing in base (density / locale splits)</li>
 *   <li>OR entry presence flags; keep non-empty base entries when both define the same slot</li>
 * </ul>
 * Global / type / key string pools are remapped for newly added configs.
 * Library / overlayable / staged-alias chunks from splits are ignored (base kept).
 */
final class ResourceTableMerger {

    private ResourceTableMerger() {
    }

    static byte[] merge(byte[] baseTable, byte[] splitTable) throws SplitApkMergeException {
        if (splitTable == null || splitTable.length == 0) {
            return baseTable;
        }
        if (baseTable == null || baseTable.length == 0) {
            return splitTable;
        }
        ArscTable base;
        ArscTable split;
        try {
            base = ArscTable.parse(baseTable);
            split = ArscTable.parse(splitTable);
        } catch (RuntimeException e) {
            throw new SplitApkMergeException(
                    "Failed to parse resources.arsc for merge: " + e.getMessage(), e);
        }
        base.mergeFrom(split);
        return base.toBytes();
    }

    static final int TYPE_NULL = 0x00;
    static final int TYPE_REFERENCE = 0x01;
    static final int TYPE_STRING = 0x03;
    static final int TYPE_DYNAMIC_REFERENCE = 0x07;

    private static final int ENTRY_FLAG_COMPLEX = 0x0001;
    private static final int ENTRY_FLAG_COMPACT = 0x0008;
    private static final int MAX_REFERENCE_DEPTH = 8;

    /**
     * Read-only lookup: resolves {@code resId} in {@code tableBytes} to the file paths it
     * points at. All configurations of the entry are inspected (default first), and
     * reference / dynamic-reference values are followed (bounded depth, cycle-safe).
     * Only string values that look like packaged file paths ({@code res/...}) are returned.
     * Returns an empty set if the table cannot be parsed or nothing resolves.
     */
    static java.util.Set<String> findResourceFilePaths(byte[] tableBytes, int resId) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        if (tableBytes == null || tableBytes.length < 12 || resId == 0) {
            return out;
        }
        ArscTable table;
        try {
            table = ArscTable.parse(tableBytes);
        } catch (RuntimeException e) {
            return out;
        }
        collectFilePaths(table, resId, out, new java.util.HashSet<Integer>(), 0);
        return out;
    }

    private static void collectFilePaths(ArscTable table, int resId, java.util.Set<String> out,
                                         java.util.Set<Integer> visiting, int depth) {
        if (depth > MAX_REFERENCE_DEPTH || !visiting.add(Integer.valueOf(resId))) {
            return;
        }
        try {
            int pkgId = (resId >>> 24) & 0xff;
            int typeId = (resId >>> 16) & 0xff;
            int entryIndex = resId & 0xffff;
            for (Package pkg : table.packages) {
                if (pkg.id != pkgId) {
                    continue;
                }
                TypeBag bag = pkg.types.get(Integer.valueOf(typeId));
                if (bag == null && pkg.typeIdOffset != 0) {
                    // shared-library style offset: stored type id = typeId - offset
                    bag = pkg.types.get(Integer.valueOf(typeId - pkg.typeIdOffset));
                }
                if (bag == null) {
                    continue;
                }
                for (TypeConfig cfg : orderedDefaultFirst(bag.configs)) {
                    int[] value = cfg.readSimpleValue(entryIndex);
                    if (value == null) {
                        continue;
                    }
                    int dataType = value[0];
                    int data = value[1];
                    if (dataType == TYPE_STRING) {
                        String s = table.globalStrings.get(data);
                        if (s != null && s.startsWith("res/")) {
                            out.add(s);
                        }
                    } else if (dataType == TYPE_REFERENCE || dataType == TYPE_DYNAMIC_REFERENCE) {
                        if (data != 0 && data != resId) {
                            collectFilePaths(table, data, out, visiting, depth + 1);
                        }
                    }
                }
            }
        } finally {
            visiting.remove(Integer.valueOf(resId));
        }
    }

    private static List<TypeConfig> orderedDefaultFirst(List<TypeConfig> configs) {
        List<TypeConfig> ordered = new ArrayList<TypeConfig>();
        for (TypeConfig c : configs) {
            if (c.isDefaultConfig()) {
                ordered.add(c);
            }
        }
        for (TypeConfig c : configs) {
            if (!c.isDefaultConfig()) {
                ordered.add(c);
            }
        }
        return ordered;
    }

    /**
     * Minimal ARSC model sufficient for config-oriented split merges.
     */
    static final class ArscTable {
        static final int RES_TABLE_TYPE = 0x0002;
        static final int RES_TABLE_PACKAGE_TYPE = 0x0200;
        static final int RES_TABLE_TYPE_TYPE = 0x0201;
        static final int RES_TABLE_TYPE_SPEC_TYPE = 0x0202;

        StringPool globalStrings;
        final List<Package> packages = new ArrayList<Package>();
        /** Unknown trailing chunks preserved from base only. */
        final List<byte[]> trailingChunks = new ArrayList<byte[]>();

        static ArscTable parse(byte[] data) {
            int type = LittleEndian.u16(data, 0);
            if (type != RES_TABLE_TYPE) {
                throw new IllegalArgumentException("Not a resources.arsc table");
            }
            int headerSize = LittleEndian.u16(data, 2);
            int chunkSize = LittleEndian.s32(data, 4);
            int packageCount = LittleEndian.s32(data, 8);
            ArscTable table = new ArscTable();
            int offset = headerSize;
            if (offset + 8 <= data.length) {
                int t = LittleEndian.u16(data, offset);
                if (t == StringPool.RES_STRING_POOL_TYPE) {
                    table.globalStrings = StringPool.parse(data, offset);
                    int size = LittleEndian.s32(data, offset + 4);
                    offset += size;
                }
            }
            if (table.globalStrings == null) {
                table.globalStrings = new StringPool();
            }
            while (offset + 8 <= Math.min(chunkSize, data.length)
                    && table.packages.size() < packageCount) {
                int t = LittleEndian.u16(data, offset);
                int size = LittleEndian.s32(data, offset + 4);
                if (size < 8 || offset + size > data.length) {
                    break;
                }
                if (t == RES_TABLE_PACKAGE_TYPE) {
                    table.packages.add(Package.parse(data, offset));
                } else {
                    table.trailingChunks.add(Arrays.copyOfRange(data, offset, offset + size));
                }
                offset += size;
            }
            while (offset + 8 <= Math.min(chunkSize, data.length)) {
                int size = LittleEndian.s32(data, offset + 4);
                if (size < 8 || offset + size > data.length) {
                    break;
                }
                table.trailingChunks.add(Arrays.copyOfRange(data, offset, offset + size));
                offset += size;
            }
            return table;
        }

        void mergeFrom(ArscTable other) throws SplitApkMergeException {
            Map<Integer, Package> byId = new LinkedHashMap<Integer, Package>();
            for (Package p : packages) {
                byId.put(Integer.valueOf(p.id), p);
            }
            for (Package incoming : other.packages) {
                Package exist = byId.get(Integer.valueOf(incoming.id));
                if (exist == null) {
                    // New package id — copy with global string remap
                    packages.add(incoming.remapGlobalStrings(other.globalStrings, this.globalStrings));
                    byId.put(Integer.valueOf(incoming.id), packages.get(packages.size() - 1));
                } else {
                    if (exist.id != incoming.id) {
                        throw new SplitApkMergeException(
                                "Package id mismatch in resources.arsc: "
                                        + exist.id + " vs " + incoming.id);
                    }
                    exist.mergeFrom(incoming, other.globalStrings, this.globalStrings);
                }
            }
        }

        byte[] toBytes() {
            List<byte[]> packageBytes = new ArrayList<byte[]>();
            for (Package p : packages) {
                packageBytes.add(p.toBytes());
            }
            byte[] pool = globalStrings.toBytes();
            int headerSize = 12;
            int total = headerSize + pool.length;
            for (byte[] pb : packageBytes) {
                total += pb.length;
            }
            for (byte[] t : trailingChunks) {
                total += t.length;
            }
            byte[] out = new byte[total];
            LittleEndian.putU16(out, 0, RES_TABLE_TYPE);
            LittleEndian.putU16(out, 2, headerSize);
            LittleEndian.putS32(out, 4, total);
            LittleEndian.putS32(out, 8, packages.size());
            int off = headerSize;
            System.arraycopy(pool, 0, out, off, pool.length);
            off += pool.length;
            for (byte[] pb : packageBytes) {
                System.arraycopy(pb, 0, out, off, pb.length);
                off += pb.length;
            }
            for (byte[] t : trailingChunks) {
                System.arraycopy(t, 0, out, off, t.length);
                off += t.length;
            }
            return out;
        }
    }

    static final class Package {
        int id;
        String name;
        StringPool typeStrings;
        StringPool keyStrings;
        int typeIdOffset;
        /** typeId (1-based) -> TypeBag */
        final Map<Integer, TypeBag> types = new LinkedHashMap<Integer, TypeBag>();
        final List<byte[]> otherChunks = new ArrayList<byte[]>();

        static Package parse(byte[] data, int offset) {
            int headerSize = LittleEndian.u16(data, offset + 2);
            int chunkSize = LittleEndian.s32(data, offset + 4);
            Package pkg = new Package();
            pkg.id = LittleEndian.s32(data, offset + 8);
            pkg.name = readPackageName(data, offset + 12);
            int typeStringsOff = LittleEndian.s32(data, offset + 268);
            int lastPublicType = LittleEndian.s32(data, offset + 272);
            int keyStringsOff = LittleEndian.s32(data, offset + 276);
            int lastPublicKey = LittleEndian.s32(data, offset + 280);
            if (headerSize >= 288) {
                pkg.typeIdOffset = LittleEndian.s32(data, offset + 284);
            }
            if (typeStringsOff > 0) {
                pkg.typeStrings = StringPool.parse(data, offset + typeStringsOff);
            } else {
                pkg.typeStrings = new StringPool();
            }
            if (keyStringsOff > 0) {
                pkg.keyStrings = StringPool.parse(data, offset + keyStringsOff);
            } else {
                pkg.keyStrings = new StringPool();
            }
            // Walk remaining chunks inside package
            int pos = offset + headerSize;
            int end = offset + chunkSize;
            // Skip string pools if they sit after header
            while (pos + 8 <= end) {
                int t = LittleEndian.u16(data, pos);
                int size = LittleEndian.s32(data, pos + 4);
                if (size < 8 || pos + size > end) {
                    break;
                }
                if (t == StringPool.RES_STRING_POOL_TYPE) {
                    // already parsed via offsets
                    pos += size;
                    continue;
                }
                if (t == ArscTable.RES_TABLE_TYPE_SPEC_TYPE) {
                    TypeSpec spec = TypeSpec.parse(data, pos);
                    TypeBag bag = pkg.types.get(Integer.valueOf(spec.typeId));
                    if (bag == null) {
                        bag = new TypeBag();
                        bag.typeId = spec.typeId;
                        pkg.types.put(Integer.valueOf(spec.typeId), bag);
                    }
                    bag.spec = spec;
                } else if (t == ArscTable.RES_TABLE_TYPE_TYPE) {
                    TypeConfig cfg = TypeConfig.parse(data, pos);
                    TypeBag bag = pkg.types.get(Integer.valueOf(cfg.typeId));
                    if (bag == null) {
                        bag = new TypeBag();
                        bag.typeId = cfg.typeId;
                        pkg.types.put(Integer.valueOf(cfg.typeId), bag);
                    }
                    bag.configs.add(cfg);
                } else {
                    pkg.otherChunks.add(Arrays.copyOfRange(data, pos, pos + size));
                }
                pos += size;
            }
            return pkg;
        }

        void mergeFrom(Package incoming, StringPool inGlobal, StringPool outGlobal)
                throws SplitApkMergeException {
            if (this.id != incoming.id) {
                throw new SplitApkMergeException(
                        "Package id mismatch: " + this.id + " != " + incoming.id);
            }
            // Merge type/key string pools (append missing)
            int[] typeRemap = mergePool(this.typeStrings, incoming.typeStrings);
            int[] keyRemap = mergePool(this.keyStrings, incoming.keyStrings);

            for (Map.Entry<Integer, TypeBag> e : incoming.types.entrySet()) {
                TypeBag inBag = e.getValue();
                TypeBag bag = this.types.get(e.getKey());
                if (bag == null) {
                    bag = new TypeBag();
                    bag.typeId = inBag.typeId;
                    if (inBag.spec != null) {
                        bag.spec = inBag.spec.copy();
                    }
                    this.types.put(e.getKey(), bag);
                } else if (inBag.spec != null) {
                    if (bag.spec == null) {
                        bag.spec = inBag.spec.copy();
                    } else {
                        bag.spec.mergeFlags(inBag.spec);
                    }
                }
                for (TypeConfig cfg : inBag.configs) {
                    TypeConfig existing = bag.findConfig(cfg.configBytes);
                    TypeConfig remapped = cfg.remap(inGlobal, outGlobal, keyRemap);
                    if (existing == null) {
                        bag.configs.add(remapped);
                    } else {
                        existing.mergeEntriesKeepBase(remapped);
                    }
                }
            }
        }

        Package remapGlobalStrings(StringPool inGlobal, StringPool outGlobal) {
            // Deep copy via bytes round-trip is heavy; for new packages remap configs.
            Package copy = new Package();
            copy.id = this.id;
            copy.name = this.name;
            copy.typeIdOffset = this.typeIdOffset;
            copy.typeStrings = clonePool(this.typeStrings);
            copy.keyStrings = clonePool(this.keyStrings);
            copy.otherChunks.addAll(this.otherChunks);
            int[] identityKey = identity(copy.keyStrings.size());
            for (Map.Entry<Integer, TypeBag> e : types.entrySet()) {
                TypeBag src = e.getValue();
                TypeBag bag = new TypeBag();
                bag.typeId = src.typeId;
                if (src.spec != null) {
                    bag.spec = src.spec.copy();
                }
                for (TypeConfig cfg : src.configs) {
                    bag.configs.add(cfg.remap(inGlobal, outGlobal, identityKey));
                }
                copy.types.put(e.getKey(), bag);
            }
            return copy;
        }

        private static StringPool clonePool(StringPool src) {
            StringPool p = new StringPool();
            for (int i = 0; i < src.size(); i++) {
                p.add(src.get(i));
            }
            return p;
        }

        private static int[] identity(int n) {
            int[] a = new int[n];
            for (int i = 0; i < n; i++) {
                a[i] = i;
            }
            return a;
        }

        private static int[] mergePool(StringPool dest, StringPool src) {
            int[] remap = new int[src.size()];
            for (int i = 0; i < src.size(); i++) {
                remap[i] = dest.add(src.get(i));
            }
            return remap;
        }

        byte[] toBytes() {
            // Build type chunks first
            List<byte[]> body = new ArrayList<byte[]>();
            // We'll place typeStrings then keyStrings right after header, then type chunks.
            byte[] typePool = typeStrings.toBytes();
            byte[] keyPool = keyStrings.toBytes();
            for (TypeBag bag : types.values()) {
                if (bag.spec != null) {
                    body.add(bag.spec.toBytes());
                }
                for (TypeConfig cfg : bag.configs) {
                    body.add(cfg.toBytes());
                }
            }
            body.addAll(otherChunks);

            int headerSize = 288;
            int typeStringsOff = headerSize;
            int keyStringsOff = typeStringsOff + typePool.length;
            int total = keyStringsOff + keyPool.length;
            for (byte[] b : body) {
                total += b.length;
            }
            byte[] out = new byte[total];
            LittleEndian.putU16(out, 0, ArscTable.RES_TABLE_PACKAGE_TYPE);
            LittleEndian.putU16(out, 2, headerSize);
            LittleEndian.putS32(out, 4, total);
            LittleEndian.putS32(out, 8, id);
            writePackageName(out, 12, name);
            LittleEndian.putS32(out, 268, typeStringsOff);
            LittleEndian.putS32(out, 272, typeStrings.size());
            LittleEndian.putS32(out, 276, keyStringsOff);
            LittleEndian.putS32(out, 280, keyStrings.size());
            LittleEndian.putS32(out, 284, typeIdOffset);
            System.arraycopy(typePool, 0, out, typeStringsOff, typePool.length);
            System.arraycopy(keyPool, 0, out, keyStringsOff, keyPool.length);
            int off = keyStringsOff + keyPool.length;
            for (byte[] b : body) {
                System.arraycopy(b, 0, out, off, b.length);
                off += b.length;
            }
            return out;
        }

        private static String readPackageName(byte[] data, int off) {
            char[] chars = new char[128];
            int len = 0;
            for (int i = 0; i < 128; i++) {
                int c = LittleEndian.u16(data, off + i * 2);
                if (c == 0) {
                    break;
                }
                chars[len++] = (char) c;
            }
            return new String(chars, 0, len);
        }

        private static void writePackageName(byte[] out, int off, String name) {
            Arrays.fill(out, off, off + 256, (byte) 0);
            if (name == null) {
                return;
            }
            int n = Math.min(127, name.length());
            for (int i = 0; i < n; i++) {
                LittleEndian.putU16(out, off + i * 2, name.charAt(i));
            }
        }
    }

    static final class TypeBag {
        int typeId;
        TypeSpec spec;
        final List<TypeConfig> configs = new ArrayList<TypeConfig>();

        TypeConfig findConfig(byte[] configBytes) {
            for (TypeConfig c : configs) {
                if (Arrays.equals(c.configBytes, configBytes)) {
                    return c;
                }
            }
            return null;
        }
    }

    static final class TypeSpec {
        int typeId;
        int[] entryFlags;

        static TypeSpec parse(byte[] data, int offset) {
            TypeSpec s = new TypeSpec();
            int headerSize = LittleEndian.u16(data, offset + 2);
            int chunkSize = LittleEndian.s32(data, offset + 4);
            s.typeId = data[offset + 8] & 0xff;
            int entryCount = LittleEndian.s32(data, offset + 12);
            s.entryFlags = new int[entryCount];
            for (int i = 0; i < entryCount; i++) {
                s.entryFlags[i] = LittleEndian.s32(data, offset + headerSize + i * 4);
            }
            return s;
        }

        TypeSpec copy() {
            TypeSpec s = new TypeSpec();
            s.typeId = typeId;
            s.entryFlags = Arrays.copyOf(entryFlags, entryFlags.length);
            return s;
        }

        void mergeFlags(TypeSpec other) {
            int n = Math.max(entryFlags.length, other.entryFlags.length);
            int[] merged = new int[n];
            for (int i = 0; i < n; i++) {
                int a = i < entryFlags.length ? entryFlags[i] : 0;
                int b = i < other.entryFlags.length ? other.entryFlags[i] : 0;
                merged[i] = a | b;
            }
            entryFlags = merged;
        }

        byte[] toBytes() {
            int headerSize = 16;
            int chunkSize = headerSize + entryFlags.length * 4;
            byte[] out = new byte[chunkSize];
            LittleEndian.putU16(out, 0, ArscTable.RES_TABLE_TYPE_SPEC_TYPE);
            LittleEndian.putU16(out, 2, headerSize);
            LittleEndian.putS32(out, 4, chunkSize);
            out[8] = (byte) typeId;
            out[9] = 0;
            out[10] = 0;
            out[11] = 0;
            LittleEndian.putS32(out, 12, entryFlags.length);
            for (int i = 0; i < entryFlags.length; i++) {
                LittleEndian.putS32(out, headerSize + i * 4, entryFlags[i]);
            }
            return out;
        }
    }

    static final class TypeConfig {
        int typeId;
        byte[] configBytes;
        /** per-entry: null means undefined; byte[] is raw entry payload after ResTable_entry header handled inside */
        int entryCount;
        int[] entryOffsets; // -1 undefined
        byte[][] entryData; // raw from ResTable_entry start
        int entriesStart; // original, for reference
        byte[] rawChunk; // if we keep unparsed fallback

        static TypeConfig parse(byte[] data, int offset) {
            TypeConfig c = new TypeConfig();
            int headerSize = LittleEndian.u16(data, offset + 2);
            int chunkSize = LittleEndian.s32(data, offset + 4);
            c.typeId = data[offset + 8] & 0xff;
            c.entryCount = LittleEndian.s32(data, offset + 12);
            c.entriesStart = LittleEndian.s32(data, offset + 16);
            // config structure follows at offset+20, size = headerSize - 20? Actually
            // ResTable_type: header(8)+id(1)+res0(1)+res1(2)+entryCount(4)+entriesStart(4)+config
            // headerSize includes config.
            int configSize = headerSize - 20;
            if (configSize < 0) {
                configSize = 0;
            }
            c.configBytes = Arrays.copyOfRange(data, offset + 20, offset + 20 + configSize);
            // Normalize config size field if present
            if (c.configBytes.length >= 4) {
                // ok
            }
            c.entryOffsets = new int[c.entryCount];
            c.entryData = new byte[c.entryCount][];
            int offsetsOff = offset + headerSize;
            for (int i = 0; i < c.entryCount; i++) {
                int eoff = LittleEndian.s32(data, offsetsOff + i * 4);
                c.entryOffsets[i] = eoff;
            }
            int entriesBase = offset + c.entriesStart;
            for (int i = 0; i < c.entryCount; i++) {
                int eoff = c.entryOffsets[i];
                if (eoff < 0) {
                    c.entryData[i] = null;
                    continue;
                }
                int abs = entriesBase + eoff;
                if (abs + 8 > offset + chunkSize) {
                    c.entryData[i] = null;
                    continue;
                }
                int entrySize = LittleEndian.u16(data, abs);
                int flags = LittleEndian.u16(data, abs + 2);
                int end;
                if ((flags & 0x0001) != 0) {
                    // complex: map entry count at abs+12? ResTable_map_entry: size, flags, key, parent, count
                    int count = LittleEndian.s32(data, abs + 12);
                    end = abs + entrySize + count * 12;
                } else {
                    // simple: ResTable_entry + Res_value (8)
                    end = abs + entrySize + 8;
                }
                if (end > offset + chunkSize) {
                    end = offset + chunkSize;
                }
                c.entryData[i] = Arrays.copyOfRange(data, abs, end);
            }
            return c;
        }

        /** True if this configuration is the default (empty) configuration. */
        boolean isDefaultConfig() {
            if (configBytes == null) {
                return true;
            }
            // First 4 bytes are the config size; the rest are qualifiers.
            for (int i = 4; i < configBytes.length; i++) {
                if (configBytes[i] != 0) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Reads the simple (non-bag) value of entry {@code index}.
         *
         * @return {dataType, data} or null if undefined / complex / malformed.
         */
        int[] readSimpleValue(int index) {
            if (index < 0 || index >= entryCount || entryData == null) {
                return null;
            }
            byte[] e = entryData[index];
            if (e == null || e.length < 8) {
                return null;
            }
            int flags = LittleEndian.u16(e, 2);
            if ((flags & ENTRY_FLAG_COMPLEX) != 0) {
                return null;
            }
            if ((flags & ENTRY_FLAG_COMPACT) != 0) {
                // Compact: u16 key, u8 flags, u8 dataType, u32 data
                return new int[]{e[3] & 0xff, LittleEndian.s32(e, 4)};
            }
            int size = LittleEndian.u16(e, 0);
            if (size < 8 || size + 8 > e.length) {
                return null;
            }
            // Res_value: u16 size, u8 res0, u8 dataType, u32 data
            return new int[]{e[size + 3] & 0xff, LittleEndian.s32(e, size + 4)};
        }

        TypeConfig remap(StringPool inGlobal, StringPool outGlobal, int[] keyRemap) {
            TypeConfig c = new TypeConfig();
            c.typeId = typeId;
            c.configBytes = Arrays.copyOf(configBytes, configBytes.length);
            c.entryCount = entryCount;
            c.entryOffsets = Arrays.copyOf(entryOffsets, entryOffsets.length);
            c.entryData = new byte[entryCount][];
            for (int i = 0; i < entryCount; i++) {
                byte[] src = entryData[i];
                if (src == null) {
                    c.entryData[i] = null;
                    continue;
                }
                byte[] copy = Arrays.copyOf(src, src.length);
                // Remap key index at +4
                if (copy.length >= 8) {
                    int key = LittleEndian.s32(copy, 4);
                    if (key >= 0 && key < keyRemap.length) {
                        LittleEndian.putS32(copy, 4, keyRemap[key]);
                    }
                }
                int flags = copy.length >= 4 ? LittleEndian.u16(copy, 2) : 0;
                int entrySize = copy.length >= 2 ? LittleEndian.u16(copy, 0) : 8;
                if ((flags & 0x0001) == 0) {
                    // simple Res_value at entrySize
                    if (entrySize + 8 <= copy.length) {
                        int dataType = copy[entrySize + 3] & 0xff;
                        if (dataType == 0x03) { // TYPE_STRING
                            int sidx = LittleEndian.s32(copy, entrySize + 4);
                            String s = inGlobal.get(sidx);
                            int nidx = outGlobal.add(s == null ? "" : s);
                            LittleEndian.putS32(copy, entrySize + 4, nidx);
                        }
                    }
                } else {
                    // complex maps: each ResTable_map has name(4)+Res_value(8)
                    if (entrySize + 4 <= copy.length) {
                        int count = LittleEndian.s32(copy, 12);
                        int pos = entrySize;
                        for (int m = 0; m < count; m++) {
                            if (pos + 12 > copy.length) {
                                break;
                            }
                            int dataType = copy[pos + 7] & 0xff;
                            if (dataType == 0x03) {
                                int sidx = LittleEndian.s32(copy, pos + 8);
                                String s = inGlobal.get(sidx);
                                int nidx = outGlobal.add(s == null ? "" : s);
                                LittleEndian.putS32(copy, pos + 8, nidx);
                            }
                            pos += 12;
                        }
                    }
                }
                c.entryData[i] = copy;
            }
            return c;
        }

        void mergeEntriesKeepBase(TypeConfig other) {
            int n = Math.max(entryCount, other.entryCount);
            int[] newOff = new int[n];
            byte[][] newData = new byte[n][];
            Arrays.fill(newOff, -1);
            for (int i = 0; i < n; i++) {
                byte[] base = i < entryCount ? entryData[i] : null;
                byte[] inc = i < other.entryCount ? other.entryData[i] : null;
                if (base != null && base.length > 0) {
                    newData[i] = base;
                    newOff[i] = 0; // recomputed on write
                } else if (inc != null) {
                    newData[i] = inc;
                    newOff[i] = 0;
                } else {
                    newData[i] = null;
                    newOff[i] = -1;
                }
            }
            entryCount = n;
            entryOffsets = newOff;
            entryData = newData;
        }

        byte[] toBytes() {
            // Rebuild offsets + entries
            int configSize = configBytes.length;
            if (configSize < 8) {
                // pad to at least size field
                byte[] padded = new byte[8];
                System.arraycopy(configBytes, 0, padded, 0, configBytes.length);
                LittleEndian.putS32(padded, 0, 8);
                configBytes = padded;
                configSize = 8;
            } else {
                LittleEndian.putS32(configBytes, 0, configSize);
            }
            int headerSize = 20 + configSize;
            // align headerSize to 4
            while ((headerSize & 3) != 0) {
                headerSize++;
            }
            ByteArrayOutputStream entries = new ByteArrayOutputStream();
            int[] offsets = new int[entryCount];
            for (int i = 0; i < entryCount; i++) {
                if (entryData[i] == null) {
                    offsets[i] = -1;
                } else {
                    offsets[i] = entries.size();
                    try {
                        entries.write(entryData[i]);
                        while ((entries.size() & 3) != 0) {
                            entries.write(0);
                        }
                    } catch (java.io.IOException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
            byte[] entryBytes = entries.toByteArray();
            int offsetsSize = entryCount * 4;
            int entriesStart = headerSize + offsetsSize;
            int chunkSize = entriesStart + entryBytes.length;
            byte[] out = new byte[chunkSize];
            LittleEndian.putU16(out, 0, ArscTable.RES_TABLE_TYPE_TYPE);
            LittleEndian.putU16(out, 2, headerSize);
            LittleEndian.putS32(out, 4, chunkSize);
            out[8] = (byte) typeId;
            LittleEndian.putS32(out, 12, entryCount);
            LittleEndian.putS32(out, 16, entriesStart);
            System.arraycopy(configBytes, 0, out, 20, configBytes.length);
            for (int i = 0; i < entryCount; i++) {
                LittleEndian.putS32(out, headerSize + i * 4, offsets[i]);
            }
            System.arraycopy(entryBytes, 0, out, entriesStart, entryBytes.length);
            return out;
        }
    }
}

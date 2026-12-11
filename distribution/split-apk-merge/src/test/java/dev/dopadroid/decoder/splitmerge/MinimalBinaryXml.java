package dev.dopadroid.decoder.splitmerge;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Test/helper builder for tiny binary AndroidManifest.xml documents.
 * Package-visible so unit tests in the same package can use it.
 */
final class MinimalBinaryXml {

    private MinimalBinaryXml() {
    }

    static byte[] baseManifest(String packageName, boolean split, boolean withLauncher) {
        return build(packageName, split ? "config.demo" : null, withLauncher, false);
    }

    static byte[] splitManifest(String packageName, String splitName) {
        return build(packageName, splitName, false, true);
    }

    private static byte[] build(String packageName, String splitName, boolean withLauncher,
                                boolean featureHint) {
        // Build via BinaryXmlDocument node APIs by crafting pool + nodes manually through parse roundtrip
        // is hard; instead emit a minimal valid ResXML with string pool and elements.
        List<String> strings = new ArrayList<String>();
        int sManifest = add(strings, "manifest");
        int sPackage = add(strings, "package");
        int sPkgVal = add(strings, packageName);
        int sSplit = add(strings, "split");
        int sSplitVal = splitName == null ? -1 : add(strings, splitName);
        int sApplication = add(strings, "application");
        int sActivity = add(strings, "activity");
        int sName = add(strings, "name");
        int sActVal = add(strings, "com.example.MainActivity");
        int sIntent = add(strings, "intent-filter");
        int sAction = add(strings, "action");
        int sCategory = add(strings, "category");
        int sMain = add(strings, "android.intent.action.MAIN");
        int sLauncher = add(strings, "android.intent.category.LAUNCHER");
        int sAndroidNs = add(strings, "http://schemas.android.com/apk/res/android");
        int sAndroidPrefix = add(strings, "android");

        StringPool pool = new StringPool();
        for (String s : strings) {
            pool.add(s);
        }
        // resource map: index of "name" -> ID_NAME
        int[] resMap = new int[strings.size()];
        resMap[sName] = BinaryXmlDocument.ID_NAME;

        ByteArrayOutputStream nodes = new ByteArrayOutputStream();
        writeNs(nodes, true, sAndroidPrefix, sAndroidNs);
        // <manifest package=... split?=...>
        List<int[]> attrs = new ArrayList<int[]>();
        // ns=-1, name=sPackage, raw=sPkgVal, type=string, data=sPkgVal
        attrs.add(new int[]{-1, sPackage, sPkgVal, BinaryXmlDocument.ATTR_TYPE_STRING, sPkgVal});
        if (sSplitVal >= 0) {
            attrs.add(new int[]{-1, sSplit, sSplitVal, BinaryXmlDocument.ATTR_TYPE_STRING, sSplitVal});
        }
        writeStart(nodes, -1, sManifest, attrs);
        writeStart(nodes, -1, sApplication, new ArrayList<int[]>());
        if (withLauncher) {
            List<int[]> actAttrs = new ArrayList<int[]>();
            actAttrs.add(new int[]{sAndroidNs, sName, sActVal, BinaryXmlDocument.ATTR_TYPE_STRING, sActVal});
            writeStart(nodes, -1, sActivity, actAttrs);
            writeStart(nodes, -1, sIntent, new ArrayList<int[]>());
            List<int[]> actionAttrs = new ArrayList<int[]>();
            actionAttrs.add(new int[]{sAndroidNs, sName, sMain, BinaryXmlDocument.ATTR_TYPE_STRING, sMain});
            writeStart(nodes, -1, sAction, actionAttrs);
            writeEnd(nodes, -1, sAction);
            List<int[]> catAttrs = new ArrayList<int[]>();
            catAttrs.add(new int[]{sAndroidNs, sName, sLauncher, BinaryXmlDocument.ATTR_TYPE_STRING, sLauncher});
            writeStart(nodes, -1, sCategory, catAttrs);
            writeEnd(nodes, -1, sCategory);
            writeEnd(nodes, -1, sIntent);
            writeEnd(nodes, -1, sActivity);
        }
        writeEnd(nodes, -1, sApplication);
        writeEnd(nodes, -1, sManifest);
        writeNs(nodes, false, sAndroidPrefix, sAndroidNs);

        byte[] poolBytes = pool.toBytes();
        byte[] mapBytes = writeMap(resMap);
        byte[] nodeBytes = nodes.toByteArray();
        int header = 8;
        int total = header + poolBytes.length + mapBytes.length + nodeBytes.length;
        byte[] out = new byte[total];
        LittleEndian.putU16(out, 0, BinaryXmlDocument.RES_XML_TYPE);
        LittleEndian.putU16(out, 2, header);
        LittleEndian.putS32(out, 4, total);
        int off = header;
        System.arraycopy(poolBytes, 0, out, off, poolBytes.length);
        off += poolBytes.length;
        System.arraycopy(mapBytes, 0, out, off, mapBytes.length);
        off += mapBytes.length;
        System.arraycopy(nodeBytes, 0, out, off, nodeBytes.length);
        return out;
    }

    /**
     * Base manifest whose application contains
     * {@code <meta-data android:name="com.android.vending.splits" android:resource="@<resId>">}.
     * If {@code splitsResId} is 0, no meta-data is emitted.
     */
    static byte[] baseManifestWithSplitsMetaData(String packageName, int splitsResId) {
        List<String> strings = new ArrayList<String>();
        int sManifest = add(strings, "manifest");
        int sPackage = add(strings, "package");
        int sPkgVal = add(strings, packageName);
        int sApplication = add(strings, "application");
        int sMeta = add(strings, "meta-data");
        int sName = add(strings, "name");
        int sSplits = add(strings, "com.android.vending.splits");
        int sResource = add(strings, "resource");
        int sAndroidNs = add(strings, "http://schemas.android.com/apk/res/android");
        int sAndroidPrefix = add(strings, "android");

        StringPool pool = new StringPool();
        for (String s : strings) {
            pool.add(s);
        }
        int[] resMap = new int[strings.size()];
        resMap[sName] = BinaryXmlDocument.ID_NAME;
        resMap[sResource] = BinaryXmlDocument.ID_RESOURCE;

        ByteArrayOutputStream nodes = new ByteArrayOutputStream();
        writeNs(nodes, true, sAndroidPrefix, sAndroidNs);
        List<int[]> attrs = new ArrayList<int[]>();
        attrs.add(new int[]{-1, sPackage, sPkgVal, BinaryXmlDocument.ATTR_TYPE_STRING, sPkgVal});
        writeStart(nodes, -1, sManifest, attrs);
        writeStart(nodes, -1, sApplication, new ArrayList<int[]>());
        if (splitsResId != 0) {
            List<int[]> meta = new ArrayList<int[]>();
            meta.add(new int[]{sAndroidNs, sName, sSplits, BinaryXmlDocument.ATTR_TYPE_STRING, sSplits});
            meta.add(new int[]{sAndroidNs, sResource, -1, BinaryXmlDocument.ATTR_TYPE_REFERENCE, splitsResId});
            writeStart(nodes, -1, sMeta, meta);
            writeEnd(nodes, -1, sMeta);
        }
        writeEnd(nodes, -1, sApplication);
        writeEnd(nodes, -1, sManifest);
        writeNs(nodes, false, sAndroidPrefix, sAndroidNs);

        byte[] poolBytes = pool.toBytes();
        byte[] mapBytes = writeMap(resMap);
        byte[] nodeBytes = nodes.toByteArray();
        int header = 8;
        int total = header + poolBytes.length + mapBytes.length + nodeBytes.length;
        byte[] out = new byte[total];
        LittleEndian.putU16(out, 0, BinaryXmlDocument.RES_XML_TYPE);
        LittleEndian.putU16(out, 2, header);
        LittleEndian.putS32(out, 4, total);
        int off = header;
        System.arraycopy(poolBytes, 0, out, off, poolBytes.length);
        off += poolBytes.length;
        System.arraycopy(mapBytes, 0, out, off, mapBytes.length);
        off += mapBytes.length;
        System.arraycopy(nodeBytes, 0, out, off, nodeBytes.length);
        return out;
    }

    private static int add(List<String> strings, String s) {
        strings.add(s);
        return strings.size() - 1;
    }

    private static byte[] writeMap(int[] resMap) {
        int header = 8;
        int size = header + resMap.length * 4;
        byte[] out = new byte[size];
        LittleEndian.putU16(out, 0, BinaryXmlDocument.RES_XML_RESOURCE_MAP_TYPE);
        LittleEndian.putU16(out, 2, header);
        LittleEndian.putS32(out, 4, size);
        for (int i = 0; i < resMap.length; i++) {
            LittleEndian.putS32(out, header + i * 4, resMap[i]);
        }
        return out;
    }

    private static void writeNs(ByteArrayOutputStream out, boolean start, int prefix, int uri) {
        byte[] b = new byte[24];
        LittleEndian.putU16(b, 0, start
                ? BinaryXmlDocument.RES_XML_START_NAMESPACE_TYPE
                : BinaryXmlDocument.RES_XML_END_NAMESPACE_TYPE);
        LittleEndian.putU16(b, 2, 16);
        LittleEndian.putS32(b, 4, 24);
        LittleEndian.putS32(b, 8, 1);
        LittleEndian.putS32(b, 12, -1);
        LittleEndian.putS32(b, 16, prefix);
        LittleEndian.putS32(b, 20, uri);
        out.write(b, 0, b.length);
    }

    private static void writeStart(ByteArrayOutputStream out, int ns, int name, List<int[]> attrs) {
        int attrCount = attrs.size();
        int chunkSize = 36 + attrCount * 20;
        byte[] b = new byte[chunkSize];
        LittleEndian.putU16(b, 0, BinaryXmlDocument.RES_XML_START_ELEMENT_TYPE);
        LittleEndian.putU16(b, 2, 16);
        LittleEndian.putS32(b, 4, chunkSize);
        LittleEndian.putS32(b, 8, 1);
        LittleEndian.putS32(b, 12, -1);
        LittleEndian.putS32(b, 16, ns);
        LittleEndian.putS32(b, 20, name);
        LittleEndian.putU16(b, 24, 20);
        LittleEndian.putU16(b, 26, 20);
        LittleEndian.putU16(b, 28, attrCount);
        LittleEndian.putU16(b, 30, 0);
        LittleEndian.putU16(b, 32, 0);
        LittleEndian.putU16(b, 34, 0);
        int off = 36;
        for (int[] a : attrs) {
            LittleEndian.putS32(b, off, a[0]);
            LittleEndian.putS32(b, off + 4, a[1]);
            LittleEndian.putS32(b, off + 8, a[2]);
            LittleEndian.putU16(b, off + 12, 8);
            b[off + 14] = 0;
            b[off + 15] = (byte) a[3];
            LittleEndian.putS32(b, off + 16, a[4]);
            off += 20;
        }
        out.write(b, 0, b.length);
    }

    private static void writeEnd(ByteArrayOutputStream out, int ns, int name) {
        byte[] b = new byte[24];
        LittleEndian.putU16(b, 0, BinaryXmlDocument.RES_XML_END_ELEMENT_TYPE);
        LittleEndian.putU16(b, 2, 16);
        LittleEndian.putS32(b, 4, 24);
        LittleEndian.putS32(b, 8, 1);
        LittleEndian.putS32(b, 12, -1);
        LittleEndian.putS32(b, 16, ns);
        LittleEndian.putS32(b, 20, name);
        out.write(b, 0, b.length);
    }
}

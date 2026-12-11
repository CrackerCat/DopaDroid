package dev.dopadroid.decoder.splitmerge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Editable binary Android XML (ResXML tree). Used for AndroidManifest.xml.
 */
final class BinaryXmlDocument {

    static final int RES_XML_TYPE = 0x0003;
    static final int RES_XML_RESOURCE_MAP_TYPE = 0x0180;
    static final int RES_XML_START_NAMESPACE_TYPE = 0x0100;
    static final int RES_XML_END_NAMESPACE_TYPE = 0x0101;
    static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    static final int RES_XML_END_ELEMENT_TYPE = 0x0103;
    static final int RES_XML_CDATA_TYPE = 0x0104;

    static final int ATTR_TYPE_REFERENCE = 0x01;
    static final int ATTR_TYPE_STRING = 0x03;
    static final int ATTR_TYPE_INT_DEC = 0x10;
    static final int ATTR_TYPE_INT_BOOLEAN = 0x12;

    /** android:name */
    static final int ID_NAME = 0x01010003;
    /** android:resource */
    static final int ID_RESOURCE = 0x01010025;
    /** android:value */
    static final int ID_VALUE = 0x01010024;
    /** android:isSplitRequired */
    static final int ID_IS_SPLIT_REQUIRED = 0x01010591;

    private StringPool stringPool;
    private int[] resourceIds = new int[0];
    private final List<Node> nodes = new ArrayList<Node>();

    static BinaryXmlDocument parse(byte[] data) {
        if (data == null || data.length < 8) {
            throw new IllegalArgumentException("Empty binary XML");
        }
        int type = LittleEndian.u16(data, 0);
        if (type != RES_XML_TYPE) {
            throw new IllegalArgumentException("Not ResXML type: 0x" + Integer.toHexString(type));
        }
        int headerSize = LittleEndian.u16(data, 2);
        int fileSize = LittleEndian.s32(data, 4);
        if (fileSize > data.length) {
            fileSize = data.length;
        }
        BinaryXmlDocument doc = new BinaryXmlDocument();
        int offset = headerSize;
        while (offset + 8 <= fileSize) {
            int chunkType = LittleEndian.u16(data, offset);
            int chunkHeader = LittleEndian.u16(data, offset + 2);
            int chunkSize = LittleEndian.s32(data, offset + 4);
            if (chunkSize < 8 || offset + chunkSize > fileSize) {
                break;
            }
            if (chunkType == StringPool.RES_STRING_POOL_TYPE) {
                doc.stringPool = StringPool.parse(data, offset);
            } else if (chunkType == RES_XML_RESOURCE_MAP_TYPE) {
                int count = (chunkSize - chunkHeader) / 4;
                doc.resourceIds = new int[count];
                for (int i = 0; i < count; i++) {
                    doc.resourceIds[i] = LittleEndian.s32(data, offset + chunkHeader + i * 4);
                }
            } else if (chunkType == RES_XML_START_NAMESPACE_TYPE
                    || chunkType == RES_XML_END_NAMESPACE_TYPE
                    || chunkType == RES_XML_START_ELEMENT_TYPE
                    || chunkType == RES_XML_END_ELEMENT_TYPE
                    || chunkType == RES_XML_CDATA_TYPE) {
                doc.nodes.add(Node.parse(data, offset, chunkType, chunkHeader, chunkSize));
            }
            offset += chunkSize;
        }
        if (doc.stringPool == null) {
            throw new IllegalArgumentException("Binary XML missing string pool");
        }
        return doc;
    }

    StringPool getStringPool() {
        return stringPool;
    }

    List<Node> getNodes() {
        return nodes;
    }

    String stringAt(int index) {
        return stringPool.get(index);
    }

    Element findRootElement() {
        for (Node n : nodes) {
            if (n instanceof Element && ((Element) n).start) {
                return (Element) n;
            }
        }
        return null;
    }

    Element findFirstElement(String name) {
        for (Node n : nodes) {
            if (n instanceof Element) {
                Element e = (Element) n;
                if (e.start && name.equals(e.getName(this))) {
                    return e;
                }
            }
        }
        return null;
    }

    List<Element> listStartElements() {
        List<Element> out = new ArrayList<Element>();
        for (Node n : nodes) {
            if (n instanceof Element && ((Element) n).start) {
                out.add((Element) n);
            }
        }
        return out;
    }

    /**
     * Remove attributes from any start-element by android resource id and/or local name.
     */
    boolean removeAttributes(Set<Integer> resourceIdsToRemove, Set<String> namesToRemove) {
        boolean changed = false;
        for (Node n : nodes) {
            if (!(n instanceof Element)) {
                continue;
            }
            Element e = (Element) n;
            if (!e.start || e.attributes.isEmpty()) {
                continue;
            }
            Iterator<Attribute> it = e.attributes.iterator();
            while (it.hasNext()) {
                Attribute a = it.next();
                String local = a.getName(this);
                int resId = a.resolveResourceId(this);
                boolean match = false;
                if (namesToRemove != null && local != null && namesToRemove.contains(local)) {
                    match = true;
                }
                if (!match && resourceIdsToRemove != null && resId != 0
                        && resourceIdsToRemove.contains(Integer.valueOf(resId))) {
                    match = true;
                }
                if (match) {
                    it.remove();
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * Remove start+end element pairs (and nested content) whose tag matches and
     * optional android:name equals {@code androidName} (null = any).
     */
    boolean removeElementsByTagAndName(String tag, String androidName) {
        boolean changed = false;
        for (int i = 0; i < nodes.size(); ) {
            Node n = nodes.get(i);
            if (!(n instanceof Element)) {
                i++;
                continue;
            }
            Element start = (Element) n;
            if (!start.start || !tag.equals(start.getName(this))) {
                i++;
                continue;
            }
            if (androidName != null) {
                String nameVal = start.getAttributeStringValue(this, ID_NAME, "name");
                if (!androidName.equals(nameVal)) {
                    i++;
                    continue;
                }
            }
            int end = findMatchingEnd(i);
            if (end < 0) {
                i++;
                continue;
            }
            for (int j = end; j >= i; j--) {
                nodes.remove(j);
            }
            changed = true;
            // do not advance i; next node shifted into place
        }
        return changed;
    }

    private int findMatchingEnd(int startIndex) {
        Element start = (Element) nodes.get(startIndex);
        int depth = 0;
        for (int i = startIndex; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            if (!(n instanceof Element)) {
                continue;
            }
            Element e = (Element) n;
            if (e.start) {
                depth++;
            } else {
                depth--;
                if (depth == 0 && e.nameIndex == start.nameIndex && e.nsIndex == start.nsIndex) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Copy named component elements under application (or top-level) from {@code other}.
     * Skips uses-split. Existing android:name values are not duplicated.
     */
    boolean mergeNamedComponentsFrom(BinaryXmlDocument other) {
        boolean changed = false;
        Element baseApp = findFirstElement("application");
        Element otherApp = other.findFirstElement("application");
        Set<String> existing = collectNamedKeys();

        // Top-level named children of <manifest> except application/uses-split
        Element otherManifest = other.findFirstElement("manifest");
        Element baseManifest = findFirstElement("manifest");
        if (otherManifest != null && baseManifest != null) {
            List<ElementSlice> top = other.extractDirectNamedChildren("manifest");
            for (ElementSlice slice : top) {
                String tag = slice.start.getName(other);
                if ("application".equals(tag) || "uses-split".equals(tag)) {
                    continue;
                }
                String key = tag + "\0" + slice.androidName;
                if (existing.contains(key)) {
                    continue;
                }
                insertSliceBeforeApplication(slice, other);
                existing.add(key);
                changed = true;
            }
        }

        if (otherApp != null && baseApp != null) {
            List<ElementSlice> children = other.extractDirectNamedChildren("application");
            for (ElementSlice slice : children) {
                String tag = slice.start.getName(other);
                String key = "application/" + tag + "\0" + slice.androidName;
                if (existing.contains(key) || existing.contains(tag + "\0" + slice.androidName)) {
                    // also check flattened
                }
                String flat = tag + "\0" + slice.androidName;
                if (existing.contains(flat) || existing.contains("application/" + flat)) {
                    continue;
                }
                appendSliceInsideApplication(slice, other);
                existing.add(flat);
                existing.add("application/" + flat);
                changed = true;
            }
        }
        return changed;
    }

    private Set<String> collectNamedKeys() {
        Set<String> keys = new LinkedHashSet<String>();
        String currentParent = null;
        int depthFromManifest = -1;
        for (Node n : nodes) {
            if (!(n instanceof Element)) {
                continue;
            }
            Element e = (Element) n;
            String name = e.getName(this);
            if (e.start) {
                if ("manifest".equals(name)) {
                    depthFromManifest = 0;
                    currentParent = "manifest";
                } else if (depthFromManifest >= 0) {
                    depthFromManifest++;
                    if (depthFromManifest == 1) {
                        currentParent = name;
                    }
                }
                String androidName = e.getAttributeStringValue(this, ID_NAME, "name");
                if (androidName != null) {
                    keys.add(name + "\0" + androidName);
                    if (currentParent != null) {
                        keys.add(currentParent + "/" + name + "\0" + androidName);
                    }
                }
            } else if (depthFromManifest >= 0) {
                depthFromManifest--;
                if (depthFromManifest == 0) {
                    currentParent = "manifest";
                }
            }
        }
        return keys;
    }

    private List<ElementSlice> extractDirectNamedChildren(String parentTag) {
        List<ElementSlice> out = new ArrayList<ElementSlice>();
        int parentDepth = -1;
        int depth = 0;
        Integer childStart = null;
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            if (!(n instanceof Element)) {
                continue;
            }
            Element e = (Element) n;
            if (e.start) {
                if (parentDepth < 0 && parentTag.equals(e.getName(this))) {
                    parentDepth = depth;
                }
                if (parentDepth >= 0 && depth == parentDepth + 1 && childStart == null) {
                    String androidName = e.getAttributeStringValue(this, ID_NAME, "name");
                    if (androidName != null && androidName.length() > 0) {
                        childStart = Integer.valueOf(i);
                    }
                }
                depth++;
            } else {
                depth--;
                if (childStart != null && depth == parentDepth + 1) {
                    int start = childStart.intValue();
                    ElementSlice slice = new ElementSlice();
                    slice.start = (Element) nodes.get(start);
                    slice.androidName = slice.start.getAttributeStringValue(this, ID_NAME, "name");
                    slice.nodes = new ArrayList<Node>();
                    for (int j = start; j <= i; j++) {
                        slice.nodes.add(nodes.get(j));
                    }
                    out.add(slice);
                    childStart = null;
                }
                if (parentDepth >= 0 && depth == parentDepth) {
                    break;
                }
            }
        }
        return out;
    }

    private void insertSliceBeforeApplication(ElementSlice slice, BinaryXmlDocument source) {
        int appIndex = indexOfStartElement("application");
        List<Node> copied = remapSlice(slice, source);
        if (appIndex < 0) {
            nodes.addAll(copied);
        } else {
            nodes.addAll(appIndex, copied);
        }
    }

    private void appendSliceInsideApplication(ElementSlice slice, BinaryXmlDocument source) {
        int appStart = indexOfStartElement("application");
        if (appStart < 0) {
            return;
        }
        int appEnd = findMatchingEnd(appStart);
        if (appEnd < 0) {
            return;
        }
        List<Node> copied = remapSlice(slice, source);
        nodes.addAll(appEnd, copied);
    }

    private int indexOfStartElement(String name) {
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            if (n instanceof Element) {
                Element e = (Element) n;
                if (e.start && name.equals(e.getName(this))) {
                    return i;
                }
            }
        }
        return -1;
    }

    private List<Node> remapSlice(ElementSlice slice, BinaryXmlDocument source) {
        List<Node> copied = new ArrayList<Node>();
        for (Node n : slice.nodes) {
            if (n instanceof Namespace) {
                Namespace ns = (Namespace) n;
                Namespace c = new Namespace();
                c.start = ns.start;
                c.lineNumber = ns.lineNumber;
                c.commentIndex = -1;
                c.prefixIndex = internString(source.stringAt(ns.prefixIndex));
                c.uriIndex = internString(source.stringAt(ns.uriIndex));
                copied.add(c);
            } else if (n instanceof Element) {
                Element e = (Element) n;
                Element c = new Element();
                c.start = e.start;
                c.lineNumber = e.lineNumber;
                c.commentIndex = -1;
                c.nsIndex = e.nsIndex < 0 ? -1 : internString(source.stringAt(e.nsIndex));
                c.nameIndex = internString(source.stringAt(e.nameIndex));
                c.attributeStart = 20;
                c.attributeSize = 20;
                c.idIndex = 0;
                c.classIndex = 0;
                c.styleIndex = 0;
                if (e.start) {
                    for (Attribute a : e.attributes) {
                        Attribute ca = new Attribute();
                        ca.nsIndex = a.nsIndex < 0 ? -1 : internString(source.stringAt(a.nsIndex));
                        ca.nameIndex = internString(source.stringAt(a.nameIndex));
                        if (a.rawValueIndex >= 0) {
                            ca.rawValueIndex = internString(source.stringAt(a.rawValueIndex));
                        } else {
                            ca.rawValueIndex = -1;
                        }
                        ca.size = 8;
                        ca.res0 = 0;
                        ca.dataType = a.dataType;
                        if (a.dataType == ATTR_TYPE_STRING) {
                            ca.data = internString(source.stringAt(a.data));
                        } else {
                            ca.data = a.data;
                        }
                        // keep resource-id mapping if name index falls within map
                        ensureResourceId(ca.nameIndex, a.resolveResourceId(source));
                        c.attributes.add(ca);
                    }
                }
                copied.add(c);
            } else if (n instanceof CData) {
                CData d = (CData) n;
                CData c = new CData();
                c.lineNumber = d.lineNumber;
                c.commentIndex = -1;
                c.dataIndex = d.dataIndex < 0 ? -1 : internString(source.stringAt(d.dataIndex));
                c.typedSize = d.typedSize;
                c.typedRes0 = d.typedRes0;
                c.typedType = d.typedType;
                c.typedData = d.typedData;
                copied.add(c);
            }
        }
        return copied;
    }

    private int internString(String s) {
        if (s == null) {
            return -1;
        }
        return stringPool.add(s);
    }

    private void ensureResourceId(int nameIndex, int resId) {
        if (resId == 0 || nameIndex < 0) {
            return;
        }
        if (nameIndex >= resourceIds.length) {
            int[] grown = new int[nameIndex + 1];
            System.arraycopy(resourceIds, 0, grown, 0, resourceIds.length);
            resourceIds = grown;
        }
        if (resourceIds[nameIndex] == 0) {
            resourceIds[nameIndex] = resId;
        }
    }

    byte[] toBytes() {
        byte[] poolBytes = stringPool.toBytes();
        byte[] mapBytes = writeResourceMap();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try {
            body.write(poolBytes);
            if (mapBytes.length > 0) {
                body.write(mapBytes);
            }
            for (Node n : nodes) {
                body.write(n.toBytes());
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        byte[] bodyBytes = body.toByteArray();
        int headerSize = 8;
        int fileSize = headerSize + bodyBytes.length;
        byte[] out = new byte[fileSize];
        LittleEndian.putU16(out, 0, RES_XML_TYPE);
        LittleEndian.putU16(out, 2, headerSize);
        LittleEndian.putS32(out, 4, fileSize);
        System.arraycopy(bodyBytes, 0, out, headerSize, bodyBytes.length);
        return out;
    }

    private byte[] writeResourceMap() {
        if (resourceIds == null || resourceIds.length == 0) {
            return new byte[0];
        }
        int headerSize = 8;
        int chunkSize = headerSize + resourceIds.length * 4;
        byte[] out = new byte[chunkSize];
        LittleEndian.putU16(out, 0, RES_XML_RESOURCE_MAP_TYPE);
        LittleEndian.putU16(out, 2, headerSize);
        LittleEndian.putS32(out, 4, chunkSize);
        for (int i = 0; i < resourceIds.length; i++) {
            LittleEndian.putS32(out, headerSize + i * 4, resourceIds[i]);
        }
        return out;
    }

    // ---- node model ----

    static abstract class Node {
        int lineNumber;
        int commentIndex = -1;

        abstract byte[] toBytes();

        static Node parse(byte[] data, int offset, int chunkType, int chunkHeader, int chunkSize) {
            if (chunkType == RES_XML_START_NAMESPACE_TYPE || chunkType == RES_XML_END_NAMESPACE_TYPE) {
                Namespace ns = new Namespace();
                ns.start = chunkType == RES_XML_START_NAMESPACE_TYPE;
                ns.lineNumber = LittleEndian.s32(data, offset + 8);
                ns.commentIndex = LittleEndian.s32(data, offset + 12);
                ns.prefixIndex = LittleEndian.s32(data, offset + 16);
                ns.uriIndex = LittleEndian.s32(data, offset + 20);
                return ns;
            }
            if (chunkType == RES_XML_START_ELEMENT_TYPE || chunkType == RES_XML_END_ELEMENT_TYPE) {
                Element e = new Element();
                e.start = chunkType == RES_XML_START_ELEMENT_TYPE;
                e.lineNumber = LittleEndian.s32(data, offset + 8);
                e.commentIndex = LittleEndian.s32(data, offset + 12);
                e.nsIndex = LittleEndian.s32(data, offset + 16);
                e.nameIndex = LittleEndian.s32(data, offset + 20);
                if (e.start) {
                    e.attributeStart = LittleEndian.u16(data, offset + 24);
                    e.attributeSize = LittleEndian.u16(data, offset + 26);
                    int attributeCount = LittleEndian.u16(data, offset + 28);
                    e.idIndex = LittleEndian.u16(data, offset + 30);
                    e.classIndex = LittleEndian.u16(data, offset + 32);
                    e.styleIndex = LittleEndian.u16(data, offset + 34);
                    int attrOff = offset + 8 + e.attributeStart; // relative to lineNumber field start? 
                    // attributeStart is relative to start of EXTENDED (after comment), i.e. offset+16 area.
                    // AOSP: attributeStart counted from beginning of "structured" ext = after line/comment,
                    // so absolute = offset + 16 + attributeStart? Actually header is 16 bytes
                    // (type/headerSize/chunkSize/line/comment) then ns/name (8) then attr header.
                    // Standard layout: chunk starts at offset; bytes 16-19 ns, 20-23 name,
                    // 24-25 attrStart, 26-27 attrSize, 28-29 attrCount, ...
                    // attrStart is typically 20 meaning from start of ns field (offset+16).
                    attrOff = offset + 16 + e.attributeStart;
                    for (int i = 0; i < attributeCount; i++) {
                        int a = attrOff + i * e.attributeSize;
                        Attribute at = new Attribute();
                        at.nsIndex = LittleEndian.s32(data, a);
                        at.nameIndex = LittleEndian.s32(data, a + 4);
                        at.rawValueIndex = LittleEndian.s32(data, a + 8);
                        at.size = LittleEndian.u16(data, a + 12);
                        at.res0 = data[a + 14] & 0xff;
                        at.dataType = data[a + 15] & 0xff;
                        at.data = LittleEndian.s32(data, a + 16);
                        e.attributes.add(at);
                    }
                }
                return e;
            }
            if (chunkType == RES_XML_CDATA_TYPE) {
                CData c = new CData();
                c.lineNumber = LittleEndian.s32(data, offset + 8);
                c.commentIndex = LittleEndian.s32(data, offset + 12);
                c.dataIndex = LittleEndian.s32(data, offset + 16);
                c.typedSize = LittleEndian.u16(data, offset + 20);
                c.typedRes0 = data[offset + 22] & 0xff;
                c.typedType = data[offset + 23] & 0xff;
                c.typedData = LittleEndian.s32(data, offset + 24);
                return c;
            }
            throw new IllegalArgumentException("Unknown XML node 0x" + Integer.toHexString(chunkType));
        }
    }

    static final class Namespace extends Node {
        boolean start;
        int prefixIndex;
        int uriIndex;

        @Override
        byte[] toBytes() {
            byte[] out = new byte[24];
            LittleEndian.putU16(out, 0, start ? RES_XML_START_NAMESPACE_TYPE : RES_XML_END_NAMESPACE_TYPE);
            LittleEndian.putU16(out, 2, 16);
            LittleEndian.putS32(out, 4, 24);
            LittleEndian.putS32(out, 8, lineNumber);
            LittleEndian.putS32(out, 12, commentIndex);
            LittleEndian.putS32(out, 16, prefixIndex);
            LittleEndian.putS32(out, 20, uriIndex);
            return out;
        }
    }

    static final class Element extends Node {
        boolean start;
        int nsIndex;
        int nameIndex;
        int attributeStart = 20;
        int attributeSize = 20;
        int idIndex;
        int classIndex;
        int styleIndex;
        final List<Attribute> attributes = new ArrayList<Attribute>();

        String getName(BinaryXmlDocument doc) {
            return doc.stringAt(nameIndex);
        }

        String getAttributeStringValue(BinaryXmlDocument doc, int resourceId, String localName) {
            for (Attribute a : attributes) {
                if (resourceId != 0 && a.resolveResourceId(doc) == resourceId) {
                    return a.asString(doc);
                }
            }
            for (Attribute a : attributes) {
                if (localName != null && localName.equals(a.getName(doc))) {
                    return a.asString(doc);
                }
            }
            return null;
        }

        /**
         * Finds an attribute by android resource id (from the XML resource map) or,
         * failing that, by local name. Returns the raw attribute so callers can inspect
         * its typed value (dataType / data) instead of the formatted string.
         */
        Attribute findAttribute(BinaryXmlDocument doc, int resourceId, String localName) {
            for (Attribute a : attributes) {
                if (resourceId != 0 && a.resolveResourceId(doc) == resourceId) {
                    return a;
                }
            }
            for (Attribute a : attributes) {
                if (localName != null && localName.equals(a.getName(doc))) {
                    return a;
                }
            }
            return null;
        }

        boolean hasAttributeName(BinaryXmlDocument doc, String localName) {
            for (Attribute a : attributes) {
                if (localName.equals(a.getName(doc))) {
                    return true;
                }
            }
            return false;
        }

        @Override
        byte[] toBytes() {
            if (!start) {
                byte[] out = new byte[24];
                LittleEndian.putU16(out, 0, RES_XML_END_ELEMENT_TYPE);
                LittleEndian.putU16(out, 2, 16);
                LittleEndian.putS32(out, 4, 24);
                LittleEndian.putS32(out, 8, lineNumber);
                LittleEndian.putS32(out, 12, commentIndex);
                LittleEndian.putS32(out, 16, nsIndex);
                LittleEndian.putS32(out, 20, nameIndex);
                return out;
            }
            int attrCount = attributes.size();
            int chunkSize = 36 + attrCount * 20;
            byte[] out = new byte[chunkSize];
            LittleEndian.putU16(out, 0, RES_XML_START_ELEMENT_TYPE);
            LittleEndian.putU16(out, 2, 16);
            LittleEndian.putS32(out, 4, chunkSize);
            LittleEndian.putS32(out, 8, lineNumber);
            LittleEndian.putS32(out, 12, commentIndex);
            LittleEndian.putS32(out, 16, nsIndex);
            LittleEndian.putS32(out, 20, nameIndex);
            LittleEndian.putU16(out, 24, 20); // attributeStart
            LittleEndian.putU16(out, 26, 20); // attributeSize
            LittleEndian.putU16(out, 28, attrCount);
            LittleEndian.putU16(out, 30, idIndex);
            LittleEndian.putU16(out, 32, classIndex);
            LittleEndian.putU16(out, 34, styleIndex);
            int aOff = 36;
            for (Attribute a : attributes) {
                LittleEndian.putS32(out, aOff, a.nsIndex);
                LittleEndian.putS32(out, aOff + 4, a.nameIndex);
                LittleEndian.putS32(out, aOff + 8, a.rawValueIndex);
                LittleEndian.putU16(out, aOff + 12, 8);
                out[aOff + 14] = 0;
                out[aOff + 15] = (byte) a.dataType;
                LittleEndian.putS32(out, aOff + 16, a.data);
                aOff += 20;
            }
            return out;
        }
    }

    static final class Attribute {
        int nsIndex;
        int nameIndex;
        int rawValueIndex;
        int size;
        int res0;
        int dataType;
        int data;

        String getName(BinaryXmlDocument doc) {
            return doc.stringAt(nameIndex);
        }

        int resolveResourceId(BinaryXmlDocument doc) {
            if (nameIndex >= 0 && nameIndex < doc.resourceIds.length) {
                return doc.resourceIds[nameIndex];
            }
            return 0;
        }

        String asString(BinaryXmlDocument doc) {
            if (dataType == ATTR_TYPE_STRING) {
                return doc.stringAt(data);
            }
            if (rawValueIndex >= 0) {
                return doc.stringAt(rawValueIndex);
            }
            if (dataType == ATTR_TYPE_INT_BOOLEAN) {
                return data != 0 ? "true" : "false";
            }
            if (dataType == ATTR_TYPE_REFERENCE) {
                return String.format("@0x%08x", data);
            }
            return String.valueOf(data);
        }
    }

    static final class CData extends Node {
        int dataIndex;
        int typedSize;
        int typedRes0;
        int typedType;
        int typedData;

        @Override
        byte[] toBytes() {
            byte[] out = new byte[28];
            LittleEndian.putU16(out, 0, RES_XML_CDATA_TYPE);
            LittleEndian.putU16(out, 2, 16);
            LittleEndian.putS32(out, 4, 28);
            LittleEndian.putS32(out, 8, lineNumber);
            LittleEndian.putS32(out, 12, commentIndex);
            LittleEndian.putS32(out, 16, dataIndex);
            LittleEndian.putU16(out, 20, typedSize);
            out[22] = (byte) typedRes0;
            out[23] = (byte) typedType;
            LittleEndian.putS32(out, 24, typedData);
            return out;
        }
    }

    static final class ElementSlice {
        Element start;
        String androidName;
        List<Node> nodes;
    }
}

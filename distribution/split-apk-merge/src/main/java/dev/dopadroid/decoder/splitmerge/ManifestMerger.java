package dev.dopadroid.decoder.splitmerge;

import java.util.HashSet;
import java.util.Set;

/**
 * Merges named components from split manifests into the base manifest and
 * removes split-related attributes / meta-data / uses-split.
 */
final class ManifestMerger {

    private ManifestMerger() {
    }

    static byte[] mergeAndSanitize(byte[] baseManifest, Iterable<byte[]> splitManifests)
            throws SplitApkMergeException {
        BinaryXmlDocument base;
        try {
            base = BinaryXmlDocument.parse(baseManifest);
        } catch (RuntimeException e) {
            throw new SplitApkMergeException("Failed to parse base AndroidManifest.xml", e);
        }
        if (splitManifests != null) {
            for (byte[] splitBytes : splitManifests) {
                if (splitBytes == null) {
                    continue;
                }
                BinaryXmlDocument split;
                try {
                    split = BinaryXmlDocument.parse(splitBytes);
                } catch (RuntimeException e) {
                    throw new SplitApkMergeException("Failed to parse split AndroidManifest.xml", e);
                }
                base.mergeNamedComponentsFrom(split);
            }
        }
        sanitize(base);
        return base.toBytes();
    }

    static void sanitize(BinaryXmlDocument doc) {
        Set<String> attrNames = new HashSet<String>();
        attrNames.add("split");
        attrNames.add("requiredSplitTypes");
        attrNames.add("splitTypes");
        attrNames.add("isSplitRequired");
        attrNames.add("isFeatureSplit");
        attrNames.add("isolatedSplits");

        Set<Integer> attrIds = new HashSet<Integer>();
        attrIds.add(Integer.valueOf(BinaryXmlDocument.ID_IS_SPLIT_REQUIRED));
        // known attr ids for splitTypes / requiredSplitTypes (API 33+)
        attrIds.add(Integer.valueOf(0x0101064e)); // requiredSplitTypes
        attrIds.add(Integer.valueOf(0x0101064f)); // splitTypes

        doc.removeAttributes(attrIds, attrNames);

        // Remove uses-split
        doc.removeElementsByTagAndName("uses-split", null);

        // Remove split-related meta-data
        doc.removeElementsByTagAndName("meta-data", "com.android.vending.splits");
        doc.removeElementsByTagAndName("meta-data", "com.android.vending.splits.required");
        doc.removeElementsByTagAndName("meta-data", "com.android.stamp.source");
        doc.removeElementsByTagAndName("meta-data", "com.android.stamp.type");
        doc.removeElementsByTagAndName("meta-data", "com.android.vending.derived.apk.id");
    }

    static final String SPLITS_META_DATA = "com.android.vending.splits";

    /**
     * Locates the splits declaration file(s) the way APKEditor does: find
     * {@code <meta-data android:name="com.android.vending.splits">} in the (pre-sanitize)
     * manifests, read the resource id from {@code android:resource} (or {@code android:value}),
     * and resolve that id through {@code resources.arsc} to the referenced file path(s).
     * <p>
     * The base manifest is checked first, then the split manifests. Returns an empty set if
     * there is no such meta-data, if its value is not a resource reference, or if the
     * reference does not resolve to a {@code res/...} file. Callers must not fall back to
     * file-name heuristics in that case.
     */
    static java.util.Set<String> findSplitsResourcePaths(byte[] baseManifest,
                                                         Iterable<byte[]> splitManifests,
                                                         byte[] arscBytes) {
        java.util.Set<String> paths = new java.util.LinkedHashSet<String>();
        if (arscBytes == null || arscBytes.length == 0) {
            return paths;
        }
        collectSplitsPathsFromManifest(baseManifest, arscBytes, paths);
        if (splitManifests != null) {
            for (byte[] split : splitManifests) {
                collectSplitsPathsFromManifest(split, arscBytes, paths);
            }
        }
        return paths;
    }

    private static void collectSplitsPathsFromManifest(byte[] manifestBytes, byte[] arscBytes,
                                                       java.util.Set<String> out) {
        if (manifestBytes == null || manifestBytes.length == 0) {
            return;
        }
        BinaryXmlDocument doc;
        try {
            doc = BinaryXmlDocument.parse(manifestBytes);
        } catch (RuntimeException ignored) {
            return;
        }
        for (BinaryXmlDocument.Element e : doc.listStartElements()) {
            if (!"meta-data".equals(e.getName(doc))) {
                continue;
            }
            String name = e.getAttributeStringValue(doc, BinaryXmlDocument.ID_NAME, "name");
            if (!SPLITS_META_DATA.equals(name)) {
                continue;
            }
            BinaryXmlDocument.Attribute ref =
                    e.findAttribute(doc, BinaryXmlDocument.ID_RESOURCE, "resource");
            if (ref == null) {
                ref = e.findAttribute(doc, BinaryXmlDocument.ID_VALUE, "value");
            }
            if (ref == null) {
                continue;
            }
            if (ref.dataType == ResourceTableMerger.TYPE_REFERENCE
                    || ref.dataType == ResourceTableMerger.TYPE_DYNAMIC_REFERENCE) {
                out.addAll(ResourceTableMerger.findResourceFilePaths(arscBytes, ref.data));
            } else if (ref.dataType == BinaryXmlDocument.ATTR_TYPE_STRING) {
                // Rare: literal path instead of a reference. Only accept exact res/ paths.
                String literal = doc.stringAt(ref.data);
                if (literal != null && literal.startsWith("res/")) {
                    out.add(literal);
                }
            }
        }
    }
}

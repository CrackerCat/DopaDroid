package dev.dopadroid.decoder.splitmerge;

import java.util.List;

/**
 * Summary extracted from a binary AndroidManifest.xml.
 */
final class ManifestInfo {
    private final String packageName;
    private final boolean split;
    private final boolean hasMainActivity;
    private final byte[] rawBytes;

    private ManifestInfo(String packageName, boolean split, boolean hasMainActivity, byte[] rawBytes) {
        this.packageName = packageName;
        this.split = split;
        this.hasMainActivity = hasMainActivity;
        this.rawBytes = rawBytes;
    }

    static ManifestInfo parse(byte[] manifestBytes) {
        BinaryXmlDocument doc = BinaryXmlDocument.parse(manifestBytes);
        BinaryXmlDocument.Element manifest = doc.findFirstElement("manifest");
        String pkg = null;
        boolean isSplit = false;
        if (manifest != null) {
            pkg = manifest.getAttributeStringValue(doc, 0, "package");
            String splitAttr = manifest.getAttributeStringValue(doc, 0, "split");
            isSplit = splitAttr != null && splitAttr.length() > 0;
            if (!isSplit && manifest.hasAttributeName(doc, "isFeatureSplit")) {
                // feature splits are not base
                String v = manifest.getAttributeStringValue(doc, 0, "isFeatureSplit");
                if ("true".equalsIgnoreCase(v) || "1".equals(v)) {
                    isSplit = true;
                }
            }
        }
        boolean main = hasMainLauncherActivity(doc);
        return new ManifestInfo(pkg, isSplit, main, manifestBytes);
    }

    private static boolean hasMainLauncherActivity(BinaryXmlDocument doc) {
        List<BinaryXmlDocument.Element> elements = doc.listStartElements();
        // Walk looking for activity/activity-alias containing MAIN + LAUNCHER intent-filter
        for (int i = 0; i < elements.size(); i++) {
            BinaryXmlDocument.Element e = elements.get(i);
            String name = e.getName(doc);
            if (!"activity".equals(name) && !"activity-alias".equals(name)) {
                continue;
            }
            if (activityHasMainLauncher(doc, e)) {
                return true;
            }
        }
        return false;
    }

    private static boolean activityHasMainLauncher(BinaryXmlDocument doc, BinaryXmlDocument.Element activityStart) {
        // Search subsequent nodes until this activity ends for intent-filter action/category
        List<BinaryXmlDocument.Node> nodes = doc.getNodes();
        int startIdx = -1;
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i) == activityStart) {
                startIdx = i;
                break;
            }
        }
        if (startIdx < 0) {
            return false;
        }
        int depth = 0;
        boolean inIntent = false;
        boolean hasMain = false;
        boolean hasLauncher = false;
        for (int i = startIdx; i < nodes.size(); i++) {
            BinaryXmlDocument.Node n = nodes.get(i);
            if (!(n instanceof BinaryXmlDocument.Element)) {
                continue;
            }
            BinaryXmlDocument.Element e = (BinaryXmlDocument.Element) n;
            String name = e.getName(doc);
            if (e.start) {
                depth++;
                if (depth == 2 && "intent-filter".equals(name)) {
                    inIntent = true;
                    hasMain = false;
                    hasLauncher = false;
                } else if (inIntent && "action".equals(name)) {
                    String v = e.getAttributeStringValue(doc, BinaryXmlDocument.ID_NAME, "name");
                    if ("android.intent.action.MAIN".equals(v)) {
                        hasMain = true;
                    }
                } else if (inIntent && "category".equals(name)) {
                    String v = e.getAttributeStringValue(doc, BinaryXmlDocument.ID_NAME, "name");
                    if ("android.intent.category.LAUNCHER".equals(v)) {
                        hasLauncher = true;
                    }
                }
            } else {
                if (inIntent && depth == 2 && "intent-filter".equals(name)) {
                    if (hasMain && hasLauncher) {
                        return true;
                    }
                    inIntent = false;
                }
                depth--;
                if (depth == 0) {
                    break;
                }
            }
        }
        return false;
    }

    String getPackageName() {
        return packageName;
    }

    boolean isSplit() {
        return split;
    }

    boolean hasMainActivity() {
        return hasMainActivity;
    }

    byte[] getRawBytes() {
        return rawBytes;
    }
}

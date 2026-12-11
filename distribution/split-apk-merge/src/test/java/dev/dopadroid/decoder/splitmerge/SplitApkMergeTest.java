package dev.dopadroid.decoder.splitmerge;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public class SplitApkMergeTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void mergeDirectory_abiSplit_mergesLibAndDex() throws Exception {
        File dir = tmp.newFolder("splits");
        File base = new File(dir, "base.apk");
        File split = new File(dir, "split_config.arm64_v8a.apk");

        writeApk(base,
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifest("com.example.app", false, true)),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", MinimalArsc.minimal("com.example.app")),
                entry("res/raw/keep.xml", new byte[]{1, 2, 3}));

        writeApk(split,
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "config.arm64_v8a")),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x01}),
                entry("lib/arm64-v8a/libdemo.so", new byte[]{0x7f, 'E', 'L', 'F'}));

        File out = tmp.newFile("merged.apk");
        SplitApkMerge.merge(dir, out);
        Assert.assertTrue(out.length() > 0);

        Set<String> names = zipNames(out);
        Assert.assertTrue(names.contains("classes.dex"));
        Assert.assertTrue(names.contains("classes2.dex"));
        Assert.assertTrue(names.contains("lib/arm64-v8a/libdemo.so"));
        Assert.assertTrue(names.contains("res/raw/keep.xml"));
        Assert.assertTrue(names.contains("AndroidManifest.xml"));
        Assert.assertFalse(names.contains("META-INF/CERT.SF"));

        // Sanitized manifest should not keep android:split
        byte[] manifest = readZipEntry(out, "AndroidManifest.xml");
        ManifestInfo info = ManifestInfo.parse(manifest);
        Assert.assertFalse("merged manifest still marked as split", info.isSplit());
        Assert.assertEquals("com.example.app", info.getPackageName());
    }

    @Test
    public void mergeContainer_apks_extractsAndMerges() throws Exception {
        File dir = tmp.newFolder("inner");
        File base = new File(dir, "base.apk");
        File split = new File(dir, "split_config.hdpi.apk");
        writeApk(base,
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifest("com.example.app", false, true)),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", MinimalArsc.minimal("com.example.app")));
        writeApk(split,
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "config.hdpi")),
                entry("res/drawable-hdpi/icon.png", new byte[]{(byte) 0x89, 'P', 'N', 'G'}));

        File container = tmp.newFile("bundle.apks");
        writeApk(container, entry("base.apk", readFile(base)), entry("split_config.hdpi.apk", readFile(split)));

        File out = tmp.newFile("from-container.apk");
        SplitApkMerge.merge(container, out);
        Set<String> names = zipNames(out);
        Assert.assertTrue(names.contains("res/drawable-hdpi/icon.png"));
        Assert.assertTrue(names.contains("classes.dex"));
    }

    @Test
    public void packageMismatch_throws() throws Exception {
        File dir = tmp.newFolder("bad");
        File a = new File(dir, "base.apk");
        File b = new File(dir, "split.apk");
        writeApk(a,
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifest("com.a", false, true)),
                entry("classes.dex", new byte[]{1}),
                entry("resources.arsc", MinimalArsc.minimal("com.a")));
        writeApk(b,
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.b", "config")),
                entry("lib/arm64-v8a/x.so", new byte[]{2}));
        try {
            SplitApkMerge.merge(dir, tmp.newFile("x.apk"));
            Assert.fail("expected package mismatch");
        } catch (SplitApkMergeException expected) {
            Assert.assertTrue(expected.getMessage().contains("Package name mismatch"));
        }
    }

    private static final byte[] XML_BYTES = new byte[]{0x03, 0x00, 0x08, 0x00};

    private static byte[] splitsTable(String pkg, String... xmlPaths) {
        MinimalArsc.Type xml = new MinimalArsc.Type("xml");
        for (String p : xmlPaths) {
            xml.add("k" + xml.keys.size(), MinimalArsc.Value.string(p));
        }
        return MinimalArsc.withTypes(pkg, xml);
    }

    @Test
    public void splitsMetaData_pointingAtNonSplitName_deletesThatFileOnly() throws Exception {
        File dir = tmp.newFolder("splits-ref");
        File base = new File(dir, "base.apk");
        File split = new File(dir, "split_config.xxhdpi.apk");
        int modulesId = MinimalArsc.resId(1, 0);
        writeApk(base,
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifestWithSplitsMetaData("com.example.app", modulesId)),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", splitsTable("com.example.app", "res/xml/modules.xml", "res/xml/split_compat.xml")),
                entry("res/xml/modules.xml", XML_BYTES),
                entry("res/xml/split_compat.xml", XML_BYTES));
        writeApk(split,
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "config.xxhdpi")),
                entry("res/drawable-xxhdpi/icon.png", new byte[]{(byte) 0x89, 'P', 'N', 'G'}));

        File out = tmp.newFile("merged-ref.apk");
        SplitApkMerge.merge(dir, out);
        Set<String> names = zipNames(out);
        Assert.assertFalse("referenced splits xml should be deleted", names.contains("res/xml/modules.xml"));
        Assert.assertTrue("unrelated res/xml file with 'split' in name must be kept",
                names.contains("res/xml/split_compat.xml"));
        Assert.assertTrue(names.contains("resources.arsc"));
        Assert.assertTrue(names.contains("res/drawable-xxhdpi/icon.png"));

        // resource id is kept in the table
        byte[] arsc = readZipEntry(out, "resources.arsc");
        Assert.assertTrue(ResourceTableMerger.findResourceFilePaths(arsc, modulesId).contains("res/xml/modules.xml"));

        // meta-data removed from manifest
        BinaryXmlDocument doc = BinaryXmlDocument.parse(readZipEntry(out, "AndroidManifest.xml"));
        for (BinaryXmlDocument.Element e : doc.listStartElements()) {
            Assert.assertFalse("com.android.vending.splits".equals(
                    e.getAttributeStringValue(doc, BinaryXmlDocument.ID_NAME, "name")));
        }
    }

    @Test
    public void splitsMetaData_referenceThroughStringResource_isResolved() throws Exception {
        File dir = tmp.newFolder("splits-indirect");
        File base = new File(dir, "base.apk");
        File split = new File(dir, "split_config.en.apk");
        // xml type id 1, string type id 2: @xml/abc -> @string/path -> res/xml/abc.xml
        MinimalArsc.Type xml = new MinimalArsc.Type("xml").add("abc",
                MinimalArsc.Value.reference(MinimalArsc.resId(2, 0)));
        MinimalArsc.Type str = new MinimalArsc.Type("string").add("path",
                MinimalArsc.Value.string("res/xml/abc.xml"));
        writeApk(base,
                entry("AndroidManifest.xml",
                        MinimalBinaryXml.baseManifestWithSplitsMetaData("com.example.app", MinimalArsc.resId(1, 0))),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", MinimalArsc.withTypes("com.example.app", xml, str)),
                entry("res/xml/abc.xml", XML_BYTES),
                entry("res/xml/splits0.xml", XML_BYTES));
        writeApk(split,
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "config.en")));

        File out = tmp.newFile("merged-indirect.apk");
        SplitApkMerge.merge(dir, out);
        Set<String> names = zipNames(out);
        Assert.assertFalse(names.contains("res/xml/abc.xml"));
        Assert.assertTrue(names.contains("res/xml/splits0.xml"));
    }

    @Test
    public void noSplitsMetaData_keepsSplitNamedXml() throws Exception {
        File dir = tmp.newFolder("no-splits-meta");
        File base = new File(dir, "base.apk");
        File split = new File(dir, "split_config.xhdpi.apk");
        writeApk(base,
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifestWithSplitsMetaData("com.example.app", 0)),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", splitsTable("com.example.app", "res/xml/splits0.xml")),
                entry("res/xml/splits0.xml", XML_BYTES));
        writeApk(split,
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "config.xhdpi")));

        File out = tmp.newFile("merged-nometa.apk");
        SplitApkMerge.merge(dir, out);
        Set<String> names = zipNames(out);
        Assert.assertTrue("without the meta-data nothing under res/xml may be deleted",
                names.contains("res/xml/splits0.xml"));
    }

    @Test
    public void splitsMetaData_unresolvableReference_deletesNothing() throws Exception {
        File dir = tmp.newFolder("unresolved");
        File base = new File(dir, "base.apk");
        File split = new File(dir, "split_config.xhdpi.apk");
        writeApk(base,
                entry("AndroidManifest.xml",
                        MinimalBinaryXml.baseManifestWithSplitsMetaData("com.example.app", MinimalArsc.resId(9, 3))),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", splitsTable("com.example.app", "res/xml/splits0.xml")),
                entry("res/xml/splits0.xml", XML_BYTES));
        writeApk(split,
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "config.xhdpi")));

        File out = tmp.newFile("merged-unresolved.apk");
        SplitApkMerge.merge(dir, out);
        Assert.assertTrue(zipNames(out).contains("res/xml/splits0.xml"));
    }

    private void writeSplitPair(File dir) throws Exception {
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        writeApk(new File(dir, "base-master.apk"),
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifest("com.example.app", false, true)),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", MinimalArsc.minimal("com.example.app")));
        writeApk(new File(dir, "base-arm64_v8a.apk"),
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "config.arm64_v8a")),
                entry("lib/arm64-v8a/libdemo.so", new byte[]{0x7f, 'E', 'L', 'F'}));
    }

    @Test
    public void extractedApksDirectory_splitsSubdirectory_isCollected() throws Exception {
        // bundletool .apks extracted: <dir>/toc.pb, <dir>/splits/*.apk
        File root = tmp.newFolder("bundle-extracted");
        writeSplitPair(new File(root, "splits"));
        java.nio.file.Files.write(new File(root, "toc.pb").toPath(), new byte[]{1});

        java.util.List<File> listed = SplitApkMerge.listApks(root, tmp.newFolder("unused-extract"));
        Assert.assertEquals(2, listed.size());
        for (File f : listed) {
            Assert.assertEquals("splits", f.getParentFile().getName());
        }

        File out = tmp.newFile("from-splits-subdir.apk");
        SplitApkMerge.merge(root, out);
        Set<String> names = zipNames(out);
        Assert.assertTrue(names.contains("lib/arm64-v8a/libdemo.so"));
        Assert.assertTrue(names.contains("classes.dex"));
    }

    @Test
    public void directory_topLevelApks_takePrecedenceOverSplitsSubdirectory() throws Exception {
        File root = tmp.newFolder("top-and-splits");
        writeSplitPair(root);
        File nested = new File(root, "splits");
        //noinspection ResultOfMethodCallIgnored
        nested.mkdirs();
        writeApk(new File(nested, "other.apk"),
                entry("AndroidManifest.xml", MinimalBinaryXml.splitManifest("com.example.app", "other")));

        java.util.List<File> listed = SplitApkMerge.listApks(root, tmp.newFolder("unused-extract2"));
        Assert.assertEquals(2, listed.size());
        for (File f : listed) {
            Assert.assertEquals(root.getCanonicalFile(), f.getParentFile().getCanonicalFile());
        }
    }

    @Test
    public void directory_withoutApksOrSplits_throws() throws Exception {
        File root = tmp.newFolder("empty-dir");
        File other = new File(root, "standalones");
        //noinspection ResultOfMethodCallIgnored
        other.mkdirs();
        writeApk(new File(other, "standalone.apk"),
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifest("com.example.app", false, true)));
        try {
            SplitApkMerge.listApks(root, tmp.newFolder("unused-extract3"));
            Assert.fail("expected no apk error; only splits/ may be looked into");
        } catch (SplitApkMergeException expected) {
            Assert.assertTrue(expected.getMessage().contains("No *.apk"));
        }
    }

    @Test
    public void singleApkDirectory_and_singleApkContainer_listExactlyOne() throws Exception {
        File dir = tmp.newFolder("single-dir");
        File only = new File(dir, "app.apk");
        writeApk(only,
                entry("AndroidManifest.xml", MinimalBinaryXml.baseManifest("com.example.app", false, true)),
                entry("classes.dex", new byte[]{0x64, 0x65, 0x78, 0x0a, 0x00}),
                entry("resources.arsc", MinimalArsc.minimal("com.example.app")));
        java.util.List<File> listed = SplitApkMerge.listApks(dir, tmp.newFolder("unused-extract4"));
        Assert.assertEquals(1, listed.size());
        Assert.assertEquals(only.getCanonicalFile(), listed.get(0).getCanonicalFile());

        File nestedRoot = tmp.newFolder("single-splits-subdir");
        File nestedSplits = new File(nestedRoot, "splits");
        //noinspection ResultOfMethodCallIgnored
        nestedSplits.mkdirs();
        writeApk(new File(nestedSplits, "base-master.apk"), entry("x", new byte[]{1}));
        Assert.assertEquals(1, SplitApkMerge.listApks(nestedRoot, tmp.newFolder("unused-extract5")).size());

        File container = tmp.newFile("single.xapk");
        writeApk(container, entry("app.apk", readFile(only)), entry("manifest.json", new byte[]{'{', '}'}));
        java.util.List<File> fromContainer = SplitApkMerge.listApks(container, tmp.newFolder("container-extract"));
        Assert.assertEquals(1, fromContainer.size());
        Assert.assertArrayEquals(readFile(only), readFile(fromContainer.get(0)));
    }

    private static ZipEntryBytes entry(String name, byte[] data) {
        return new ZipEntryBytes(name, data);
    }

    private static void writeApk(File file, ZipEntryBytes... ents) throws Exception {
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(file));
        try {
            for (ZipEntryBytes e : ents) {
                zos.putNextEntry(new ZipEntry(e.name));
                zos.write(e.data);
                zos.closeEntry();
            }
        } finally {
            zos.close();
        }
    }

    private static byte[] readFile(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static Set<String> zipNames(File apk) throws Exception {
        Set<String> names = new HashSet<String>();
        ZipFile zf = new ZipFile(apk);
        try {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                names.add(en.nextElement().getName());
            }
        } finally {
            zf.close();
        }
        return names;
    }


    private static byte[] readZipEntry(File apk, String name) throws Exception {
        ZipFile zf = new ZipFile(apk);
        try {
            ZipEntry e = zf.getEntry(name);
            Assert.assertNotNull(e);
            java.io.InputStream in = zf.getInputStream(e);
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) >= 0) {
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            } finally {
                in.close();
            }
        } finally {
            zf.close();
        }
    }

    private static final class ZipEntryBytes {
        final String name;
        final byte[] data;
        ZipEntryBytes(String name, byte[] data) {
            this.name = name;
            this.data = data;
        }
    }
}

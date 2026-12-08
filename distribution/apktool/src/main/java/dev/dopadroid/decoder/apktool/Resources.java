package dev.dopadroid.decoder.apktool;

import brut.androlib.ApkDecoder;
import brut.androlib.Config;

import java.io.File;

/**
 * Thin wrapper around apktool-lib for resource/project-asset decode.
 * Sources are left as raw dex (DECODE_SOURCES_NONE); smali is handled by
 * {@code distribution/smali}.
 *
 * <p>Decode always uses a DopaDroid-private framework directory
 * ({@code ~/.dopadroid/framework}) so a stale global apktool cache under
 * {@code ~/Library/apktool/framework} cannot override the bundled API 36
 * framework. Pass an explicit framework path to override (CLI {@code -p}).
 */
public class Resources {
    private static final String APKTOOL_VERSION = "3.0.3";
    private static final File DEFAULT_FRAMEWORK_DIR =
            new File(System.getProperty("user.home"), ".dopadroid/framework");

    public static void decode(File in, File out) {
        decode(in, out, (String) null);
    }

    /**
     * @param frameworkPath absolute or relative framework directory; when null/empty,
     *                      uses {@code ~/.dopadroid/framework}.
     */
    public static void decode(File in, File out, String frameworkPath) {
        File frameworkDir = resolveFrameworkDir(frameworkPath);
        decode(in, out, frameworkDir);
    }

    public static void decode(File in, File out, File frameworkDir) {
        Config config = new Config(APKTOOL_VERSION);
        config.setDecodeSources(Config.DecodeSources.NONE);
        config.setForced(true);
        File dir = frameworkDir != null ? frameworkDir : DEFAULT_FRAMEWORK_DIR;
        if (!dir.exists()) {
            // Empty dir is fine: apktool extracts bundled prebuilt/android-framework.jar as 1.apk.
            dir.mkdirs();
        }
        config.setFrameworkDirectory(dir.getAbsolutePath());
        try {
            new ApkDecoder(in, config).decode(out);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static File resolveFrameworkDir(String frameworkPath) {
        if (frameworkPath != null) {
            String trimmed = frameworkPath.trim();
            if (!trimmed.isEmpty()) {
                return new File(trimmed);
            }
        }
        return DEFAULT_FRAMEWORK_DIR;
    }
}

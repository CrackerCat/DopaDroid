package dev.dopadroid.decoder.splitmerge;

import java.io.IOException;

/**
 * Thrown when split APKs cannot be merged into a single APK.
 */
public class SplitApkMergeException extends IOException {
    public SplitApkMergeException(String message) {
        super(message);
    }

    public SplitApkMergeException(String message, Throwable cause) {
        super(message, cause);
    }
}

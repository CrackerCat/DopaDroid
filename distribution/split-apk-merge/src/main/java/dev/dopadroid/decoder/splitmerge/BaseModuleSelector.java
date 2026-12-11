package dev.dopadroid.decoder.splitmerge;

import java.util.List;

/**
 * Picks the base APK: prefer manifest without split mark and with a main Activity;
 * otherwise the module with the largest {@code resources.arsc}.
 */
final class BaseModuleSelector {

    private BaseModuleSelector() {
    }

    static SplitApkSource select(List<SplitApkSource> modules) throws SplitApkMergeException {
        if (modules == null || modules.isEmpty()) {
            throw new SplitApkMergeException("No modules to select base from");
        }
        for (SplitApkSource module : modules) {
            if (module.isBaseCandidate()) {
                return module;
            }
        }
        SplitApkSource largest = null;
        int best = -1;
        for (SplitApkSource module : modules) {
            int size = module.getResourcesTableSize();
            if (size > best) {
                best = size;
                largest = module;
            }
        }
        if (largest == null) {
            throw new SplitApkMergeException("Unable to determine base APK");
        }
        return largest;
    }
}

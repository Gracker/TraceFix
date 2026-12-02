package com.androidperf.systrace;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class TraceFixExtension {
    public boolean enabled = true;
    public List<String> includedVariants = new ArrayList<>();
    public List<String> excludedVariants = new ArrayList<>();
    public List<String> includedBuildTypes = new ArrayList<>();
    public List<String> excludedBuildTypes = new ArrayList<>();
    public List<String> includedClassPrefixes = new ArrayList<>();
    public List<String> excludedClassPrefixes = new ArrayList<>();
    public boolean traceConstructors = true;
    public boolean traceClassInitializers = true;
    public boolean traceSyntheticMethods = false;
    public boolean traceBridgeMethods = false;

    public boolean isVariantEnabled(String variantName) {
        return isVariantEnabled(variantName, null);
    }

    public boolean isVariantEnabled(String variantName, String buildType) {
        return enabled && matches(includedVariants, excludedVariants, variantName)
                && matches(includedBuildTypes, excludedBuildTypes, buildType);
    }

    private static boolean matches(List<String> includes, List<String> excludes, String value) {
        String normalized = normalize(value);
        return (includes == null || includes.isEmpty() || contains(includes, normalized))
                && !contains(excludes, normalized);
    }

    private static boolean contains(List<String> values, String normalized) {
        if (values != null && !normalized.isEmpty()) {
            for (String value : values) {
                if (normalize(value).equals(normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.US);
    }
}

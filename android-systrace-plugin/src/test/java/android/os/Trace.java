package android.os;

import java.util.ArrayList;
import java.util.List;

public final class Trace {
    public static final List<String> events = new ArrayList<>();
    public static RuntimeException openFailure;
    public static RuntimeException closeFailure;

    public static void beginSection(String label) {
        if (openFailure != null) throw openFailure;
        events.add(label);
    }

    public static void endSection() {
        events.add("end");
        if (closeFailure != null) {
            throw closeFailure;
        }
    }
}

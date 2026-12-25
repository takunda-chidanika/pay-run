package com.payrun.api.labs;

import java.util.Map;

/** Each lab breaks something on purpose. Every implementation needs {@code @Profile("labs")}. */
public interface Lab {

    String name();

    /** Runs the broken version and returns the evidence. */
    Map<String, Object> broken() throws InterruptedException;

    /** Runs the fixed version and returns the same evidence. */
    Map<String, Object> fixed() throws InterruptedException;
}

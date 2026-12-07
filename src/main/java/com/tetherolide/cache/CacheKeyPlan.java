package com.tetherolide.cache;

import com.tetherolide.context.Hashing;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A bounded, provider-specific prompt-cache key.
 *
 * <p>The key is a fixed-size SHA-256 hash over exactly five components: provider,
 * model, system instructions, tool schema and workspace. Each component is
 * stored as its own fixed-size hash, so the plan never grows with input size and
 * never keeps conversation history. When a key differs from the previous plan,
 * the plan records which components changed and the old and new hash prefixes,
 * so prefix invalidation reasons are explicit.</p>
 *
 * <p>This only fingerprints the request. Whether a provider actually retains or
 * reuses a cache entry remains provider-controlled.</p>
 */
public final class CacheKeyPlan {

    public static final String PROVIDER = "provider";
    public static final String MODEL = "model";
    public static final String SYSTEM = "system";
    public static final String TOOLS = "tools";
    public static final String WORKSPACE = "workspace";

    /** Number of components a key covers; the plan is bounded by construction. */
    public static final int COMPONENT_COUNT = 5;

    private static final int SHORT_HASH_LENGTH = 12;

    private final String key;
    private final Map<String, String> componentHashes;
    private final List<String> changedComponents;
    private final List<String> changeReasons;

    private CacheKeyPlan(String keyValue, Map<String, String> hashes,
                         List<String> changed, List<String> reasons) {
        this.key = keyValue == null ? "" : keyValue;
        this.componentHashes = Collections.unmodifiableMap(
            new TreeMap<String, String>(hashes));
        this.changedComponents = Collections.unmodifiableList(
            new ArrayList<String>(changed));
        this.changeReasons = Collections.unmodifiableList(
            new ArrayList<String>(reasons));
    }

    public static CacheKeyPlan empty() {
        return new CacheKeyPlan("", new TreeMap<String, String>(),
            new ArrayList<String>(), new ArrayList<String>());
    }

    /**
     * Derives the key for one request. Pass the previous plan to get change
     * reasons; pass null or {@link #empty()} on the first request.
     */
    public static CacheKeyPlan derive(CacheKeyPlan previous, String provider, String model,
                                      String systemInstructions, String toolSchema,
                                      String workspace) {
        TreeMap<String, String> hashes = new TreeMap<String, String>();
        hashes.put(PROVIDER, Hashing.sha256Hex(provider));
        hashes.put(MODEL, Hashing.sha256Hex(model));
        hashes.put(SYSTEM, Hashing.sha256Hex(systemInstructions));
        hashes.put(TOOLS, Hashing.sha256Hex(toolSchema));
        hashes.put(WORKSPACE, Hashing.sha256Hex(workspace));

        StringBuilder canonical = new StringBuilder();
        for (Map.Entry<String, String> entry : hashes.entrySet()) {
            canonical.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        String derivedKey = Hashing.sha256Hex(canonical.toString());

        ArrayList<String> changed = new ArrayList<String>();
        ArrayList<String> reasons = new ArrayList<String>();
        if (previous == null || previous.componentHashes.isEmpty()) {
            reasons.add("first key: no previous cache key");
        } else if (previous.key.equals(derivedKey)) {
            reasons.add("cache key unchanged: every component matches");
        } else {
            for (Map.Entry<String, String> entry : hashes.entrySet()) {
                String name = entry.getKey();
                String currentHash = entry.getValue();
                String oldHash = previous.componentHashes.get(name);
                if (oldHash == null) {
                    changed.add(name);
                    reasons.add("component " + name + " added (" + shortHash(currentHash) + ")");
                } else if (!oldHash.equals(currentHash)) {
                    changed.add(name);
                    reasons.add("component " + name + " changed (" + shortHash(oldHash)
                        + " -> " + shortHash(currentHash) + ")");
                }
            }
            for (String name : previous.componentHashes.keySet()) {
                if (!hashes.containsKey(name)) {
                    changed.add(name);
                    reasons.add("component " + name + " removed");
                }
            }
            if (changed.size() == 0) {
                reasons.add("cache key changed");
            }
        }
        return new CacheKeyPlan(derivedKey, hashes, changed, reasons);
    }

    private static String shortHash(String hash) {
        if (hash == null) {
            return "";
        }
        if (hash.length() <= SHORT_HASH_LENGTH) {
            return hash;
        }
        return hash.substring(0, SHORT_HASH_LENGTH);
    }

    /** Fixed-size key: always a 64-character SHA-256 hex string. */
    public String getKey() {
        return key;
    }

    /** One fixed-size hash per component; always {@link #COMPONENT_COUNT} entries. */
    public Map<String, String> getComponentHashes() {
        return componentHashes;
    }

    public String getComponentHash(String name) {
        return componentHashes.get(name);
    }

    public List<String> getChangedComponents() {
        return changedComponents;
    }

    public List<String> getChangeReasons() {
        return changeReasons;
    }

    public boolean isKeyReused() {
        return changeReasons.size() == 1
            && "cache key unchanged: every component matches".equals(changeReasons.get(0));
    }
}

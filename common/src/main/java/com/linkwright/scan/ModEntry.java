package com.linkwright.scan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A mod declared in some jar's metadata, or the loader itself standing in as one. */
public final class ModEntry {
    private final String modId;
    private final String version;
    private final List<ModJar> jars;
    private final List<Dependency> dependencies;
    private final List<String> packages;

    public ModEntry(String modId, String version, ModJar jar, List<Dependency> dependencies) {
        this(modId, version, Collections.singletonList(jar), dependencies, null);
    }

    private ModEntry(String modId, String version, List<ModJar> jars, List<Dependency> dependencies, List<String> packages) {
        this.modId = modId;
        this.version = version;
        this.jars = Collections.unmodifiableList(jars);
        this.dependencies = Collections.unmodifiableList(dependencies);
        this.packages = packages == null ? null : Collections.unmodifiableList(packages);
    }

    /**
     * The loader as a dependency. It shares its jar's packages with the game and its own libraries,
     * so it owns only the classes under {@code packages} (internal names ending in '/').
     */
    public static ModEntry loader(String modId, String version, ModJar jar, List<String> packages) {
        return new ModEntry(modId, version, Collections.singletonList(jar), Collections.<Dependency>emptyList(), packages);
    }

    /** Combines another declaration of the same mod and version, keeping every jar and rule. */
    public ModEntry merge(ModEntry other) {
        List<ModJar> mergedJars = new ArrayList<>(jars);
        for (ModJar jar : other.jars) {
            if (!mergedJars.contains(jar)) {
                mergedJars.add(jar);
            }
        }
        List<Dependency> mergedDeps = new ArrayList<>(dependencies);
        for (Dependency dep : other.dependencies) {
            if (!containsDependency(mergedDeps, dep)) {
                mergedDeps.add(dep);
            }
        }
        return new ModEntry(modId, version, mergedJars, mergedDeps, packages);
    }

    private static boolean containsDependency(List<Dependency> list, Dependency candidate) {
        for (Dependency existing : list) {
            if (existing.modId().equals(candidate.modId())
                    && existing.rangeSpec().equals(candidate.rangeSpec())
                    && existing.type() == candidate.type()
                    && existing.side() == candidate.side()) {
                return true;
            }
        }
        return false;
    }

    public String modId() {
        return modId;
    }

    public String version() {
        return version;
    }

    public ModJar jar() {
        return jars.get(0);
    }

    /** Every jar that carries this mod at this version, including nested jar-in-jar copies. */
    public List<ModJar> jars() {
        return jars;
    }

    public List<Dependency> dependencies() {
        return dependencies;
    }

    public boolean isLoader() {
        return packages != null;
    }

    /** For the loader, the package prefixes it owns in its jar; {@code null} for a mod, which owns its whole jar. */
    public List<String> packages() {
        return packages;
    }

    @Override
    public String toString() {
        return modId + " " + version;
    }
}

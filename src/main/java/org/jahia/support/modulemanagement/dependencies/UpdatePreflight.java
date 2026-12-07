package org.jahia.support.modulemanagement.dependencies;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.jahia.services.modulemanager.Constants.OSGI_CAPABILITY_MODULE_DEPENDENCIES_KEY;

/**
 * Decides which updates of a batch can start once the batch is applied. Jahia applies the batch with
 * {@code installOrUpgradeBundle}, which uninstalls the previous version of each updated module even
 * when the new version cannot start, so an update is skipped when, after the batch:
 * <ul>
 *     <li>no active module provides a dependency that its new version requires, or</li>
 *     <li>an active module that stays requires a dependency that only its previous version provided.</li>
 * </ul>
 * A skipped update keeps its module on its current version, which can in turn skip another update.
 * An update that fails on its own goes first. An update that fails only because another update of the
 * batch changes a module goes last. Then each skipped update is tried again, and applied when the
 * batch with it fails no update; otherwise it stays skipped, with the failure that the batch with it
 * shows.
 * <p>
 * An unchecked update is applied without a check, because its new version cannot be read. After the
 * batch, its module provides the identities of its previous version at the version that its update
 * installs, so a requirement of another version is unmet. When that version is unknown, a requirement
 * that names the module counts as met, and the update that requires it is reported unchecked. No update is skipped to keep the previous version of an
 * unchecked update working, since that version goes away.
 */
public final class UpdatePreflight {

    private UpdatePreflight() {
        // utility class
    }

    /** The updates that can be applied, and the reason each other update is skipped. */
    public static final class Result {
        private final Set<String> accepted;
        private final Map<String, String> skipped;
        private final Map<String, String> unchecked;

        Result(Set<String> accepted, Map<String, String> skipped, Map<String, String> unchecked) {
            this.accepted = Collections.unmodifiableSet(accepted);
            this.skipped = Collections.unmodifiableMap(skipped);
            this.unchecked = Collections.unmodifiableMap(unchecked);
        }

        /** The symbolic names of the modules whose update can be applied, sorted. */
        public Set<String> getAccepted() {
            return accepted;
        }

        /** The reason each skipped update is skipped, by symbolic name. */
        public Map<String, String> getSkipped() {
            return skipped;
        }

        /**
         * The reason each accepted update is not fully checked, by symbolic name: it requires a module
         * whose update installs an unknown version.
         */
        public Map<String, String> getUnchecked() {
            return unchecked;
        }
    }

    private static final class Failure {
        private final String reason;
        private final boolean inducedByAnotherUpdate;

        private Failure(String reason, boolean inducedByAnotherUpdate) {
            this.reason = reason;
            this.inducedByAnotherUpdate = inducedByAnotherUpdate;
        }
    }

    /**
     * @param targets the version each update would install, by symbolic name
     * @param active  the active modules before the batch, by symbolic name
     * @return the updates to apply and the updates to skip
     */
    public static Result check(Map<String, ModuleDependencies> targets, Map<String, ModuleDependencies> active) {
        return check(targets, active, Collections.emptyMap());
    }

    /**
     * @param targets           the version each update would install, by symbolic name
     * @param active            the active modules before the batch, by symbolic name
     * @param uncheckedVersions the version that each other update of the batch installs, whose JAR
     *                          cannot be read, by symbolic name, or null when its version is unknown
     * @return the updates to apply and the updates to skip
     */
    public static Result check(Map<String, ModuleDependencies> targets, Map<String, ModuleDependencies> active,
                               Map<String, String> uncheckedVersions) {
        Map<String, ModuleDependencies> sortedTargets = new TreeMap<>(targets);
        Map<String, ModuleDependencies> sortedActive = new TreeMap<>(active);
        Set<String> unchecked = uncheckedVersions.keySet();
        // the modules after the batch before any checked update applies: an unchecked update replaces its module
        Map<String, ModuleDependencies> base = new TreeMap<>(active);
        Set<String> uncheckedIdentifiers = new HashSet<>();
        uncheckedVersions.forEach((name, version) -> {
            Set<String> moduleIdentifiers = identifiers(name, active);
            ModuleDependencies identities = ModuleDependencies.identities(name, version, moduleIdentifiers);
            if (identities == null) {
                uncheckedIdentifiers.addAll(moduleIdentifiers);
            } else {
                base.put(name, identities);
            }
        });
        Map<String, String> skipped = new LinkedHashMap<>();
        String toSkip;
        do {
            toSkip = null;
            Failure induced = null;
            String inducedName = null;
            Map<String, ModuleDependencies> after = stateAfter(sortedTargets, base, skipped);
            for (Map.Entry<String, ModuleDependencies> target : sortedTargets.entrySet()) {
                if (skipped.containsKey(target.getKey())) {
                    continue;
                }
                Failure failure = failureOf(target.getKey(), target.getValue(), sortedTargets, sortedActive, skipped,
                        after, unchecked, uncheckedIdentifiers);
                if (failure != null && !failure.inducedByAnotherUpdate) {
                    toSkip = target.getKey();
                    skipped.put(toSkip, failure.reason);
                    break;
                }
                if (failure != null && induced == null) {
                    induced = failure;
                    inducedName = target.getKey();
                }
            }
            if (toSkip == null && induced != null) {
                toSkip = inducedName;
                skipped.put(toSkip, induced.reason);
            }
        } while (toSkip != null);

        boolean appliedAgain;
        do {
            appliedAgain = false;
            for (String name : new ArrayList<>(skipped.keySet())) {
                skipped.remove(name);
                Failure failure = firstFailure(sortedTargets, sortedActive, base, skipped, unchecked, uncheckedIdentifiers);
                if (failure != null) {
                    skipped.put(name, failure.reason);
                } else {
                    appliedAgain = true;
                }
            }
        } while (appliedAgain);

        Set<String> accepted = new TreeSet<>(sortedTargets.keySet());
        accepted.removeAll(skipped.keySet());
        return new Result(accepted, skipped, assumedMet(accepted, sortedTargets, uncheckedIdentifiers));
    }

    private static Map<String, String> assumedMet(Set<String> accepted, Map<String, ModuleDependencies> targets,
                                                  Set<String> uncheckedIdentifiers) {
        Map<String, String> assumed = new TreeMap<>();
        for (String name : accepted) {
            ModuleDependencies target = targets.get(name);
            for (ModuleDependencies.Requirement requirement : target.getRequirements()) {
                if (!requirement.isOptional() && requirement.namesAnyModule(uncheckedIdentifiers)) {
                    assumed.put(name, String.format("the dependencies of %s were not all checked: %s %s requires %s,"
                                    + " which an update of unknown version installs",
                            name, target.getSymbolicName(), target.getVersion(), requirement));
                    break;
                }
            }
        }
        return assumed;
    }

    private static Set<String> identifiers(String name, Map<String, ModuleDependencies> active) {
        Set<String> identifiers = new LinkedHashSet<>();
        identifiers.add(name);
        ModuleDependencies module = active.get(name);
        if (module != null) {
            for (Map<String, Object> capability : module.getCapabilities()) {
                Object identifier = capability.get(OSGI_CAPABILITY_MODULE_DEPENDENCIES_KEY);
                if (identifier instanceof String) {
                    identifiers.add((String) identifier);
                }
            }
        }
        return identifiers;
    }

    private static Map<String, ModuleDependencies> stateAfter(Map<String, ModuleDependencies> targets,
                                                              Map<String, ModuleDependencies> base,
                                                              Map<String, String> skipped) {
        Map<String, ModuleDependencies> after = new HashMap<>(base);
        targets.forEach((name, target) -> {
            if (!skipped.containsKey(name)) {
                after.put(name, target);
            }
        });
        return after;
    }

    private static Failure firstFailure(Map<String, ModuleDependencies> targets, Map<String, ModuleDependencies> active,
                                        Map<String, ModuleDependencies> base, Map<String, String> skipped,
                                        Set<String> unchecked, Set<String> uncheckedIdentifiers) {
        Map<String, ModuleDependencies> after = stateAfter(targets, base, skipped);
        for (Map.Entry<String, ModuleDependencies> target : targets.entrySet()) {
            if (skipped.containsKey(target.getKey())) {
                continue;
            }
            Failure failure = failureOf(target.getKey(), target.getValue(), targets, active, skipped, after, unchecked,
                    uncheckedIdentifiers);
            if (failure != null) {
                return failure;
            }
        }
        return null;
    }

    // a failure of the update itself comes before a failure that another update of the batch induces
    private static Failure failureOf(String name, ModuleDependencies target,
                                     Map<String, ModuleDependencies> targets,
                                     Map<String, ModuleDependencies> active,
                                     Map<String, String> skipped,
                                     Map<String, ModuleDependencies> after,
                                     Set<String> unchecked, Set<String> uncheckedIdentifiers) {
        Failure unmet = unmetDependency(name, target, targets, active, skipped, after, uncheckedIdentifiers);
        if (unmet != null && !unmet.inducedByAnotherUpdate) {
            return unmet;
        }
        Failure broken = brokenDependent(name, target, targets, active, skipped, after, unchecked);
        return broken != null ? broken : unmet;
    }

    private static Failure unmetDependency(String name, ModuleDependencies target,
                                           Map<String, ModuleDependencies> targets,
                                           Map<String, ModuleDependencies> active,
                                           Map<String, String> skipped,
                                           Map<String, ModuleDependencies> after,
                                           Set<String> uncheckedIdentifiers) {
        Failure induced = null;
        for (ModuleDependencies.Requirement requirement : target.getRequirements()) {
            if (requirement.isOptional() || requirement.namesAnyModule(uncheckedIdentifiers)
                    || isProvided(requirement, after.values())) {
                continue;
            }
            String reason = String.format("%s %s requires %s, which no active module provides after the update",
                    target.getSymbolicName(), target.getVersion(), requirement);
            if (!isMetByThePreviousVersionOfAnotherUpdate(requirement, name, targets, active, skipped)) {
                return new Failure(reason, false);
            }
            if (induced == null) {
                induced = new Failure(reason, true);
            }
        }
        return induced;
    }

    private static boolean isMetByThePreviousVersionOfAnotherUpdate(ModuleDependencies.Requirement requirement, String name,
                                                                    Map<String, ModuleDependencies> targets,
                                                                    Map<String, ModuleDependencies> active,
                                                                    Map<String, String> skipped) {
        for (String other : targets.keySet()) {
            ModuleDependencies previous = active.get(other);
            if (!other.equals(name) && !skipped.containsKey(other) && previous != null
                    && isProvided(requirement, Collections.singleton(previous))) {
                return true;
            }
        }
        return false;
    }

    private static Failure brokenDependent(String name, ModuleDependencies target,
                                           Map<String, ModuleDependencies> targets,
                                           Map<String, ModuleDependencies> active,
                                           Map<String, String> skipped,
                                           Map<String, ModuleDependencies> after,
                                           Set<String> unchecked) {
        ModuleDependencies previous = active.get(name);
        if (previous == null) {
            return null;
        }
        for (ModuleDependencies dependent : active.values()) {
            String dependentName = dependent.getSymbolicName();
            boolean staysAsIs = !unchecked.contains(dependentName)
                    && (!targets.containsKey(dependentName) || skipped.containsKey(dependentName));
            if (!staysAsIs) {
                continue;
            }
            for (ModuleDependencies.Requirement requirement : dependent.getRequirements()) {
                if (!requirement.isOptional()
                        && !isProvided(requirement, after.values())
                        && isProvided(requirement, Collections.singleton(previous))) {
                    String reason = String.format("%s %s would break %s %s, which requires %s",
                            name, target.getVersion(), dependentName, dependent.getVersion(), requirement);
                    return new Failure(reason, false);
                }
            }
        }
        return null;
    }

    private static boolean isProvided(ModuleDependencies.Requirement requirement, Iterable<ModuleDependencies> modules) {
        for (ModuleDependencies module : modules) {
            for (Map<String, Object> capability : module.getCapabilities()) {
                if (requirement.isSatisfiedBy(capability)) {
                    return true;
                }
            }
        }
        return false;
    }
}

package com.arthmatic.shumelahire.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Component;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring refuses to start when beans depend on each other in a cycle, and CI never starts the whole
 * application, so a cycle sails through every check and takes the API down on deploy (v2.22.3:
 * ApplicationLifecycleGuard and ShortlistingService each injected the other).
 *
 * <p>This reads the injection points of every component class (autowired fields, autowired setters,
 * the injecting constructor) and fails on any cycle. An injection point marked {@code @Lazy}, or
 * taken through {@code ObjectProvider}, {@code Optional} or a collection, is resolved on first use and
 * does not count.
 */
class BeanDependencyCycleTest {

    private static final String ROOT = "com.arthmatic.shumelahire";

    @Test
    void componentsDoNotDependOnEachOtherInACycle() throws Exception {
        List<Class<?>> components = scan();
        Map<Class<?>, Set<Class<?>>> graph = new LinkedHashMap<>();
        for (Class<?> c : components) {
            Set<Class<?>> deps = new LinkedHashSet<>();
            for (Class<?> wanted : injectedTypes(c)) {
                for (Class<?> candidate : components) {
                    if (candidate != c && wanted.isAssignableFrom(candidate)) deps.add(candidate);
                }
            }
            graph.put(c, deps);
        }

        List<String> cycles = findCycles(graph);
        assertThat(cycles)
                .as("Bean dependency cycles: Spring will refuse to start. Mark one injection point @Lazy "
                        + "or take it through ObjectProvider.")
                .isEmpty();
    }

    private static List<Class<?>> scan() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));
        List<Class<?>> out = new ArrayList<>();
        for (BeanDefinition d : scanner.findCandidateComponents(ROOT)) {
            Class<?> c = Class.forName(d.getBeanClassName(), false, BeanDependencyCycleTest.class.getClassLoader());
            if (!c.getName().contains(".test.") && !Modifier.isAbstract(c.getModifiers())) out.add(c);
        }
        return out;
    }

    private static List<Class<?>> injectedTypes(Class<?> c) {
        List<Class<?>> out = new ArrayList<>();
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (f.isAnnotationPresent(Autowired.class) && !f.isAnnotationPresent(Lazy.class)) {
                    addIfEager(out, f.getType());
                }
            }
            for (Method m : k.getDeclaredMethods()) {
                if (m.isAnnotationPresent(Autowired.class) && !m.isAnnotationPresent(Lazy.class)) {
                    for (Parameter p : m.getParameters()) {
                        if (!p.isAnnotationPresent(Lazy.class)) addIfEager(out, p.getType());
                    }
                }
            }
        }
        Constructor<?> injecting = injectingConstructor(c);
        if (injecting != null && !injecting.isAnnotationPresent(Lazy.class)) {
            for (Parameter p : injecting.getParameters()) {
                if (!p.isAnnotationPresent(Lazy.class)) addIfEager(out, p.getType());
            }
        }
        return out;
    }

    /** The constructor Spring uses: the @Autowired one, or the only one. */
    private static Constructor<?> injectingConstructor(Class<?> c) {
        Constructor<?>[] all = c.getDeclaredConstructors();
        for (Constructor<?> k : all) {
            if (k.isAnnotationPresent(Autowired.class)) return k;
        }
        return all.length == 1 ? all[0] : null;
    }

    private static void addIfEager(List<Class<?>> out, Class<?> type) {
        if (type.isPrimitive() || type.isArray() || type == String.class) return;
        if (ObjectProvider.class.isAssignableFrom(type) || Optional.class.isAssignableFrom(type)
                || Collection.class.isAssignableFrom(type) || Map.class.isAssignableFrom(type)) return;
        if (type.getName().startsWith("jakarta.inject.Provider")) return;
        out.add(type);
    }

    private static List<String> findCycles(Map<Class<?>, Set<Class<?>>> graph) {
        List<String> cycles = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<Class<?>, Integer> state = new HashMap<>(); // 1 = on the path, 2 = done
        for (Class<?> start : graph.keySet()) {
            walk(start, graph, state, new ArrayList<>(), cycles, seen);
        }
        return cycles;
    }

    private static void walk(Class<?> node, Map<Class<?>, Set<Class<?>>> graph, Map<Class<?>, Integer> state,
                             List<Class<?>> path, List<String> cycles, Set<String> seen) {
        Integer s = state.get(node);
        if (s != null && s == 2) return;
        if (s != null && s == 1) {
            List<Class<?>> loop = new ArrayList<>(path.subList(path.indexOf(node), path.size()));
            Set<String> key = new java.util.TreeSet<>();
            loop.forEach(k -> key.add(k.getSimpleName()));
            if (seen.add(String.join(",", key))) {
                StringBuilder b = new StringBuilder();
                for (Class<?> k : loop) b.append(k.getSimpleName()).append(" -> ");
                cycles.add(b.append(node.getSimpleName()).toString());
            }
            return;
        }
        state.put(node, 1);
        path.add(node);
        for (Class<?> next : graph.getOrDefault(node, Set.of())) walk(next, graph, state, path, cycles, seen);
        path.remove(path.size() - 1);
        state.put(node, 2);
    }
}

// Copyright 2026 Music Sheets contributors. SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.FaintQuarterRestInk.Budget;
import io.github.luckolite.interpreter.FaintQuarterRestInk.Refusal;
import java.util.Arrays;

/** Shared work and allocation charges for the faint quarter-rest raster. */
abstract class FaintQuarterRestBudgetOps {
    static void charge(Budget budget, long work, long bytes) {
        if (budget != null && !budget.prepay(work, bytes)) throw new Refusal();
    }

    static <T> T unsupported() {
        throw new Refusal();
    }

    static Integer boxInt(Budget budget, int value) {
        charge(budget, 1, 32);
        return Integer.valueOf(value);
    }

    static Float boxFloat(Budget budget, float value) {
        charge(budget, 1, 32);
        return Float.valueOf(value);
    }

    static <T> boolean add(Budget budget, java.util.Collection<T> collection, T value) {
        charge(budget, 1, 128);
        return collection.add(value);
    }

    static <T> boolean remove(Budget budget, java.util.List<T> list, T value) {
        // Object-search comparisons and the possible suffix shift; no new data allocation.
        if (budget != null) charge(budget, 2L * list.size() + 1, 0);
        return list.remove(value);
    }

    static <T> T set(Budget budget, java.util.List<T> list, int index, T value) {
        charge(budget, 1, 0);
        return list.set(index, value);
    }

    static <K, V> V putAbsent(Budget budget, java.util.Map<K, V> map, K key, V value) {
        charge(budget, 1, 128);
        return map.putIfAbsent(key, value);
    }

    static <T> void sort(
            Budget budget, java.util.List<T> list, java.util.Comparator<? super T> original) {
        if (budget != null) charge(budget, list.size() + 1L, 64L + 8L * list.size());
        list.sort(comparator(budget, original));
    }

    static <T> boolean removeIf(
            Budget budget,
            java.util.Collection<T> list,
            java.util.function.Predicate<? super T> original) {
        if (budget != null) charge(budget, list.size() + 1L, 64L + 8L * ((list.size() + 63L) / 64));
        return list.removeIf(predicate(budget, original));
    }

    static void fill(Budget b, int[] a, int value) {
        if (b != null && a != null) charge(b, a.length, 0);
        Arrays.fill(a, value);
    }

    static void fill(Budget b, double[] a, double value) {
        if (b != null && a != null) charge(b, a.length, 0);
        Arrays.fill(a, value);
    }

    static void fill(Budget b, byte[] a, byte value) {
        if (b != null && a != null) charge(b, a.length, 0);
        Arrays.fill(a, value);
    }

    static void fill(Budget b, boolean[] a, boolean value) {
        if (b != null && a != null) charge(b, a.length, 0);
        Arrays.fill(a, value);
    }

    static void fill(Budget b, boolean[] a, int first, int last, boolean value) {
        if (b != null) charge(b, Math.max(0L, (long) last - first), 0);
        Arrays.fill(a, first, last, value);
    }

    static void arraycopy(Budget b, Object source, int first, Object dest, int offset, int length) {
        if (b != null) charge(b, Math.max(0, length), 0);
        System.arraycopy(source, first, dest, offset, length);
    }

    static <T> java.util.Comparator<T> comparator(Budget budget, java.util.Comparator<T> original) {
        if (budget == null) return original;
        charge(budget, 1, 64);
        return (a, b) -> {
            charge(budget, 1, 0);
            return original.compare(a, b);
        };
    }

    static <T> java.util.function.Predicate<T> predicate(
            Budget budget, java.util.function.Predicate<T> original) {
        if (budget == null) return original;
        charge(budget, 1, 64);
        return value -> {
            charge(budget, 1, 0);
            return original.test(value);
        };
    }
}

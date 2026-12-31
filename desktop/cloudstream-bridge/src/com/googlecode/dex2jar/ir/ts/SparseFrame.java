package com.googlecode.dex2jar.ir.ts;

import java.util.Arrays;

/** The values that exist before a statement, sorted by their local's index. */
final class SparseFrame<V> {
  int[] locals;
  private Object[] values;
  int size;

  SparseFrame(int capacity) {
    locals = new int[capacity];
    values = new Object[capacity];
  }

  @SuppressWarnings("unchecked")
  V value(int at) { return (V) values[at]; }

  /** The value of {@code local}, or null. */
  V get(int local) {
    int at = Arrays.binarySearch(locals, 0, size, local);
    return at < 0 ? null : value(at);
  }

  /** Adds a value whose local comes after all others here. */
  void append(int local, V v) {
    locals[size] = local;
    values[size++] = v;
  }

  void put(int local, V v) {
    int at = Arrays.binarySearch(locals, 0, size, local);
    if (at < 0) {
      at = -at - 1;
      if (size == locals.length) {
        locals = Arrays.copyOf(locals, size + 4);
        values = Arrays.copyOf(values, size + 4);
      }
      System.arraycopy(locals, at, locals, at + 1, size - at);
      System.arraycopy(values, at, values, at + 1, size - at);
      locals[at] = local;
      size++;
    }
    values[at] = v;
  }

  /** A copy in which {@code local} has the value {@code v}. */
  SparseFrame<V> with(int local, V v) {
    SparseFrame<V> f = new SparseFrame<>(size + 1);
    System.arraycopy(locals, 0, f.locals, 0, size);
    System.arraycopy(values, 0, f.values, 0, size);
    f.size = size;
    f.put(local, v);
    return f;
  }
}

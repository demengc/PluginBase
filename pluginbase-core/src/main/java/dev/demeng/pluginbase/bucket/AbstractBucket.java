/*
 * MIT License
 *
 * Copyright (c) lucko (Luck) <luck@lucko.me>
 * Copyright (c) lucko/helper contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package dev.demeng.pluginbase.bucket;

import com.google.common.collect.ImmutableList;
import dev.demeng.pluginbase.bucket.partitioning.PartitioningStrategy;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * An abstract implementation of {@link Bucket}.
 *
 * @param <E> the element type
 */
public abstract class AbstractBucket<E> extends AbstractSet<E> implements Bucket<E> {

  /** The function used to partition objects */
  protected final PartitioningStrategy<E> strategy;

  /** The number of partitions in this bucket */
  protected final int size;

  /** The content in the bucket */
  protected final Set<E> content;

  /** The partitions in the bucket */
  protected final ImmutableList<Set<E>> partitions;

  /**
   * A view of the {@link #partitions} list - with all contained values wrapped by {@link SetView}.
   */
  protected final ImmutableList<BucketPartition<E>> partitionView;

  /** A cycle of the partitions in this bucket */
  private final Cycle<BucketPartition<E>> partitionCycle;

  /**
   * Creates a bucket whose sets are supplied by {@link #createSet()}. Subclasses using this
   * constructor must override {@link #createSet()}, and the override must not depend on subclass
   * state because it is invoked before the subclass constructor body runs.
   *
   * @param size The number of partitions
   * @param strategy The partitioning strategy
   */
  protected AbstractBucket(final int size, final PartitioningStrategy<E> strategy) {
    this(size, strategy, null);
  }

  /**
   * Creates a bucket whose content set and partition sets are obtained from the given supplier.
   *
   * @param size The number of partitions
   * @param strategy The partitioning strategy
   * @param setSupplier Supplies a new set for the content and each partition, or null to use {@link
   *     #createSet()}
   */
  protected AbstractBucket(
      final int size,
      final PartitioningStrategy<E> strategy,
      @Nullable final Supplier<Set<E>> setSupplier) {
    final Supplier<Set<E>> supplier = setSupplier != null ? setSupplier : this::createSet;

    this.strategy = strategy;

    this.size = size;
    this.content = supplier.get();

    final ImmutableList.Builder<Set<E>> sets = ImmutableList.builder();
    final ImmutableList.Builder<BucketPartition<E>> views = ImmutableList.builder();

    for (int i = 0; i < size; i++) {
      final Set<E> set = supplier.get();
      sets.add(set);

      final SetView view = new SetView(set, i);
      views.add(view);
    }

    this.partitions = sets.build();
    this.partitionView = views.build();
    this.partitionCycle = Cycle.of(this.partitionView);
  }

  /**
   * Supplies the set instances to use for the content and each partition in the bucket when no set
   * supplier is passed to the constructor.
   *
   * @return a new set
   * @throws UnsupportedOperationException If not overridden
   */
  protected Set<E> createSet() {
    throw new UnsupportedOperationException(
        getClass().getName() + " must override createSet() or pass a set supplier");
  }

  @Override
  public int getPartitionCount() {
    return this.size;
  }

  @Override
  public BucketPartition<E> getPartition(final int index) {
    return this.partitionView.get(index);
  }

  @Override
  public List<BucketPartition<E>> getPartitions() {
    return this.partitionView;
  }

  @Override
  public Cycle<BucketPartition<E>> asCycle() {
    return this.partitionCycle;
  }

  @Override
  public boolean add(final E e) {
    if (e == null) {
      throw new NullPointerException("Buckets do not accept null elements.");
    }

    if (!this.content.add(e)) {
      return false;
    }

    this.partitions.get(this.strategy.allocate(e, this)).add(e);
    return true;
  }

  @Override
  public boolean remove(final Object o) {
    if (!this.content.remove(o)) {
      return false;
    }

    for (final Set<E> partition : this.partitions) {
      partition.remove(o);
    }

    return true;
  }

  @Override
  public void clear() {
    for (final Set<E> partition : this.partitions) {
      partition.clear();
    }
    this.content.clear();
  }

  @Override
  public Iterator<E> iterator() {
    return new BucketIterator();
  }

  // just delegate to the backing content set

  @Override
  public int size() {
    return this.content.size();
  }

  @Override
  public boolean isEmpty() {
    return this.content.isEmpty();
  }

  @Override
  public boolean contains(final Object o) {
    return this.content.contains(o);
  }

  /**
   * Class used to wrap the result of {@link Bucket}'s {@link #iterator()} method.
   *
   * <p>This wrapping overrides the #remove method, and ensures that when removed, elements are also
   * removed from their backing partition.
   */
  private final class BucketIterator implements Iterator<E> {

    private final Iterator<E> delegate = AbstractBucket.this.content.iterator();
    private @Nullable E current;

    @Override
    public boolean hasNext() {
      return this.delegate.hasNext();
    }

    @Override
    public E next() {
      // track the iterators cursor to handle #remove calls
      this.current = this.delegate.next();
      return this.current;
    }

    @Override
    public void remove() {
      if (this.current == null) {
        throw new IllegalStateException();
      }

      // remove from the global collection
      this.delegate.remove();

      // also remove the element from it's contained partition
      for (final Set<E> partition : AbstractBucket.this.partitions) {
        partition.remove(this.current);
      }
    }

    @Override
    public void forEachRemaining(final Consumer<? super E> action) {
      this.delegate.forEachRemaining(action);
    }
  }

  /**
   * Class used to wrap the backing sets returned by {@link #getPartition(int)}.
   *
   * <p>This wrapping prevents add operations, and propagates calls with remove objects back to the
   * parent bucket.
   */
  // BucketPartition deprecates the add methods because it does not support them.
  @SuppressWarnings("deprecation")
  private final class SetView extends AbstractSet<E> implements BucketPartition<E> {

    private final Set<E> backing;
    private final int index;

    private SetView(final Set<E> backing, final int index) {
      this.backing = backing;
      this.index = index;
    }

    @Override
    public int getPartitionIndex() {
      return this.index;
    }

    @Override
    public Iterator<E> iterator() {
      return new SetViewIterator(this.backing.iterator());
    }

    @Override
    public boolean remove(final Object o) {
      if (!this.backing.remove(o)) {
        return false;
      }

      // also remove from the bucket content set
      AbstractBucket.this.content.remove(o);
      return true;
    }

    @Override
    public void clear() {
      // remove the content of the backing from the bucket content set
      AbstractBucket.this.content.removeAll(this.backing);
      // then clear the backing
      this.backing.clear();
    }

    // just delegate

    @Override
    public int size() {
      return this.backing.size();
    }

    @Override
    public boolean isEmpty() {
      return this.backing.isEmpty();
    }

    @Override
    public boolean contains(final Object o) {
      return this.backing.contains(o);
    }

    @Override
    public Object[] toArray() {
      return this.backing.toArray();
    }

    @Override
    public <T> T[] toArray(final T[] a) {
      return this.backing.toArray(a);
    }

    @Override
    public boolean containsAll(final Collection<?> c) {
      return this.backing.containsAll(c);
    }

    @Override
    public int hashCode() {
      return this.backing.hashCode();
    }
  }

  /**
   * Wrapping around {@link SetView}'s iterators, to propagate calls to the #remove method to the
   * parent bucket.
   */
  private final class SetViewIterator implements Iterator<E> {

    private final Iterator<E> delegate;
    private @Nullable E current;

    private SetViewIterator(final Iterator<E> delegate) {
      this.delegate = delegate;
    }

    @Override
    public boolean hasNext() {
      return this.delegate.hasNext();
    }

    @Override
    public E next() {
      // track the iterators cursor to handle #remove calls
      this.current = this.delegate.next();
      return this.current;
    }

    @Override
    public void remove() {
      if (this.current == null) {
        throw new IllegalStateException();
      }

      // remove from the backing partition
      this.delegate.remove();

      // also remove from the bucket content set
      AbstractBucket.this.content.remove(this.current);
    }

    @Override
    public void forEachRemaining(final Consumer<? super E> action) {
      this.delegate.forEachRemaining(action);
    }
  }
}

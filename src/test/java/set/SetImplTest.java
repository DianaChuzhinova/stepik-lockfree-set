package set;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetImplTest {

    @Test
    void emptySetBehavior() {
        Set<Integer> set = new SetImpl<>();
        assertTrue(set.isEmpty());
        assertFalse(set.contains(10));
        assertFalse(set.remove(10));
        assertFalse(set.iterator().hasNext());
    }

    @Test
    void addRemoveContainsAndSortedIterator() {
        Set<Integer> set = new SetImpl<>();

        assertTrue(set.add(30));
        assertTrue(set.add(10));
        assertTrue(set.add(20));
        assertFalse(set.add(20));

        assertFalse(set.isEmpty());
        assertTrue(set.contains(10));
        assertTrue(set.contains(20));
        assertTrue(set.contains(30));
        assertFalse(set.contains(40));

        assertEquals(List.of(10, 20, 30), toList(set.iterator()));

        assertTrue(set.remove(20));
        assertFalse(set.remove(20));
        assertFalse(set.contains(20));
        assertEquals(List.of(10, 30), toList(set.iterator()));

        assertTrue(set.remove(10));
        assertTrue(set.remove(30));
        assertTrue(set.isEmpty());
        assertEquals(List.of(), toList(set.iterator()));
    }

    @Test
    void nullArgumentsThrowNullPointerException() {
        Set<Integer> set = new SetImpl<>();
        assertThrows(NullPointerException.class, () -> set.add(null));
        assertThrows(NullPointerException.class, () -> set.remove(null));
        assertThrows(NullPointerException.class, () -> set.contains(null));
    }

    @Test
    void concurrentAddsAndRemovalsPreserveAllUniqueElements() throws Exception {
        Set<Integer> set = new SetImpl<>();
        int threadCount = 4;
        int itemsPerThread = 250;

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            futures.add(pool.submit(() -> {
                startLatch.await();
                int base = threadId * itemsPerThread;
                for (int i = 0; i < itemsPerThread; i++) {
                    assertTrue(set.add(base + i));
                }
                for (int i = 0; i < itemsPerThread; i += 2) {
                    assertTrue(set.remove(base + i));
                }
                return null;
            }));
        }

        startLatch.countDown();
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();

        List<Integer> actual = toList(set.iterator());
        assertEquals((threadCount * itemsPerThread) / 2, actual.size());

        for (int t = 0; t < threadCount; t++) {
            int base = t * itemsPerThread;
            for (int i = 0; i < itemsPerThread; i++) {
                boolean expectedPresent = (i % 2 != 0);
                assertEquals(expectedPresent, set.contains(base + i));
            }
        }
    }

    private static <T> List<T> toList(Iterator<T> iterator) {
        List<T> result = new ArrayList<>();
        while (iterator.hasNext()) {
            result.add(iterator.next());
        }
        return result;
    }
}

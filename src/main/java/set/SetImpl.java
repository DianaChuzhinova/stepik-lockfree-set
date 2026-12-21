package set;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicStampedReference;

/**
 * Неблокирующая (lock-free) реализация множества на базе отсортированного односвязного списка.
 * Использует алгоритм Харриса-Майкла с логическим удалением узлов через младший бит штампа.
 *
 * @param <T> тип ключей множества
 */
public class SetImpl<T extends Comparable<T>> implements Set<T> {

    /**
     * Узел односвязного списка.
     * В stamp храним флаг удаления в младшем бите (0 - живой, 1 - удалён)
     * и счётчик изменений ссылки next в старших битах (защита от ABA).
     */
    private static final class Node<T> {
        final T value;
        final AtomicStampedReference<Node<T>> next;

        Node(T value, Node<T> nextNode) {
            this.value = value;
            this.next = new AtomicStampedReference<>(nextNode, 0);
        }
    }

    /**
     * Окно поиска: соседние узлы (pred -> curr) и версия ссылки pred.next.
     * Создаётся один раз на вызов метода, чтобы не тратить память при повторах CAS.
     */
    private static final class Window<T> {
        Node<T> pred;
        Node<T> curr;
        int predStamp;
    }

    // Граничные узлы списка (head и tail), их значения равны null и никогда не удаляются
    private final Node<T> tail = new Node<>(null, null);
    private final Node<T> head = new Node<>(null, tail);

    public SetImpl() {
    }

    /**
     * Ищет место для ключа value и попутно физически вырезает удалённые узлы.
     */
    private void find(T value, Window<T> out, int[] stampHolder) {
        retry:
        while (true) {
            Node<T> pred = head;
            Node<T> curr = pred.next.get(stampHolder);
            int predStamp = stampHolder[0];

            while (true) {
                if (curr == tail) {
                    out.pred = pred;
                    out.curr = curr;
                    out.predStamp = predStamp;
                    return;
                }

                Node<T> succ = curr.next.get(stampHolder);
                int currStamp = stampHolder[0];

                // Если младший бит равен 1, узел логически удалён — вырезаем его из списка
                if ((currStamp & 1) != 0) {
                    int nextPredStamp = (predStamp + 2) & ~1;
                    if (!pred.next.compareAndSet(curr, succ, predStamp, nextPredStamp)) {
                        // Сосед изменился раньше нас — начинаем проход сначала
                        continue retry;
                    }
                    curr = succ;
                    predStamp = nextPredStamp;
                    continue;
                }

                if (curr.value.compareTo(value) >= 0) {
                    out.pred = pred;
                    out.curr = curr;
                    out.predStamp = predStamp;
                    return;
                }

                pred = curr;
                predStamp = currStamp;
                curr = succ;
            }
        }
    }

    @Override
    public boolean add(T value) {
        Objects.requireNonNull(value, "Key must not be null");

        // Выделяем вспомогательные объекты один раз до цикла повторов
        Window<T> window = new Window<>();
        int[] stampHolder = new int[1];
        Node<T> newNode = null;

        while (true) {
            find(value, window, stampHolder);
            Node<T> pred = window.pred;
            Node<T> curr = window.curr;

            // Такой ключ уже есть в множестве
            if (curr != tail && curr.value.compareTo(value) == 0) {
                return false;
            }

            // Создаём новый узел только один раз; при срыве CAS просто обновляем его ссылку next
            if (newNode == null) {
                newNode = new Node<>(value, curr);
            } else {
                newNode.next.set(curr, 0);
            }

            int nextStamp = (window.predStamp + 2) & ~1;
            if (pred.next.compareAndSet(curr, newNode, window.predStamp, nextStamp)) {
                return true;
            }
        }
    }

    @Override
    public boolean remove(T value) {
        Objects.requireNonNull(value, "Key must not be null");

        Window<T> window = new Window<>();
        int[] stampHolder = new int[1];

        while (true) {
            find(value, window, stampHolder);
            Node<T> pred = window.pred;
            Node<T> curr = window.curr;

            if (curr == tail || curr.value.compareTo(value) != 0) {
                return false;
            }

            Node<T> succ = curr.next.get(stampHolder);
            int currStamp = stampHolder[0];
            if ((currStamp & 1) != 0) {
                // Узел уже успел удалить другой поток
                continue;
            }

            // Сначала логически помечаем узел удалённым (ставим младший бит в 1)
            if (!curr.next.compareAndSet(succ, succ, currStamp, currStamp | 1)) {
                continue;
            }

            // Пробуем сразу физически вырезать узел (если не получится, его вырежет find)
            pred.next.compareAndSet(curr, succ, window.predStamp, (window.predStamp + 2) & ~1);
            return true;
        }
    }

    @Override
    public boolean contains(T value) {
        Objects.requireNonNull(value, "Key must not be null");

        int[] stampHolder = new int[1];
        Node<T> curr = head.next.getReference();

        // Проходим по списку без циклов повтора и без CAS (wait-free для конечных типов)
        while (curr != tail && curr.value.compareTo(value) < 0) {
            curr = curr.next.getReference();
        }

        if (curr == tail || curr.value.compareTo(value) != 0) {
            return false;
        }

        curr.next.get(stampHolder);
        return (stampHolder[0] & 1) == 0;
    }

    @Override
    public boolean isEmpty() {
        int[] stampHolder = new int[1];

        while (true) {
            Node<T> first = head.next.get(stampHolder);
            int headStamp = stampHolder[0];
            if (first == tail) {
                return true;
            }

            Node<T> succ = first.next.get(stampHolder);
            int firstStamp = stampHolder[0];
            if ((firstStamp & 1) == 0) {
                return false;
            }

            // Первый узел уже логически удалён — помогаем его вырезать и проверяем заново
            head.next.compareAndSet(first, succ, headStamp, (headStamp + 2) & ~1);
        }
    }

    @Override
    public Iterator<T> iterator() {
        int[] stampHolder = new int[1];
        List<Node<T>> prevNodes = new ArrayList<>();
        List<Integer> prevStamps = new ArrayList<>();
        List<Node<T>> currNodes = new ArrayList<>();
        List<Integer> currStamps = new ArrayList<>();

        boolean hasPrev = false;

        while (true) {
            currNodes.clear();
            currStamps.clear();

            // Если во время обхода встретили удалённый узел, помогаем вырезать его и начинаем сбор заново
            if (!collect(stampHolder, currNodes, currStamps)) {
                hasPrev = false;
                continue;
            }

            // Пустой снимок можно вернуть сразу без второго прохода
            if (currNodes.isEmpty()) {
                return Collections.emptyIterator();
            }

            if (hasPrev && isSameSnapshot(prevNodes, prevStamps, currNodes, currStamps)) {
                List<T> result = new ArrayList<>(currNodes.size());
                for (Node<T> node : currNodes) {
                    result.add(node.value);
                }
                return Collections.unmodifiableList(result).iterator();
            }

            // Сохраняем текущий проход как предыдущий и делаем повторный снимок для проверки согласованности
            List<Node<T>> tmpNodes = prevNodes;
            prevNodes = currNodes;
            currNodes = tmpNodes;

            List<Integer> tmpStamps = prevStamps;
            prevStamps = currStamps;
            currStamps = tmpStamps;

            hasPrev = true;
        }
    }

    /**
     * Один проход по списку с сохранением всех живых узлов и их штампов.
     * Возвращает false, если встретился логически удалённый узел.
     */
    private boolean collect(int[] stampHolder, List<Node<T>> nodesOut, List<Integer> stampsOut) {
        Node<T> pred = head;
        Node<T> curr = pred.next.get(stampHolder);
        int predStamp = stampHolder[0];

        // Первым элементом сохраняем штамп head, чтобы отследить вставки в самое начало
        stampsOut.add(predStamp);

        while (curr != tail) {
            Node<T> succ = curr.next.get(stampHolder);
            int currStamp = stampHolder[0];

            if ((currStamp & 1) != 0) {
                pred.next.compareAndSet(curr, succ, predStamp, (predStamp + 2) & ~1);
                return false;
            }

            nodesOut.add(curr);
            stampsOut.add(currStamp);

            pred = curr;
            predStamp = currStamp;
            curr = succ;
        }

        return true;
    }

    /**
     * Сравнивает два последовательных прохода по ссылкам на узлы и штампам (защита от ABA).
     */
    private boolean isSameSnapshot(
            List<Node<T>> prevNodes,
            List<Integer> prevStamps,
            List<Node<T>> currNodes,
            List<Integer> currStamps
    ) {
        if (prevNodes.size() != currNodes.size() || prevStamps.size() != currStamps.size()) {
            return false;
        }
        for (int i = 0; i < prevStamps.size(); i++) {
            if (!prevStamps.get(i).equals(currStamps.get(i))) {
                return false;
            }
        }
        for (int i = 0; i < prevNodes.size(); i++) {
            if (prevNodes.get(i) != currNodes.get(i)) {
                return false;
            }
        }
        return true;
    }
}

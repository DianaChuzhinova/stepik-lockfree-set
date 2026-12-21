package set;

import org.jetbrains.kotlinx.lincheck.LinChecker;
import org.jetbrains.kotlinx.lincheck.annotations.Operation;
import org.jetbrains.kotlinx.lincheck.annotations.Param;
import org.jetbrains.kotlinx.lincheck.paramgen.IntGen;
import org.jetbrains.kotlinx.lincheck.strategy.managed.modelchecking.ModelCheckingOptions;
import org.jetbrains.kotlinx.lincheck.strategy.stress.StressOptions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

@Param(name = "key", gen = IntGen.class, conf = "1:5")
public class SetImplLincheckTest {

    private final Set<Integer> set = new SetImpl<>();

    @Operation
    public boolean add(@Param(name = "key") int value) {
        return set.add(value);
    }

    @Operation
    public boolean remove(@Param(name = "key") int value) {
        return set.remove(value);
    }

    @Operation
    public boolean contains(@Param(name = "key") int value) {
        return set.contains(value);
    }

    @Operation
    public boolean isEmpty() {
        return set.isEmpty();
    }

    @Operation
    public List<Integer> iterate() {
        List<Integer> snapshot = new ArrayList<>();
        Iterator<Integer> iterator = set.iterator();
        while (iterator.hasNext()) {
            snapshot.add(iterator.next());
        }
        return snapshot;
    }

    @Test
    public void stressTest() {
        StressOptions options = new StressOptions()
                .actorsBefore(2)
                .threads(3)
                .actorsPerThread(3)
                .actorsAfter(2)
                .iterations(50)
                .invocationsPerIteration(1000);
        LinChecker.check(SetImplLincheckTest.class, options);
    }

    @Test
    public void modelCheckingTest() {
        ModelCheckingOptions options = new ModelCheckingOptions()
                .actorsBefore(2)
                .threads(2)
                .actorsPerThread(3)
                .actorsAfter(1)
                .iterations(50)
                .invocationsPerIteration(1000)
                .checkObstructionFreedom(true);
        LinChecker.check(SetImplLincheckTest.class, options);
    }
}

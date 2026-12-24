package me.general_breddok.blockdisplaycreator.render;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ParcelTest {

    private static List<Object> packets(int from, int count) {
        return new ArrayList<>(IntStream.range(from, from + count).boxed().toList());
    }

    @Test
    void whatABlockAndTheNextOnesSendGoesInOneBundle() {
        Parcel parcel = new Parcel();
        parcel.add(packets(0, 1));
        parcel.add(packets(1, 3));
        parcel.add(packets(4, 1));
        assertEquals(List.of(packets(0, 5)), parcel.bundles());
    }

    @Test
    void nothingIsSentForNothing() {
        Parcel parcel = new Parcel();
        assertTrue(parcel.bundles().isEmpty());
        parcel.add(List.of());
        assertTrue(parcel.bundles().isEmpty());
    }

    @Test
    void aModelIsNotCutToFillABundle() {
        Parcel parcel = new Parcel();
        parcel.add(packets(0, Parcel.FULL - 1));
        parcel.add(packets(1000, 2));
        assertEquals(List.of(packets(0, Parcel.FULL - 1), packets(1000, 2)), parcel.bundles());
        parcel.add(packets(2000, 700));
        parcel.add(packets(3000, 1));
        assertEquals(List.of(Parcel.FULL - 1, 2, 700, 1), parcel.bundles().stream().map(List::size).toList());
    }

    @Test
    void noBundleComesNearWhatAClientRefuses() {
        Parcel parcel = new Parcel();
        parcel.add(packets(0, 5000));
        assertEquals(List.of(Parcel.LIMIT, Parcel.LIMIT, 1000), parcel.bundles().stream().map(List::size).toList());
        assertTrue(Parcel.LIMIT < 4096 / 2);
    }

    @Test
    void theOrderIsKeptWhateverIsAdded() {
        Random random = new Random(5);
        for (int round = 0; round < 200; round++) {
            Parcel parcel = new Parcel();
            List<Object> all = new ArrayList<>();
            for (int i = 0; i < random.nextInt(60); i++) {
                List<Object> added = packets(all.size(), random.nextInt(10) == 0 ? random.nextInt(4500) : random.nextInt(40));
                all.addAll(added);
                parcel.add(added);
            }
            assertEquals(all, parcel.bundles().stream().flatMap(List::stream).toList());
            assertTrue(parcel.bundles().stream().allMatch(bundle -> !bundle.isEmpty() && bundle.size() <= Parcel.LIMIT));
        }
    }
}

package me.general_breddok.blockdisplaycreator.common;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.experimental.FieldDefaults;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@EqualsAndHashCode
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class Cooldown<K> {
    Map<K, Long> timestamps = new ConcurrentHashMap<>();
    @Getter
    long cooldownValue;
    @Getter
    int timeDivider;

    public Cooldown(long cooldownValue, int timeDivider) {
        if (cooldownValue < 0) {
            cooldownValue = 0;
        }

        if (cooldownValue <= 0) {
            cooldownValue = 1;
        }

        this.cooldownValue = cooldownValue;
        this.timeDivider = timeDivider;
    }

    public Cooldown(long cooldownValue) {
        this(cooldownValue, 1);
    }


    /**
     * Whether the time since the last one that passed is over; this one then becomes the last.
     */
    public boolean check(K key) {
        long currentTime = getCurrentTimeUnit();
        boolean[] passes = new boolean[1];
        this.timestamps.compute(key, (who, last) -> {
            passes[0] = last == null || currentTime - last > this.cooldownValue;
            return passes[0] ? Long.valueOf(currentTime) : last;
        });
        return passes[0];
    }

    public long remaining(K key) {
        Long lastTime = timestamps.get(key);
        if (lastTime == null) return 0L;

        long elapsed = getCurrentTimeUnit() - lastTime;
        return Math.max(0L, cooldownValue - elapsed);
    }

    private long getCurrentTimeUnit() {
        return System.currentTimeMillis() / timeDivider;
    }

    public void reset(K key) {
        timestamps.remove(key);
    }
}

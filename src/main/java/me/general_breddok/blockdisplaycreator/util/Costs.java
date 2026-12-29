package me.general_breddok.blockdisplaycreator.util;

import org.jetbrains.annotations.NotNull;

import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * What the plugin's work costs the server, part by part: the whole of a tick on the server thread, whatever started it (its
 * tick, a reload, an event), its longest tick and what that one was made of, then the work done on the threads the worlds
 * tick on. Told by {@code /bdc animation stats}. An average says nothing of a tick that takes a hundred times its share: the
 * longest does.
 */
public final class Costs {

    /**
     * The parts of the work.
     */
    public enum Part {
        /**
         * What the workers prepared put in service: models, blocks of the chunks that loaded.
         */
        ARRIVALS("arrivals"),
        /**
         * The chunks that loaded, handed to the workers.
         */
        CHUNKS("chunks"),
        /**
         * A model read there and then, for a plugin or a placement that could not wait for the workers.
         */
        MODELS("models"),
        PLAYERS("players"),
        FRAMES("frames"),
        VISIBLE_IF("visible-if"),
        /**
         * What walls hide from the players.
         */
        WALLS("walls"),
        SENDING("sending"),
        RELOAD("reload"),
        COUNTS("island counts"),
        CLICK_BOXES("click boxes"),
        PREVIEWS("previews"),
        CHUNK_LOADS("chunk loads");

        private final String shown;

        Part(String shown) {
            this.shown = shown;
        }
    }

    private static final int PARTS = Part.values().length;
    private static final int DEEPEST = 32;
    private static final long MILLISECOND = 1_000_000L;

    /**
     * The thread that ticks the server: only it writes what follows, but {@code elsewhere}.
     */
    private static volatile Thread server;
    /**
     * For each part being timed, one inside the other, the time of those inside it.
     */
    private static final long[] inside = new long[DEEPEST];
    private static int depth;
    private static final long[] tick = new long[PARTS];
    private static long tickTotal;

    private static LocalTime from = LocalTime.now();
    private static long ticks;
    private static long total;
    private static long overOne;
    private static final long[] longest = new long[PARTS];
    private static long longestTotal;
    private static LocalTime longestAt = from;

    private static final LongAdder[] elsewhere = new LongAdder[PARTS];
    private static final AtomicLong[] elsewhereLongest = new AtomicLong[PARTS];

    static {
        for (int i = 0; i < PARTS; i++) {
            elsewhere[i] = new LongAdder();
            elsewhereLongest[i] = new AtomicLong();
        }
    }

    private Costs() {
    }

    /**
     * Starts timing a part: what is given goes back to {@link #end}, in a finally.
     */
    public static long begin() {
        if (Thread.currentThread() == server && depth < DEEPEST) {
            inside[depth++] = 0;
        }
        return System.nanoTime();
    }

    public static void end(@NotNull Part part, long begun) {
        long spent = System.nanoTime() - begun;
        int index = part.ordinal();
        if (Thread.currentThread() != server) {
            elsewhere[index].add(spent);
            elsewhereLongest[index].accumulateAndGet(spent, Math::max);
            return;
        }
        if (depth == 0) {
            return;
        }
        tick[index] += spent - inside[--depth];
        if (depth > 0) {
            inside[depth - 1] += spent;
        } else {
            tickTotal += spent;
        }
    }

    /**
     * A tick of the server begins, on its thread: what was timed since the one before is a tick's worth.
     */
    public static void nextTick() {
        if (server != Thread.currentThread()) {
            // the first tick: what the start took is no tick's, nor the work of a world
            server = Thread.currentThread();
            from = LocalTime.now();
            for (int i = 0; i < PARTS; i++) {
                elsewhere[i].reset();
                elsewhereLongest[i].set(0);
            }
        } else {
            ticks++;
            total += tickTotal;
            overOne += tickTotal > MILLISECOND ? 1 : 0;
            if (tickTotal > longestTotal) {
                longestTotal = tickTotal;
                longestAt = LocalTime.now();
                System.arraycopy(tick, 0, longest, 0, PARTS);
            }
        }
        Arrays.fill(tick, 0);
        tickTotal = 0;
        depth = 0;
    }

    /**
     * What the work cost since this was last asked, then counted afresh. Asked on the server thread.
     */
    @NotNull
    public static String take() {
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "Server thread since %s: %.1f µs a tick over %d ticks, %d of them over 1 ms, the longest %.2f ms at %s",
                from.truncatedTo(ChronoUnit.SECONDS), total / 1000.0 / Math.max(1, ticks), ticks, overOne, longestTotal / 1e6, longestAt.truncatedTo(ChronoUnit.SECONDS)));
        String separator = " (";
        for (Part part : Part.values()) {
            long spent = longest[part.ordinal()];
            if (spent >= 5_000) {
                text.append(separator).append(part.shown).append(String.format(Locale.ROOT, " %.2f", spent / 1e6));
                separator = ", ";
            }
        }
        text.append(separator.equals(", ") ? ")" : "").append("; world threads: ");
        separator = "";
        for (Part part : Part.values()) {
            long spent = elsewhere[part.ordinal()].sumThenReset();
            long most = elsewhereLongest[part.ordinal()].getAndSet(0);
            if (spent > 0) {
                text.append(separator).append(part.shown).append(String.format(Locale.ROOT, " %.1f ms in all, the longest %.2f ms", spent / 1e6, most / 1e6));
                separator = ", ";
            }
        }
        text.append(separator.isEmpty() ? "nothing" : "");
        Arrays.fill(longest, 0);
        longestTotal = 0;
        ticks = 0;
        total = 0;
        overOne = 0;
        from = LocalTime.now();
        longestAt = from;
        return text.toString();
    }
}

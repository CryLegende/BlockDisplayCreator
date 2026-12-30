package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.Bukkit;
import org.bukkit.UnsafeValues;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The few server internals needed to show display entities to players without the entities existing on the
 * server: reading the synced data of an entity, building the spawn, data and removal packets, sending them.
 * <p>
 * Everything is looked up once, by its Mojang name. On a server where what every model needs is missing,
 * {@link #create()} fails; what only some of them need is told by {@link #losses()}, and left out.
 */
final class NmsBridge {

    private final MethodHandle getHandle;
    private final MethodHandle getEntityData;
    private final MethodHandle getType;
    private final MethodHandle getNonDefaultValues;
    private final MethodHandle newAddEntity;
    private final MethodHandle newSetData;
    private final MethodHandle newRemove;
    private final MethodHandle newBundle;
    private final MethodHandle getConnection;
    private final MethodHandle send;
    private final MethodHandle nextEntityId;
    private final Object noMovement;
    /**
     * What moving a display entity takes, or null on a server that names it otherwise: models are then shown
     * without their animations.
     */
    private final Poses poses;
    /**
     * What teleporting an entity and setting its flags takes, or null on a server that names it otherwise: display
     * entities can then not be moved once shown.
     */
    private final Moves moves;
    /**
     * What this server names otherwise, and what is not shown for it, one line each.
     */
    private final List<String> losses = new java.util.ArrayList<>();
    /**
     * Reads where an entity stands without creating anything, or null on a server that names it otherwise: the
     * Bukkit locations are read instead.
     */
    private final Positions positions;
    /**
     * Builds the packet that makes entities ride another, or null on a server that names it otherwise: models are then
     * shown without their root motion.
     */
    private final Passengers passengers;
    /**
     * Builds the packet that turns an entity (its yaw and pitch, in 256ths of a turn), or null on a server that names it
     * otherwise: models are then shown without their spin.
     */
    private final MethodHandle newRotation;

    /**
     * Builds the packet that moves an entity by a little, counted from where the one before it or its spawn left it, five
     * times smaller than a teleport; and the move itself, an object since Minecraft 26.4 (null before). Null on a server that
     * names it otherwise: whole models are then teleported at each of their frames.
     */
    private final MethodHandle newStep;
    private final MethodHandle newDelta;
    /**
     * Makes the entities of a summon command without a world, or null on a server that names it otherwise: models are then
     * read from entities summoned for an instant.
     */
    @Nullable
    private final Maker maker;

    private NmsBridge() throws ReflectiveOperationException {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        String craftBukkit = Bukkit.getServer().getClass().getPackage().getName();

        Method handle = Class.forName(craftBukkit + ".entity.CraftEntity").getMethod("getHandle");
        Class<?> entity = handle.getReturnType();
        this.getHandle = lookup.unreflect(handle);

        Method entityData = entity.getMethod("getEntityData");
        this.getEntityData = lookup.unreflect(entityData);
        this.getNonDefaultValues = lookup.unreflect(entityData.getReturnType().getMethod("getNonDefaultValues"));

        Method type = entity.getMethod("getType");
        this.getType = lookup.unreflect(type);

        Class<?> vec3 = Class.forName("net.minecraft.world.phys.Vec3");
        this.noMovement = vec3.getField("ZERO").get(null);

        String packets = "net.minecraft.network.protocol.game.";
        this.newAddEntity = lookup.findConstructor(Class.forName(packets + "ClientboundAddEntityPacket"),
                MethodType.methodType(void.class, int.class, UUID.class, double.class, double.class, double.class,
                        float.class, float.class, type.getReturnType(), int.class, vec3, double.class))
                .asType(MethodType.methodType(Object.class, int.class, UUID.class, double.class, double.class, double.class,
                        float.class, float.class, Object.class, int.class, Object.class, double.class));
        this.newSetData = lookup.findConstructor(Class.forName(packets + "ClientboundSetEntityDataPacket"),
                MethodType.methodType(void.class, int.class, List.class)).asType(MethodType.methodType(Object.class, int.class, List.class));
        this.newRemove = lookup.findConstructor(Class.forName(packets + "ClientboundRemoveEntitiesPacket"),
                MethodType.methodType(void.class, int[].class));
        this.newBundle = lookup.findConstructor(Class.forName(packets + "ClientboundBundlePacket"),
                MethodType.methodType(void.class, Iterable.class));

        Class<?> serverPlayer = Class.forName(craftBukkit + ".entity.CraftPlayer").getMethod("getHandle").getReturnType();
        Field connection = serverPlayer.getField("connection");
        this.getConnection = lookup.unreflectGetter(connection);
        this.send = lookup.unreflect(connection.getType().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet")));

        this.nextEntityId = entityIdSource(lookup, craftBukkit);

        Poses poses;
        try {
            poses = new Poses(type.getDeclaringClass().getClassLoader());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            poses = null;
            this.losses.add("models stand still at the size of their file: no animation, no turn towards the players (" + e + ")");
        }
        this.poses = poses;

        Moves moves;
        try {
            moves = new Moves(lookup, packets, vec3, this.noMovement, type.getDeclaringClass().getClassLoader());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            moves = null;
            this.losses.add("nobody can move custom blocks with the gizmo nor see them before placing them, and models that move as a whole or spin stay in place ("
                    + e + ")");
        }
        this.moves = moves;

        Positions positions;
        try {
            positions = new Positions(lookup, handle, entity, vec3);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            positions = null;
        }
        this.positions = positions;

        Passengers riders;
        try {
            riders = new Passengers(packets, type.getDeclaringClass().getClassLoader());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            riders = null;
            this.losses.add("models that move as a whole (root) stay in place (" + e + ")");
        }
        this.passengers = riders;

        MethodHandle rotation;
        try {
            rotation = lookup.findConstructor(Class.forName(packets + "ClientboundMoveEntityPacket$Rot", true, type.getDeclaringClass().getClassLoader()),
                    MethodType.methodType(void.class, int.class, byte.class, byte.class, boolean.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            rotation = null;
            this.losses.add("the parts that spin stay still (" + e + ")");
        }
        this.newRotation = rotation;

        MethodHandle step = null;
        MethodHandle delta = null;
        try {
            ClassLoader server = type.getDeclaringClass().getClassLoader();
            Class<?> move = Class.forName(packets + "ClientboundMoveEntityPacket$Pos", true, server);
            try {
                delta = lookup.findConstructor(Class.forName(packets + "VecDelta$Linear", true, server),
                        MethodType.methodType(void.class, short.class, short.class, short.class));
                step = lookup.findConstructor(move, MethodType.methodType(void.class, int.class, Class.forName(packets + "VecDelta", true, server), boolean.class));
            } catch (ReflectiveOperationException e) {
                delta = null;
                step = lookup.findConstructor(move, MethodType.methodType(void.class, int.class, short.class, short.class, short.class, boolean.class));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // nothing is lost to the players: a teleport does the same
            step = null;
        }
        // where every client counts them from has to be known: see placePacket
        this.newStep = this.moves != null && this.moves.newPlace != null ? step : null;
        this.newDelta = delta;

        ThreadLocal<?> running;
        try {
            Field context = Class.forName("net.minecraft.commands.Commands", false, type.getDeclaringClass().getClassLoader())
                    .getDeclaredField("CURRENT_EXECUTION_CONTEXT");
            context.setAccessible(true);
            running = (ThreadLocal<?>) context.get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            running = null;
        }
        this.runningCommand = running;

        Maker maker;
        try {
            maker = new Maker(entity, type.getDeclaringClass().getClassLoader());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            maker = null;
            this.losses.add("models are read from entities summoned for an instant, on the server thread: a tick waits for each one read (" + e + ")");
        }
        this.maker = maker;
    }

    /**
     * Where the server keeps the command it is running on a thread, or null on a server that names it otherwise.
     */
    private final ThreadLocal<?> runningCommand;

    /**
     * Whether a command is being run on this thread, or it cannot be told: a command dispatched now would only run once
     * that one ends, so a model cannot be read by summoning it.
     */
    boolean inCommand() {
        return this.runningCommand == null || this.runningCommand.get() != null;
    }

    /**
     * Whether commands can be run at once on this thread, whatever runs there: no command does, or the one that does
     * can be set aside for them (see {@link #outsideCommand}).
     */
    boolean canRunCommandsNow() {
        return this.runningCommand != null;
    }

    /**
     * Runs something that dispatches commands as if no command were running on this thread: the commands it dispatches
     * run at once, to their end, as a command of their own, instead of being queued after the command running (they
     * would then only run once it ends: a model read by its summon commands would find nothing, and the entities they
     * summon would stay in the world). The command running is set aside meanwhile and given back after, its queue
     * untouched. On a server where it cannot be told, the thing is run as it is.
     */
    <T> T outsideCommand(java.util.function.Supplier<T> action) {
        if (this.runningCommand == null) {
            return action.get();
        }
        @SuppressWarnings("unchecked")
        ThreadLocal<Object> context = (ThreadLocal<Object>) this.runningCommand;
        Object running = context.get();
        if (running == null) {
            return action.get();
        }
        context.set(null);
        try {
            return action.get();
        } finally {
            context.set(running);
        }
    }

    /**
     * Makes entities as the summon command does, from the text it is given, without adding them to a world: the game reads the
     * text, creates each entity and seats its passengers on it. Nothing of that is bound to the server thread, but for a text
     * that names players or scores (see {@link #asksServer}): the world is only told to the entities, which never join it.
     */
    private static final class Maker {
        private final Object level;
        private final Method parse;
        private final Method load;
        /**
         * What the game is told the entities are made for.
         */
        private final Object reason;
        /**
         * What is done to each entity made: nothing.
         */
        private final Object untouched;
        private final Method putString;
        private final Method get;
        private final Method keys;
        private final Method bukkit;

        Maker(Class<?> entity, ClassLoader server) throws ReflectiveOperationException {
            Object world = Bukkit.getWorlds().get(0);
            this.level = world.getClass().getMethod("getHandle").invoke(world);
            Class<?> compound = Class.forName("net.minecraft.nbt.CompoundTag", true, server);
            this.parse = Class.forName("net.minecraft.nbt.TagParser", true, server).getMethod("parseCompoundFully", String.class);
            Method found = null;
            for (Method method : Class.forName("net.minecraft.world.entity.EntityType", true, server).getMethods()) {
                Class<?>[] takes = method.getParameterTypes();
                if (method.getName().equals("loadEntityRecursive") && takes.length == 4 && takes[0] == compound && takes[1].isInstance(this.level)) {
                    found = method;
                }
            }
            if (found == null) {
                throw new NoSuchMethodException("EntityType.loadEntityRecursive");
            }
            this.load = found;
            Class<?> reasons = Class.forName("net.minecraft.world.entity.EntitySpawnReason", true, server);
            Object command = reasons.getField("COMMAND").get(null);
            Class<?> asked = found.getParameterTypes()[2];
            // an object holding the reason since Minecraft 26.4
            this.reason = asked == reasons ? command : asked.getConstructor(reasons, boolean.class).newInstance(command, false);
            Class<?> done = found.getParameterTypes()[3];
            this.untouched = done == java.util.function.Function.class ? java.util.function.Function.identity() : done.getField("NOP").get(null);
            this.putString = compound.getMethod("putString", String.class, String.class);
            this.get = compound.getMethod("get", String.class);
            this.keys = compound.getMethod("keySet");
            this.bukkit = entity.getMethod("getBukkitEntity");
            // the game still makes what it is asked: else models go on being read from summoned entities
            Object test = parse("{Passengers:[{id:\"minecraft:item_display\"},{id:\"minecraft:text_display\",text:\"a\"}]}");
            if (written(test) != 3 || asksServer(test) || made(make("minecraft:block_display", test)) != 3) {
                throw new IllegalStateException("the entities of a summon command are made otherwise");
            }
        }

        Object parse(String nbt) throws ReflectiveOperationException {
            return this.parse.invoke(null, nbt);
        }

        @Nullable
        Entity make(String type, Object tag) throws ReflectiveOperationException {
            this.putString.invoke(tag, "id", type);
            Object entity = this.load.invoke(null, tag, this.level, this.reason, this.untouched);
            return entity == null ? null : (Entity) this.bukkit.invoke(entity);
        }

        /**
         * How many entities a text writes: one and all its passengers.
         */
        int written(Object tag) throws ReflectiveOperationException {
            int count = 1;
            if (this.get.invoke(tag, "Passengers") instanceof Iterable<?> passengers) {
                for (Object passenger : passengers) {
                    count += passenger.getClass() == tag.getClass() ? written(passenger) : 1;
                }
            }
            return count;
        }

        /**
         * Whether a text display of a summon command has the game look for something in the world: a player, a score, the
         * data of a block or an entity.
         */
        boolean asksServer(Object tag) throws ReflectiveOperationException {
            Object text = this.get.invoke(tag, "text");
            if (text != null && looksUp(text, tag.getClass())) {
                return true;
            }
            if (this.get.invoke(tag, "Passengers") instanceof Iterable<?> passengers) {
                for (Object passenger : passengers) {
                    if (passenger.getClass() == tag.getClass() && asksServer(passenger)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean looksUp(Object text, Class<?> compound) throws ReflectiveOperationException {
            if (text.getClass() == compound) {
                for (Object key : (java.util.Set<?>) this.keys.invoke(text)) {
                    if (key.equals("selector") || key.equals("score") || key.equals("nbt") || looksUp(this.get.invoke(text, key), compound)) {
                        return true;
                    }
                }
            } else if (text instanceof List<?> parts) {
                for (Object part : parts) {
                    if (looksUp(part, compound)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    /**
     * How many entities an entity made of a summon command holds: itself and all its passengers.
     */
    static int made(@Nullable Entity entity) {
        int count = entity == null ? 0 : 1;
        if (entity != null) {
            for (Entity passenger : entity.getPassengers()) {
                count += made(passenger);
            }
        }
        return count;
    }

    /**
     * Whether the entities of a summon command can be made without a world, on any thread.
     */
    boolean canMake() {
        return this.maker != null;
    }

    /**
     * The data of a summon command as the game reads it.
     *
     * @throws IllegalArgumentException when it is not one, with what the game says of it
     */
    Object readNbt(String nbt) {
        try {
            return this.maker.parse(nbt);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw new IllegalArgumentException(e.getCause().getMessage(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Whether the entities of a summon command can only be made on the server thread: one of its texts is looked up in the
     * world.
     */
    boolean asksServer(Object nbt) {
        try {
            return this.maker.asksServer(nbt);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * How many entities the data of a summon command writes.
     */
    int written(Object nbt) {
        try {
            return this.maker.written(nbt);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The entity a summon command would summon, its passengers seated on it, in no world.
     *
     * @param type what it summons: minecraft:block_display
     * @param nbt  its data, given by {@link #readNbt}
     * @return null when the game makes nothing of it
     */
    @Nullable
    Entity make(String type, Object nbt) {
        try {
            return this.maker.make(type, nbt);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw failure(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Whether the parts of a model can be turned on and on through the yaw of their entities ({@code spin}).
     */
    boolean canSpin() {
        return this.newRotation != null && this.moves != null;
    }

    /**
     * The packet that turns an entity to a yaw and a pitch, in degrees: a display glides there over its teleport
     * duration. Sent in 256ths of a turn.
     */
    Object rotationPacket(int id, float yaw, float pitch) {
        try {
            return this.newRotation.invoke(id, (byte) Math.floor(yaw * 256f / 360f), (byte) Math.floor(pitch * 256f / 360f), false);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * What the small moves of an entity are counted in: 4096ths of a block.
     */
    static final double STEP = 4096;

    /**
     * Whether a small move takes an entity that far, in 4096ths of a block.
     */
    boolean steps(long x, long y, long z) {
        return this.newStep != null && x == (short) x && y == (short) y && z == (short) z;
    }

    /**
     * The packet that moves an entity by some 4096ths of a block each way from where its last small move, its spawn or its
     * last {@link #placePacket} left it: a display glides there over its teleport duration. Null when it is too far for one,
     * 8 blocks, or on a server that does not allow it.
     */
    @Nullable
    Object stepPacket(int id, long x, long y, long z) {
        if (!steps(x, y, z)) {
            return null;
        }
        try {
            return this.newDelta != null ? this.newStep.invoke(id, this.newDelta.invoke((short) x, (short) y, (short) z), false)
                    : this.newStep.invoke(id, (short) x, (short) y, (short) z, false);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * The packet that seats entities on another, made from what the packet itself reads off the network: the id of the
     * vehicle, then those of its passengers. The server only builds it from a real entity.
     */
    private static final class Passengers {
        private final Constructor<?> read;
        private final Constructor<?> friendly;
        private final Method wrap;
        private final Method release;
        private final Method vehicle;
        private final Method riders;

        Passengers(String packets, ClassLoader server) throws ReflectiveOperationException {
            Class<?> packet = Class.forName(packets + "ClientboundSetPassengersPacket", true, server);
            Class<?> friendlyBuffer = Class.forName("net.minecraft.network.FriendlyByteBuf", true, server);
            Class<?> buffer = Class.forName("io.netty.buffer.ByteBuf", true, server);
            this.friendly = friendlyBuffer.getConstructor(buffer);
            this.read = packet.getDeclaredConstructor(friendlyBuffer);
            this.read.setAccessible(true);
            this.wrap = Class.forName("io.netty.buffer.Unpooled", true, server).getMethod("wrappedBuffer", byte[].class);
            this.release = buffer.getMethod("release");
            this.vehicle = packet.getMethod("getVehicle");
            this.riders = packet.getMethod("getPassengers");
            // the packet reads what was written: should its format change, root motion is left out
            Object test = make(7, new int[]{300, 9});
            if ((Integer) this.vehicle.invoke(test) != 7 || !java.util.Arrays.equals((int[]) this.riders.invoke(test), new int[]{300, 9})) {
                throw new IllegalStateException("ClientboundSetPassengersPacket reads another format");
            }
        }

        Object make(int vehicle, int[] passengers) throws ReflectiveOperationException {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream(8 + passengers.length * 3);
            varInt(bytes, vehicle);
            varInt(bytes, passengers.length);
            for (int passenger : passengers) {
                varInt(bytes, passenger);
            }
            Object buffer = this.wrap.invoke(null, (Object) bytes.toByteArray());
            try {
                return this.read.newInstance(this.friendly.newInstance(buffer));
            } finally {
                this.release.invoke(buffer);
            }
        }

        private static void varInt(java.io.ByteArrayOutputStream out, int value) {
            while ((value & ~0x7F) != 0) {
                out.write(value & 0x7F | 0x80);
                value >>>= 7;
            }
            out.write(value);
        }
    }

    /**
     * Whether display entities can be seated on another one shown through packets: what moving a whole model with one
     * packet (root motion) takes.
     */
    boolean canCarry() {
        return this.passengers != null && this.moves != null;
    }

    /**
     * The packet that seats entities on a vehicle: they stand where it stands and follow its moves.
     */
    Object passengersPacket(int vehicle, int[] passengers) {
        try {
            return this.passengers.make(vehicle, passengers);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Where a server-side entity stands: the object it keeps its position in, which stays the same while it does not
     * move, and the three numbers of that object, read without boxing them.
     */
    private static final class Positions {
        private final MethodHandle handle;
        private final MethodHandle position;
        private final MethodHandle x;
        private final MethodHandle y;
        private final MethodHandle z;

        Positions(MethodHandles.Lookup lookup, Method getHandle, Class<?> entity, Class<?> vec3) throws ReflectiveOperationException {
            MethodType toObject = MethodType.methodType(Object.class, Object.class);
            MethodType toDouble = MethodType.methodType(double.class, Object.class);
            this.handle = lookup.unreflect(getHandle).asType(toObject);
            this.position = lookup.findVirtual(entity, "position", MethodType.methodType(vec3)).asType(toObject);
            this.x = coordinate(lookup, vec3, "x").asType(toDouble);
            this.y = coordinate(lookup, vec3, "y").asType(toDouble);
            this.z = coordinate(lookup, vec3, "z").asType(toDouble);
        }

        private static MethodHandle coordinate(MethodHandles.Lookup lookup, Class<?> vec3, String name) throws ReflectiveOperationException {
            try {
                return lookup.findGetter(vec3, name, double.class);
            } catch (NoSuchFieldException | IllegalAccessException e) {
                return lookup.findVirtual(vec3, name, MethodType.methodType(double.class));
            }
        }
    }

    /**
     * The object a player's position is kept in: the same object for as long as he does not move. Null on a server
     * where it cannot be read.
     */
    Object position(Player player) {
        if (this.positions == null) {
            return null;
        }
        try {
            return (Object) this.positions.position.invokeExact((Object) this.positions.handle.invokeExact((Object) player));
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * The x, y or z (0, 1, 2) of a position given by {@link #position(Player)}.
     */
    double coordinate(Object position, int axis) {
        try {
            return switch (axis) {
                case 0 -> (double) this.positions.x.invokeExact(position);
                case 1 -> (double) this.positions.y.invokeExact(position);
                default -> (double) this.positions.z.invokeExact(position);
            };
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * Builds the packet that teleports an entity, and the synced values that smooth the teleports of a display.
     */
    private static final class Moves {
        private final MethodHandle newVec3;
        private final MethodHandle newPosition;
        private final MethodHandle newTeleport;
        /**
         * Builds the packet that gives an entity its whole place, and the place itself, an object since Minecraft 26.4 (null
         * before). Null on a server that names them otherwise.
         */
        @Nullable
        private final MethodHandle newPlace;
        @Nullable
        private final MethodHandle newPath;
        private final Object noMovement;
        private final Method createValue;
        private final Object teleportDurationAccessor;
        private final Object flagsAccessor;

        Moves(MethodHandles.Lookup lookup, String packets, Class<?> vec3, Object noMovement, ClassLoader server) throws ReflectiveOperationException {
            Class<?> position = Class.forName("net.minecraft.world.entity.PositionMoveRotation", true, server);
            this.newVec3 = lookup.findConstructor(vec3, MethodType.methodType(void.class, double.class, double.class, double.class));
            this.newPosition = lookup.findConstructor(position, MethodType.methodType(void.class, vec3, vec3, float.class, float.class));
            this.newTeleport = lookup.findConstructor(Class.forName(packets + "ClientboundTeleportEntityPacket", true, server),
                    MethodType.methodType(void.class, int.class, position, java.util.Set.class, boolean.class));
            this.noMovement = noMovement;
            MethodHandle place = null;
            MethodHandle path = null;
            try {
                Class<?> sync = Class.forName(packets + "ClientboundEntityPositionSyncPacket", true, server);
                try {
                    path = lookup.findConstructor(Class.forName("net.minecraft.world.entity.PositionPath$Linear", true, server), MethodType.methodType(void.class, vec3));
                    place = lookup.findConstructor(sync, MethodType.methodType(void.class, int.class,
                            Class.forName("net.minecraft.world.entity.PositionPath", true, server), float.class, float.class, float.class, boolean.class));
                } catch (ReflectiveOperationException e) {
                    path = null;
                    place = lookup.findConstructor(sync, MethodType.methodType(void.class, int.class, position, boolean.class));
                }
            } catch (ReflectiveOperationException e) {
                // whole models are then teleported at each of their frames
                place = null;
            }
            this.newPlace = place;
            this.newPath = path;

            Class<?> accessor = Class.forName("net.minecraft.network.syncher.EntityDataAccessor", true, server);
            Class<?> value = Class.forName("net.minecraft.network.syncher.SynchedEntityData$DataValue", true, server);
            this.createValue = value.getMethod("create", accessor, Object.class);
            this.teleportDurationAccessor = field(Class.forName("net.minecraft.world.entity.Display", true, server), "DATA_POS_ROT_INTERPOLATION_DURATION_ID");
            this.flagsAccessor = field(Class.forName("net.minecraft.world.entity.Entity", true, server), "DATA_SHARED_FLAGS_ID");
            Object glowColor;
            try {
                glowColor = field(Class.forName("net.minecraft.world.entity.Display", true, server), "DATA_GLOW_COLOR_OVERRIDE_ID");
            } catch (ReflectiveOperationException e) {
                // the outline then takes the colour of the team, white
                glowColor = null;
            }
            this.glowColorAccessor = glowColor;
        }

        @Nullable
        private final Object glowColorAccessor;

        @Nullable
        Object glowColor(int rgb) throws ReflectiveOperationException {
            return this.glowColorAccessor == null ? null : this.createValue.invoke(null, this.glowColorAccessor, rgb);
        }

        private static Object field(Class<?> type, String name) throws ReflectiveOperationException {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        }

        Object teleport(int id, double x, double y, double z, float yaw, float pitch) throws Throwable {
            Object where = this.newVec3.invoke(x, y, z);
            Object change = this.newPosition.invoke(where, this.noMovement, yaw, pitch);
            return this.newTeleport.invoke(id, change, java.util.Set.of(), false);
        }

        Object place(int id, double x, double y, double z, float yaw, float pitch) throws Throwable {
            Object where = this.newVec3.invoke(x, y, z);
            return this.newPath != null ? this.newPlace.invoke(id, this.newPath.invoke(where), yaw, pitch, yaw, false)
                    : this.newPlace.invoke(id, this.newPosition.invoke(where, this.noMovement, yaw, pitch), false);
        }

        Object teleportDuration(int ticks) throws ReflectiveOperationException {
            return this.createValue.invoke(null, this.teleportDurationAccessor, ticks);
        }

        Object flags(byte flags) throws ReflectiveOperationException {
            return this.createValue.invoke(null, this.flagsAccessor, flags);
        }
    }

    /**
     * Whether display entities can be teleported once shown on this server.
     */
    boolean canMove() {
        return this.moves != null;
    }

    /**
     * What models lose on this server, one line each: empty on the ones this plugin was made for.
     */
    List<String> losses() {
        return this.losses;
    }

    /**
     * The packet that teleports a shown entity, with the yaw and pitch it ends up with.
     */
    Object teleportPacket(int id, double x, double y, double z, float yaw, float pitch) {
        try {
            return this.moves.teleport(id, x, y, z, yaw, pitch);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * The same, but every client counts the small moves of the entity from there (see {@link #stepPacket}). After a teleport,
     * those of before 1.21.2 and Geyser would, the others would go on from the place before it.
     */
    Object placePacket(int id, double x, double y, double z, float yaw, float pitch) {
        try {
            return this.moves.newPlace == null ? this.moves.teleport(id, x, y, z, yaw, pitch) : this.moves.place(id, x, y, z, yaw, pitch);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * The synced values that make a display entity glide to a teleport over the given ticks instead of jumping.
     */
    List<?> teleportDurationValues(int ticks) {
        try {
            return List.of(this.moves.teleportDuration(ticks));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The synced value that sets the flags every entity has (bit 6 glowing, 0 for none).
     */
    Object flagsValue(byte flags) {
        try {
            return this.moves.flags(flags);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The synced value that gives the outline of a glowing display a colour (red, green, blue, 8 bits each), or null on
     * a server that names it otherwise: the outline is then white.
     */
    @Nullable
    Object glowColorValue(int rgb) {
        try {
            return this.moves.glowColor(rgb);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Builds the synced values that give a display entity a new transformation.
     */
    private static final class Poses {
        private final Constructor<?> decompose;
        private final Method translation;
        private final Method leftRotation;
        private final Method scale;
        private final Method rightRotation;
        private final Method createValue;
        private final Object startAccessor;
        private final Object durationAccessor;
        private final Object translationAccessor;
        private final Object leftRotationAccessor;
        private final Object scaleAccessor;
        private final Object rightRotationAccessor;
        /**
         * What hides a block behind walls needs, and nothing else: null on a server that names them otherwise, where every block is drawn.
         */
        @Nullable
        private final Object sharedFlagsAccessor;
        @Nullable
        private final Object textFlagsAccessor;
        @Nullable
        private final Object viewRangeAccessor;
        private final Object widthAccessor;
        private final Object heightAccessor;
        private final Object brightnessAccessor;
        private final Object itemAccessor;
        private final Object noItem;
        private final Method accessorId;
        private final Method valueId;
        private final Method valueOf;
        /**
         * The ids of the four fields of a transformation, as the synced values give them.
         */
        private final int durationId;
        private final int translationId;
        private final int scaleId;
        private final int leftRotationId;
        private final int rightRotationId;

        Poses(ClassLoader server) throws ReflectiveOperationException {
            // the server splits a matrix into the translation, rotations and scale a display entity is made of
            Class<?> transformation = Class.forName("com.mojang.math.Transformation", true, server);
            Constructor<?> decompose = null;
            for (Constructor<?> constructor : transformation.getConstructors()) {
                if (constructor.getParameterCount() == 1 && constructor.getParameterTypes()[0].isAssignableFrom(Matrix4f.class)) {
                    decompose = constructor;
                }
            }
            if (decompose == null) {
                throw new NoSuchMethodException("Transformation(Matrix4f)");
            }
            this.decompose = decompose;
            this.translation = either(transformation, "translation", "getTranslation");
            this.leftRotation = either(transformation, "leftRotation", "getLeftRotation");
            this.scale = either(transformation, "scale", "getScale");
            this.rightRotation = either(transformation, "rightRotation", "getRightRotation");

            Class<?> display = Class.forName("net.minecraft.world.entity.Display", true, server);
            this.startAccessor = accessor(display, "DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID");
            this.durationAccessor = accessor(display, "DATA_TRANSFORMATION_INTERPOLATION_DURATION_ID");
            this.translationAccessor = accessor(display, "DATA_TRANSLATION_ID");
            this.leftRotationAccessor = accessor(display, "DATA_LEFT_ROTATION_ID");
            this.scaleAccessor = accessor(display, "DATA_SCALE_ID");
            this.rightRotationAccessor = accessor(display, "DATA_RIGHT_ROTATION_ID");

            this.viewRangeAccessor = accessorOrNull(display.getName(), "DATA_VIEW_RANGE_ID", server);
            this.widthAccessor = accessor(display, "DATA_WIDTH_ID");
            this.heightAccessor = accessor(display, "DATA_HEIGHT_ID");
            this.brightnessAccessor = accessor(display, "DATA_BRIGHTNESS_OVERRIDE_ID");
            this.itemAccessor = accessor(Class.forName("net.minecraft.world.entity.Display$ItemDisplay", true, server), "DATA_ITEM_STACK_ID");
            this.noItem = Class.forName("net.minecraft.world.item.ItemStack", true, server).getField("EMPTY").get(null);
            this.sharedFlagsAccessor = accessorOrNull("net.minecraft.world.entity.Entity", "DATA_SHARED_FLAGS_ID", server);
            this.textFlagsAccessor = accessorOrNull("net.minecraft.world.entity.Display$TextDisplay", "DATA_STYLE_FLAGS_ID", server);

            Class<?> accessor = Class.forName("net.minecraft.network.syncher.EntityDataAccessor", true, server);
            Class<?> value = Class.forName("net.minecraft.network.syncher.SynchedEntityData$DataValue", true, server);
            this.createValue = value.getMethod("create", accessor, Object.class);
            this.accessorId = accessor.getMethod("id");
            this.valueId = value.getMethod("id");
            this.valueOf = value.getMethod("value");
            this.durationId = (Integer) this.accessorId.invoke(this.durationAccessor);
            this.translationId = (Integer) this.accessorId.invoke(this.translationAccessor);
            this.scaleId = (Integer) this.accessorId.invoke(this.scaleAccessor);
            this.leftRotationId = (Integer) this.accessorId.invoke(this.leftRotationAccessor);
            this.rightRotationId = (Integer) this.accessorId.invoke(this.rightRotationAccessor);
        }

        @Nullable
        private static Object accessorOrNull(String type, String name, ClassLoader server) {
            try {
                return accessor(Class.forName(type, true, server), name);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }

        /**
         * What these synced values give a field, null when they do not.
         */
        @Nullable
        Object value(List<?> values, @Nullable Object accessor) {
            if (accessor == null) {
                return null;
            }
            try {
                Object id = this.accessorId.invoke(accessor);
                for (Object value : values) {
                    if (id.equals(this.valueId.invoke(value))) {
                        return this.valueOf.invoke(value);
                    }
                }
            } catch (ReflectiveOperationException e) {
                // as if they did not
            }
            return null;
        }

        /**
         * The synced values of a pose without the fields that are not in {@code fields}: those of its transformation
         * ({@link DisplayModel#TRANSLATION} and the others) and its interpolation duration ({@link DisplayModel#DURATION}).
         * The start of the interpolation, and anything else, stay.
         */
        List<?> varyingOnly(List<?> values, int fields) throws ReflectiveOperationException {
            List<Object> out = new java.util.ArrayList<>(values.size());
            for (Object value : values) {
                int id = (Integer) this.valueId.invoke(value);
                int field = fieldOf(id);
                if (field == 0 || (fields & field) != 0) {
                    out.add(value);
                }
            }
            return List.copyOf(out);
        }

        /**
         * The field of a pose a synced value is, 0 for any other.
         */
        private int fieldOf(int id) {
            return id == this.translationId ? DisplayModel.TRANSLATION
                    : id == this.scaleId ? DisplayModel.SCALE
                    : id == this.leftRotationId ? DisplayModel.LEFT_ROTATION
                    : id == this.rightRotationId ? DisplayModel.RIGHT_ROTATION
                    : id == this.durationId ? DisplayModel.DURATION : 0;
        }

        /**
         * The fields (bits of {@link DisplayModel#TRANSLATION}, {@link DisplayModel#DURATION} and the others) in which
         * two poses differ, compared exactly (the bits of each number). Every field when they cannot be told apart: two
         * lists that do not hold the same synced values in the same order.
         */
        int changed(List<?> before, List<?> after) throws ReflectiveOperationException {
            if (before.size() != after.size()) {
                return DisplayModel.WHOLE_POSE | DisplayModel.DURATION;
            }
            int changed = 0;
            for (int i = 0; i < before.size(); i++) {
                int id = (Integer) this.valueId.invoke(after.get(i));
                if (id != (Integer) this.valueId.invoke(before.get(i))) {
                    // not the same synced values in the same order: nothing can be said
                    return DisplayModel.WHOLE_POSE | DisplayModel.DURATION;
                }
                int field = fieldOf(id);
                // a synced value is a record: equal when its id, its serializer and its value are (a vector or a rotation by
                // the bits of its numbers)
                if (field != 0 && !after.get(i).equals(before.get(i))) {
                    changed |= field;
                }
            }
            return changed;
        }

        /**
         * The synced values of a display entity, with the box out of which a client stops drawing it. Values that
         * already give it one are left as they are.
         */
        List<?> withCullingBox(List<?> values, float width, float height) throws ReflectiveOperationException {
            Object widthId = this.accessorId.invoke(this.widthAccessor);
            Object heightId = this.accessorId.invoke(this.heightAccessor);
            for (Object value : values) {
                Object id = this.valueId.invoke(value);
                if (id.equals(widthId) || id.equals(heightId)) {
                    return values;
                }
            }
            List<Object> boxed = new java.util.ArrayList<>(values);
            boxed.add(this.createValue.invoke(null, this.widthAccessor, width));
            boxed.add(this.createValue.invoke(null, this.heightAccessor, height));
            return List.copyOf(boxed);
        }

        /**
         * Among the synced values of a display entity, the box out of which a client stops drawing it: nothing by nothing without one,
         * which a client takes for none.
         */
        List<?> box(List<?> values) throws ReflectiveOperationException {
            Object widthId = this.accessorId.invoke(this.widthAccessor);
            Object heightId = this.accessorId.invoke(this.heightAccessor);
            Object width = null;
            Object height = null;
            for (Object value : values) {
                Object id = this.valueId.invoke(value);
                if (id.equals(widthId)) {
                    width = value;
                } else if (id.equals(heightId)) {
                    height = value;
                }
            }
            return List.of(width != null ? width : this.createValue.invoke(null, this.widthAccessor, 0f),
                    height != null ? height : this.createValue.invoke(null, this.heightAccessor, 0f));
        }

        /**
         * The synced values of a display entity with its size multiplied: the translation and the scale of its
         * transformation, and the box it is culled by. A scale left out (the default one) is given.
         */
        List<?> scaled(List<?> values, float factor) throws ReflectiveOperationException {
            Object translationId = this.accessorId.invoke(this.translationAccessor);
            Object scaleId = this.accessorId.invoke(this.scaleAccessor);
            Object widthId = this.accessorId.invoke(this.widthAccessor);
            Object heightId = this.accessorId.invoke(this.heightAccessor);
            List<Object> out = new java.util.ArrayList<>(values.size() + 1);
            boolean hasScale = false;
            for (Object value : values) {
                Object id = this.valueId.invoke(value);
                Object current = this.valueOf.invoke(value);
                if (id.equals(translationId)) {
                    out.add(this.createValue.invoke(null, this.translationAccessor, new Vector3f((org.joml.Vector3fc) current).mul(factor)));
                } else if (id.equals(scaleId)) {
                    hasScale = true;
                    out.add(this.createValue.invoke(null, this.scaleAccessor, new Vector3f((org.joml.Vector3fc) current).mul(factor)));
                } else if (id.equals(widthId)) {
                    out.add(this.createValue.invoke(null, this.widthAccessor, (Float) current * factor));
                } else if (id.equals(heightId)) {
                    out.add(this.createValue.invoke(null, this.heightAccessor, (Float) current * factor));
                } else {
                    out.add(value);
                }
            }
            if (!hasScale) {
                out.add(this.createValue.invoke(null, this.scaleAccessor, new Vector3f(factor, factor, factor)));
            }
            return List.copyOf(out);
        }

        /**
         * The synced values of a display entity whose translation is raised by a height, in blocks: a translation
         * left out (the default one) is given.
         */
        List<?> raised(List<?> values, float height) throws ReflectiveOperationException {
            return offset(values, 0, height, 0);
        }

        /**
         * The synced values of a display entity whose translation is moved, in blocks: a translation left out (the
         * default one) is given.
         */
        List<?> offset(List<?> values, float x, float y, float z) throws ReflectiveOperationException {
            Object translationId = this.accessorId.invoke(this.translationAccessor);
            List<Object> out = new java.util.ArrayList<>(values.size() + 1);
            boolean hasTranslation = false;
            for (Object value : values) {
                if (this.valueId.invoke(value).equals(translationId)) {
                    hasTranslation = true;
                    out.add(this.createValue.invoke(null, this.translationAccessor,
                            new Vector3f((org.joml.Vector3fc) this.valueOf.invoke(value)).add(x, y, z)));
                } else {
                    out.add(value);
                }
            }
            if (!hasTranslation) {
                out.add(this.createValue.invoke(null, this.translationAccessor, new Vector3f(x, y, z)));
            }
            return List.copyOf(out);
        }

        /**
         * The synced values of a display entity whose translation and left rotation are turned, a left rotation left out (none, by default)
         * being given.
         */
        List<?> turned(List<?> values, Quaternionf turn) throws ReflectiveOperationException {
            List<Object> out = new java.util.ArrayList<>(values.size() + 1);
            boolean hasRotation = false;
            for (Object value : values) {
                int field = fieldOf((Integer) this.valueId.invoke(value));
                if (field == DisplayModel.TRANSLATION) {
                    out.add(this.createValue.invoke(null, this.translationAccessor, turn.transform(new Vector3f((org.joml.Vector3fc) this.valueOf.invoke(value)))));
                } else if (field == DisplayModel.LEFT_ROTATION) {
                    hasRotation = true;
                    out.add(this.createValue.invoke(null, this.leftRotationAccessor, new Quaternionf(turn).mul((org.joml.Quaternionfc) this.valueOf.invoke(value))));
                } else {
                    out.add(value);
                }
            }
            if (!hasRotation) {
                out.add(this.createValue.invoke(null, this.leftRotationAccessor, new Quaternionf(turn)));
            }
            return List.copyOf(out);
        }

        /**
         * Whether the synced values of a display entity give it a light of its own.
         */
        boolean lit(List<?> values) throws ReflectiveOperationException {
            Object brightnessId = this.accessorId.invoke(this.brightnessAccessor);
            for (Object value : values) {
                if (this.valueId.invoke(value).equals(brightnessId)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The synced values of a display entity, given a light of its own (packed as a client reads it).
         */
        List<?> lit(List<?> values, int packed) throws ReflectiveOperationException {
            List<Object> out = new java.util.ArrayList<>(values);
            out.add(light(packed));
            return List.copyOf(out);
        }

        Object light(int packed) throws ReflectiveOperationException {
            return this.createValue.invoke(null, this.brightnessAccessor, packed);
        }

        /**
         * Among the synced values of a display entity, the item it draws: none for a block, a text or nothing.
         */
        List<?> item(List<?> values) throws ReflectiveOperationException {
            Object itemId = this.accessorId.invoke(this.itemAccessor);
            for (Object value : values) {
                // a block and a text keep what they draw under the same number
                if (this.valueId.invoke(value).equals(itemId) && this.noItem.getClass().isInstance(this.valueOf.invoke(value))) {
                    return List.of(value);
                }
            }
            return List.of();
        }

        List<?> noItem() throws ReflectiveOperationException {
            return List.of(this.createValue.invoke(null, this.itemAccessor, this.noItem));
        }

        private static Method either(Class<?> type, String name, String olderName) throws NoSuchMethodException {
            try {
                return type.getMethod(name);
            } catch (NoSuchMethodException e) {
                return type.getMethod(olderName);
            }
        }

        private static Object accessor(Class<?> display, String name) throws ReflectiveOperationException {
            Field field = display.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        }

        org.bukkit.util.Transformation split(Matrix4f matrix) throws ReflectiveOperationException {
            Object transformation = this.decompose.newInstance(matrix);
            return new org.bukkit.util.Transformation(new Vector3f((Vector3f) this.translation.invoke(transformation)),
                    new Quaternionf((Quaternionf) this.leftRotation.invoke(transformation)),
                    new Vector3f((Vector3f) this.scale.invoke(transformation)),
                    new Quaternionf((Quaternionf) this.rightRotation.invoke(transformation)));
        }

        List<?> values(Matrix4f matrix, int duration) throws ReflectiveOperationException {
            Object transformation = this.decompose.newInstance(matrix);
            return values(this.translation.invoke(transformation), this.leftRotation.invoke(transformation),
                    this.scale.invoke(transformation), this.rightRotation.invoke(transformation), duration);
        }

        List<?> values(Object translation, Object leftRotation, Object scale, Object rightRotation, int duration) throws ReflectiveOperationException {
            return List.of(
                    this.createValue.invoke(null, this.startAccessor, 0),
                    this.createValue.invoke(null, this.durationAccessor, duration),
                    this.createValue.invoke(null, this.translationAccessor, translation),
                    this.createValue.invoke(null, this.leftRotationAccessor, leftRotation),
                    this.createValue.invoke(null, this.scaleAccessor, scale),
                    this.createValue.invoke(null, this.rightRotationAccessor, rightRotation));
        }

        /**
         * The same with only the fields of the transformation in {@code varying}, in the same order: what
         * {@link #varyingOnly} leaves of the whole, without making the others.
         */
        List<?> values(Object translation, Object leftRotation, Object scale, Object rightRotation, int duration, int varying)
                throws ReflectiveOperationException {
            List<Object> out = new java.util.ArrayList<>(6);
            out.add(this.createValue.invoke(null, this.startAccessor, 0));
            out.add(this.createValue.invoke(null, this.durationAccessor, duration));
            if ((varying & DisplayModel.TRANSLATION) != 0) {
                out.add(this.createValue.invoke(null, this.translationAccessor, translation));
            }
            if ((varying & DisplayModel.LEFT_ROTATION) != 0) {
                out.add(this.createValue.invoke(null, this.leftRotationAccessor, leftRotation));
            }
            if ((varying & DisplayModel.SCALE) != 0) {
                out.add(this.createValue.invoke(null, this.scaleAccessor, scale));
            }
            if ((varying & DisplayModel.RIGHT_ROTATION) != 0) {
                out.add(this.createValue.invoke(null, this.rightRotationAccessor, rightRotation));
            }
            return out;
        }
    }

    /**
     * Whether display entities can be given a new transformation on this server.
     */
    boolean canAnimate() {
        return this.poses != null;
    }

    /**
     * The synced values that take a display entity to a transformation.
     *
     * @param matrix   the transformation, as a matrix
     * @param duration the ticks the client takes to get there from where the entity is, 0 to jump
     */
    List<?> poseValues(Matrix4f matrix, int duration) {
        try {
            return this.poses.values(matrix, duration);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * A matrix split into the translation, rotations and scale a client is sent for it, as the server splits it; null
     * on a server that does not allow it.
     */
    org.bukkit.util.Transformation split(Matrix4f matrix) {
        if (this.poses == null) {
            return null;
        }
        try {
            return this.poses.split(matrix);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return null;
        }
    }

    /**
     * The synced values of a display entity with its size multiplied by a factor. Returned unchanged on a server that
     * does not allow it.
     */
    List<?> scaledValues(List<?> values, float factor) {
        if (this.poses == null || factor == 1f) {
            return values;
        }
        try {
            return this.poses.scaled(values, factor);
        } catch (ReflectiveOperationException e) {
            return values;
        }
    }

    /**
     * The synced values of a pose with only the fields of its transformation in {@code varying} (bits of
     * {@link DisplayModel#TRANSLATION} and the others): the client keeps the fields it is not sent. Returned
     * unchanged on a server that does not allow it.
     */
    List<?> varyingValues(List<?> values, int varying) {
        return frameValues(values, varying | DisplayModel.DURATION);
    }

    /**
     * The synced values of a pose with only the fields in {@code fields}: those of its transformation (bits of
     * {@link DisplayModel#TRANSLATION} and the others) and its interpolation duration ({@link DisplayModel#DURATION});
     * the start of the interpolation stays. The client keeps the fields it is not sent. Returned unchanged on a server
     * that does not allow it.
     */
    List<?> frameValues(List<?> values, int fields) {
        if (this.poses == null || (fields & (DisplayModel.WHOLE_POSE | DisplayModel.DURATION)) == (DisplayModel.WHOLE_POSE | DisplayModel.DURATION)) {
            return values;
        }
        try {
            return this.poses.varyingOnly(values, fields);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return values;
        }
    }

    /**
     * The fields (bits of {@link DisplayModel#TRANSLATION}, {@link DisplayModel#DURATION} and the others) a pose
     * changes in a client that holds another, as the server would send them; every field when it cannot tell.
     */
    int changedFields(List<?> before, List<?> after) {
        if (this.poses == null) {
            return DisplayModel.WHOLE_POSE | DisplayModel.DURATION;
        }
        try {
            return this.poses.changed(before, after);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return DisplayModel.WHOLE_POSE | DisplayModel.DURATION;
        }
    }

    /**
     * The synced value that sets how far a display entity is drawn (1 for 64 blocks), or null on a server that does not allow it.
     */
    @Nullable
    List<?> viewRangeValue(float range) {
        if (this.poses == null || this.poses.viewRangeAccessor == null || this.poses.sharedFlagsAccessor == null || this.poses.textFlagsAccessor == null) {
            return null;
        }
        try {
            return List.of(this.poses.createValue.invoke(null, this.poses.viewRangeAccessor, range));
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /**
     * How far a display entity with these synced values is drawn: 1 when they do not say it.
     */
    float viewRange(List<?> values) {
        Object range = this.poses == null ? null : this.poses.value(values, this.poses.viewRangeAccessor);
        return range instanceof Float given ? given : 1f;
    }

    /**
     * Whether an entity with these synced values is seen through blocks: it glows, or its text is shown through them.
     */
    boolean showsThroughWalls(List<?> values) {
        if (this.poses == null) {
            return false;
        }
        return this.poses.value(values, this.poses.sharedFlagsAccessor) instanceof Byte flags && (flags & GLOWING) != 0
                || this.poses.value(values, this.poses.textFlagsAccessor) instanceof Byte style && (style & SEE_THROUGH) != 0;
    }

    /**
     * The flag of a glowing entity, among those every entity has, and that of a text seen through blocks, among those of its style.
     */
    private static final byte GLOWING = 0x40;
    private static final byte SEE_THROUGH = 0x02;

    /**
     * The synced values of a display entity, completed with a culling box of the given size around and above its
     * position. Returned unchanged on a server that does not allow it.
     */
    List<?> withCullingBox(List<?> values, float width, float height) {
        if (this.poses == null) {
            return values;
        }
        try {
            return this.poses.withCullingBox(values, width, height);
        } catch (ReflectiveOperationException e) {
            return values;
        }
    }

    /**
     * Among the synced values of a display entity, its culling box. Empty on a server that does not allow one.
     */
    List<?> boxValues(List<?> values) {
        if (this.poses == null) {
            return List.of();
        }
        try {
            return this.poses.box(values);
        } catch (ReflectiveOperationException e) {
            return List.of();
        }
    }

    /**
     * The synced values of a display entity whose translation is raised by a height, in blocks. Returned unchanged
     * on a server that does not allow it.
     */
    List<?> raisedValues(List<?> values, float height) {
        if (this.poses == null || height == 0f) {
            return values;
        }
        try {
            return this.poses.raised(values, height);
        } catch (ReflectiveOperationException e) {
            return values;
        }
    }

    /**
     * The synced values of a display entity whose translation is moved, in blocks, in the entity's own axes. Returned
     * unchanged on a server that does not allow it.
     */
    List<?> offsetValues(List<?> values, org.joml.Vector3fc offset) {
        if (this.poses == null || offset == null || offset.x() == 0f && offset.y() == 0f && offset.z() == 0f) {
            return values;
        }
        try {
            return this.poses.offset(values, offset.x(), offset.y(), offset.z());
        } catch (ReflectiveOperationException e) {
            return values;
        }
    }

    /**
     * The synced values of a display entity turned as a whole around where it stands, before its translation and its rotations: it is drawn
     * the same by an entity turned the other way as much. Returned unchanged on a server that does not allow it.
     */
    List<?> turnedValues(List<?> values, Quaternionf turn) {
        if (this.poses == null) {
            return values;
        }
        try {
            return this.poses.turned(values, turn);
        } catch (ReflectiveOperationException e) {
            return values;
        }
    }

    /**
     * The synced values of a display entity drawn with the light of the given levels (0 to 15) unless its values
     * already give it one. Returned unchanged on a server that does not allow it.
     */
    List<?> litValues(List<?> values, int blockLight, int skyLight) {
        if (this.poses == null) {
            return values;
        }
        try {
            return this.poses.lit(values) ? values : this.poses.lit(values, blockLight << 4 | skyLight << 20);
        } catch (ReflectiveOperationException e) {
            return values;
        }
    }

    /**
     * The synced value that gives a display entity the light of the given levels (0 to 15): the one {@link #litValues} adds.
     */
    Object lightValue(int blockLight, int skyLight) {
        int index = blockLight << 4 | skyLight;
        Object value = this.lights[index];
        if (value == null) {
            try {
                value = this.poses.light(blockLight << 4 | skyLight << 20);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            // the same whoever makes it: two threads making it at once is no harm
            this.lights[index] = value;
        }
        return value;
    }

    private final Object[] lights = new Object[256];

    /**
     * Among the synced values of a display entity, the item it draws: none for a block, a text or nothing.
     */
    List<?> itemValue(List<?> values) {
        try {
            return this.poses == null ? List.of() : this.poses.item(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The synced values of an item display that draws nothing. A client applies them at once.
     */
    List<?> noItemValue() {
        try {
            return this.poses.noItem();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The synced values that take a display entity to a transformation given by its four parts.
     */
    List<?> poseValues(Vector3f translation, Quaternionf leftRotation, Vector3f scale, Quaternionf rightRotation, int duration) {
        try {
            return this.poses.values(translation, leftRotation, scale, rightRotation, duration);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The same as {@code varyingValues(poseValues(...), varying)}, without making the fields left out.
     */
    List<?> poseValues(Vector3f translation, Quaternionf leftRotation, Vector3f scale, Quaternionf rightRotation, int duration, int varying) {
        if ((varying & DisplayModel.WHOLE_POSE) == DisplayModel.WHOLE_POSE) {
            return poseValues(translation, leftRotation, scale, rightRotation, duration);
        }
        try {
            return this.poses.values(translation, leftRotation, scale, rightRotation, duration, varying);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Entity ids come from the server's own counter, so that none is ever shared with a real entity. Paper hands
     * them out through its unsafe values up to 1.21, and through the worlds since Minecraft 26.
     */
    private static MethodHandle entityIdSource(MethodHandles.Lookup lookup, String craftBukkit) throws ReflectiveOperationException {
        try {
            return lookup.unreflect(UnsafeValues.class.getMethod("nextEntityId")).bindTo(Bukkit.getUnsafe());
        } catch (NoSuchMethodException e) {
            Method handle = Class.forName(craftBukkit + ".CraftWorld").getMethod("getHandle");
            Object level = handle.invoke(Bukkit.getWorlds().get(0));
            return lookup.unreflect(handle.getReturnType().getMethod("getNextEntityId")).bindTo(level);
        }
    }

    /**
     * @throws ReflectiveOperationException when this server does not expose what the packet display needs
     */
    static NmsBridge create() throws ReflectiveOperationException {
        return new NmsBridge();
    }

    /**
     * The server-side object of an entity.
     */
    Object handle(Entity entity) {
        try {
            return this.getHandle.invoke(entity);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * The entity type of a server-side entity, as the spawn packet wants it.
     */
    Object type(Object handle) {
        try {
            return this.getType.invoke(handle);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * The synced values of a server-side entity that differ from the defaults of its type: what a client is sent
     * when it starts seeing the entity.
     */
    List<?> syncedValues(Object handle) {
        try {
            List<?> values = (List<?>) this.getNonDefaultValues.invoke(this.getEntityData.invoke(handle));
            return values == null ? List.of() : List.copyOf(values);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    Object spawnPacket(int id, double x, double y, double z, float pitch, float yaw, Object type) {
        try {
            return (Object) this.newAddEntity.invokeExact(id, uuid(), x, y, z, pitch, yaw, type, 0, this.noMovement, 0.0d);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * An UUID for an entity that only clients know: any will do, and one drawn from the secure numbers of the system costs more
     * than all the rest of its packet.
     */
    private static UUID uuid() {
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        return new UUID(random.nextLong() & ~0xF000L | 0x4000L, random.nextLong() & 0x3FFFFFFFFFFFFFFFL | 0x8000000000000000L);
    }

    Object dataPacket(int id, List<?> values) {
        try {
            return (Object) this.newSetData.invokeExact(id, (List) values);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    Object removePacket(int[] ids) {
        try {
            return this.newRemove.invoke(ids);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * Several packets a client applies in a single frame, in their order.
     */
    private record Group(List<Object> packets) {
    }

    /**
     * Makes one thing to send of packets a client applies in a single frame.
     */
    Object bundle(List<Object> packets) {
        if (packets.size() == 1) {
            return packets.get(0);
        }
        // what is sent holds packets only, never another group
        List<Object> out = new java.util.ArrayList<>(packets.size());
        for (Object packet : packets) {
            if (packet instanceof Group group) {
                out.addAll(group.packets());
            } else {
                out.add(packet);
            }
        }
        return new Group(List.copyOf(out));
    }

    /**
     * What is sent on a thread from {@link #gather()} to {@link #release()}, by player: his packets then go together.
     */
    private final Map<Player, Parcel> parcels = new java.util.LinkedHashMap<>();
    private volatile Thread gathering;

    /**
     * Keeps what this thread sends from now on until {@link #release()}: each player then gets all of it at once,
     * instead of a bundle (two packets of its own around it) for each block that moves at this tick.
     */
    void gather() {
        this.gathering = Thread.currentThread();
    }

    void release() {
        this.gathering = null;
        RuntimeException failed = null;
        for (Map.Entry<Player, Parcel> entry : this.parcels.entrySet()) {
            try {
                entry.getValue().bundles().forEach(packets -> write(entry.getKey(), packets));
            } catch (RuntimeException e) {
                // the other players still get theirs
                failed = e;
            }
        }
        this.parcels.clear();
        if (failed != null) {
            throw failed;
        }
    }

    /**
     * How many packets were sent since this was last asked, a bundle counting for one.
     */
    private long sent;

    long takeSent() {
        long count = this.sent;
        this.sent = 0;
        return count;
    }

    void send(Player player, Object packet) {
        List<Object> together = packet instanceof Group group ? group.packets() : List.of(packet);
        if (this.gathering == Thread.currentThread()) {
            this.parcels.computeIfAbsent(player, who -> new Parcel()).add(together);
            return;
        }
        Parcel parcel = new Parcel();
        parcel.add(together);
        parcel.bundles().forEach(packets -> write(player, packets));
    }

    /**
     * @param packets the packets of a single packet or of a bundle, never empty
     */
    private void write(Player player, List<Object> packets) {
        try {
            Object connection = this.getConnection.invoke(this.getHandle.invoke(player));
            if (connection != null) {
                this.sent++;
                this.send.invoke(connection, packets.size() == 1 ? packets.get(0) : this.newBundle.invoke((Iterable<Object>) packets));
            }
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * An entity id no entity of the server uses or will use.
     */
    int nextEntityId() {
        try {
            return (int) this.nextEntityId.invoke();
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    private static RuntimeException failure(Throwable e) {
        if (e instanceof RuntimeException runtime) {
            return runtime;
        }
        if (e instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(e);
    }
}

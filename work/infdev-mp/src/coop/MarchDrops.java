package coop;

import java.io.DataOutputStream;

import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Runs the archived March 16 entities against the server's chunk contents. */
final class MarchDrops {
    interface ChunkSource {
        byte[] chunk(int x, int z) throws IOException;
        boolean hasChunk(int x, int z);
        boolean chunkCached(int x, int z);
        default byte[] metadata(int x, int z) { return null; }
        default byte[] blockLight(int x, int z) { return null; }
    }

    interface EntityDamage {
        void hit(InfdevWorld.Player victim, int amount, float direction, float vx, float vy, float vz);
    }

    private final Object world, inventory, rock, iron;
    private final Map<InfdevWorld.Player, Object> players = new IdentityHashMap<>();
    private final Constructor<?> playerProjection;
    private final Field worldPlayer, worldDifficulty, arrowOwner, arrowGrounded, dead, health, immunity, hurtDirection, playerName;
    private final List<Object> worldPlayers;
    private final java.util.Deque<Object> deathDrops = new java.util.ArrayDeque<>();
    private final int difficulty, monsterDifficulty;
    private final Field previousX, previousY, previousZ, previousYaw, previousPitch;
    private final Method advanceEntity;
    private final java.util.Set<Object> playerArrows = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Object[] blocks, items;
    private final List<Object> entities;
    private final boolean alpha = BuildProfile.CURRENT.infdevAlphaSave();
    private final boolean march25 = BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640;
    private final boolean march20 = alpha || march25 || BuildProfile.CURRENT.infdevUsesMarch20Generator();
    private final Method emit, prime, shoot, place, harvest, tick, insert;
    private final Method useOnBlock;
    private final Method farmTick, initializeLight, readWorldBlock, trampleFarm;
    private final Method scheduledBlocks, notifyNeighbors;
    private final Method alphaSetBlock, alphaActivate, alphaPlateCollision;
    private final Method alphaChunk;
    private final Field alphaEntityBuckets;
    private final Map<Object, List<Object>> alphaEntityLocations = new IdentityHashMap<>();
    private Method spawnMobs;
    private Object passiveSpawner, hostileSpawner;
    private boolean nativeStaticSpawner;
    private Field slimeSize;
    private Class<?> boatType;
    private Field minecartVariant, minecartItems;
    private AlphaEntityCodec entityCodec;
    private Field fishingHook, fishingOwner, fishingInventory;
    private Field ghastCharge;

    void createPortal(Pose arrival) throws IOException {
        try {
            Class<?> forcer = JuneNativeAliases.optionalIntermediaryClass(world.getClass().getClassLoader(), "C_87391831");
            Class<?> entity = JuneNativeAliases.load(world.getClass().getClassLoader(), "net.minecraft.a.c.b");
            Object traveler = playerProjection.newInstance(world);
            place.invoke(traveler, (double) arrival.x, arrival.y - 1.62, (double) arrival.z, arrival.yaw, arrival.pitch);
            JuneNativeAliases.intermediaryMethod(forcer, "m_97885468", world.getClass(), entity)
                    .invoke(forcer.getConstructor().newInstance(), world, traveler);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot create the archived Alpha portal", failure.getCause() == null ? failure : failure.getCause());
        }
    }
    private boolean spawningMobs;
    private int nextSpawnPlayer;
    private final Field simulationTime;
    private final Method celestialAngle;
    private final Method cropBroken;
    private final Method cartInteract, cartPush, seatOffset;
    private final Method rayTrace;
    private final Constructor<?> rayVector;
    private final Field vehicle, passenger;
    private final Field earlySeatOffset;
    private final Field mobTarget;
    private final Field mobPath;
    private final Method canSeeTarget;
    private final Method queueLight, drainLight;
    private final Object blockLightLayer;
    private final List<Object> lightJobs;
    private Constructor<?> lightJobConstructor;
    private Field lightJobLayer;
    private Field[] lightJobBounds;
    private boolean savingBlockLight;
    private final int[] attenuation, emission;
    private final java.util.Set<Long> lightChunks = new java.util.HashSet<>();
    private boolean lightPending, processingLight;
    private final Map<Long, Boolean> lightAvailability = new java.util.HashMap<>();
    private Method applyLightJob;
    private boolean samplingFarms;
    private boolean advancingEntities;
    private final ChunkSource chunkSource;
    private final Field skyDarkness;
    private boolean initializingChunkLight;
    private final Random farmRandom = new Random();
    private int farmSample = farmRandom.nextInt();
    private final int farmRadius = BuildProfile.CURRENT.id.compareTo("inf-20100624") >= 0 ? 64 : 128;
    private final Method furnaceRecipe, furnaceFuel;
    private final Method craftingRecipe;
    private final Object craftingManager;
    private final Object wood, furnace;
    private final Object shooter, shooterInventory;
    private final Field fuse, entityAge, fire, sheared, arrowShake, bodyYaw, limbAmount, limbPhase, hurtTime, deathTime;
    private final Field paintingX, paintingY, paintingZ, paintingFacing, paintingMotive;
    private final Field paintingTitle;
    private final Constructor<?> paintingConstructor;
    private final Method orientPainting, hitPainting, hitEntity;
    private final Map<Class<?>, Integer> kinds = new java.util.HashMap<>();
    private final List<byte[]> sounds = new ArrayList<>();
    private final Map<Long, int[]> changedBlocks = new LinkedHashMap<>();
    private final List<Object[]> explosionParticles = new ArrayList<>();
    private final Constructor<?> stack, chunk, droppedItem;
    private final Field material, slots, count, damage, itemId, item, age, delay, box;
    private final Field x, y, z, vx, vy, vz, yaw, pitch, spin, minX, minY, minZ, maxX, maxY, maxZ;
    private final Map<Object, Integer> ids = new IdentityHashMap<>();
    private final Map<Long, Projection> projectedChunks = new LinkedHashMap<Long, Projection>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Projection> oldest) {
            if (size() <= 128) return false;
            collectMetadataChanges(oldest.getKey(), oldest.getValue());
            return true;
        }
    };
    private int nextId = 1;

    @SuppressWarnings("unchecked")
    MarchDrops(ClassLoader loader, Object[] blocks, Object[] items, ChunkSource source, int difficulty,
               boolean spawnMonsters, boolean nether) throws IOException {
        this.chunkSource = source;
        this.difficulty = difficulty;
        monsterDifficulty = spawnMonsters ? difficulty : 0;
        this.blocks = blocks;
        this.items = items;
        try {
            boolean june = BuildProfile.CURRENT.infdevEarlyJune();
            boolean june18 = JuneNativeNames.june18Layout();
            boolean april = BuildProfile.CURRENT.infdevApril() || june;
            boolean earlyApril = BuildProfile.CURRENT.infdevEarlyApril();
            Class<?> worldType = JuneNativeAliases.load(loader, march25 || april ? "net.minecraft.a.a.g" : march20
                    ? "net.minecraft.a.a.f" : "net.minecraft.a.a.e");
            Class<?> block = JuneNativeAliases.load(loader, march25 ? "net.minecraft.a.a.c.x" : june ? JuneNativeNames.block() : "net.minecraft.a.a.b.x");
            Class<?> materialType = JuneNativeAliases.load(loader, "net.minecraft.a.a.d.c");
            Class<?> entity = JuneNativeAliases.load(loader, "net.minecraft.a.c.b");
            Class<?> itemEntity = JuneNativeAliases.load(loader, "net.minecraft.a.c.c.b");
            Class<?> itemType = JuneNativeAliases.load(loader, june ? JuneNativeNames.item() : "net.minecraft.a.b.i");
            Class<?> stackType = JuneNativeAliases.load(loader, june ? JuneNativeNames.stack() : "net.minecraft.a.b.k");
            Class<?> inv = JuneNativeAliases.load(loader, "net.minecraft.a.c.e.b");
            Class<?> bounds = JuneNativeAliases.load(loader, "net.minecraft.a.d.b");
            Class<?> chunkType = JuneNativeAliases.load(loader, june ? JuneNativeNames.chunk() : "net.minecraft.a.a.e.d");
            world = alpha ? InfdevTerrain.newDetachedAlphaWorld(worldType, 1L, nether) : worldType.getConstructor().newInstance();
            inventory = inv.getConstructor(JuneNativeAliases.load(loader, "net.minecraft.a.c.e.a")).newInstance((Object) null);
            entities = (List<Object>) JuneNativeAliases.method(worldType, april ? "j" : alpha ? "i" : march25 ? "g" : "f").invoke(world);
            Class<?> playerType = JuneNativeAliases.load(loader, "net.minecraft.a.c.e.a");
            playerName = JuneNativeAliases.declaredField(playerType, june18 ? "U" : june ? "T" : april ? "S" : "R");
            playerName.setAccessible(true);
            shooter = playerType.getConstructor(worldType).newInstance(world);
            playerName.set(shooter, "");
            shooterInventory = JuneNativeAliases.field(playerType, "b").get(shooter);
            playerProjection = playerType.getConstructor(worldType);
            boolean riding = BuildProfile.CURRENT.infdevMinecartRiding();
            boolean alphaRelease = BuildProfile.CURRENT.alpha();
            vehicle = alphaRelease ? JuneNativeAliases.intermediaryField(entity, "f_03824457")
                    : riding ? entity.getField("e") : null;
            passenger = alphaRelease ? JuneNativeAliases.intermediaryField(entity, "f_31600557")
                    : riding ? entity.getField("d") : null;
            cartInteract = alphaRelease ? JuneNativeAliases.intermediaryMethod(entity, "m_18370723", playerType)
                    : riding ? entity.getMethod("b", playerType) : null;
            cartPush = june18 ? JuneNativeAliases.method(entity, "c", entity) : null;
            Class<?> vector = june18 ? JuneNativeAliases.load(loader, "net.minecraft.a.d.a") : null;
            rayTrace = june18 ? JuneNativeAliases.method(worldType, "a", vector, vector) : null;
            rayVector = june18 ? vector.getDeclaredConstructor(double.class, double.class, double.class) : null;
            if (rayVector != null) rayVector.setAccessible(true);
            String build = BuildProfile.CURRENT.id;
            seatOffset = alphaRelease ? JuneNativeAliases.intermediaryMethod(entity, "m_67892865")
                    : BuildProfile.CURRENT.hasLateJuneLayout() ? entity.getMethod("y")
                    : build.equals("inf-20100629") ? entity.getMethod("v") : null;
            earlySeatOffset = riding && seatOffset == null ? entity.getField("S") : null;
            boolean playerList = BuildProfile.CURRENT.alphaUsesPlayerList();
            worldPlayer = playerList ? null : JuneNativeAliases.field(worldType,
                    june ? JuneNativeNames.player() : earlyApril ? "d" : alpha ? "c" : march25 ? "b" : "a");
            worldPlayers = playerList
                    ? (List<Object>) JuneNativeAliases.intermediaryField(worldType, "f_51003174").get(world) : null;
            dead = JuneNativeAliases.field(entity, april ? "u" : "t");
            previousX = JuneNativeAliases.field(entity, june ? "C" : april ? "B" : "A");
            previousY = JuneNativeAliases.field(entity, june ? "D" : april ? "C" : "B");
            previousZ = JuneNativeAliases.field(entity, june ? "E" : april ? "D" : "C");
            previousYaw = JuneNativeAliases.field(entity, april ? "p" : "o");
            previousPitch = JuneNativeAliases.field(entity, april ? "q" : "p");
            advanceEntity = JuneNativeAliases.method(entity, march20 ? "b_" : "a_");
            worldDifficulty = JuneNativeAliases.field(worldType, june ? JuneNativeNames.difficulty() : earlyApril ? "e" : alpha ? "d" : march25 ? "c" : "b");
            worldDifficulty.setInt(world, monsterDifficulty);
            place = JuneNativeAliases.method(entity, "b", double.class, double.class, double.class, float.class, float.class);
            shoot = JuneNativeAliases.method(itemType, "a", stackType, worldType, playerType);
            useOnBlock = june
                    ? JuneNativeAliases.method(itemType, "a", stackType, playerType, worldType,
                            int.class, int.class, int.class, int.class)
                    : JuneNativeAliases.method(itemType, "a", stackType, worldType,
                            int.class, int.class, int.class, int.class);
            boolean alternatePrime = march25 || alpha && BuildProfile.CURRENT.id.compareTo("inf-20100615") < 0;
            prime = JuneNativeAliases.method(block, alternatePrime ? "c" : "b", worldType,
                    int.class, int.class, int.class, int.class);
            entityAge = JuneNativeAliases.field(entity, june18 ? "J" : june ? "I" : april ? "H" : "G");
            fire = JuneNativeAliases.field(entity, june18 ? "L" : june ? "K" : april ? "J" : "I");
            Class<?> tnt = JuneNativeAliases.load(loader, "net.minecraft.a.c.c.a");
            fuse = JuneNativeAliases.field(tnt, "a");
            kinds.put(itemEntity, 0);
            kinds.put(tnt, 8);
            Class<?> arrow = JuneNativeAliases.load(loader, "net.minecraft.a.c.d.a");
            arrowShake = JuneNativeAliases.field(arrow, "a");
            arrowOwner = JuneNativeAliases.declaredField(arrow, june18 ? "U" : june ? "T" : april ? "S" : "R");
            arrowOwner.setAccessible(true);
            arrowGrounded = JuneNativeAliases.declaredField(arrow, june18 ? "T" : june ? "S" : april ? "R" : "Q");
            arrowGrounded.setAccessible(true);
            kinds.put(arrow, 9);
            Class<?> painting = JuneNativeAliases.load(loader, "net.minecraft.a.c.a");
            char tileX = june18 ? 'R' : june ? 'Q' : april ? 'P' : 'O';
            paintingX = paintingField(painting, tileX);
            paintingY = paintingField(painting, (char) (tileX + 1));
            paintingZ = paintingField(painting, (char) (tileX + 2));
            paintingFacing = paintingField(painting, 'a');
            paintingMotive = paintingField(painting, 'b');
            paintingTitle = alpha ? paintingField(paintingMotive.getType(), 'b') : null;
            paintingConstructor = painting.getDeclaredConstructor(worldType);
            paintingConstructor.setAccessible(true);
            orientPainting = JuneNativeAliases.declaredMethod(painting, june18 ? "a" : "b", int.class);
            orientPainting.setAccessible(true);
            hitPainting = JuneNativeAliases.method(painting, "a", entity, int.class);
            hitEntity = JuneNativeAliases.method(entity, "a", entity, int.class);
            if (BuildProfile.REWRITE_VEHICLE_SAVES) entityCodec = new AlphaEntityCodec(world, entity);
            kinds.put(painting, EntityKind.PAINTING.ordinal());
            Class<?> mob = JuneNativeAliases.load(loader, april ? "net.minecraft.a.c.f" : "net.minecraft.a.c.e");
            health = JuneNativeAliases.field(mob, june18 ? "Z" : june ? "Y" : april ? "X" : "W");
            immunity = JuneNativeAliases.declaredField(entity, june18 ? "N" : june ? "M" : april ? "L" : "K");
            immunity.setAccessible(true);
            hurtDirection = JuneNativeAliases.field(mob, june18 ? "ad" : june ? "ac" : april ? "ab" : "aa");
            bodyYaw = JuneNativeAliases.field(mob, june18 ? "W" : june ? "V" : april ? "U" : "T");
            limbAmount = JuneNativeAliases.field(mob, june18 ? "aj" : june ? "ai" : april ? "ah" : "ag");
            limbPhase = JuneNativeAliases.field(mob, june18 ? "ak" : june ? "aj" : april ? "ai" : "ah");
            hurtTime = JuneNativeAliases.field(mob, june18 ? "ab" : june ? "aa" : april ? "Z" : "Y");
            deathTime = JuneNativeAliases.field(mob, june18 ? "ae" : june ? "ad" : april ? "ac" : "ab");
            String[] mobs = {"b.c", "b.b", "a.f", "a.c", "a.b", "a.d"};
            for (int i = 0; i < mobs.length; i++) kinds.put(JuneNativeAliases.load(loader, "net.minecraft.a.c." + mobs[i]), i + 1);
            if (alphaRelease) {
                Class<?> slime = registerAlphaMob(loader, "C_22077616", EntityKind.SLIME);
                if (slime != null) slimeSize = JuneNativeAliases.intermediaryField(slime, "f_13014900");
                registerAlphaMob(loader, "C_88238998", EntityKind.CHICKEN);
                Class<?> ghast = registerAlphaMob(loader, "C_58653554", EntityKind.GHAST);
                registerAlphaMob(loader, "C_62568306", EntityKind.ZOMBIE_PIGMAN);
                if (BuildProfile.REWRITE_BOATS) boatType = registerAlphaMob(loader, "C_13860305", EntityKind.BOAT);
                if (BuildProfile.REWRITE_BOATS && ghast != null) {
                    ghastCharge = JuneNativeAliases.intermediaryField(ghast, "f_18127644");
                    registerAlphaMob(loader, "C_34253829", EntityKind.FIREBALL);
                }
                if (BuildProfile.REWRITE_FISHING) {
                    Class<?> bobber = registerAlphaMob(loader, "C_71021207", EntityKind.FISHING_BOBBER);
                    fishingHook = JuneNativeAliases.intermediaryField(playerType, "f_99754174");
                    fishingInventory = JuneNativeAliases.field(playerType, "b");
                    fishingOwner = JuneNativeAliases.intermediaryField(bobber, "f_79785162");
                }
            }
            if (june18) {
                Class<?> minecart = JuneNativeAliases.load(loader, "net.minecraft.a.c.c.d");
                kinds.put(minecart, EntityKind.MINECART.ordinal());
                if (BuildProfile.REWRITE_CART_VARIANTS) {
                    minecartVariant = JuneNativeAliases.intermediaryField(minecart, "f_71042462");
                    minecartItems = JuneNativeAliases.intermediaryField(minecart, "f_85586729");
                }
            }
            Class<?> pathfinder = JuneNativeAliases.load(loader, "net.minecraft.a.c.c");
            mobTarget = playerList ? null : JuneNativeAliases.declaredField(pathfinder, "b");
            mobPath = playerList ? null : JuneNativeAliases.declaredField(pathfinder, "a");
            canSeeTarget = playerList ? null : JuneNativeAliases.declaredMethod(pathfinder, "a", entity);
            if (!playerList) {
                mobTarget.setAccessible(true);
                mobPath.setAccessible(true);
                canSeeTarget.setAccessible(true);
            }
            if (BuildProfile.CURRENT.infdevNaturalSpawning()) {
                Class<?> controller = JuneNativeAliases.load(loader, "net.minecraft.client.d.b");
                Class<?> spawner = JuneNativeAliases.load(loader, "net.minecraft.a.a.b");
                Object nativeController = controller.getDeclaredConstructors()[0].newInstance((Object) null);
                Field mobTypes = null;
                for (Field field : spawner.getDeclaredFields()) {
                    if (field.getType() == Class[].class) mobTypes = field;
                }
                if (mobTypes == null && playerList) {
                    spawnMobs = JuneNativeAliases.intermediaryMethod(spawner, "m_95125644", worldType);
                    nativeStaticSpawner = true;
                } else {
                    if (mobTypes == null) throw new NoSuchFieldException("Infdev spawner mob types");
                    mobTypes.setAccessible(true);
                    Class<?> sheep = JuneNativeAliases.load(loader, "net.minecraft.a.c.b.b");
                    for (Field field : controller.getDeclaredFields()) {
                        if (!spawner.isAssignableFrom(field.getType())) continue;
                        field.setAccessible(true);
                        Object instance = field.get(nativeController);
                        if (java.util.Arrays.asList((Class<?>[]) mobTypes.get(instance)).contains(sheep)) passiveSpawner = instance;
                        else hostileSpawner = instance;
                    }
                    if (passiveSpawner == null || hostileSpawner == null) throw new NoSuchFieldException("Infdev native spawners");
                    spawnMobs = JuneNativeAliases.method(spawner, "a", worldType);
                }
            }
            sheared = JuneNativeAliases.field(JuneNativeAliases.load(loader, "net.minecraft.a.c.b.b"), "a");
            boolean concreteListener = JuneNativeNames.concreteRenderer();
            Class<?> listenerType = JuneNativeAliases.load(loader, concreteListener ? "br" : alpha ? "net.minecraft.a.a.a" : "net.minecraft.a.a.b");
            java.util.function.Consumer<Object[]> events = args -> {
                try {
                    if (args != null && args.length == 6 && args[0] instanceof String && sounds.size() < 128) {
                        sounds.add(Wire.frame(Wire.SOUND, out -> {
                            out.writeUTF((String) args[0]);
                            for (int i = 1; i < args.length; i++) out.writeFloat(((Number) args[i]).floatValue());
                        }));
                    } else if (args != null && args.length == 3 && args[0] instanceof Integer) {
                        int bx = (Integer) args[0], by = (Integer) args[1], bz = (Integer) args[2];
                        if (processingLight) {
                            if (savingBlockLight) lightChunks.add(((long) (bx >> 4) << 32) | ((bz >> 4) & 0xffffffffL));
                        }
                        else {
                            markBlockChanged(bx, by, bz);
                            lightPending = alpha;
                        }
                    } else if (args != null && args.length == 7 && "explode".equals(args[0])
                            && explosionParticles.size() < 256) {
                        explosionParticles.add(args);
                    }
                } catch (IOException failure) {
                    throw new java.io.UncheckedIOException(failure);
                }
            };
            Object listener = concreteListener ? listenerType.getConstructor(java.util.function.Consumer.class).newInstance(events)
                : Proxy.newProxyInstance(loader, new Class<?>[] {listenerType}, (self, method, args) -> {
                    events.accept(args);
                    return null;
                });
            JuneNativeAliases.method(worldType, "a", listenerType).invoke(world, listener);
            emit = march20 ? JuneNativeAliases.method(block, "a", worldType, int.class, int.class, int.class, int.class, float.class)
                    : JuneNativeAliases.method(block, "d", worldType, int.class, int.class, int.class, int.class);
            cropBroken = alpha ? JuneNativeAliases.method(block, JuneNativeNames.extendedInventoryItems() ? "b" : "c", worldType,
                    int.class, int.class, int.class, int.class) : null;
            harvest = JuneNativeAliases.method(itemType, "a", block);
            tick = JuneNativeAliases.method(worldType, alpha ? "c" : march25 ? "b" : "a");
            insert = JuneNativeAliases.method(inv, "a", stackType);
            stack = stackType.getConstructor(int.class, int.class);
            droppedItem = itemEntity.getConstructor(worldType, double.class, double.class, double.class, stackType);
            chunk = chunkType.getConstructor(worldType, byte[].class, int.class, int.class);
            farmTick = alpha ? JuneNativeAliases.method(block, "a", worldType,
                    int.class, int.class, int.class, Random.class) : null;
            readWorldBlock = alpha ? JuneNativeAliases.method(worldType, "a", int.class, int.class, int.class) : null;
            scheduledBlocks = june18 ? JuneNativeAliases.method(worldType, "a", boolean.class) : null;
            notifyNeighbors = june18 ? JuneNativeAliases.method(worldType, "e",
                    int.class, int.class, int.class, int.class) : null;
            boolean circuits = BuildProfile.CURRENT.alpha();
            alphaSetBlock = circuits ? JuneNativeAliases.method(worldType, "c",
                    int.class, int.class, int.class, int.class) : null;
            alphaActivate = circuits ? JuneNativeAliases.method(block, "a", worldType,
                    int.class, int.class, int.class, playerType) : null;
            alphaPlateCollision = circuits ? JuneNativeAliases.intermediaryMethod(block, "m_36335635", worldType,
                    int.class, int.class, int.class, entity) : null;
            alphaChunk = circuits ? JuneNativeAliases.method(worldType, "a", int.class, int.class) : null;
            alphaEntityBuckets = circuits ? JuneNativeAliases.intermediaryField(chunkType, "f_00508683") : null;
            if (alphaEntityBuckets != null) alphaEntityBuckets.setAccessible(true);
            simulationTime = JuneNativeAliases.declaredField(worldType,
                    earlyApril ? "c" : alpha ? "b" : march25 ? "l" : "j");
            simulationTime.setAccessible(true);
            celestialAngle = JuneNativeAliases.declaredMethod(worldType, "b", float.class);
            celestialAngle.setAccessible(true);
            trampleFarm = !alpha ? null : june18
                    ? JuneNativeAliases.method(block, "a", worldType, int.class, int.class, int.class, entity)
                    : JuneNativeAliases.method(block, june ? "i" : "g", worldType, int.class, int.class, int.class);
            initializeLight = alpha ? JuneNativeAliases.method(chunkType, "a") : null;
            Class<?> lightLayer = alpha ? JuneNativeAliases.load(loader, april ? "net.minecraft.a.a.e" : "net.minecraft.a.a.d") : null;
            blockLightLayer = alpha ? JuneNativeAliases.field(lightLayer, "b").get(null) : null;
            queueLight = alpha ? JuneNativeAliases.method(worldType, "a", lightLayer,
                    int.class, int.class, int.class, int.class, int.class, int.class) : null;
            drainLight = alpha ? JuneNativeAliases.method(worldType, april ? "h" : "g") : null;
            Field lightQueue = alpha ? JuneNativeAliases.declaredField(worldType,
                    june ? JuneNativeNames.lightQueue() : earlyApril ? "m" : april ? "l" : "k") : null;
            if (lightQueue != null) lightQueue.setAccessible(true);
            lightJobs = lightQueue == null ? null : (List<Object>) lightQueue.get(world);
            attenuation = alpha ? (int[]) JuneNativeAliases.field(block,
                    june ? JuneNativeNames.lightAttenuation() : "f").get(null) : null;
            emission = alpha ? (int[]) JuneNativeAliases.field(block,
                    june ? JuneNativeNames.lightEmission() : "h").get(null) : null;
            skyDarkness = JuneNativeAliases.declaredField(worldType,
                    june ? JuneNativeNames.skyDarkness() : april ? "r" : alpha ? "q" : march25 ? "p" : "n");
            skyDarkness.setAccessible(true);
            Field chunkMetadata = alpha ? JuneNativeAliases.declaredField(chunkType,
                    june ? JuneNativeNames.chunkMetadata() : BuildProfile.CURRENT == BuildProfile.INFDEV_20100327 ? "g" : "h") : null;
            Constructor<?> nibble = chunkMetadata == null ? null : chunkMetadata.getType().getDeclaredConstructor(byte[].class);
            Field chunkBlockLight = alpha ? JuneNativeAliases.declaredField(chunkType, june
                    ? JuneNativeNames.chunkBlockLight() : BuildProfile.CURRENT == BuildProfile.INFDEV_20100327 ? "i" : "j") : null;
            if (chunkMetadata != null) {
                chunkMetadata.setAccessible(true);
                chunkBlockLight.setAccessible(true);
                nibble.setAccessible(true);
            }
            rock = JuneNativeAliases.field(materialType, "d").get(null);
            iron = JuneNativeAliases.field(materialType, "e").get(null);
            material = JuneNativeAliases.field(block, june ? JuneNativeNames.material() : "ay");
            wood = JuneNativeAliases.field(materialType, "c").get(null);
            if (march20) {
                Class<?> recipes = JuneNativeAliases.load(loader, "net.minecraft.a.b.a.f");
                craftingManager = JuneNativeAliases.method(recipes, "a").invoke(null);
                craftingRecipe = JuneNativeAliases.method(recipes, "a", int[].class);
            } else {
                craftingManager = null;
                craftingRecipe = null;
            }
            if (march25 || alpha) {
                Class<?> furnaceType = JuneNativeAliases.load(loader, march25 ? "net.minecraft.a.a.c.a.b" : "net.minecraft.a.a.b.a.b");
                furnace = furnaceType.getConstructor().newInstance();
                furnaceRecipe = JuneNativeAliases.declaredMethod(furnaceType, "d", int.class);
                furnaceRecipe.setAccessible(true);
                furnaceFuel = alpha ? JuneNativeAliases.declaredMethod(furnaceType, "a", stackType) : null;
                if (furnaceFuel != null) furnaceFuel.setAccessible(true);
            } else {
                furnace = null;
                furnaceRecipe = furnaceFuel = null;
            }
            slots = JuneNativeAliases.field(inv, "a");
            count = JuneNativeAliases.field(stackType, "a");
            damage = JuneNativeAliases.field(stackType, "d");
            itemId = JuneNativeAliases.field(stackType, "c");
            item = JuneNativeAliases.field(itemEntity, "a");
            age = JuneNativeAliases.field(itemEntity, "b");
            delay = JuneNativeAliases.field(itemEntity, june18 ? "Q" : june ? "P" : april ? "O" : "N");
            spin = JuneNativeAliases.field(itemEntity, june18 ? "R" : june ? "Q" : april ? "P" : "O");
            box = JuneNativeAliases.field(entity, april ? "r" : "q");
            x = JuneNativeAliases.field(entity, april ? "h" : "g");
            y = JuneNativeAliases.field(entity, april ? "i" : "h");
            z = JuneNativeAliases.field(entity, april ? "j" : "i");
            vx = JuneNativeAliases.field(entity, april ? "k" : "j");
            vy = JuneNativeAliases.field(entity, april ? "l" : "k");
            vz = JuneNativeAliases.field(entity, april ? "m" : "l");
            yaw = JuneNativeAliases.field(entity, april ? "n" : "m");
            pitch = JuneNativeAliases.field(entity, april ? "o" : "n");
            minX = JuneNativeAliases.field(bounds, "a"); minY = JuneNativeAliases.field(bounds, "b"); minZ = JuneNativeAliases.field(bounds, "c");
            maxX = JuneNativeAliases.field(bounds, "d"); maxY = JuneNativeAliases.field(bounds, "e"); maxZ = JuneNativeAliases.field(bounds, "f");
            Field provider = JuneNativeAliases.declaredField(worldType, june ? JuneNativeNames.provider() : april ? "w" : alpha ? "v" : march25 ? "u" : "q");
            provider.setAccessible(true);
            Class<?> providerType = provider.getType();
            Object emptyChunk = chunk.newInstance(world, new byte[32768], 0, 0);
            Object reader = Proxy.newProxyInstance(loader, new Class<?>[] {providerType}, (self, method, args) -> {
                if (method.getParameterCount() != 2) return method.getReturnType() == boolean.class ? false : null;
                int cx = (Integer) args[0] << 4 >> 4;
                int cz = (Integer) args[1] << 4 >> 4;
                long key = (long) cx << 32 | (cz & 0xffffffffL);
                if (method.getReturnType() == boolean.class) {
                    if (!alpha) return true;
                    if (alpha && (processingLight || spawningMobs || samplingFarms
                            || advancingEntities || initializingChunkLight))
                        return source.chunkCached(cx, cz);
                    // The native light drain can check the same chunk for thousands of columns.
                    return processingLight
                            ? lightAvailability.computeIfAbsent(key, ignored -> source.hasChunk(cx, cz))
                            : source.hasChunk(cx, cz);
                }
                if ((spawningMobs || initializingChunkLight || alpha
                        && (processingLight || samplingFarms || advancingEntities))
                        && !source.chunkCached(cx, cz)) return emptyChunk;
                byte[] blocksAt = source.chunk(cx, cz);
                Projection loaded = projectedChunks.get(key);
                if (loaded == null || loaded.blocks != blocksAt) {
                    Object nativeChunk = chunk.newInstance(world, blocksAt, cx, cz);
                    byte[] metadata = source.metadata(cx, cz);
                    if (chunkMetadata != null && metadata != null) {
                        chunkMetadata.set(nativeChunk, nibble.newInstance((Object) metadata));
                    }
                    byte[] blockLight = source.blockLight(cx, cz);
                    if (chunkBlockLight != null && blockLight != null) {
                        chunkBlockLight.set(nativeChunk, nibble.newInstance((Object) blockLight));
                    }
                    if (loaded != null) collectMetadataChanges(key, loaded);
                    loaded = new Projection(blocksAt, nativeChunk, metadata);
                    projectedChunks.put(key, loaded);
                }
                if (initializeLight != null && !initializingChunkLight && !loaded.initializedLight
                        && !(alpha && processingLight)) {
                    initializingChunkLight = true;
                    try {
                        initializeLight.invoke(loaded.nativeChunk);
                        loaded.initializedLight = true;
                    } finally {
                        initializingChunkLight = false;
                    }
                }
                return loaded.nativeChunk;
            });
            provider.set(world, reader);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot initialize archived Infdev item entities", failure);
        }
    }

    private static Field paintingField(Class<?> type, char name) throws NoSuchFieldException {
        Field field = JuneNativeAliases.declaredField(type, String.valueOf(name));
        field.setAccessible(true);
        return field;
    }

    void restorePainting(AlphaSave.Painting saved) throws IOException {
        try {
            Object painting = paintingConstructor.newInstance(world);
            paintingX.setInt(painting, saved.x);
            paintingY.setInt(painting, saved.y);
            paintingZ.setInt(painting, saved.z);
            Object[] motives = paintingMotive.getType().getEnumConstants();
            Object motive = motives[0];
            for (Object candidate : motives) {
                if (saved.motive.equals(paintingTitle.get(candidate))) {
                    motive = candidate;
                    break;
                }
            }
            paintingMotive.set(painting, motive);
            orientPainting.invoke(painting, saved.direction);
            entities.add(painting);
            indexEntities();
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot restore native painting", failure);
        }
    }

    Map<Long, List<AlphaSave.Painting>> savedPaintings() throws IOException {
        Map<Long, List<AlphaSave.Painting>> paintings = new java.util.HashMap<>();
        try {
            for (Object entity : entities) {
                if (!paintingConstructor.getDeclaringClass().isInstance(entity) || dead.getBoolean(entity)) continue;
                double px = x.getDouble(entity), py = y.getDouble(entity), pz = z.getDouble(entity);
                long key = ((long) ((int) Math.floor(px) >> 4) << 32) | (((int) Math.floor(pz) >> 4) & 0xffffffffL);
                paintings.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new AlphaSave.Painting(
                        paintingX.getInt(entity), paintingY.getInt(entity), paintingZ.getInt(entity),
                        paintingFacing.getInt(entity), (String) paintingTitle.get(paintingMotive.get(entity)), px, py, pz));
            }
            return paintings;
        } catch (IllegalAccessException failure) {
            throw new IOException("Cannot save native paintings", failure);
        }
    }

    void restoreVehicles(List<byte[]> records) throws IOException {
        for (byte[] record : records) {
            Object vehicle = entityCodec.load(record);
            if (isRideable(vehicle)) entities.add(vehicle);
        }
        indexEntities();
    }

    Map<Long, List<byte[]>> savedVehicles() throws IOException {
        Map<Long, List<byte[]>> vehicles = new java.util.HashMap<>();
        if (entityCodec == null) return vehicles;
        try {
            for (Object entity : entities) {
                if (!isRideable(entity) || dead.getBoolean(entity)) continue;
                byte[] record = entityCodec.save(entity);
                if (record == null) continue;
                int cx = (int) Math.floor(x.getDouble(entity)) >> 4;
                int cz = (int) Math.floor(z.getDouble(entity)) >> 4;
                long key = (long) cx << 32 | (cz & 0xffffffffL);
                vehicles.computeIfAbsent(key, ignored -> new ArrayList<>()).add(record);
            }
        } catch (IllegalAccessException failure) {
            throw new IOException("Cannot save native Alpha vehicles", failure);
        }
        return vehicles;
    }

    Object aimedEntity(float[] origin, float[] ray, float[] distance) {
        Object nearest = null;
        try {
            for (Object entity : entities) {
                Integer kind = kinds.get(entity.getClass());
                if (kind == null || (!EntityKind.values()[kind].isMob() && !EntityKind.isRideable(kind)
                        && kind != EntityKind.FIREBALL.ordinal() && kind != EntityKind.PAINTING.ordinal())) continue;
                if (dead.getBoolean(entity)) continue;
                Object bounds = box.get(entity);
                float hit = IndevWorld.rayBox(origin, ray,
                        new float[]{(float) minX.getDouble(bounds), (float) minY.getDouble(bounds), (float) minZ.getDouble(bounds)},
                        new float[]{(float) maxX.getDouble(bounds), (float) maxY.getDouble(bounds), (float) maxZ.getDouble(bounds)},
                        distance[0]);
                if (hit < 0 || hit >= distance[0]) continue;
                distance[0] = hit;
                nearest = entity;
            }
            return nearest;
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot target native Infdev entity", failure);
        }
    }

    boolean isFireball(Object entity) {
        return entity != null && kinds.getOrDefault(entity.getClass(), -1) == EntityKind.FIREBALL.ordinal();
    }

    boolean isCart(Object entity) {
        return entity != null && kinds.getOrDefault(entity.getClass(), -1) == EntityKind.MINECART.ordinal();
    }

    boolean isRideable(Object entity) {
        return entity != null && EntityKind.isRideable(kinds.getOrDefault(entity.getClass(), -1));
    }

    boolean clearCartPath(float[] origin, float[] direction, float reach) {
        try {
            Object start = rayVector.newInstance((double)origin[0], (double)origin[1], (double)origin[2]);
            Object end = rayVector.newInstance(origin[0] + (double)direction[0] * reach,
                    origin[1] + (double)direction[1] * reach, origin[2] + (double)direction[2] * reach);
            return rayTrace.invoke(world, start, end) == null;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot trace the Infdev minecart interaction", failure);
        }
    }

    void interactCart(InfdevWorld.Player player, Object selected) {
        if (cartInteract == null) return;
        try {
            Object rider = projection(player);
            Object current = vehicle.get(rider);
            Object cart = current == null ? selected : current;
            if (!isRideable(cart) || dead.getBoolean(cart)) return;
            if (current != null || passenger.get(cart) == null) cartInteract.invoke(cart, rider);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot interact with original Infdev minecart", failure);
        }
    }

    int cartVariant(Object cart) {
        if (minecartVariant == null || !isCart(cart)) return 0;
        try {
            return dead.getBoolean(cart) ? 0 : minecartVariant.getInt(cart);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot read Alpha minecart variant", failure);
        }
    }

    boolean storageInReach(Object cart, Pose eye) throws IOException {
        try {
            return cartVariant(cart) == 1 && eye.distanceSquared(
                    (float) x.getDouble(cart), (float) y.getDouble(cart), (float) z.getDouble(cart)) <= 64;
        } catch (IllegalAccessException failure) {
            throw new IOException("Cannot locate Alpha storage cart", failure);
        }
    }

    StackData cartItem(Object cart, int index) throws IOException {
        try {
            return readStack(Array.get(minecartItems.get(cart), index));
        } catch (IllegalAccessException failure) {
            throw new IOException("Cannot read Alpha storage cart inventory", failure);
        }
    }

    void cartItem(Object cart, int index, StackData data) throws IOException {
        try {
            Array.set(minecartItems.get(cart), index, nativeCartStack(data));
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot update Alpha storage cart inventory", failure);
        }
    }

    private Object nativeCartStack(StackData data) throws ReflectiveOperationException {
        if (data == null) return null;
        Object item = stack.newInstance(data.id, data.count);
        damage.setInt(item, data.metadata);
        return item;
    }

    StackData fuelCart(Object cart, Pose eye, StackData held) {
        try {
            Object nativeSlots = slots.get(shooterInventory);
            Object previous = Array.get(nativeSlots, 0);
            try {
                Object fuel = nativeCartStack(held);
                Array.set(nativeSlots, 0, fuel);
                place.invoke(shooter, (double) eye.x, eye.y - (double) 1.62f, (double) eye.z, eye.yaw, eye.pitch);
                cartInteract.invoke(cart, shooter);
                return readStack(Array.get(nativeSlots, 0));
            } finally {
                Array.set(nativeSlots, 0, previous);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot fuel original Alpha minecart", failure);
        }
    }

    boolean isMounted(InfdevWorld.Player player) {
        return player.cart != null;
    }

    private void updateSeat(InfdevWorld.Player player, Object rider) throws ReflectiveOperationException {
        Object cart = vehicle == null ? null : vehicle.get(rider);
        if (!isRideable(cart) || dead.getBoolean(cart) || player.health <= 0) {
            if (cart != null) {
                if (passenger.get(cart) == rider) passenger.set(cart, null);
                vehicle.set(rider, null);
            }
            player.cart = null;
            return;
        }
        player.cart = cart;
        Pose aim = player.pose;
        float px = (float)x.getDouble(cart), pz = (float)z.getDouble(cart);
        double mountOffset = seatOffset == null ? earlySeatOffset.getDouble(cart) : (Double)seatOffset.invoke(cart);
        float py = (float)(y.getDouble(cart) + 1.62f + mountOffset);
        player.pose = new Pose(px, py, pz, aim.yaw, aim.pitch, 0, 0, aim.bodyYaw);
        float[] b = player.bounds;
        if (b != null) {
            b[0] = px - .3f; b[1] = py - 1.62f; b[2] = pz - .3f;
            b[3] = px + .3f; b[4] = b[1] + 1.8f; b[5] = pz + .3f;
        }
    }

    private void pushCart(Object cart, Collection<Object> targets) throws ReflectiveOperationException {
        Object bounds = box.get(cart);
        for (Object target : targets) {
            if (health.getInt(target) <= 0 || (vehicle != null && vehicle.get(target) != null)) continue;
            Object other = box.get(target);
            if (maxX.getDouble(other) > minX.getDouble(bounds) - .2 && minX.getDouble(other) < maxX.getDouble(bounds) + .2
                    && maxZ.getDouble(other) > minZ.getDouble(bounds) - .2 && minZ.getDouble(other) < maxZ.getDouble(bounds) + .2
                    && maxY.getDouble(other) > minY.getDouble(bounds) && minY.getDouble(other) < maxY.getDouble(bounds)) {
                cartPush.invoke(cart, target);
            }
        }
    }

    boolean attack(Object target, InfdevWorld.Player attacker, Pose eye, int amount) {
        try {
            Object source = BuildProfile.CURRENT.alpha() ? projection(attacker) : shooter;
            place.invoke(source, (double) eye.x, (double) eye.y - 1.62, (double) eye.z, eye.yaw, eye.pitch);
            Object previousPlayer = worldPlayer();
            setWorldPlayer(source);
            try {
                if (paintingConstructor.getDeclaringClass().isInstance(target)) {
                    hitPainting.invoke(target, source, 1);
                    entities.remove(target);
                    indexEntities();
                    return false;
                }
                boolean hit = Boolean.TRUE.equals(hitEntity.invoke(target, source, amount));
                indexEntities();
                return hit;
            } finally {
                setWorldPlayer(previousPlayer);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot attack native Infdev entity", failure);
        }
    }

    void blockLightChanged(int x, int y, int z, int previous, int block) throws IOException {
        if (queueLight == null || attenuation[previous] == attenuation[block] && emission[previous] == emission[block]) return;
        try {
            queueLight.invoke(world, blockLightLayer, x, y, z, x, y, z);
            lightPending = true;
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot queue native Infdev lighting", failure);
        }
    }

    void notifyBlockEdit(int x, int y, int z, int block) throws IOException {
        if (notifyNeighbors == null) return;
        try {
            notifyNeighbors.invoke(world, x, y, z, block);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot notify native Infdev block neighbors", failure);
        }
    }

    boolean editAlphaBlock(int x, int y, int z, int block) throws IOException {
        try {
            Object previous = worldPlayer();
            setWorldPlayer(previous == null ? shooter : previous);
            try {
                return (Boolean) alphaSetBlock.invoke(world, x, y, z, block);
            } finally {
                setWorldPlayer(previous);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot edit original Alpha terrain", failure);
        }
    }

    void activateAlphaBlock(InfdevWorld.Player player, int x, int y, int z) {
        try {
            int id = (Integer) readWorldBlock.invoke(world, x, y, z);
            if (id != 64 && id != 69 && id != 71 && id != 77) return;
            Object target = projection(player);
            Pose pose = player.pose;
            place.invoke(target, (double) pose.x, pose.y - (double) 1.62f, (double) pose.z, pose.yaw, pose.pitch);
            Object previous = worldPlayer();
            setWorldPlayer(target);
            try {
                alphaActivate.invoke(blocks[id], world, x, y, z, target);
            } finally {
                setWorldPlayer(previous);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot activate original Alpha block", failure);
        }
    }

    java.util.Set<Long> updateBlockLight() throws IOException {
        if (lightJobs == null || (!lightPending && lightJobs.isEmpty())) return Collections.emptySet();
        processingLight = true;
        try {
            long deadline = System.nanoTime() + 4_000_000L;
            for (int jobs = 0; jobs < 32; jobs++) {
                if (lightJobs.isEmpty()) {
                    lightPending = false;
                    break;
                }
                prepareLightJob();
                if (applyLightJob != null) {
                    // Process a single native job so the outer time budget applies.
                    Object job = lightJobs.remove(lightJobs.size() - 1);
                    applyLightJob.invoke(job, world);
                    lightPending = !lightJobs.isEmpty();
                } else {
                    // Earlier builds implement the entire lighting job inside the world drain.
                    savingBlockLight = true;
                    drainLight.invoke(world);
                    lightPending = !lightJobs.isEmpty();
                }
                if (!lightPending || System.nanoTime() >= deadline) break;
            }
            java.util.Set<Long> updated = new java.util.HashSet<>(lightChunks);
            lightChunks.clear();
            return updated;
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot update native Infdev lighting", failure);
        } finally {
            processingLight = false;
            lightAvailability.clear();
        }
    }

    private void prepareLightJob() throws ReflectiveOperationException {
        int index = lightJobs.size() - 1;
        Object job = lightJobs.get(index);
        if (lightJobBounds == null) {
            Class<?> type = job.getClass();
            try {
                applyLightJob = JuneNativeAliases.method(type, "a", world.getClass());
            } catch (NoSuchMethodException inlineLightJobs) {
                // The archived world drain handles these data-only jobs.
            }
            lightJobLayer = JuneNativeAliases.field(type, "a");
            lightJobConstructor = type.getConstructor(lightJobLayer.getType(), int.class, int.class, int.class,
                    int.class, int.class, int.class);
            lightJobBounds = new Field[6];
            for (int i = 0; i < 6; i++) lightJobBounds[i] = JuneNativeAliases.field(type, String.valueOf((char) ('b' + i)));
        }
        Object layer = lightJobLayer.get(job);
        savingBlockLight = layer == blockLightLayer;
        if (applyLightJob == null) return;
        int[] bounds = new int[6];
        for (int i = 0; i < 6; i++) bounds[i] = lightJobBounds[i].getInt(job);
        while (true) {
            long volume = 1;
            int axis = 0;
            for (int i = 0; i < 3; i++) {
                int length = bounds[i + 3] - bounds[i] + 1;
                volume *= length;
                if (length > bounds[axis + 3] - bounds[axis] + 1) axis = i;
            }
            if (volume <= 512) return;
            int split = bounds[axis] + (bounds[axis + 3] - bounds[axis]) / 2;
            Object next = lightJobConstructor.newInstance(layer, bounds[0], bounds[1], bounds[2],
                    bounds[3], bounds[4], bounds[5]);
            lightJobBounds[axis].setInt(next, split + 1);
            bounds[axis + 3] = split;
            lightJobBounds[axis + 3].setInt(job, split);
            lightJobs.add(index++, next);
        }
    }

    void finishBlockLight(java.util.Set<Long> changedChunks) throws IOException {
        if (alpha && !lightJobs.isEmpty()) {
            try {
                if (lightJobLayer == null) prepareLightJob();
                // AlphaSave computes skylight from the saved blocks. Only the native block light needs draining.
                for (int i = lightJobs.size() - 1; i >= 0; i--) {
                    if (lightJobLayer.get(lightJobs.get(i)) != blockLightLayer) lightJobs.remove(i);
                }
                lightPending = !lightJobs.isEmpty();
            } catch (ReflectiveOperationException failure) {
                throw new IOException("Cannot finish native Infdev block lighting", failure);
            }
        }
        while (lightPending) changedChunks.addAll(updateBlockLight());
    }

    StackData useOnBlock(Pose pose, StackData held, int x, int y, int z, int face) {
        try {
            boolean hoe = alpha && held.id >= 290 && held.id <= 294;
            int oldBlock = hoe ? (Integer) readWorldBlock.invoke(world, x, y, z) : 0;
            int oldJobs = hoe ? lightJobs.size() : 0;
            boolean wasPending = lightPending;
            Object nativeStack = stack.newInstance(held.id, held.count);
            damage.setInt(nativeStack, held.metadata);
            place.invoke(shooter, (double) pose.x, (double) pose.y - 1.62, (double) pose.z, pose.yaw, pose.pitch);
            Object previousPlayer = worldPlayer();
            setWorldPlayer(shooter);
            try {
                boolean used = (Boolean) (BuildProfile.CURRENT.infdevEarlyJune()
                        ? useOnBlock.invoke(items[held.id], nativeStack, shooter, world, x, y, z, face)
                        : useOnBlock.invoke(items[held.id], nativeStack, world, x, y, z, face));
                if (hoe && used) {
                    int newBlock = (Integer) readWorldBlock.invoke(world, x, y, z);
                    if (attenuation[oldBlock] == attenuation[newBlock] && emission[oldBlock] == emission[newBlock]) {
                        if (lightJobs.size() > oldJobs) lightJobs.subList(oldJobs, lightJobs.size()).clear();
                        lightPending = wasPending;
                    }
                }
                if (used && (held.id == 321 || InfdevItems.minecartItem(held.id))) indexEntities();
                return used ? readStack(nativeStack) : held;
            } finally {
                setWorldPlayer(previousPlayer);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot use original Infdev item on a block", failure);
        }
    }

    StackData craft(StackData[] grid) throws IOException {
        int[] pattern = new int[9];
        java.util.Arrays.fill(pattern, -1);
        int width = grid.length == 4 ? 2 : 3;
        for (int i = 0; i < grid.length; i++) {
            if (grid[i] != null) pattern[i / width * 3 + i % width] = grid[i].id;
        }
        try {
            return readStack(craftingRecipe.invoke(craftingManager, pattern));
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot match original Infdev recipe", failure);
        }
    }

    int smeltingResult(int id) throws IOException {
        if (furnaceRecipe == null) return -1;
        try {
            return (Integer) furnaceRecipe.invoke(furnace, id);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot read Infdev furnace recipe", failure);
        }
    }

    int furnaceFuel(StackData fuel) throws IOException {
        if (fuel == null) return 0;
        try {
            if (furnaceFuel != null) return (Integer) furnaceFuel.invoke(furnace, stack.newInstance(fuel.id, fuel.count));
            if (fuel.id < blocks.length && blocks[fuel.id] != null && material.get(blocks[fuel.id]) == wood) return 300;
            if (fuel.id == 280) return 100;
            return fuel.id == 263 ? 1600 : 0;
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot read Infdev furnace fuel", failure);
        }
    }

    private static final class Projection {
        final byte[] blocks;
        final Object nativeChunk;
        final byte[] metadata, previousMetadata;
        boolean initializedLight;

        Projection(byte[] blocks, Object nativeChunk, byte[] metadata) {
            this.blocks = blocks;
            this.nativeChunk = nativeChunk;
            this.metadata = metadata;
            this.previousMetadata = metadata == null ? null : metadata.clone();
        }
    }

    void setTime(long ticks, int phase) {
        try {
            if (alpha) simulationTime.setLong(world, ticks);
            else simulationTime.setInt(world, phase);
            float angle = (Float) celestialAngle.invoke(world, 1f) * (float) Math.PI * 2f;
            float darkness = 1f - ((float) Math.cos(angle) * 2f + 0.5f);
            skyDarkness.setInt(world, (int) (Math.max(0f, Math.min(1f, darkness)) * 13f));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot update archived Infdev world time", failure);
        }
    }

    void tickFarms(Collection<InfdevWorld.Player> players, Map<Long, byte[]> cachedChunks)
            throws IOException {
        if (farmTick == null || players.isEmpty()) return;
        List<Pose> centers = new ArrayList<>();
        for (InfdevWorld.Player player : players) {
            if (player.health > 0 && player.bounds != null) centers.add(player.pose);
        }
        try {
            for (InfdevWorld.Player player : players) tickFarmStep(player);
            if (centers.isEmpty()) return;
            samplingFarms = alpha;
            for (int owner = 0; owner < centers.size(); owner++) {
                Pose center = centers.get(owner);
                int centerX = (int) Math.floor(center.x), centerZ = (int) Math.floor(center.z);
                int firstX = (centerX - farmRadius) >> 4, firstZ = (centerZ - farmRadius) >> 4;
                int span = farmRadius / 8 + 1;
                byte[][] nearby = new byte[span * span][];
                for (int cx = 0; cx < span; cx++) for (int cz = 0; cz < span; cz++) {
                    nearby[cx * span + cz] = cachedChunks.get(((long) (firstX + cx) << 32)
                            | ((firstZ + cz) & 0xffffffffL));
                }
                // The archived player-centered sampler uses 32,000 attempts over 256² columns,
                // or 8,000 over 128² starting June 24. Each overlap belongs to the nearest player.
                int mask = farmRadius * 2 - 1, attempts = farmRadius == 64 ? 8000 : 32000;
                for (int sample = 0; sample < attempts; sample++) {
                    farmSample = farmSample * 3 + 1013904223;
                    int bits = farmSample >> 2;
                    int x = (bits & mask) + centerX - farmRadius;
                    int z = ((bits >> 8) & mask) + centerZ - farmRadius;
                    int y = (bits >> 16) & 127;
                    byte[] blocks = nearby[((x >> 4) - firstX) * span + (z >> 4) - firstZ];
                    if (blocks == null) continue;
                    int id = blocks[((x & 15) * 16 + (z & 15)) * 128 + y] & 255;
                    if ((id != 2 && id != 59 && id != 60) || !ownsFarmTick(centers, owner, x, z)) continue;
                    if (samplingFarms && !farmNeighborsLoaded(cachedChunks, x, z, id == 60 ? 4 : 1)) continue;
                    tickFarmBlock(x, y, z, id);
                }
            }
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot tick original Infdev crops", failure);
        } finally {
            samplingFarms = false;
        }
    }

    private boolean farmNeighborsLoaded(Map<Long, byte[]> cached, int x, int z, int radius) {
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++)
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++)
                if (!cached.containsKey((long) cx << 32 | (cz & 0xffffffffL))) return false;
        return true;
    }

    private void tickFarmStep(InfdevWorld.Player player) throws ReflectiveOperationException {
        if (!player.advanceFootstep()) return;
        Pose current = player.pose;
        float feet = player.bounds[1];
        int x = (int) Math.floor(current.x), y = (int) Math.floor(feet - .2f), z = (int) Math.floor(current.z);
        int block = (Integer) readWorldBlock.invoke(world, x, y, z);
        if (block == 0) return;
        player.nextFarmStep++;
        if (block != 60) return;
        int oldJobs = lightJobs.size();
        boolean wasPending = lightPending;
        if (JuneNativeNames.june18Layout()) trampleFarm.invoke(blocks[60], world, x, y, z, projection(player));
        else trampleFarm.invoke(blocks[60], world, x, y, z);
        discardEquivalentLightJobs(60, (Integer) readWorldBlock.invoke(world, x, y, z), oldJobs, wasPending);
    }

    private boolean ownsFarmTick(List<Pose> centers, int owner, int x, int z) {
        Pose current = centers.get(owner);
        double cx = x - current.x, cz = z - current.z;
        double distance = cx * cx + cz * cz;
        for (int i = 0; i < centers.size(); i++) {
            if (i == owner) continue;
            Pose other = centers.get(i);
            int dx = x - (int) Math.floor(other.x), dz = z - (int) Math.floor(other.z);
            if (dx < -farmRadius || dx >= farmRadius || dz < -farmRadius || dz >= farmRadius) continue;
            double ox = x - other.x, oz = z - other.z;
            double otherDistance = ox * ox + oz * oz;
            if (otherDistance < distance || otherDistance == distance && i < owner) return false;
        }
        return true;
    }

    private void tickFarmBlock(int x, int y, int z, int id) throws ReflectiveOperationException {
        if ((Integer) readWorldBlock.invoke(world, x, y, z) != id) return;
        long key = ((long) (x >> 4) << 32) | ((z >> 4) & 0xffffffffL);
        Projection projection = projectedChunks.get(key);
        if (projection == null) return;
        int oldJobs = lightJobs.size();
        boolean wasPending = lightPending;
        farmTick.invoke(blocks[id], world, x, y, z, farmRandom);
        if (id == 2) discardEquivalentLightJobs(2, 3, oldJobs, wasPending);
    }

    private void discardEquivalentLightJobs(int before, int after, int oldJobs, boolean wasPending) {
        if (attenuation[before] != attenuation[after] || emission[before] != emission[after]) return;
        if (lightJobs.size() > oldJobs) lightJobs.subList(oldJobs, lightJobs.size()).clear();
        lightPending = wasPending;
    }

    void breakBlock(int blockId, int x, int y, int z, int metadata, StackData held) {
        if (blockId == 0 || entities.size() >= Wire.MAX_ENTITIES) return;
        Object block = blocks[blockId];
        try {
            if (blockId == 46) {
                prime.invoke(block, world, x, y, z, 0);
                indexEntities();
                return;
            }
            Object type = material.get(block);
            if (type == rock || type == iron) {
                if (held == null || !Boolean.TRUE.equals(harvest.invoke(items[held.id], block))) return;
            }
            if (cropBroken != null && blockId == 59) cropBroken.invoke(block, world, x, y, z, metadata);
            if (march20) emit.invoke(block, world, x, y, z, metadata, 1.0f);
            else emit.invoke(block, world, x, y, z, metadata);
            for (Object entity : entities) {
                if (kinds.getOrDefault(entity.getClass(), -1) == 0 && !ids.containsKey(entity)) {
                    ids.put(entity, nextId++);
                    delay.setInt(entity, 10);
                }
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot create archived Infdev block drop", failure);
        }
    }

    boolean shootBow(Pose pose) { return shootBow(pose, null); }

    StackData placeBoat(Pose pose, StackData held) {
        if (boatType == null || items[held.id] == null || entities.size() >= Wire.MAX_ENTITIES) return held;
        try {
            place.invoke(shooter, (double) pose.x, pose.y - 1.62, (double) pose.z, pose.yaw, pose.pitch);
            Object nativeStack = stack.newInstance(held.id, held.count);
            Object result = shoot.invoke(items[held.id], nativeStack, world, shooter);
            indexEntities();
            return readStack(result);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot place the original Alpha boat", failure);
        }
    }

    void releaseFishingRod(InfdevWorld.Player owner) {
        Object player = players.get(owner);
        if (player == null) return;
        try {
            if (fishingHook.get(player) != null) Array.set(slots.get(fishingInventory.get(player)), 0, null);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot release active Alpha fishing rod", failure);
        }
    }

    StackData useFishingRod(InfdevWorld.Player owner, StackData held) {
        try {
            Object player = projection(owner);
            if (fishingHook.get(player) == null && entities.size() >= Wire.MAX_ENTITIES) return held;
            Pose pose = owner.pose;
            place.invoke(player, (double) pose.x, pose.y - (double) 1.62f, (double) pose.z, pose.yaw, pose.pitch);
            Object nativeStack = stack.newInstance(held.id, held.count);
            damage.setInt(nativeStack, held.metadata);
            Object nativeSlots = slots.get(fishingInventory.get(player));
            Array.set(nativeSlots, 0, nativeStack);
            Object result = shoot.invoke(items[held.id], nativeStack, world, player);
            indexEntities();
            return readStack(result);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot use the original Alpha fishing rod", failure);
        }
    }

    boolean shootBow(Pose pose, InfdevWorld.Player owner) {
        if (entities.size() >= Wire.MAX_ENTITIES) return false;
        try {
            place.invoke(shooter, (double) pose.x, (double) pose.y - 1.62f, (double) pose.z, pose.yaw, pose.pitch);
            Array.set(slots.get(shooterInventory), 0, stack.newInstance(262, 1));
            int before = entities.size();
            shoot.invoke(items[261], stack.newInstance(261, 1), world, shooter);
            if (entities.size() == before) return false;
            if (owner != null) {
                Object arrow = entities.get(before);
                arrowOwner.set(arrow, projection(owner));
                playerArrows.add(arrow);
            }
            indexEntities();
            return true;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot shoot archived Infdev bow", failure);
        }
    }

    List<int[]> drainBlockChanges() {
        projectedChunks.forEach(this::collectMetadataChanges);
        if (changedBlocks.isEmpty()) return Collections.emptyList();
        List<int[]> result = new ArrayList<>(changedBlocks.values());
        changedBlocks.clear();
        return result;
    }

    private void collectMetadataChanges(long key, Projection chunk) {
        if (chunk.metadata == null || java.util.Arrays.equals(chunk.metadata, chunk.previousMetadata)) return;
        int x = (int) (key >> 32) << 4, z = (int) key << 4;
        for (int i = 0; i < chunk.metadata.length; i++) {
            int difference = chunk.metadata[i] ^ chunk.previousMetadata[i];
            if (difference == 0) continue;
            for (int half = 0; half < 2; half++) {
                if ((difference & (15 << (half * 4))) == 0) continue;
                int index = i * 2 + half;
                markBlockChanged(x + (index >> 11), index & 127, z + ((index >> 7) & 15));
            }
            chunk.previousMetadata[i] = chunk.metadata[i];
        }
    }

    private void markBlockChanged(int x, int y, int z) {
        if (y < 0 || y >= 128) return;
        long key = ((x & 0x3ffffffL) << 33) | ((z & 0x3ffffffL) << 7) | y;
        changedBlocks.putIfAbsent(key, new int[]{x, y, z});
    }

    byte[] drainExplosionParticles() throws IOException {
        if (explosionParticles.isEmpty()) return null;
        byte[] frame = Wire.frame(Wire.EXPLOSION_PARTICLE, out -> {
            out.writeShort(explosionParticles.size());
            for (Object[] particle : explosionParticles) {
                for (int i = 1; i < particle.length; i++) out.writeFloat(((Number) particle[i]).floatValue());
            }
        });
        explosionParticles.clear();
        return frame;
    }

    List<byte[]> drainSounds() {
        if (sounds.isEmpty()) return Collections.emptyList();
        List<byte[]> result = new ArrayList<>(sounds);
        sounds.clear();
        return result;
    }

    private void indexEntities() {
        if (entities.size() > Wire.MAX_ENTITIES) entities.subList(Wire.MAX_ENTITIES, entities.size()).clear();
        ids.keySet().retainAll(entities);
        alphaEntityLocations.entrySet().removeIf(entry -> {
            if (ids.containsKey(entry.getKey()) || entities.contains(entry.getKey())) return false;
            entry.getValue().remove(entry.getKey());
            return true;
        });
        playerArrows.retainAll(entities);
        while (entities.size() < Wire.MAX_ENTITIES && !deathDrops.isEmpty()) entities.add(deathDrops.removeFirst());
        for (Object entity : entities) ids.computeIfAbsent(entity, ignored -> nextId++);
    }

    void dropInventory(Pose pose, StackData[] inventory) {
        List<Object> pile = new ArrayList<>();
        try {
            for (StackData stack : inventory) {
                if (stack == null) continue;
                // Entity and pickup packets use the standard stack limit, including for 999-item starter stacks.
                for (int remaining = stack.count; remaining > 0; remaining -= 64) {
                    pile.add(createDrop(pose, new StackData(stack.id, Math.min(64, remaining), stack.metadata), true));
                }
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot drop archived Infdev inventory", failure);
        }
        deathDrops.addAll(pile);
        indexEntities();
    }

    void spillChest(int x, int y, int z, StackData[] contents) {
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        try {
            for (StackData item : contents) {
                if (item == null) continue;
                double dropX = x + random.nextFloat() * .8f + .1f;
                double dropY = y + random.nextFloat() * .8f + .1f;
                double dropZ = z + random.nextFloat() * .8f + .1f;
                for (int remaining = item.count; remaining > 0;) {
                    int amount = Math.min(remaining, 10 + random.nextInt(21));
                    Object nativeStack = stack.newInstance(item.id, amount);
                    damage.setInt(nativeStack, item.metadata);
                    Object drop = droppedItem.newInstance(world, dropX, dropY, dropZ, nativeStack);
                    vx.setDouble(drop, random.nextGaussian() * .05);
                    vy.setDouble(drop, random.nextGaussian() * .05 + .2);
                    vz.setDouble(drop, random.nextGaussian() * .05);
                    deathDrops.addLast(drop);
                    remaining -= amount;
                }
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot spill archived Infdev chest contents", failure);
        }
        indexEntities();
    }

    boolean throwItem(Pose pose, StackData held) {
        if (entities.size() >= Wire.MAX_ENTITIES) return false;
        try {
            Object drop = createDrop(pose, new StackData(held.id, 1, held.metadata), false);
            entities.add(drop);
            ids.put(drop, nextId++);
            return true;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot throw archived Infdev item", failure);
        }
    }

    private Object createDrop(Pose pose, StackData item, boolean scatter) throws ReflectiveOperationException {
        Object nativeStack = stack.newInstance(item.id, item.count);
        damage.setInt(nativeStack, item.metadata);
        Object drop = droppedItem.newInstance(world, (double) pose.x, pose.y - 0.3, (double) pose.z, nativeStack);
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        double angle = random.nextFloat() * Math.PI * 2.0;
        double spread = random.nextFloat() * (scatter ? 0.5 : 0.02);
        double yaw = Math.toRadians(pose.yaw), pitch = Math.toRadians(pose.pitch);
        double horizontal = scatter ? 0 : 0.3 * Math.cos(pitch);
        double vertical = scatter ? 0.2 : -Math.sin(pitch) * 0.3 + 0.1
                + (random.nextFloat() - random.nextFloat()) * 0.1;
        vx.setDouble(drop, -Math.sin(yaw) * horizontal + Math.cos(angle) * spread);
        vy.setDouble(drop, vertical);
        vz.setDouble(drop, Math.cos(yaw) * horizontal + Math.sin(angle) * spread);
        delay.setInt(drop, 40);
        return drop;
    }

    void tick() {
        try {
            Object previous = worldPlayer();
            // Native mob AI also reads the world player during an empty server tick.
            if (previous == null) setWorldPlayer(shooter);
            try {
                tickScheduledBlocks();
                tick.invoke(world);
            } finally {
                setWorldPlayer(previous);
            }
            indexEntities();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot tick archived Infdev drops", failure);
        }
    }

    private Class<?> registerAlphaMob(ClassLoader loader, String name, EntityKind kind) throws ClassNotFoundException {
        Class<?> type = JuneNativeAliases.optionalIntermediaryClass(loader, name);
        if (type != null) kinds.put(type, kind.ordinal());
        return type;
    }

    private static boolean isHostile(int kind) {
        return kind >= EntityKind.ZOMBIE.ordinal() && kind <= EntityKind.CREEPER.ordinal()
                || kind == EntityKind.SLIME.ordinal() || kind == EntityKind.GHAST.ordinal()
                || kind == EntityKind.ZOMBIE_PIGMAN.ordinal();
    }

    private Object worldPlayer() throws IllegalAccessException {
        if (worldPlayers == null) return worldPlayer.get(world);
        return worldPlayers.isEmpty() ? null : worldPlayers.get(0);
    }

    private void setWorldPlayer(Object player) throws IllegalAccessException {
        if (worldPlayers == null) {
            worldPlayer.set(world, player);
        } else {
            worldPlayers.clear();
            if (player != null) worldPlayers.add(player);
        }
    }

    private void tickScheduledBlocks() throws ReflectiveOperationException {
        if (scheduledBlocks != null) {
            Object previous = worldPlayer();
            if (previous == null) setWorldPlayer(shooter);
            try {
                scheduledBlocks.invoke(world, false);
            } finally {
                setWorldPlayer(previous);
            }
        }
    }

    void tick(Collection<InfdevWorld.Player> connected, boolean pvp, EntityDamage damageListener) {
        if (connected.isEmpty() && players.isEmpty()) {
            tick();
            return;
        }
        Map<InfdevWorld.Player, Object> targets = new java.util.LinkedHashMap<>();
        Map<Object, List<Object>> plateTargets = new IdentityHashMap<>();
        Object originalPlayer;
        try {
            originalPlayer = worldPlayer();
            for (java.util.Iterator<Map.Entry<InfdevWorld.Player, Object>> it = players.entrySet().iterator(); it.hasNext();) {
                Map.Entry<InfdevWorld.Player, Object> entry = it.next();
                if (!connected.contains(entry.getKey())) {
                    dead.setBoolean(entry.getValue(), true);
                    if (vehicle != null) {
                        Object cart = vehicle.get(entry.getValue());
                        if (cart != null && passenger.get(cart) == entry.getValue()) passenger.set(cart, null);
                        vehicle.set(entry.getValue(), null);
                    }
                    it.remove();
                }
            }
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot update archived Infdev player targets", failure);
        }
        try {
            for (InfdevWorld.Player player : connected) {
                if (player.health <= 0 || player.bounds == null) {
                    Object inactive = players.get(player);
                    if (inactive != null) dead.setBoolean(inactive, true);
                    continue;
                }
                if (alpha && !chunkSource.chunkCached(
                        (int) Math.floor(player.pose.x) >> 4, (int) Math.floor(player.pose.z) >> 4)) continue;
                Object target = projection(player);
                if (vehicle != null) updateSeat(player, target);
                dead.setBoolean(target, false);
                Pose pose = player.pose;
                place.invoke(target, (double) pose.x, pose.y - (double) 1.62f, (double) pose.z, pose.yaw, pose.pitch);
                Object hitbox = box.get(target);
                float[] bounds = player.bounds;
                minX.setDouble(hitbox, bounds[0]); minY.setDouble(hitbox, bounds[1]); minZ.setDouble(hitbox, bounds[2]);
                maxX.setDouble(hitbox, bounds[3]); maxY.setDouble(hitbox, bounds[4]); maxZ.setDouble(hitbox, bounds[5]);
                health.setInt(target, player.health);
                immunity.setInt(target, System.nanoTime() < player.hurtUntil ? 20 : 0);
                vx.setDouble(target, player.vx); vy.setDouble(target, player.vy); vz.setDouble(target, player.vz);
                targets.put(player, target);
                entities.add(target);
                if (alphaChunk != null) plateTargets.put(target, syncAlphaEntity(target));
            }
            if (worldPlayers != null) {
                worldPlayers.clear();
                worldPlayers.addAll(targets.values());
            } else setWorldPlayer(targets.isEmpty() ? shooter : targets.values().iterator().next());
            if (alphaPlateCollision != null) {
                for (Map.Entry<InfdevWorld.Player, Object> entry : targets.entrySet())
                    collideWithAlphaPlates(entry.getKey().bounds, entry.getValue());
            }
            tickScheduledBlocks();
            if (spawnMobs != null && !targets.isEmpty()) {
                List<Object> candidates = new ArrayList<>(targets.values());
                if (worldPlayers == null) setWorldPlayer(candidates.get(Math.floorMod(nextSpawnPlayer++, candidates.size())));
                spawningMobs = true;
                try {
                    if (nativeStaticSpawner) {
                        int previousCount = entities.size();
                        spawnMobs.invoke(null, world);
                        if (monsterDifficulty == 0) {
                            for (int i = previousCount; i < entities.size(); i++) {
                                Object entity = entities.get(i);
                                int kind = kinds.getOrDefault(entity.getClass(), -1);
                                if (isHostile(kind))
                                    dead.setBoolean(entity, true);
                            }
                        }
                    } else {
                        if (monsterDifficulty > 0) spawnMobs.invoke(hostileSpawner, world);
                        spawnMobs.invoke(passiveSpawner, world);
                    }
                } finally {
                    spawningMobs = false;
                }
            }
            advancingEntities = alpha;
            try {
                advanceWithTargets(targets.values(), pvp);
            } finally {
                advancingEntities = false;
            }
            for (Map.Entry<InfdevWorld.Player, Object> entry : targets.entrySet()) {
                InfdevWorld.Player victim = entry.getKey();
                Object target = entry.getValue();
                if (vehicle != null) updateSeat(victim, target);
                if (!entities.remove(target)) continue;
                int damage = victim.health - health.getInt(target);
                if (damage > 0) damageListener.hit(victim, damage, hurtDirection.getFloat(target),
                        (float) vx.getDouble(target), (float) vy.getDouble(target), (float) vz.getDouble(target));
            }
            indexEntities();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot resolve archived Infdev player hits", failure);
        } finally {
            entities.removeAll(targets.values());
            try {
                for (Map.Entry<Object, List<Object>> entry : plateTargets.entrySet()) {
                    entry.getValue().remove(entry.getKey());
                    alphaEntityLocations.remove(entry.getKey());
                }
                setWorldPlayer(originalPlayer);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot restore archived Infdev player context", failure);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private List<Object> syncAlphaEntity(Object entity) throws ReflectiveOperationException {
        int cx = (int) Math.floor(x.getDouble(entity)) >> 4;
        int cz = (int) Math.floor(z.getDouble(entity)) >> 4;
        int cy = (int) Math.floor(y.getDouble(entity)) >> 4;
        Object nativeChunk = alphaChunk.invoke(world, cx, cz);
        List<Object>[] buckets = (List<Object>[]) alphaEntityBuckets.get(nativeChunk);
        List<Object> bucket = buckets[Math.max(0, Math.min(cy, buckets.length - 1))];
        List<Object> previous = alphaEntityLocations.put(entity, bucket);
        if (previous != null && previous != bucket) previous.remove(entity);
        if (!bucket.contains(entity)) bucket.add(entity);
        return bucket;
    }

    private void collideWithAlphaPlates(float[] bounds, Object target) throws ReflectiveOperationException {
        int bottom = (int) Math.floor(bounds[1]);
        for (int x = (int) Math.floor(bounds[0]); x <= (int) Math.floor(bounds[3]); x++) {
            for (int z = (int) Math.floor(bounds[2]); z <= (int) Math.floor(bounds[5]); z++) {
                for (int y = bottom - 1; y <= bottom; y++) {
                    int id = (Integer) readWorldBlock.invoke(world, x, y, z);
                    if (id == 70 || id == 72) alphaPlateCollision.invoke(blocks[id], world, x, y, z, target);
                }
            }
        }
    }

    private void advanceWithTargets(Collection<Object> targets, boolean pvp) throws ReflectiveOperationException {
        // Preserve the archived world tick order and leave movement and collision for real players to the server.
        for (int i = 0; i < entities.size();) {
            Object entity = entities.get(i);
            if (targets.contains(entity)) {
                i++;
                continue;
            }
            if (!dead.getBoolean(entity)) {
                double px = x.getDouble(entity), py = y.getDouble(entity), pz = z.getDouble(entity);
                if (advancingEntities && !entityNeighborsLoaded(px, pz)) {
                    i++;
                    continue;
                }
                if (alphaChunk != null) syncAlphaEntity(entity);
                previousX.setDouble(entity, px); previousY.setDouble(entity, py); previousZ.setDouble(entity, pz);
                previousYaw.setFloat(entity, yaw.getFloat(entity)); previousPitch.setFloat(entity, pitch.getFloat(entity));
                int kind = kinds.getOrDefault(entity.getClass(), -1);
                boolean hostile = isHostile(kind);
                if (worldPlayers == null) setWorldPlayer(nearestTarget(hostile ? entity : null, targets, px, py, pz));
                boolean playerArrow = playerArrows.contains(entity);
                boolean hideTargets = !pvp && playerArrow;
                if (playerArrow) worldDifficulty.setInt(world, difficulty);
                if (hideTargets) for (Object target : targets) dead.setBoolean(target, true);
                try {
                    advanceEntity.invoke(entity);
                    if (alphaChunk != null && !dead.getBoolean(entity)) syncAlphaEntity(entity);
                    if (isCart(entity)) pushCart(entity, targets);
                } finally {
                    if (hideTargets) for (Object target : targets) dead.setBoolean(target, false);
                    if (playerArrow) worldDifficulty.setInt(world, monsterDifficulty);
                }
            }
            if (dead.getBoolean(entity)) {
                entities.remove(i);
                List<Object> bucket = alphaEntityLocations.remove(entity);
                if (bucket != null) bucket.remove(entity);
            } else i++;
        }
    }

    private boolean entityNeighborsLoaded(double x, double z) {
        for (int cx = (int) Math.floor(x - 2) >> 4; cx <= (int) Math.floor(x + 2) >> 4; cx++)
            for (int cz = (int) Math.floor(z - 2) >> 4; cz <= (int) Math.floor(z + 2) >> 4; cz++)
                if (!chunkSource.chunkCached(cx, cz)) return false;
        return true;
    }

    private Object nearestTarget(Object hostile, Collection<Object> targets, double px, double py, double pz)
            throws ReflectiveOperationException {
        if (hostile != null) {
            Object current = mobTarget.get(hostile);
            if (current != null && playerProjection.getDeclaringClass().isInstance(current)) {
                if (targets.contains(current) && health.getInt(current) > 0 && !dead.getBoolean(current)) return current;
                mobTarget.set(hostile, null);
                mobPath.set(hostile, null);
            }
        }
        Object best = shooter;
        Object visible = null;
        double min = Double.POSITIVE_INFINITY;
        double minVisible = 16 * 16;
        for (Object target : targets) {
            if (health.getInt(target) <= 0 || dead.getBoolean(target)) continue;
            double dx = x.getDouble(target) - px, dy = y.getDouble(target) - py, dz = z.getDouble(target) - pz;
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance < min) {
                min = distance;
                best = target;
            }
            if (hostile != null && distance < minVisible && (Boolean) canSeeTarget.invoke(hostile, target)) {
                minVisible = distance;
                visible = target;
            }
        }
        return visible == null ? best : visible;
    }

    Object combatTarget(InfdevWorld.Player player) {
        try {
            return projection(player);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot project the Infdev combat target", failure);
        }
    }

    private Object projection(InfdevWorld.Player player) throws ReflectiveOperationException {
        Object existing = players.get(player);
        if (existing != null) return existing;
        Object old = worldPlayer();
        Object model = playerProjection.newInstance(world);
        setWorldPlayer(old);
        // The native death method checks this for its Notch apple drop. The constructor leaves it null.
        playerName.set(model, player.name);
        dead.setBoolean(model, false);
        players.put(player, model);
        return model;
    }

    List<IndevWorld.Pickup> collect(InfdevWorld.Player player, float[] bounds, StackData[] playerSlots) {
        if (entities.isEmpty()) return Collections.emptyList();
        List<IndevWorld.Pickup> pickups = new ArrayList<>();
        try {
            Object nativeSlots = slots.get(inventory);
            for (java.util.Iterator<Object> it = entities.iterator(); it.hasNext();) {
                Object entity = it.next();
                int kind = kinds.getOrDefault(entity.getClass(), -1);
                boolean arrow = kind == 9 && march20;
                if (arrow) {
                    Object owner = players.get(player);
                    if (owner == null || owner != arrowOwner.get(entity) || !arrowGrounded.getBoolean(entity)
                            || arrowShake.getInt(entity) > 0) continue;
                } else if (kind != 0 || delay.getInt(entity) != 0) continue;
                if (!touching(bounds, box.get(entity))) continue;
                Object nativeStack = arrow ? stack.newInstance(262, 1) : item.get(entity);
                StackData original = readStack(nativeStack);
                for (int i = 0; i < StackData.SLOTS; i++) {
                    StackData current = playerSlots[i];
                    Object converted = current == null ? null : stack.newInstance(current.id, current.count);
                    if (converted != null) damage.setInt(converted, current.metadata);
                    Array.set(nativeSlots, i, converted);
                }
                boolean accepted = (Boolean) insert.invoke(inventory, nativeStack);
                for (int i = 0; i < StackData.SLOTS; i++) playerSlots[i] = readStack(Array.get(nativeSlots, i));
                if (accepted) {
                    int id = ids.computeIfAbsent(entity, ignored -> nextId++);
                    ids.remove(entity);
                    List<Object> bucket = alphaEntityLocations.remove(entity);
                    if (bucket != null) bucket.remove(entity);
                    dead.setBoolean(entity, true);
                    pickups.add(new IndevWorld.Pickup(id, (float)x.getDouble(entity),
                            (float)y.getDouble(entity), (float)z.getDouble(entity), original, arrow));
                    it.remove();
                }
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot pick up archived Infdev drop", failure);
        }
        return pickups;
    }

    private boolean touching(float[] p, Object bounds) throws IllegalAccessException {
        return p[0] - 1 < maxX.getDouble(bounds) && p[3] + 1 > minX.getDouble(bounds)
                && p[1] < maxY.getDouble(bounds) && p[4] > minY.getDouble(bounds)
                && p[2] - 1 < maxZ.getDouble(bounds) && p[5] + 1 > minZ.getDouble(bounds);
    }

    private StackData readStack(Object stack) throws IllegalAccessException {
        return stack == null || count.getInt(stack) <= 0 ? null
                : new StackData(itemId.getInt(stack), count.getInt(stack), damage.getInt(stack));
    }

    byte[] snapshot() throws IOException {
        return Wire.frame(Wire.ENTITIES, out -> {
            List<Object> supported = new ArrayList<>();
            for (Object entity : entities) {
                if (kinds.containsKey(entity.getClass()) && supported.size() < Wire.MAX_ENTITIES) supported.add(entity);
            }
            int size = supported.size();
            out.writeShort(size);
            try {
                for (int i = 0; i < size; i++) {
                    Object entity = supported.get(i);
                    int id = ids.computeIfAbsent(entity, ignored -> nextId++);
                    writeEntity(out, entity, id, (float) x.getDouble(entity), (float) y.getDouble(entity),
                            (float) z.getDouble(entity));
                }
            } catch (IllegalAccessException failure) {
                throw new IOException("Cannot stream archived Infdev drops", failure);
            }
        });
    }
    List<ServerWorld.TrackedEntity> trackedEntities() throws IOException {
        List<ServerWorld.TrackedEntity> records = new ArrayList<>();
        try {
            for (Object entity : entities) {
                if (!kinds.containsKey(entity.getClass()) || dead.getBoolean(entity)) continue;
                if (records.size() == Wire.MAX_ENTITIES) break;
                int id = ids.computeIfAbsent(entity, ignored -> nextId++);
                float px = (float) x.getDouble(entity), py = (float) y.getDouble(entity), pz = (float) z.getDouble(entity);
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream(48);
                writeEntity(new DataOutputStream(bytes), entity, id, px, py, pz);
                records.add(new ServerWorld.TrackedEntity(id, px, py, pz, bytes.toByteArray()));
            }
        } catch (IllegalAccessException failure) {
            throw new IOException("Cannot read archived entity state", failure);
        }
        return records;
    }

    private void writeEntity(DataOutputStream out, Object entity, int id, float px, float py, float pz)
            throws IOException, IllegalAccessException {
        int kind = kinds.get(entity.getClass());
        out.writeInt(id);
        out.writeByte(kind);
        out.writeFloat(px);
        out.writeFloat(py);
        out.writeFloat(pz);
        out.writeFloat(yaw.getFloat(entity));
        out.writeFloat(pitch.getFloat(entity));
        int state = kind == 0 ? age.getInt(entity) : kind == 8 ? fuse.getInt(entity)
                : kind == 9 ? arrowShake.getInt(entity) : entityAge.getInt(entity);
        if (EntityKind.isRideable(kind)) {
            state = 0;
            Object rider = passenger == null ? null : passenger.get(entity);
            if (rider != null) {
                for (Map.Entry<InfdevWorld.Player, Object> entry : players.entrySet()) {
                    if (entry.getValue() == rider && entry.getKey().health > 0) {
                        state = entry.getKey().networkId + 1;
                        break;
                    }
                }
            }
        }
        if (kind == EntityKind.MINECART.ordinal() && minecartVariant != null)
            state |= minecartVariant.getInt(entity) << Wire.ENTITY_CART_VARIANT_SHIFT;
        if (kind == EntityKind.FISHING_BOBBER.ordinal()) {
            Object owner = fishingOwner.get(entity);
            state = 0;
            for (Map.Entry<InfdevWorld.Player, Object> entry : players.entrySet()) {
                if (entry.getValue() == owner) {
                    state = entry.getKey().networkId + 1;
                    break;
                }
            }
        }
        boolean mob = kind >= 1 && kind <= 6 || EntityKind.values()[kind].isAlphaMob();
        if (mob) {
            state = Math.min(state, Wire.ENTITY_AGE_MASK);
            if (fire.getInt(entity) > 0) state |= Wire.ENTITY_BURNING;
            if (kind == EntityKind.SHEEP.ordinal() && sheared.getBoolean(entity)) state |= Wire.ENTITY_SHEARED;
            if (kind == EntityKind.GHAST.ordinal() && ghastCharge != null) {
                int charge = Math.max(0, Math.min(20, ghastCharge.getInt(entity)));
                state = (state & ~Wire.ENTITY_GHAST_CHARGE_MASK) | (charge << Wire.ENTITY_GHAST_CHARGE_SHIFT);
            }
            if (kind == EntityKind.SLIME.ordinal() && slimeSize != null)
                state |= (slimeSize.getInt(entity) & 7) << Wire.ENTITY_SLIME_SIZE_SHIFT;
        }
        out.writeInt(state);
        if (kind == 0) {
            out.writeFloat(spin.getFloat(entity));
            StackData.write(out, readStack(item.get(entity)));
        } else if (mob) {
            out.writeFloat(bodyYaw.getFloat(entity));
            out.writeFloat(limbAmount.getFloat(entity));
            out.writeFloat(limbPhase.getFloat(entity));
            out.writeByte(hurtTime.getInt(entity));
            out.writeByte(deathTime.getInt(entity));
        } else if (kind == EntityKind.PAINTING.ordinal()) {
            out.writeInt(paintingX.getInt(entity));
            out.writeInt(paintingY.getInt(entity));
            out.writeInt(paintingZ.getInt(entity));
            out.writeByte(paintingFacing.getInt(entity));
            out.writeByte(((Enum<?>) paintingMotive.get(entity)).ordinal());
        }
    }

}




package coop;

import java.io.IOException;
import java.io.InputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Random;

/** Wraps the archived generator, using the layout overlays from the shared save adapter. */
final class InfdevTerrain implements AutoCloseable {
    static final int HEIGHT = 128;
    private final URLClassLoader loader;
    private final Object generator;
    private final Constructor<?> coordinates;
    private final Method generate;
    private final Field chunkBlocks;
    private final Population population;
    private final IndevWorldLayout imports;
    private final Object[] blocks;
    private final Object[] items;
    private final Method damage;
    private final Method durability, itemLimit;
    private final boolean[] opacity;
    private final Class<?> armorType;
    private final Field armorPoints;
    private final Field foodHealing;
    private final Class<?> stackType;
    private final Constructor<?> stackConstructor;
    private final Field stackCount, stackDamage;
    private final boolean nether;

    InfdevTerrain(Path jar, long seed, IndevWorldLayout imports) throws IOException {
        this(jar, seed, imports, false);
    }

    InfdevTerrain(Path jar, long seed, IndevWorldLayout imports, boolean nether) throws IOException {
        this.imports = imports;
        this.nether = nether;
        URL[] jars = {jar.toUri().toURL()};
        if (JuneNativeNames.concreteRenderer()) loader = new JuneRendererBridge(jars);
        else if (BuildProfile.CURRENT.infdevAlphaSave()) loader = new NativeLightLoader(jars);
        else if (BuildProfile.CURRENT.infdevUsesMarch20Generator()) loader = new SeededGeneratorLoader(jars);
        else loader = new URLClassLoader(jars, null);
        try {
            boolean march = BuildProfile.CURRENT.infdevDayLength() > 0;
            boolean alpha = BuildProfile.CURRENT.infdevAlphaSave();
            boolean march25 = BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640;
            Class<?> provider = nether ? JuneNativeAliases.optionalIntermediaryClass(loader, "C_99454192")
                : JuneNativeAliases.load(loader, alpha ? "net.minecraft.a.a.c.a"
                : march25 ? "net.minecraft.a.a.a.b" : march ? "net.minecraft.a.a.e.e" : "net.minecraft.a.a.f");
            if (alpha) {
                Class<?> world = JuneNativeAliases.load(loader, (BuildProfile.CURRENT.infdevApril() || BuildProfile.CURRENT.infdevEarlyJune()) ? "net.minecraft.a.a.g" : "net.minecraft.a.a.f");
                if (provider == null) throw new IOException("The archived build has no Nether generator");
                Object nativeWorld = newDetachedAlphaWorld(world, seed, nether);
                generator = provider.getConstructor(world, long.class).newInstance(nativeWorld, seed);
                coordinates = null;
                generate = JuneNativeAliases.method(provider, "b", int.class, int.class);
                String blocksField = BuildProfile.CURRENT == BuildProfile.INFDEV_20100327 ? "e"
                    : BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.blocks() : "f";
                chunkBlocks = JuneNativeAliases.declaredField(generate.getReturnType(), blocksField);
                chunkBlocks.setAccessible(true);
                population = new Population(nativeWorld, world, provider, seed);
            } else if (march) {
                Class<?> world = JuneNativeAliases.load(loader, march25 ? "net.minecraft.a.a.g" : BuildProfile.CURRENT == BuildProfile.INFDEV_20100316
                        ? "net.minecraft.a.a.e" : "net.minecraft.a.a.f");
                Object nativeWorld = world.getConstructor().newInstance();
                generator = provider.getConstructor(world).newInstance(nativeWorld);
                coordinates = null;
                generate = JuneNativeAliases.method(provider, "b", int.class, int.class);
                chunkBlocks = JuneNativeAliases.declaredField(generate.getReturnType(), 
                        BuildProfile.CURRENT.infdevEntities() ? "b" : "a");
                chunkBlocks.setAccessible(true);
                population = march25 || BuildProfile.CURRENT.infdevUsesMarch20Generator()
                        ? new Population(nativeWorld, world, provider, seed) : null;
            } else {
                Class<?> position = JuneNativeAliases.load(loader, "net.minecraft.a.a.g");
                generator = provider.getConstructor().newInstance();
                coordinates = position.getDeclaredConstructor(provider, int.class, int.class);
                coordinates.setAccessible(true);
                generate = JuneNativeAliases.method(provider, "a", position);
                chunkBlocks = null;
                population = null;
            }
            Class<?> block = JuneNativeAliases.load(loader, march25 ? "net.minecraft.a.a.c.x" : BuildProfile.CURRENT.infdevEarlyJune()
                ? JuneNativeNames.block() : "net.minecraft.a.a.b.x");
            blocks = (Object[]) JuneNativeAliases.field(block, BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.blockRegistry() : "c").get(null);
            opacity = (boolean[]) JuneNativeAliases.field(block, BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.blockFlags() : "d").get(null);
            Class<?> item = JuneNativeAliases.load(loader, BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.item() : "net.minecraft.a.b.i");
            items = (Object[]) JuneNativeAliases.field(item, "b").get(null);
            if (BuildProfile.CURRENT.hasLateJuneLayout()) {
                Class<?> entity = JuneNativeAliases.load(loader, "net.minecraft.a.c.b");
                damage = JuneNativeAliases.method(item, "a", entity);
            } else damage = JuneNativeAliases.method(item, "a");
            durability = JuneNativeAliases.method(item, "d");
            itemLimit = JuneNativeAliases.method(item, "c");
            armorType = JuneNativeAliases.load(loader, BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.armor() : "net.minecraft.a.b.j");
            BuildProfile profile = BuildProfile.CURRENT;
            boolean laterMarchArmor = profile.infdevAlphaSave() || profile == BuildProfile.INFDEV_20100325_1640;
            armorPoints = JuneNativeAliases.field(armorType, profile.infdevEarlyJune()
                    ? JuneNativeNames.armorPoints() : laterMarchArmor ? "av" : "au");
            Class<?> food = JuneNativeAliases.load(loader, profile.infdevEarlyJune()
                    ? JuneNativeNames.food() : "net.minecraft.a.b.p");
            foodHealing = JuneNativeAliases.declaredField(food, profile.infdevEarlyJune()
                    ? JuneNativeNames.foodHealing() : laterMarchArmor ? "au" : "at");
            foodHealing.setAccessible(true);
            stackType = JuneNativeAliases.load(loader, BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.stack() : "net.minecraft.a.b.k");
            stackConstructor = stackType.getConstructor(int.class, int.class);
            stackCount = JuneNativeAliases.field(stackType, "a");
            stackDamage = JuneNativeAliases.field(stackType, "d");
            imports.validatePalette(blocks);

            // Vanilla creates fresh noise tables every launch because this build has no native chunk saves.
            // Recreate the same tables from the server seed so newly explored terrain joins saved terrain.
            if (alpha) return;
            Class<?> noise = JuneNativeAliases.load(loader, march25 ? "net.minecraft.a.a.a.b.c" : "net.minecraft.a.a.c.a.c");
            Constructor<?> noiseConstructor = noise.getDeclaredConstructor(Random.class, int.class);
            noiseConstructor.setAccessible(true);
            boolean sevenNoiseTables = march25 || BuildProfile.CURRENT.infdevUsesMarch20Generator();
            int[] octaves = sevenNoiseTables
                    ? new int[] {16, 16, 8, 4, 4, 5, 5} : new int[] {16, 16, 8, 4, 4, 5};
            Random random = new Random(seed);
            for (int i = 0; i < octaves.length; i++) {
                Field field = JuneNativeAliases.declaredField(provider, String.valueOf((char) ((sevenNoiseTables ? 'd' : march ? 'c' : 'b') + i)));
                field.setAccessible(true);
                field.set(generator, noiseConstructor.newInstance(new Random(random.nextLong()), octaves[i]));
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            loader.close();
            throw new IOException("Cannot open the original " + BuildProfile.CURRENT.id + " generator", failure);
        } catch (IOException incompatibleImport) {
            loader.close();
            throw incompatibleImport;
        }
    }

    static Object newDetachedAlphaWorld(Class<?> world, long seed) throws IOException, ReflectiveOperationException {
        return newDetachedAlphaWorld(world, seed, false);
    }

    static Object newDetachedAlphaWorld(Class<?> world, long seed, boolean nether) throws IOException, ReflectiveOperationException {
        Path temporary = java.nio.file.Files.createTempDirectory("infdevmp-native-world-");
        Path scratch = temporary.resolve("projection");
        try {
            AlphaSave.writeLevel(scratch, seed, 0, 0, new Pose(0, 64, 0, 0, 0, 0, 0, 0), null, null);
            if (nether) {
                Class<?> provider = JuneNativeAliases.optionalIntermediaryClass(world.getClassLoader(), "C_90532916");
                Object hell = JuneNativeAliases.intermediaryMethod(provider, "m_09825512", int.class).invoke(null, -1);
                return world.getConstructor(java.io.File.class, String.class, long.class, provider)
                        .newInstance(temporary.toFile(), "projection", seed, hell);
            }
            return world.getConstructor(java.io.File.class, String.class).newInstance(temporary.toFile(), "projection");
        } finally {
            try (java.util.stream.Stream<Path> files = java.nio.file.Files.walk(temporary)) {
                java.util.List<Path> paths = files.sorted(java.util.Comparator.reverseOrder())
                    .collect(java.util.stream.Collectors.toList());
                for (Path path : paths) java.nio.file.Files.deleteIfExists(path);
            }
        }
    }

    MarchDrops createDrops(MarchDrops.ChunkSource chunks, int difficulty) throws IOException {
        return createDrops(chunks, difficulty, true);
    }

    MarchDrops createDrops(MarchDrops.ChunkSource chunks, int difficulty, boolean spawnMonsters) throws IOException {
        return BuildProfile.CURRENT.infdevEntities()
                ? new MarchDrops(loader, blocks, items, chunks, difficulty, spawnMonsters, nether) : null;
    }

    boolean opaque(int id) { return id >= 0 && id < opacity.length && opacity[id]; }

    int itemLimit(int id) {
        if (!supportsItem(id)) return 64;
        try {
            return Math.min(64, (Integer) itemLimit.invoke(items[id]));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot get Infdev stack limit", failure);
        }
    }

    boolean supportsBlock(int id) {
        return id == 0 || id > 0 && id < blocks.length && blocks[id] != null;
    }

    boolean supportsItem(int id) {
        return id > 0 && id < items.length && items[id] != null;
    }

    int meleeDamage(StackData held, Object target) {
        if (held == null || !supportsItem(held.id)) return 1;
        try {
            return (Integer) (damage.getParameterCount() == 0
                    ? damage.invoke(items[held.id]) : damage.invoke(items[held.id], target));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Infdev weapon damage", failure);
        }
    }

    boolean isArmor(StackData stack) {
        return stack != null && supportsItem(stack.id) && armorType.isInstance(items[stack.id]);
    }

    int foodHealing(int id) {
        if (!supportsItem(id) || !foodHealing.getDeclaringClass().isInstance(items[id])) return 0;
        try {
            return foodHealing.getInt(items[id]);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot read Infdev food healing", failure);
        }
    }

    boolean fitsArmorSlot(StackData stack, int slot) {
        if (!isArmor(stack)) return false;
        try {
            BuildProfile profile = BuildProfile.CURRENT;
            String field = profile.infdevEarlyJune() ? JuneNativeNames.armorSlot()
                    : profile.infdevAlphaSave() || profile == BuildProfile.INFDEV_20100325_1640 ? "au" : "at";
            return JuneNativeAliases.field(armorType, field).getInt(items[stack.id]) == slot;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot resolve Infdev armor slot", failure);
        }
    }

    int armorProtection(StackData[] slots) {
        int points = 0, maximum = 0, remaining = 0;
        try {
            for (int slot = StackData.SLOTS; slot < slots.length; slot++) {
                StackData stack = slots[slot];
                if (!isArmor(stack)) continue;
                int limit = (Integer) durability.invoke(items[stack.id]);
                maximum += limit;
                remaining += Math.max(0, limit - stack.metadata);
                points += armorPoints.getInt(items[stack.id]);
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Infdev armor protection", failure);
        }
        return maximum == 0 ? 0 : (points - 1) * remaining / maximum + 1;
    }

    StackData damageArmor(StackData stack, int amount) {
        if (!isArmor(stack)) return stack;
        try {
            int next = stack.metadata + amount;
            return next > (Integer) durability.invoke(items[stack.id]) ? null : new StackData(stack.id, 1, next);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Infdev armor durability", failure);
        }
    }

    StackData meleeUse(StackData held) {
        if (held == null || !supportsItem(held.id)) return held;
        try {
            Object stack = stackConstructor.newInstance(held.id, held.count);
            stackDamage.setInt(stack, held.metadata);
            Method use = items[held.id].getClass().getMethod("a", stackType);
            use.setAccessible(true);
            use.invoke(items[held.id], stack);
            int count = stackCount.getInt(stack);
            return count <= 0 ? null : new StackData(held.id, count, stackDamage.getInt(stack));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Infdev weapon durability", failure);
        }
    }

    byte[] chunk(int x, int z) throws IOException {
        try {
            byte[] blocks = population != null ? population.chunk(x, z) : coordinates == null
                    ? (byte[]) chunkBlocks.get(generate.invoke(generator, x, z))
                    : (byte[]) generate.invoke(generator, coordinates.newInstance(generator, x, z));
            imports.overlay(x, z, blocks);
            return blocks;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IOException("Cannot generate Infdev chunk " + x + "," + z, failure);
        }
    }

    private final class Population {
        private final java.util.Map<Long, Object> chunks = new java.util.HashMap<>();
        private final Object provider;
        private final Method populate;
        private final Random placement, treeShape, flowers;
        private final long seed;
        private final boolean nativeSeed;
        private final java.util.List<?> lightJobs;

        Population(Object world, Class<?> worldType, Class<?> generatorType, long seed)
                throws ReflectiveOperationException {
            this.seed = seed;
            boolean alpha = BuildProfile.CURRENT.infdevAlphaSave();
            boolean march25 = BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640;
            this.nativeSeed = alpha || march25;
            if (alpha) {
                Field queue = JuneNativeAliases.declaredField(worldType,
                        BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.lightQueue()
                        : BuildProfile.CURRENT.infdevEarlyApril() ? "m" : BuildProfile.CURRENT.infdevApril() ? "l" : "k");
                queue.setAccessible(true);
                lightJobs = (java.util.List<?>) queue.get(world);
            } else lightJobs = null;
            Field field = JuneNativeAliases.declaredField(worldType, BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.provider() : BuildProfile.CURRENT.infdevApril() ? "w"
                : alpha ? "v" : march25 ? "u" : "q");
            field.setAccessible(true);
            Class<?> providerType = field.getType();
            populate = JuneNativeAliases.method(generatorType, "a", providerType, int.class, int.class);
            Field rand = nativeSeed ? null : JuneNativeAliases.declaredField(generatorType, "a");
            if (rand != null) rand.setAccessible(true);
            placement = rand == null ? null : (Random) rand.get(generator);
            flowers = nativeSeed ? null : new Random(seed);
            if (!nativeSeed) JuneNativeAliases.field(generatorType, "infdevFlowers").set(generator, flowers);
            treeShape = (Random) JuneNativeAliases.field(worldType, BuildProfile.CURRENT.infdevEarlyJune() ? JuneNativeNames.random() : BuildProfile.CURRENT.infdevEarlyApril() ? "g"
                : alpha ? "f" : march25 ? "e" : "d").get(world);
            provider = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {providerType},
                    (self, method, args) -> {
                        if (method.getParameterCount() != 2) return null;
                        int x = (Integer) args[0] << 4 >> 4, z = (Integer) args[1] << 4 >> 4;
                        if (method.getReturnType() == boolean.class) return chunks.containsKey(key(x, z));
                        return rawChunk(x, z);
                    });
            field.set(world, provider);
        }

        byte[] chunk(int x, int z) throws ReflectiveOperationException {
            try {
                // Population writes from x+4 through the next column of chunks. Populate the four
                // contributing chunks in a stable order so exploration order never changes a saved chunk.
                for (int sx = x - 1; sx <= x + 1; sx++) {
                    for (int sz = z - 1; sz <= z + 1; sz++) rawChunk(sx, sz);
                }
                for (int sx = x - 1; sx <= x; sx++) {
                    for (int sz = z - 1; sz <= z; sz++) {
                        long chunkSeed = seed ^ (sx * 341873128712L + sz * 132897987541L);
                        if (!nativeSeed) placement.setSeed(chunkSeed);
                        treeShape.setSeed(chunkSeed);
                        populate.invoke(generator, provider, sx, sz);
                    }
                }
                return (byte[]) chunkBlocks.get(rawChunk(x, z));
            } finally {
                if (lightJobs != null) lightJobs.clear();
                chunks.clear();
            }
        }

        private Object rawChunk(int x, int z) throws ReflectiveOperationException {
            long key = key(x, z);
            Object value = chunks.get(key);
            if (value == null) {
                if (flowers != null) flowers.setSeed(seed ^ (x * 341873128712L + z * 132897987541L));
                value = generate.invoke(generator, x, z);
                chunks.put(key, value);
            }
            return value;
        }

        private long key(int x, int z) { return ((long)x << 32) | (z & 0xffffffffL); }
    }

    private static final class SeededGeneratorLoader extends URLClassLoader {
        SeededGeneratorLoader(URL[] jars) { super(jars, null); }

        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (!name.equals("net.minecraft.a.a.e.e")) return super.findClass(name);
            try (InputStream in = getResourceAsStream("net/minecraft/a/a/e/e.class")) {
                if (in == null) throw new ClassNotFoundException(name);
                ClassReader reader = new ClassReader(in);
                ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
                reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override public void visitEnd() {
                        super.visitField(Opcodes.ACC_PUBLIC, "infdevFlowers", "Ljava/util/Random;", null, null).visitEnd();
                        super.visitEnd();
                    }

                    @Override public MethodVisitor visitMethod(int modifiers, String method, String desc,
                                                               String signature, String[] exceptions) {
                        MethodVisitor next = super.visitMethod(modifiers, method, desc, signature, exceptions);
                        if (!method.equals("b") || !desc.startsWith("(II)")) return next;
                        return new MethodVisitor(Opcodes.ASM9, next) {
                            @Override public void visitMethodInsn(int opcode, String owner, String method, String descriptor,
                                                                  boolean isInterface) {
                                if (owner.equals("java/lang/Math") && method.equals("random") && descriptor.equals("()D")) {
                                    super.visitVarInsn(Opcodes.ALOAD, 0);
                                    super.visitFieldInsn(Opcodes.GETFIELD, "net/minecraft/a/a/e/e",
                                            "infdevFlowers", "Ljava/util/Random;");
                                    super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Random", "nextDouble", "()D", false);
                                } else super.visitMethodInsn(opcode, owner, method, descriptor, isInterface);
                            }
                        };
                    }
                }, 0);
                byte[] code = writer.toByteArray();
                return defineClass(name, code, 0, code.length);
            } catch (IOException failure) {
                throw new ClassNotFoundException(name, failure);
            }
        }
    }

    @Override public void close() throws IOException {
        loader.close();
    }
}

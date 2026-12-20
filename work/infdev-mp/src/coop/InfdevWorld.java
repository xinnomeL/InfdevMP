package coop;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Chunk-backed world adapter for the shared IndevMP dedicated server. */
final class InfdevWorld implements ChunkWorld {
    private static final int HEIGHT = InfdevTerrain.HEIGHT;
    private static final int WORLD_LIMIT = 30_000_000;
    private static final byte[] NO_FINITE_TERRAIN = new byte[0];
    private final Path directory;
    private final Path worldDirectory;
    private final boolean nether;
    private final boolean alpha = BuildProfile.CURRENT.infdevAlphaSave();
    private long alphaBytesOnDisk;
    private java.util.concurrent.ExecutorService chunkWriter;
    private final java.util.ArrayDeque<java.util.concurrent.Future<Long>> chunkWrites = new java.util.ArrayDeque<>();
    private final Map<Long, java.util.concurrent.Future<Long>> latestChunkWrites = new java.util.HashMap<>();
    private static final int MAX_CHUNK_WRITES = 64;
    private final long seed;
    private final int dayLength = BuildProfile.CURRENT.infdevDayLength();
    private int timeOfDay;
    private long worldTicks;
    private final InfdevTerrain terrain;
    private final MarchDrops drops;
    private final boolean pvp;
    private final Map<String, Pose> positions = new TreeMap<>();
    private final Map<String, Integer> health = new TreeMap<>();
    private final Map<String, StackData[]> inventory = new TreeMap<>();
    private final Map<String, Player> active = new LinkedHashMap<>();
    private final Map<String, ContainerMenu> menus = new TreeMap<>();
    private final Map<String, StackData> retainedCursors = new TreeMap<>();
    private final Map<String, FiniteTerrain.Container> containers = new TreeMap<>();
    private final java.util.Set<Long> dirtyFurnaceChunks = new java.util.HashSet<>();
    private final List<byte[]> blockUpdates = new ArrayList<>();
    private final Random footsteps = new Random();
    private final Map<Long, byte[]> metadataCache = new java.util.HashMap<>();
    private final Map<Long, byte[]> blockLightCache = new java.util.HashMap<>();
    private final java.util.Set<Long> dirtyNativeChunks = new java.util.LinkedHashSet<>();
    private final java.util.Set<Long> inspectedEntityChunks = new java.util.HashSet<>();
    private final java.util.Set<Long> savedEntityChunks = new java.util.HashSet<>();
    private final Map<Long, byte[]> cache = new LinkedHashMap<>(256, .75f, true);
    private final Pose spawn;

    InfdevWorld(Path jar, Path directory, String configuredImport, boolean pvp) throws IOException {
        this(jar, directory, configuredImport, pvp, 2, true);
    }

    InfdevWorld(Path jar, Path directory, String configuredImport, boolean pvp, int difficulty, boolean spawnMonsters) throws IOException {
        this(jar, directory, configuredImport, pvp, difficulty, spawnMonsters, null);
    }

    InfdevWorld(Path jar, Path directory, String configuredImport, boolean pvp, int difficulty,
                boolean spawnMonsters, Long netherSeed) throws IOException {
        this.pvp = pvp;
        nether = netherSeed != null;
        worldDirectory = directory.toAbsolutePath();
        if (alpha && !nether) AlphaSave.migrateOnOpen(worldDirectory, Paths.get("."), jar);
        this.directory = alpha ? worldDirectory.resolve(".infdevmp") : worldDirectory;
        Files.createDirectories(this.directory);
        AlphaSave.Level nativeLevel = alpha && Files.isRegularFile(worldDirectory.resolve("level.dat"))
            ? AlphaSave.readLevel(worldDirectory) : null;
        Path timeFile = this.directory.resolve("time.dat");
        if (dayLength > 0 && Files.isRegularFile(timeFile)) {
            try (DataInputStream input = new DataInputStream(Files.newInputStream(timeFile))) {
                int phase = input.readInt();
                int oldLength = Files.size(timeFile) == Integer.BYTES ? 12000 : input.readInt();
                if (oldLength <= 0) throw new IOException("Invalid saved Infdev day length");
                timeOfDay = (int) ((long) Math.floorMod(phase, oldLength) * dayLength / oldLength);
            }
        }
        if (nativeLevel != null) {
            timeOfDay = (int)Math.floorMod(nativeLevel.time, (long)dayLength);
            alphaBytesOnDisk = nativeLevel.bytesOnDisk;
        }
        worldTicks = nativeLevel == null ? timeOfDay : nativeLevel.time;
        Path seedFile = this.directory.resolve("seed");
        Path importsFile = this.directory.resolve("imports");
        List<Path> imports = new ArrayList<>();
        boolean existing = nativeLevel != null || Files.exists(seedFile);
        List<String> index = new ArrayList<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        if (nether) {
            seed = netherSeed;
        } else if (existing) {
            seed = nativeLevel != null ? nativeLevel.seed
                : Long.parseLong(new String(Files.readAllBytes(seedFile), java.nio.charset.StandardCharsets.UTF_8).trim());
            List<String> savedImports = Files.isRegularFile(importsFile) ? Files.readAllLines(importsFile)
                : java.util.Collections.emptyList();
            for (String entry : savedImports) {
                String[] fields = entry.split("\t", 2);
                imports.add(this.directory.resolve(fields[0]));
                index.add(entry);
                if (fields.length == 2) names.add(fields[1]);
            }
        } else {
            seed = nativeLevel != null ? nativeLevel.seed : new Random().nextLong();
        }
        int previousCount = imports.size();
        List<Path> sources = nether ? java.util.Collections.emptyList() : importSources(configuredImport, existing);
        for (Path source : sources) {
            String filename = source.getFileName().toString().toLowerCase(Locale.ROOT);
            String name = filename.substring(0, filename.lastIndexOf('.'));
            if (!names.add(name)) continue;
            boolean copied = false;
            for (int i = 0; i < previousCount; i++) {
                // Legacy indexes stored the copy name but omitted the source name.
                if (!index.get(i).contains("\t") && sameContents(imports.get(i), source)) {
                    index.set(i, index.get(i) + "\t" + name);
                    copied = true;
                    break;
                }
            }
            if (copied) continue;
            String copy = "indev-" + index.size() + filename.substring(filename.lastIndexOf('.'));
            Files.copy(source, this.directory.resolve(copy), StandardCopyOption.REPLACE_EXISTING);
            imports.add(this.directory.resolve(copy));
            index.add(copy + "\t" + name);
            System.out.println("Preparing Indev tile " + (index.size()) + " from " + source);
        }
        if (imports.size() > 4 && imports.size() > previousCount) {
            System.err.println("Warning: " + imports.size() + " Indev maps will be tiled into this world.");
        }
        IndevWorldLayout layout = new IndevWorldLayout(imports, HEIGHT);
        terrain = new InfdevTerrain(jar, seed, layout, nether);
        drops = terrain.createDrops(new MarchDrops.ChunkSource() {
            @Override public byte[] chunk(int x, int z) throws IOException { return InfdevWorld.this.chunk(x, z); }
            @Override public boolean chunkCached(int x, int z) { return InfdevWorld.this.chunkCached(x, z); }
            @Override public boolean hasChunk(int x, int z) {
                return cache.containsKey((long) x << 32 | (z & 0xffffffffL))
                        || Files.isRegularFile(chunkFile(x, z));
            }
            @Override public byte[] metadata(int x, int z) { return metadataCache.get((long) x << 32 | (z & 0xffffffffL)); }
            @Override public byte[] blockLight(int x, int z) {
                return alpha ? blockLightCache.computeIfAbsent((long) x << 32 | (z & 0xffffffffL),
                        key -> new byte[HEIGHT * 128]) : null;
            }
        }, difficulty, spawnMonsters);
        if (existing && imports.size() > previousCount) {
            try (InfdevTerrain old = new InfdevTerrain(jar, seed,
                    new IndevWorldLayout(imports.subList(0, previousCount), HEIGHT))) {
                applyAddedTiles(old, layout, previousCount);
            }
        }
        if (!Files.exists(seedFile)) Files.write(seedFile, java.util.Collections.singleton(Long.toString(seed)));
        java.util.Set<Long> importedContainerChunks = new java.util.HashSet<>();
        for (FiniteTerrain.Container container : layout.containers()) {
            String key = containerKey(container.x, container.y, container.z);
            boolean saved = Files.isRegularFile(chunkFile(container.x >> 4, container.z >> 4));
            if (!Files.exists(this.directory.resolve("removed-containers").resolve(key))
                    && (!saved || container.matches(blockAt(container.x, container.y, container.z)))) {
                if (alpha) {
                    if (containers.putIfAbsent(key, container) == null && saved)
                        importedContainerChunks.add(((long)(container.x >> 4) << 32) | ((container.z >> 4) & 0xffffffffL));
                }
                else containers.put(key, container);
            }
        }
        Path sidecar = this.directory.resolve("containers.nbt");
        if (!alpha && liveContainers() && Files.isRegularFile(sidecar)) {
            for (FiniteTerrain.Container container : FiniteTerrain.readContainers(sidecar, false))
                containers.put(containerKey(container.x, container.y, container.z), container);
        }
        if (alpha) materializeAlphaTiles(layout, importedContainerChunks);
        Path indexTemp = Files.createTempFile(this.directory, "imports-", ".tmp");
        try {
            Files.write(indexTemp, index);
            Files.move(indexTemp, importsFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(indexTemp);
        }
        saveContainers();
        Pose preferred = nativeLevel == null ? new Pose(8.5f, 0, 8.5f, 0, 0, 0, 0, 0) : nativeLevel.spawn();
        spawn = safeSpawn(preferred, nativeLevel == null && BuildProfile.CURRENT.id.compareTo("inf-20100611") >= 0);
        Path players = this.directory.resolve("players.dat");
        if (Files.isRegularFile(players)) {
            try (DataInputStream input = new DataInputStream(Files.newInputStream(players))) {
                int count = input.readUnsignedShort();
                for (int i = 0; i < count; i++) positions.put(input.readUTF(), Pose.read(input));
                for (String player : positions.keySet()) {
                    int points = input.read();
                    if (points < 0) break; // Saves from older servers end after the positions.
                    health.put(player, Math.min(20, points));
                }
            }
        }
        Path inventoryFile = this.directory.resolve("inventory.dat");
        if (Files.isRegularFile(inventoryFile)) {
            try (DataInputStream input = new DataInputStream(Files.newInputStream(inventoryFile))) {
                for (int i = input.readUnsignedShort(); i > 0; i--) inventory.put(input.readUTF(), InfdevItems.read(input));
                if (input.available() > 0) {
                    for (int i = input.readUnsignedShort(); i > 0; i--)
                        retainedCursors.put(input.readUTF(), InfdevItems.readStack(input));
                }
            }
        } else if (!imports.isEmpty()) {
            importPlayerItems(imports.get(0));
        }
    }

    private void materializeAlphaTiles(IndevWorldLayout layout, java.util.Set<Long> importedContainerChunks)
            throws IOException {
        for (long coordinate : layout.chunkCoordinates()) {
            int x = (int)(coordinate >> 32), z = (int)coordinate;
            if (Files.isRegularFile(chunkFile(x, z))) {
                if (importedContainerChunks.contains(coordinate)) saveWorldChunk(x, z, chunk(x, z));
                continue;
            }
            byte[] blocks;
            if (layout.coversChunk(x, z)) {
                blocks = new byte[16 * 16 * HEIGHT];
                layout.overlay(x, z, blocks);
            } else {
                blocks = terrain.chunk(x, z);
            }
            saveWorldChunk(x, z, blocks);
        }
    }

    private static String containerKey(int x, int y, int z) { return x + "." + y + "." + z; }

    private void saveContainers() throws IOException {
        Path temporary = Files.createTempFile(directory, "containers-", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(temporary)))) {
                out.writeByte(10); out.writeUTF("");
                out.writeByte(9); out.writeUTF("TileEntities");
                out.writeByte(10); out.writeInt(containers.size());
                for (FiniteTerrain.Container container : containers.values()) container.write(out, false);
                out.writeByte(0);
            }
            Files.move(temporary, directory.resolve("containers.nbt"), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void importPlayerItems(Path source) throws IOException {
        byte[] records = FiniteTerrain.readIndevPlayerRecords(source);
        if (records.length < 6) return;
        try (DataInputStream input = new DataInputStream(new java.io.ByteArrayInputStream(records))) {
            if (input.readInt() != BuildProfile.FEBRUARY_23.saveMagic) return;
            for (int i = input.readUnsignedShort(); i > 0; i--) {
                String name = input.readUTF().toLowerCase(Locale.ROOT);
                StackData[] slots = java.util.Arrays.copyOf(StackData.readInventory(input), InfdevItems.SLOTS);
                inventory.put(name, slots);
            }
            for (int i = input.readUnsignedShort(); i > 0; i--) {
                input.readUTF();
                for (int n = input.readUnsignedByte(); n > 0; n--) StackData.read(input);
            }
            for (int i = input.readUnsignedShort(); i > 0; i--) {
                input.readUTF();
                Pose.read(input);
            }
            for (int i = input.readUnsignedShort(); i > 0; i--) {
                String name = input.readUTF().toLowerCase(Locale.ROOT);
                input.readUnsignedByte();
                StackData[] slots = inventory.computeIfAbsent(name, key -> new StackData[InfdevItems.SLOTS]);
                for (int slot = StackData.SLOTS; slot < InfdevItems.SLOTS; slot++) slots[slot] = StackData.read(input);
            }
        }
        for (StackData[] slots : inventory.values()) {
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] != null && !terrain.supportsItem(slots[i].id)) {
                    System.err.println("Leaving unsupported Indev item " + slots[i].id + " in the source map");
                    slots[i] = null;
                }
            }
        }
        System.out.println("Imported inventories for " + inventory.size() + " IndevMP players");
    }

    private static boolean sameContents(Path left, Path right) throws IOException {
        if (Files.size(left) != Files.size(right)) return false;
        return java.util.Arrays.equals(Files.readAllBytes(left), Files.readAllBytes(right));
    }

    private void applyAddedTiles(InfdevTerrain previous, IndevWorldLayout layout, int first) throws IOException {
        Path chunks = alpha ? worldDirectory : directory.resolve("chunks");
        if (!Files.isDirectory(chunks)) return;
        int changed = 0;
        try (Stream<Path> files = Files.walk(chunks)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                String name = file.getFileName().toString();
                String[] parts = name.split("\\.");
                if (alpha ? !name.matches("c\\.-?[0-9a-z]+\\.-?[0-9a-z]+\\.dat")
                          : !name.matches("-?[0-9]+\\.-?[0-9]+\\.gz")) continue;
                int x = alpha ? Integer.parseInt(parts[1], 36) : Integer.parseInt(parts[0]);
                int z = alpha ? Integer.parseInt(parts[2], 36) : Integer.parseInt(parts[1]);
                if (!file.equals(chunkFile(x, z))) continue;
                if (!layout.intersectsFrom(first, x, z)) continue;
                byte[] base = previous.chunk(x, z);
                byte[] merged = base.clone();
                layout.overlayFrom(first, x, z, merged);
                if (java.util.Arrays.equals(base, merged)) continue;
                byte[] saved = readWorldChunk(x, z, null, null, null, null);
                boolean dirty = false;
                for (int i = 0; i < saved.length; i++) {
                    if (base[i] != merged[i] && saved[i] == base[i]) {
                        saved[i] = merged[i];
                        dirty = true;
                    }
                }
                if (dirty) {
                    saveWorldChunk(x, z, saved);
                    changed++;
                }
            }
        }
        System.out.println("Applied newly imported tiles to " + changed + " existing chunks");
    }

    private static List<Path> importSources(String configured, boolean existing) throws IOException {
        Map<String, Path> named = new TreeMap<>();
        for (Path search : new Path[] {Paths.get("."), Paths.get("worlds")}) {
            if (!Files.isDirectory(search)) continue;
            try (Stream<Path> files = Files.list(search)) {
                for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                    String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!name.endsWith(".mclevel") && !name.endsWith(".dat")) continue;
                    String base = name.substring(0, name.lastIndexOf('.'));
                    if (existing && search.toString().equals(".") && !base.matches("world[0-9]*")) continue;
                    if (base.matches("[a-z0-9_-]+") && (!named.containsKey(base) || name.endsWith(".mclevel"))) {
                        named.put(base, file);
                    }
                }
            }
        }
        List<Path> result = new ArrayList<>();
        Path first = configured.isEmpty() ? named.remove("world") : Paths.get(configured);
        if (existing && first != null && !Files.isRegularFile(first)) first = null;
        if (first != null) result.add(first);
        for (Path file : named.values()) {
            if (first == null || !Files.isSameFile(first, file)) result.add(file);
        }
        return result;
    }

    private Pose safeSpawn(Pose preferred, boolean preferSand) throws IOException {
        int originX = (int) Math.floor(preferred.x), originZ = (int) Math.floor(preferred.z);
        int floorY = (int) Math.floor(preferred.y) - 2;
        if (floorY >= 0 && floorY < HEIGHT - 2 && editableIndex(originX, floorY, originZ) >= 0
                && terrain.opaque(blockAt(originX, floorY, originZ))
                && blockAt(originX, floorY + 1, originZ) == 0 && blockAt(originX, floorY + 2, originZ) == 0) {
            return new Pose(preferred.x, floorY + 2.62f, preferred.z, 0, 0, 0, 0, 0);
        }
        Pose dryGround = null;
        for (int radius = 0; radius <= 512; radius += 8) {
            int step = radius == 0 ? 1 : 8;
            for (int dx = -radius; dx <= radius; dx += step) {
                for (int dz = -radius; dz <= radius; dz += step) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = originX + dx, z = originZ + dz;
                    if (Math.abs((long) x) >= WORLD_LIMIT || Math.abs((long) z) >= WORLD_LIMIT) continue;
                    byte[] blocks = chunk(x >> 4, z >> 4);
                    int column = ((x & 15) * 16 + (z & 15)) * HEIGHT;
                    int y = nether ? 96 : HEIGHT - 1;
                    while (y > 0 && (blocks[column + y] == 0 || nether
                            && (blocks[column + y + 1] != 0 || blocks[column + y + 2] != 0
                                || !terrain.opaque(blocks[column + y] & 255)))) y--;
                    int floor = blocks[column + y] & 255;
                    if (y > HEIGHT - 3 || floor == 0 || floor >= 8 && floor <= 11 || !terrain.opaque(floor)) continue;
                    Pose candidate = new Pose(x + .5f, y + 2.62f, z + .5f, 0, 0, 0, 0, 0);
                    if (!preferSand || floor == 12) return candidate;
                    if (dryGround == null) dryGround = candidate;
                }
            }
            if (radius >= 32 && dryGround != null) return dryGround;
        }
        throw new IOException("No dry ground near the Infdev spawn");
    }

    @Override public byte[] snapshot() throws IOException {
        return Wire.frame(Wire.CHUNK_WORLD, out -> {
            out.writeLong(seed);
            out.writeShort(HEIGHT);
            out.writeByte(Wire.CHUNK_APPLIED);
            if (nether) out.writeByte(-1);
        });
    }

    @Override public long terrainSeed() { return seed; }

    @Override public byte[] chunkPacket(int chunkX, int chunkZ) throws IOException {
        byte[] data = chunk(chunkX, chunkZ);
        return Wire.frame(Wire.CHUNK, out -> {
            out.writeInt(chunkX);
            out.writeInt(chunkZ);
            out.write(data);
            byte[] metadata = metadataCache.get((long) chunkX << 32 | (chunkZ & 0xffffffffL));
            if (metadata != null) {
                for (byte packed : metadata) {
                    if (packed == 0) continue;
                    out.write(metadata);
                    break;
                }
            }
        });
    }

    private byte[] chunk(int x, int z) throws IOException {
        long key = (long) x << 32 | (z & 0xffffffffL);
        byte[] blocks = cache.get(key);
        if (blocks != null) return blocks;
        java.util.concurrent.Future<Long> pending = latestChunkWrites.get(key);
        if (pending != null) awaitChunkWrite(pending);
        byte[] metadata = alpha ? new byte[HEIGHT * 128] : null;
        List<AlphaSave.Painting> paintings = alpha && drops != null && !inspectedEntityChunks.contains(key)
                ? new ArrayList<>() : null;
        List<byte[]> vehicles = BuildProfile.REWRITE_VEHICLE_SAVES && paintings != null ? new ArrayList<>() : null;
        Path file = chunkFile(x, z);
        if (Files.exists(file)) {
            byte[] blockLight = alpha ? new byte[HEIGHT * 128] : null;
            blocks = readWorldChunk(x, z, metadata, blockLight, paintings, vehicles);
            if (blockLight != null) {
                for (byte light : blockLight) {
                    if (light == 0) continue;
                    blockLightCache.put(key, blockLight);
                    break;
                }
            }
        } else {
            blocks = terrain.chunk(x, z);
            saveWorldChunk(x, z, blocks);
        }
        if (metadata != null) metadataCache.put(key, metadata);
        cache.put(key, blocks);
        if (cache.size() > 1024) {
            Map.Entry<Long, byte[]> oldest = cache.entrySet().iterator().next();
            long evicted = oldest.getKey();
            if (dirtyNativeChunks.contains(evicted) || dirtyFurnaceChunks.contains(evicted)) {
                saveWorldChunk((int) (evicted >> 32), (int) evicted, oldest.getValue());
                dirtyNativeChunks.remove(evicted);
                dirtyFurnaceChunks.remove(evicted);
            }
            cache.remove(evicted);
            metadataCache.remove(evicted);
            blockLightCache.remove(evicted);
        }
        if (paintings != null) {
            inspectedEntityChunks.add(key);
            if (!paintings.isEmpty() || vehicles != null && !vehicles.isEmpty()) savedEntityChunks.add(key);
            for (AlphaSave.Painting painting : paintings) drops.restorePainting(painting);
            if (vehicles != null && !vehicles.isEmpty()) drops.restoreVehicles(vehicles);
        }
        return blocks;
    }

    private Path chunkFile(int x, int z) {
        return alpha ? AlphaSave.chunkPath(worldDirectory, x, z) : chunkFile(directory, x, z);
    }

    private byte[] readWorldChunk(int x, int z, byte[] metadata, byte[] blockLight, List<AlphaSave.Painting> paintings, List<byte[]> vehicles) throws IOException {
        Path path = chunkFile(x, z);
        if (!alpha) return readChunk(path);
        byte[] blocks = AlphaSave.readBlocks(worldDirectory, x, z, metadata, blockLight, paintings, vehicles);
        for (FiniteTerrain.Container container : FiniteTerrain.readContainers(path, false, "Level"))
            containers.putIfAbsent(containerKey(container.x, container.y, container.z), container);
        return blocks;
    }

    private void saveWorldChunk(int x, int z, byte[] blocks) throws IOException {
        saveWorldChunk(x, z, blocks, metadataCache.get((long) x << 32 | (z & 0xffffffffL)));
    }

    private void saveWorldChunk(int x, int z, byte[] blocks, byte[] metadata) throws IOException {
        saveWorldChunk(x, z, blocks, metadata, null, null);
    }

    private void saveWorldChunk(int x, int z, byte[] blocks, byte[] metadata,
                                List<AlphaSave.Painting> paintings, List<byte[]> vehicles) throws IOException {
        Path file = chunkFile(x, z);
        if (!alpha) {
            saveChunk(file, blocks);
            return;
        }
        List<FiniteTerrain.Container> contents = new ArrayList<>();
        for (FiniteTerrain.Container container : containers.values()) {
            if (container.x >> 4 == x && container.z >> 4 == z && container.y >= 0 && container.y < HEIGHT
                    && container.matches(blocks[editableIndex(container.x, container.y, container.z)] & 255))
                contents.add(container);
        }
        long key = (long) x << 32 | (z & 0xffffffffL);
        byte[] light = blockLightCache.get(key);
        if (chunkWriter == null) {
            alphaBytesOnDisk += writeAlphaChunk(file, x, z, blocks, timeOfDay, contents, metadata, light, paintings, vehicles);
            return;
        }
        collectChunkWrites(false);
        if (chunkWrites.size() >= MAX_CHUNK_WRITES) {
            awaitChunkWrite(chunkWrites.peek());
            collectChunkWrites(false);
        }
        byte[] savedBlocks = blocks.clone();
        byte[] savedMetadata = metadata == null ? null : metadata.clone();
        byte[] savedLight = light == null ? null : light.clone();
        List<AlphaSave.Painting> savedPaintings = paintings == null ? null : new ArrayList<>(paintings);
        long savedTime = timeOfDay;
        java.util.concurrent.Future<Long> write = chunkWriter.submit(() ->
                writeAlphaChunk(file, x, z, savedBlocks, savedTime, contents, savedMetadata, savedLight, savedPaintings, vehicles));
        chunkWrites.add(write);
        latestChunkWrites.put(key, write);
    }

    private long writeAlphaChunk(Path file, int x, int z, byte[] blocks, long time,
                                 List<FiniteTerrain.Container> contents, byte[] metadata, byte[] light,
                                 List<AlphaSave.Painting> paintings, List<byte[]> vehicles) throws IOException {
        long previousSize = Files.exists(file) ? Files.size(file) : 0;
        AlphaSave.writeChunk(worldDirectory, x, z, blocks, time, contents, metadata, light, paintings, vehicles);
        return Files.size(file) - previousSize;
    }

    private static long awaitChunkWrite(java.util.concurrent.Future<Long> write) throws IOException {
        try {
            return write.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while saving AlphaSave chunks", interrupted);
        } catch (java.util.concurrent.ExecutionException failure) {
            throw new IOException("Could not save AlphaSave chunk", failure.getCause());
        }
    }

    private void collectChunkWrites(boolean wait) throws IOException {
        while (!chunkWrites.isEmpty() && (wait || chunkWrites.peek().isDone())) {
            alphaBytesOnDisk += awaitChunkWrite(chunkWrites.peek());
            chunkWrites.remove();
        }
        latestChunkWrites.values().removeIf(java.util.concurrent.Future::isDone);
    }

    @Override public boolean canStreamTerrain() {
        return chunkWrites.size() < MAX_CHUNK_WRITES - 8;
    }

    private static Path chunkFile(Path directory, int x, int z) {
        return directory.resolve("chunks").resolve((x & 63) + "." + (z & 63)).resolve(x + "." + z + ".gz");
    }

    static byte[] readChunk(Path file) throws IOException {
        byte[] blocks = new byte[16 * 16 * HEIGHT];
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            input.readFully(blocks);
            if (input.read() != -1) throw new IOException("Invalid Infdev chunk " + file);
        }
        return blocks;
    }

    static void exportRegion(Path directory, Path output, int x, int z, int width, int length) throws IOException {
        if (width < 1 || width > 512 || length < 1 || length > 512 || x < -WORLD_LIMIT || z < -WORLD_LIMIT
                || (long)x + width - 1 > WORLD_LIMIT || (long)z + length - 1 > WORLD_LIMIT) {
            throw new IOException("Expected a region between 1x1 and 512x512 blocks inside the Infdev world");
        }
        int endX = x + width, endZ = z + length, layer = width * length;
        byte[] blocks = new byte[layer * HEIGHT];
        boolean nativeSave = Files.isRegularFile(directory.resolve("level.dat"));
        List<FiniteTerrain.Container> savedContainers = new ArrayList<>();
        for (int cx = x >> 4; cx <= (endX - 1) >> 4; cx++) {
            for (int cz = z >> 4; cz <= (endZ - 1) >> 4; cz++) {
                Path chunkPath = nativeSave ? AlphaSave.chunkPath(directory, cx, cz) : chunkFile(directory, cx, cz);
                if (!Files.isRegularFile(chunkPath)) throw new IOException("Explore chunk " + cx + "," + cz + " before exporting it");
                byte[] chunk = nativeSave ? AlphaSave.readBlocks(directory, cx, cz) : readChunk(chunkPath);
                if (nativeSave) savedContainers.addAll(FiniteTerrain.readContainers(chunkPath, false, "Level"));
                for (int bx = Math.max(x, cx << 4); bx < Math.min(endX, (cx + 1) << 4); bx++) {
                    for (int bz = Math.max(z, cz << 4); bz < Math.min(endZ, (cz + 1) << 4); bz++) {
                        int column = ((bx & 15) * 16 + (bz & 15)) * HEIGHT;
                        int tile = (bz - z) * width + bx - x;
                        for (int y = 0; y < HEIGHT; y++) blocks[y * layer + tile] = chunk[column + y];
                    }
                }
            }
        }
        if (!nativeSave) {
            Path sidecar = directory.resolve("containers.nbt");
            if (Files.isRegularFile(sidecar)) {
                savedContainers = FiniteTerrain.readContainers(sidecar, false);
            } else {
                List<Path> sources = new ArrayList<>();
                for (String entry : Files.readAllLines(directory.resolve("imports"))) {
                    sources.add(directory.resolve(entry.split("\t", 2)[0]));
                }
                savedContainers = new IndevWorldLayout(sources, HEIGHT).containers();
            }
        }
        List<FiniteTerrain.Container> exported = new ArrayList<>();
        for (FiniteTerrain.Container container : savedContainers) {
            int localX = container.x - x, localZ = container.z - z;
            if (localX < 0 || localX >= width || localZ < 0 || localZ >= length || container.y < 0 || container.y >= HEIGHT) continue;
            if (!nativeSave && Files.exists(directory.resolve("removed-containers")
                    .resolve(containerKey(container.x, container.y, container.z)))) continue;
            if (container.matches(blocks[container.y * layer + localZ * width + localX] & 255)) {
                exported.add(container.at(localX, container.y, localZ));
            }
        }
        FiniteTerrain.exportMcLevel(output, directory.getFileName().toString(), width, HEIGHT, length, blocks, exported);
    }

    private static void saveChunk(Path file, byte[] blocks) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "chunk-", ".tmp");
        try {
            try (GZIPOutputStream output = new GZIPOutputStream(Files.newOutputStream(temp))) {
                output.write(blocks);
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Override public int blockAt(int x, int y, int z) throws IOException {
        return chunk(x >> 4, z >> 4)[editableIndex(x, y, z)] & 255;
    }

    @Override public int blockMetadata(int x, int y, int z) {
        byte[] metadata = metadataCache.get((long) (x >> 4) << 32 | ((z >> 4) & 0xffffffffL));
        int index = editableIndex(x, y, z);
        return metadata == null || index < 0 ? 0 : (metadata[index >> 1] >>> ((index & 1) * 4)) & 15;
    }

    @Override public boolean chunkCached(int x, int z) {
        return cache.containsKey((long) x << 32 | (z & 0xffffffffL));
    }

    @Override public int editableIndex(int x, int y, int z) {
        if (x < -WORLD_LIMIT || x > WORLD_LIMIT || z < -WORLD_LIMIT || z > WORLD_LIMIT || y < 0 || y >= HEIGHT) return -1;
        return ((x & 15) * 16 + (z & 15)) * HEIGHT + y;
    }

    @Override public void edit(Object player, int x, int y, int z, int index, int expected, int block,
                               int slot, int face) throws IOException {
        if (!terrain.supportsBlock(block) || expected == 7) return;
        byte[] data = chunk(x >> 4, z >> 4);
        if ((data[index] & 255) != expected || expected == block) return;
        StackData[] slots = player == null ? null : inventory.get(((Player) player).name);
        StackData held = slots != null && slot >= 0 && slot < 9 ? slots[slot] : null;
        boolean consumeBlock = alpha && slots != null && block != 0 && held != null && held.id == block;
        if (alpha && slots != null && block != 0 && !consumeBlock && !isItemPlacement(held, block)) return;
        long chunkKey = (long) (x >> 4) << 32 | ((z >> 4) & 0xffffffffL);
        byte[] metadata = metadataCache.get(chunkKey);
        int previousMetadata = metadata == null ? 0 : (metadata[index >> 1] >>> ((index & 1) * 4)) & 15;
        boolean nativeCircuitEdit = BuildProfile.CURRENT.alpha()
                && (InfdevItems.alphaCircuitBlock(expected) || InfdevItems.alphaCircuitBlock(block));
        if (nativeCircuitEdit) {
            if (!drops.editAlphaBlock(x, y, z, block)) return;
            dirtyNativeChunks.add(chunkKey);
        } else if (alpha) {
            metadata[index >> 1] &= ~(15 << ((index & 1) * 4));
            dirtyNativeChunks.add(chunkKey);
        } else {
            byte[] updated = data.clone();
            updated[index] = (byte) block;
            saveWorldChunk(x >> 4, z >> 4, updated);
        }
        if (!nativeCircuitEdit) data[index] = (byte) block;
        if (alpha && !nativeCircuitEdit) {
            drops.blockLightChanged(x, y, z, expected, block);
            drops.notifyBlockEdit(x, y, z, block);
        }
        if (consumeBlock) slots[slot] = MenuTransfer.count(held, held.count - 1);
        if (drops != null && player != null && block == 0) {
            drops.breakBlock(expected, x, y, z, previousMetadata, held);
        }
        String key = containerKey(x, y, z);
        FiniteTerrain.Container container = containers.get(key);
        if (container != null && !container.matches(block)) {
            Path removed = Files.createDirectories(directory.resolve("removed-containers"));
            Files.write(removed.resolve(key), new byte[0]);
            containers.remove(key);
            if (player != null && block == 0 && expected == 54 && container.id.equals("Chest") &&
                    (alpha || BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640)) {
                drops.spillChest(x, y, z, container.items(27));
            }
            if (!alpha) saveContainers();
        }
    }

    private static boolean isItemPlacement(StackData held, int block) {
        if (held == null) return false;
        switch (block) {
            case 8: case 9: return held.id == 326;
            case 10: case 11: return held.id == 327;
            case 51: return held.id == 259;
            case 55: return held.id == 331;
            case 59: return held.id == 295;
            case 60: return held.id >= 290 && held.id <= 294;
            case 63: case 68: return held.id == 323;
            case 64: return held.id == 324;
            case 71: return held.id == 330;
            default: return false;
        }
    }

    @Override public byte[] blocks() { return NO_FINITE_TERRAIN; }
    @Override public byte[] blockData() { return NO_FINITE_TERRAIN; }
    @Override public void tick() throws IOException {
        if (alpha && chunkWriter == null) {
            chunkWriter = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "alphamp-chunk-save");
                thread.setDaemon(true);
                return thread;
            });
        }
        if (chunkWriter != null) collectChunkWrites(false);
        if (dayLength > 0) timeOfDay = (int) Math.floorMod(++worldTicks, (long) dayLength);
        if (drops != null) drops.setTime(worldTicks, timeOfDay);
        if (drops != null) {
            if (BuildProfile.REWRITE_FISHING) {
                for (Player player : active.values()) {
                    StackData held = inventory.get(player.name)[player.selectedSlot];
                    if (held == null || held.id != 346) drops.releaseFishingRod(player);
                }
            }
            drops.tick(active.values(), pvp, this::entityDamage);
        }
        if (alpha) drops.tickFarms(active.values(), cache);
        if (BuildProfile.CURRENT == BuildProfile.INFDEV_20100227) tickEarlyFootsteps();
        if (alpha || BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640) tickFurnaces();
        if (BuildProfile.REWRITE && BuildProfile.CURRENT.alphaNether()) {
            for (Player player : active.values()) tickPortal(player);
        }
    }

    private void tickEarlyFootsteps() throws IOException {
        for (Player player : active.values()) {
            if (!player.advanceFootstep()) continue;
            int x = (int) Math.floor(player.pose.x), y = (int) Math.floor(player.bounds[1] - .2f);
            int z = (int) Math.floor(player.pose.z);
            int index = editableIndex(x, y, z);
            if (index < 0) continue;
            int block = blockAt(x, y, z);
            if (block == 0) continue;
            player.nextFarmStep++;
            // The original February walking callback turns farmland into dirt one step in four.
            if (block != 60 || footsteps.nextInt(4) != 0) continue;
            edit(null, x, y, z, index, 60, 3, 0, -1);
            blockUpdates.add(Wire.frame(Wire.CHUNK_BLOCK, out -> {
                out.writeInt(x); out.writeInt(y); out.writeInt(z); out.writeByte(3);
            }));
        }
    }

    private void tickFurnaces() throws IOException {
        for (Map.Entry<String, FiniteTerrain.Container> entry : new ArrayList<>(containers.entrySet())) {
            FiniteTerrain.Container tile = entry.getValue();
            if (!tile.id.equals("Furnace")) continue;
            StackData[] slots = tile.items(3);
            int oldBurn = tile.timer("BurnTime"), oldCook = tile.timer("CookTime");
            if (oldBurn == 0 && oldCook == 0 && (slots[0] == null || slots[1] == null)) continue;
            int block = blockAt(tile.x, tile.y, tile.z);
            if (!tile.matches(block)) continue;
            int result = slots[0] == null ? -1 : drops.smeltingResult(slots[0].id);
            boolean canSmelt = result > 0 && (slots[2] == null
                || slots[2].id == result && slots[2].count < terrain.itemLimit(result));
            int burn = Math.max(0, oldBurn - 1);
            int fuelTime = Math.max(oldBurn, tile.timer("FuelTime"));
            if (burn == 0 && canSmelt) {
                burn = drops.furnaceFuel(slots[1]);
                if (burn > 0) {
                    fuelTime = burn;
                    slots[1] = MenuTransfer.count(slots[1], slots[1].count - 1);
                }
            }
            int cook = burn > 0 && canSmelt ? oldCook + 1 : 0;
            if (cook >= 200) {
                slots[0] = MenuTransfer.count(slots[0], slots[0].count - 1);
                slots[2] = new StackData(result, slots[2] == null ? 1 : slots[2].count + 1, 0);
                cook = 0;
            }
            if (oldBurn == burn && oldCook == cook) continue;
            entry.setValue(tile.withItemsAndTimers(slots, new int[] {burn, cook, fuelTime}));
            int cx = tile.x >> 4, cz = tile.z >> 4;
            if (alpha) dirtyFurnaceChunks.add(((long) cx << 32) | (cz & 0xffffffffL));
            int nextBlock = burn > 0 ? 62 : 61;
            if (block != nextBlock) {
                byte[] blocks = chunk(cx, cz);
                blocks[editableIndex(tile.x,tile.y,tile.z)] = (byte) nextBlock;
                if (alpha) drops.blockLightChanged(tile.x, tile.y, tile.z, block, nextBlock);
                if (!alpha) saveWorldChunk(cx, cz, blocks);
                blockUpdates.add(Wire.frame(Wire.CHUNK_BLOCK, out -> {
                    out.writeInt(tile.x); out.writeInt(tile.y); out.writeInt(tile.z); out.writeByte(nextBlock);
                }));
            }
        }
    }

    @Override public byte[] entities() throws IOException {
        return drops == null ? ChunkWorld.super.entities() : drops.snapshot();
    }

    @Override public List<ServerWorld.TrackedEntity> trackedEntities() throws IOException {
        return drops == null ? java.util.Collections.emptyList() : drops.trackedEntities();
    }

    @Override public void useHeldItem(Object player, int slot) {
        Player owner = (Player) player;
        if (slot < 0 || slot >= 9 || owner.health <= 0) return;
        StackData[] slots = inventory.get(owner.name);
        StackData held = slots[slot];
        if (held == null) return;
        int healing = terrain.foodHealing(held.id);
        if (healing > 0) {
            owner.health = Math.min(20, owner.health + healing);
            // The archived stew override returns a fresh empty bowl.
            slots[slot] = held.id == 282 ? new StackData(281, 1, 0) : MenuTransfer.count(held, held.count - 1);
            return;
        }
        if (drops != null && BuildProfile.REWRITE_BOATS && held.id == 333) {
            slots[slot] = drops.placeBoat(owner.pose, held);
            return;
        }
        if (drops != null && BuildProfile.REWRITE_FISHING && held.id == 346) {
            slots[slot] = drops.useFishingRod(owner, held);
            return;
        }
        if (held.id != 261 || drops == null) return;
        for (int i = 0; i < StackData.SLOTS; i++) {
            StackData ammo = slots[i];
            if (ammo != null && ammo.id == 262 && drops.shootBow(owner.pose, owner)) {
                slots[i] = ammo.count == 1 ? null : new StackData(262, ammo.count - 1, ammo.metadata);
                return;
            }
        }
    }

    @Override public void useItemOnBlock(Object player, int slot, int x, int y, int z, int face) {
        Player owner = (Player) player;
        if (drops == null || owner.health <= 0 || face < 0 || face > 5
                || editableIndex(x, y, z) < 0) return;
        if (BuildProfile.CURRENT.alpha() && slot == 255) {
            drops.activateAlphaBlock(owner, x, y, z);
            return;
        }
        if (slot < 0 || slot >= 9) return;
        StackData[] slots = inventory.get(owner.name);
        StackData held = slots[slot];
        if (held == null || (held.id != 259 && held.id != 295 && held.id != 321
                && !(InfdevItems.minecartItem(held.id) && JuneNativeNames.june18Layout())
                && !(BuildProfile.CURRENT.alpha() && InfdevItems.alphaCircuitItem(held.id))
                && (held.id < 290 || held.id > 294))) return;
        if (held.id >= 290 && held.id <= 294) {
            try {
                int target = blockAt(x, y, z);
                if (target != 2 && target != 3) return;
            } catch (IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }
        slots[slot] = drops.useOnBlock(owner.pose, held, x, y, z, face);
    }

    @Override public List<byte[]> drainBlockChanges() throws IOException {
        List<byte[]> result = new ArrayList<>(blockUpdates);
        blockUpdates.clear();
        if (drops == null) return result;
        dirtyNativeChunks.addAll(drops.updateBlockLight());
        for (int[] position : drops.drainBlockChanges()) {
            int x = position[0], y = position[1], z = position[2];
            if (editableIndex(x, y, z) < 0) continue;
            int block = blockAt(x, y, z);
            byte[] metadata = metadataCache.get(((long)(x >> 4) << 32) | ((z >> 4) & 0xffffffffL));
            int index = editableIndex(x, y, z);
            dirtyNativeChunks.add(((long)(x >> 4) << 32) | ((z >> 4) & 0xffffffffL));
            result.add(Wire.frame(Wire.CHUNK_BLOCK, out -> {
                out.writeInt(x); out.writeInt(y); out.writeInt(z); out.writeByte(block);
                if (metadata != null) out.writeByte((metadata[index >> 1] >>> ((index & 1) * 4)) & 15);
            }));
        }
        return result;
    }

    @Override public byte[] drainExplosionParticles() throws IOException {
        return drops == null ? null : drops.drainExplosionParticles();
    }

    @Override public List<byte[]> drainSounds() {
        return drops == null ? java.util.Collections.emptyList() : drops.drainSounds();
    }

    @Override public void drop(Object player, int slot) {
        Player owner = (Player) player;
        if (drops == null || slot >= 9 || slot < 0 || owner.health <= 0) return;
        StackData[] slots = inventory.get(owner.name);
        StackData held = slots[slot];
        if (held != null && drops.throwItem(owner.pose, held)) {
            slots[slot] = held.count == 1 ? null : new StackData(held.id, held.count - 1, held.metadata);
        }
    }

    @Override public List<IndevWorld.Pickup> collect(Object player, float[] bounds) {
        if (drops == null || bounds == null) return java.util.Collections.emptyList();
        Player owner = (Player) player;
        return drops.collect(owner, bounds, inventory.get(owner.name));
    }

    @Override public byte[] clock() throws IOException {
        return Wire.frame(Wire.WORLD_TIME, out -> {
            out.writeShort(timeOfDay);
            out.writeByte(0); // Infdev uses the build's native light curve.
        });
    }
    @Override public Object join(String name) {
        Player player = new Player(name, location(name));
        player.health = health.getOrDefault(name, 20);
        active.put(name, player);
        inventory.computeIfAbsent(name, key -> newPlayerItems());
        return player;
    }
    @Override public void leave(String name) {
        closeMenu(name);
        Player player = active.remove(name);
        if (player != null) health.put(name, player.health);
    }
    @Override public synchronized Pose location(String name) {
        Pose position = positions.get(name);
        return position != null && position.y >= 1 ? position : spawn;
    }
    @Override public synchronized void remember(String name, Pose pose) { positions.put(name, pose); }
    @Override public void rememberTravelHealth(String name, int points) { health.put(name, points); }
    @Override public void prepareOverworldRespawn(String name) {
        positions.put(name, spawn);
        health.put(name, 20);
    }

    @Override public boolean portalReady(Object handle) {
        return handle instanceof Player && ((Player) handle).portalTicks >= 80;
    }
    @Override public void portalEntered(Object handle) { ((Player) handle).portalTicks = -1; }

    private void tickPortal(Player player) {
        if (player.health <= 0 || player.bounds == null) return;
        boolean inside = false;
        float[] bounds = player.bounds;
        for (int x = (int) Math.floor(bounds[0]); x <= (int) Math.floor(bounds[3]) && !inside; x++) {
            for (int z = (int) Math.floor(bounds[2]); z <= (int) Math.floor(bounds[5]) && !inside; z++) {
                byte[] blocks = cache.get((long) (x >> 4) << 32 | ((z >> 4) & 0xffffffffL));
                if (blocks == null) continue;
                for (int y = Math.max(0, (int) Math.floor(bounds[1]));
                     y <= Math.min(HEIGHT - 1, (int) Math.floor(bounds[4])); y++) {
                    int index = editableIndex(x, y, z);
                    if (index >= 0 && (blocks[index] & 255) == 90) inside = true;
                }
            }
        }
        if (!inside) player.portalTicks = Math.max(0, player.portalTicks - 4);
        else if (player.portalTicks >= 0) player.portalTicks++;
    }

    @Override public Pose portalArrival(Pose source, double scale) throws IOException {
        int x = (int) Math.max(-WORLD_LIMIT + 256, Math.min(WORLD_LIMIT - 256, Math.floor(source.x * scale)));
        int z = (int) Math.max(-WORLD_LIMIT + 256, Math.min(WORLD_LIMIT - 256, Math.floor(source.z * scale)));
        Pose portal = nearestPortal(x, source.y, z, 128);
        if (portal == null) {
            drops.createPortal(new Pose(x + .5f, source.y, z + .5f, source.yaw, source.pitch, 0, 0, 0));
            portal = nearestPortal(x, source.y, z, 24);
        }
        if (portal == null) throw new IOException("The native generator did not place a destination portal");
        return new Pose(portal.x, portal.y, portal.z, source.yaw, source.pitch, 0, 0, 0);
    }

    private Pose nearestPortal(int x, float y, int z, int radius) throws IOException {
        Pose best = null;
        double closest = Double.POSITIVE_INFINITY;
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                if (!chunkCached(cx, cz) && !Files.isRegularFile(chunkFile(cx, cz))) continue;
                byte[] blocks = chunk(cx, cz);
                for (int index = 0; index < blocks.length; index++) {
                    if (blocks[index] != 90 || ((index & 127) != 0 && blocks[index - 1] == 90)) continue;
                    double px = (cx << 4) + (index >> 11) + .5;
                    double pz = (cz << 4) + ((index >> 7) & 15) + .5;
                    double py = (index & 127) + 1.62;
                    double dx = px - x - .5, dy = py - y, dz = pz - z - .5;
                    double distance = dx * dx + dy * dy + dz * dz;
                    if (Math.abs(dx) <= radius && Math.abs(dz) <= radius && distance < closest) {
                        closest = distance;
                        best = new Pose((float) px, (float) py, (float) pz, 0, 0, 0, 0, 0);
                    }
                }
            }
        }
        return best;
    }
    @Override public void died(String name, Object player) {
        // Inventory death drops first belong to Infdev 20100327. Earlier ports keep multiplayer
        // respawn without spawning the inventory or armor as loose items.
        ContainerMenu menu = menus.remove(name);
        if (menu != null && menu.grid != null) drops.dropInventory(((Player) player).pose, menu.grid);
        if (alpha) {
            Player owner = (Player) player;
            StackData[] slots = inventory.get(name);
            StackData[] pile = java.util.Arrays.copyOf(slots, slots.length + 2);
            pile[slots.length] = menu == null ? null : menu.cursor;
            pile[slots.length + 1] = retainedCursors.remove(name);
            drops.dropInventory(owner.pose, pile);
            java.util.Arrays.fill(slots, null);
            return;
        }
        if (menu == null || menu.cursor == null) return;
        StackData[] slots = inventory.get(name);
        for (int i = 0; i < StackData.SLOTS; i++) {
            if (slots[i] == null) {
                slots[i] = menu.cursor;
                return;
            }
        }
        // A full bag can still recover its held stack the next time a container opens.
        retainedCursors.put(name, menu.cursor);
    }

    @Override public Pose respawn(String name, Object player) {
        Player target = (Player) player;
        target.health = 20;
        target.hurtUntil = 0;
        target.armorRemainder = 0;
        target.pose = spawn;
        target.bounds = null;
        remember(name, spawn);
        return spawn;
    }

    private static StackData[] newPlayerItems() {
        StackData[] slots = new StackData[InfdevItems.SLOTS];
        if (BuildProfile.CURRENT.infdevAlphaSave()) return slots;
        boolean survivalKit = BuildProfile.CURRENT.infdevUsesMarch20Generator() ||
            BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640;
        if (BuildProfile.CURRENT.infdevDayLength() > 0) {
            int[] items = BuildProfile.CURRENT.infdevEntities()
                    ? new int[] {279, 277, 278, 50, 259,
                        survivalKit ? 46 : 5, 20, 261, 262}
                    : new int[] {20, 5, 50, 259, 278, 279, 0, 11, 9};
            for (int slot = 0; slot < items.length; slot++) {
                if (items[slot] != 0) slots[slot] = new StackData(items[slot],
                        survivalKit ? 64 : 999, 0);
            }
            return slots;
        }
        slots[0] = new StackData(20, 999, 0);
        slots[1] = new StackData(5, 990, 0);
        return slots;
    }

    private static boolean liveContainers() {
        return BuildProfile.CURRENT == BuildProfile.INFDEV_20100227 || BuildProfile.CURRENT.infdevUsesMarch20Generator() ||
            BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640 || BuildProfile.CURRENT.infdevAlphaSave();
    }

    @Override public WorldMenu openMenu(String name, int token, boolean personal, int x, int y, int z, Pose pose) {
        closeMenu(name);
        if (!liveContainers() || pose == null || !active.containsKey(name)) return null;
        if (personal) {
            if (drops == null) return null;
            ContainerMenu menu = new ContainerMenu(name, token, x, y, z, MenuKind.PERSONAL, java.util.Collections.emptyList());
            menu.cursor = retainedCursors.remove(name);
            menus.put(name, menu);
            return menu;
        }
        if (BuildProfile.REWRITE_CART_VARIANTS && y == Wire.CART_MENU_Y) {
            if (x < 0 || x >= 9 || z != 0 || drops == null || !canAim(pose)) return null;
            float[] origin = {pose.x, pose.y, pose.z}, ray = look(pose), reach = {4};
            Object cart = drops.aimedEntity(origin, ray, reach);
            int variant = drops.cartVariant(cart);
            if (variant == 0 || !drops.clearCartPath(origin, ray, reach[0])) return null;
            if (variant == 2) {
                StackData[] slots = inventory.get(name);
                slots[x] = drops.fuelCart(cart, pose, slots[x]);
                return null;
            }
            ContainerMenu menu = new ContainerMenu(name, token, 0, 0, 0, MenuKind.CHEST,
                    java.util.Collections.emptyList(), cart);
            menu.cursor = retainedCursors.remove(name);
            menus.put(name, menu);
            return menu;
        }
        if (editableIndex(x, y, z) < 0 || pose.distanceSquared(x + .5f, y + .5f, z + .5f) > 64) return null;
        try {
            int block = blockAt(x, y, z);
            if (block != 54 && block != 58 && block != 61 && block != 62) return null;
            if (block == 58 && drops == null) return null;
            List<FiniteTerrain.Container> tiles = new ArrayList<>();
            if (block == 54) {
                if (blockedAbove(x, y, z)) return null;
                int[] dx = {-1, 1, 0, 0}, dz = {0, 0, -1, 1};
                for (int i = 0; i < dx.length; i++) {
                    int nx = x + dx[i], nz = z + dz[i];
                    if (editableIndex(nx, y, nz) < 0 || blockAt(nx, y, nz) != 54) continue;
                    if (blockedAbove(nx, y, nz)) return null;
                    tiles.add(container(nx, y, nz, "Chest"));
                    break;
                }
            }
            if (block != 58) tiles.add(container(x, y, z, block == 54 ? "Chest" : "Furnace"));
            tiles.sort(java.util.Comparator.comparingInt((FiniteTerrain.Container tile) -> tile.x)
                    .thenComparingInt(tile -> tile.z));
            ContainerMenu menu = new ContainerMenu(name, token, x, y, z,
                    block == 54 ? MenuKind.CHEST : block == 58 ? MenuKind.CRAFTING : MenuKind.FURNACE, tiles);
            menu.cursor = retainedCursors.remove(name);
            menus.put(name, menu);
            return menu;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot open Infdev container", failure);
        }
    }

    private boolean blockedAbove(int x, int y, int z) throws IOException {
        return y + 1 < HEIGHT && terrain.opaque(blockAt(x, y + 1, z));
    }

    private FiniteTerrain.Container container(int x, int y, int z, String kind) {
        String key = containerKey(x, y, z);
        FiniteTerrain.Container tile = containers.get(key);
        if (tile != null && tile.id.equals(kind)) return tile;
        return new FiniteTerrain.Container(x, y, z, kind, new byte[0]);
    }

    @Override public WorldMenu menu(String name, Pose pose) {
        ContainerMenu menu = menus.get(name);
        if (menu == null) return null;
        try {
            if (pose != null && (menu.cart != null ? drops.storageInReach(menu.cart, pose) : (menu.kind == MenuKind.PERSONAL ||
                    pose.distanceSquared(menu.x + .5f, menu.y + .5f, menu.z + .5f) <= 64)
                    && menu.valid())) return menu;
            closeMenu(name);
            return null;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read Infdev container", failure);
        }
    }

    @Override public void closeMenu(String name) {
        ContainerMenu menu = menus.remove(name);
        if (menu == null) return;
        if (drops == null) {
            StackData remaining = menu.cursor;
            StackData[] items = inventory.get(name);
            for (int slot = 0; slot < StackData.SLOTS && remaining != null; slot++) {
                if (items[slot] == null) {
                    items[slot] = remaining;
                    remaining = null;
                }
            }
            if (remaining != null) retainedCursors.put(name, remaining);
            return;
        }
        Pose pose = active.get(name).pose;
        if (menu.grid != null) drops.dropInventory(pose, menu.grid);
        if (menu.cursor != null) drops.dropInventory(pose, new StackData[] {menu.cursor});
    }

    private final class ContainerMenu implements WorldMenu {
        private final String player;
        private final int token, x, y, z, length, slotsPerTile;
        private final MenuKind kind;
        private final List<FiniteTerrain.Container> tiles;
        private final StackData[] grid;
        private final Object cart;
        private StackData cursor;

        ContainerMenu(String player, int token, int x, int y, int z, MenuKind kind,
                      List<FiniteTerrain.Container> tiles) {
            this(player, token, x, y, z, kind, tiles, null);
        }

        ContainerMenu(String player, int token, int x, int y, int z, MenuKind kind,
                      List<FiniteTerrain.Container> tiles, Object cart) {
            this.cart = cart;
            this.player = player;
            this.token = token;
            this.x = x; this.y = y; this.z = z;
            this.kind = kind;
            this.tiles = tiles;
            slotsPerTile = kind == MenuKind.CHEST ? 27 : 3;
            grid = kind == MenuKind.CRAFTING ? new StackData[9] : kind == MenuKind.PERSONAL ? new StackData[4] : null;
            length = cart != null ? slotsPerTile : grid == null ? tiles.size() * slotsPerTile : grid.length + 1 + (kind == MenuKind.PERSONAL ? 4 : 0);
        }

        boolean valid() throws IOException {
            if (grid != null) return kind == MenuKind.PERSONAL || blockAt(x, y, z) == 58;
            for (FiniteTerrain.Container tile : tiles) {
                if (!tile.matches(blockAt(tile.x, tile.y, tile.z))
                        || kind == MenuKind.CHEST && blockedAbove(tile.x, tile.y, tile.z)) return false;
            }
            return true;
        }

        @Override public int token() { return token; }

        @Override public void click(int index, boolean right) {
            if (index == Wire.NO_MENU_SLOT && cursor != null) {
                if (drops == null) return;
                int count = right ? 1 : cursor.count;
                drops.dropInventory(active.get(player).pose, new StackData[] {MenuTransfer.count(cursor, count)});
                cursor = MenuTransfer.count(cursor, cursor.count - count);
                return;
            }
            if (index < 0 || index >= length + StackData.SLOTS) return;
            try {
                if (index >= length) {
                    StackData[] slots = inventory.get(player);
                    int slot = (index - length + 9) % StackData.SLOTS;
                    MenuTransfer result = transfer(slots[slot], right);
                    slots[slot] = result.slot;
                    cursor = result.cursor;
                    return;
                }
                if (grid != null) {
                    if (index > grid.length) {
                        int armor = index - grid.length - 1;
                        if (cursor != null && !terrain.fitsArmorSlot(cursor, armor)) return;
                        StackData[] items = inventory.get(player);
                        int armorSlot = StackData.SLOTS + 3 - armor;
                        MenuTransfer transfer = MenuTransfer.click(items[armorSlot], cursor, right, false, 1);
                        items[armorSlot] = transfer.slot;
                        cursor = transfer.cursor;
                        return;
                    }
                    if (index == 0) {
                        StackData result = drops.craft(grid);
                        if (result == null) return;
                        MenuTransfer transfer = MenuTransfer.click(result, cursor, right, true, terrain.itemLimit(result.id));
                        if (transfer.slot != null || transfer.cursor == cursor) return;
                        cursor = transfer.cursor;
                        for (int i = 0; i < grid.length; i++) {
                            if (grid[i] != null) grid[i] = MenuTransfer.count(grid[i], grid[i].count - 1);
                        }
                    } else {
                        MenuTransfer transfer = transfer(grid[index - 1], right);
                        grid[index - 1] = transfer.slot;
                        cursor = transfer.cursor;
                    }
                    return;
                }
                if (cart != null) {
                    MenuTransfer result = transfer(drops.cartItem(cart, index), right);
                    drops.cartItem(cart, index, result.slot);
                    cursor = result.cursor;
                    return;
                }
                FiniteTerrain.Container coordinate = tiles.get(index / slotsPerTile);
                FiniteTerrain.Container tile = container(coordinate.x, coordinate.y, coordinate.z, coordinate.id);
                StackData[] slots = tile.items(slotsPerTile);
                int slot = index % slotsPerTile;
                MenuTransfer result = transfer(slots[slot], right);
                slots[slot] = result.slot;
                containers.put(containerKey(tile.x, tile.y, tile.z), tile.withItems(slots));
                if (alpha) dirtyNativeChunks.add((long) (tile.x >> 4) << 32 | ((tile.z >> 4) & 0xffffffffL));
                cursor = result.cursor;
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot update Infdev container", failure);
            }
        }

        private MenuTransfer transfer(StackData slot, boolean right) {
            boolean swap = slot != null && cursor != null && !MenuTransfer.same(slot, cursor);
            return MenuTransfer.click(slot, cursor, right && !swap, false,
                    cursor == null ? 64 : terrain.itemLimit(cursor.id));
        }

        @Override public byte[] snapshot() throws IOException {
            return Wire.frame(Wire.MENU_STATE, out -> {
                out.writeInt(token);
                out.writeByte(kind.ordinal());
                out.writeByte(length);
                InfdevItems.writeStack(out, cursor);
                if (grid != null) {
                    InfdevItems.writeStack(out, drops.craft(grid));
                    for (StackData stack : grid) InfdevItems.writeStack(out, stack);
                    if (kind == MenuKind.PERSONAL) {
                        for (int slot = InfdevItems.SLOTS - 1; slot >= StackData.SLOTS; slot--)
                            InfdevItems.writeStack(out, inventory.get(player)[slot]);
                    }
                }
                if (cart != null) for (int i = 0; i < length; i++) InfdevItems.writeStack(out, drops.cartItem(cart, i));
                for (FiniteTerrain.Container coordinate : tiles) {
                    FiniteTerrain.Container tile = container(coordinate.x, coordinate.y, coordinate.z, coordinate.id);
                    for (StackData stack : tile.items(slotsPerTile)) InfdevItems.writeStack(out, stack);
                }
                if (alpha && kind == MenuKind.FURNACE) {
                    FiniteTerrain.Container tile = container(x, y, z, "Furnace");
                    int burn = tile.timer("BurnTime");
                    out.writeShort(burn);
                    out.writeShort(Math.max(burn, tile.timer("FuelTime")));
                    out.writeShort(tile.timer("CookTime"));
                }
            });
        }
    }

    @Override public int give(Object player, int id, int count, int metadata) {
        if (!terrain.supportsItem(id)) throw new IllegalArgumentException("Item " + id + " is unavailable in this Infdev build");
        StackData[] slots = inventory.get(((Player) player).name);
        int limit = terrain.itemLimit(id);
        int remaining = count;
        for (int i = 0; i < StackData.SLOTS && remaining > 0; i++) {
            StackData stack = slots[i];
            if (stack == null || stack.id != id || stack.metadata != metadata || stack.count >= limit) continue;
            int added = Math.min(remaining, limit - stack.count);
            slots[i] = new StackData(id, stack.count + added, metadata);
            remaining -= added;
        }
        for (int i = 0; i < StackData.SLOTS && remaining > 0; i++) {
            if (slots[i] != null) continue;
            int added = Math.min(remaining, limit);
            slots[i] = new StackData(id, added, metadata);
            remaining -= added;
        }
        return count - remaining;
    }

    @Override public byte[] inventoryPacket(Object player) throws IOException {
        return Wire.frame(Wire.CHUNK_INVENTORY, output -> InfdevItems.write(output, inventory.get(((Player) player).name)));
    }

    @Override public void acceptInventory(Object player, DataInputStream input) throws IOException {
        StackData[] slots = InfdevItems.read(input);
        if (input.available() != 0) throw new IOException("Unexpected Infdev inventory data");
        for (int i = 0; i < slots.length; i++) {
            StackData slot = slots[i];
            if (slot != null && (!terrain.supportsItem(slot.id) || i >= StackData.SLOTS && !terrain.isArmor(slot))) {
                throw new IOException("Invalid Infdev inventory item " + slot.id + " in slot " + i);
            }
        }
        inventory.put(((Player) player).name, slots);
    }

    @Override public void selectedSlot(Object player, int slot) { ((Player) player).selectedSlot = slot; }

    @Override public void position(Object player, Pose pose) { ((Player) player).pose = pose; }
    @Override public void position(Object player, Pose pose, float[] bounds) {
        Player target = (Player) player;
        if (target.cart == null) target.pose = pose;
        else {
            Pose seated = target.pose;
            target.pose = new Pose(seated.x, seated.y, seated.z, pose.yaw, pose.pitch, 0, 0, pose.bodyYaw);
            if (target.bounds != null) System.arraycopy(target.bounds, 0, bounds, 0, bounds.length);
        }
        target.bounds = bounds;
    }
    @Override public void setNetworkId(Object player, int id) { ((Player)player).networkId = id; }
    @Override public Pose mountedPose(Object player) {
        Player target = (Player)player;
        return target.cart == null ? null : target.pose;
    }
    @Override public void interactMinecart(Object player, Pose eye) {
        if (!BuildProfile.CURRENT.infdevMinecartRiding() || !canAim(eye)) return;
        Player rider = (Player)player;
        if (drops.isMounted(rider)) {
            drops.interactCart(rider, null);
            return;
        }
        float[] origin = {eye.x, eye.y, eye.z}, ray = look(eye), reach = {4};
        Object cart = drops.aimedEntity(origin, ray, reach);
        if (drops.isRideable(cart) && drops.clearCartPath(origin, ray, reach[0])) drops.interactCart(rider, cart);
    }
    @Override public void playerVelocity(Object player, float x, float y, float z) {
        Player target = (Player) player;
        target.vx = x; target.vy = y; target.vz = z;
    }
    @Override public int hitPoints(Object player) { return ((Player) player).health; }
    @Override public void reportDamage(Object player, int health) {
        Player target = (Player) player;
        target.health = Math.min(target.health, health);
    }
    @Override public StackData[] armor(Object player) {
        return java.util.Arrays.copyOfRange(inventory.get(((Player) player).name), StackData.SLOTS, InfdevItems.SLOTS);
    }

    @Override public void attack(Object player, Pose eye, int slot) {
        if (slot < 0 || slot >= 9 || !canAim(eye)) return;
        Player attacker = (Player) player;
        float[] origin = {eye.x, eye.y, eye.z}, ray = look(eye), reach = {4};
        Player victim = attackTarget(attacker, origin, ray, reach);
        Object entity = drops == null ? null : drops.aimedEntity(origin, ray, reach);
        if (entity == null && victim == null) return;
        if (!(drops != null && drops.isCart(entity)
                ? drops.clearCartPath(origin, ray, reach[0]) : clearAttackPath(origin, ray, reach[0]))) return;
        if (drops != null && drops.isFireball(entity)) {
            drops.attack(entity, attacker, eye, 0);
            return;
        }
        StackData[] weaponSlots = inventory.get(attacker.name);
        Object nativeVictim = entity != null || drops == null ? entity : drops.combatTarget(victim);
        int damage = terrain.meleeDamage(weaponSlots[slot], nativeVictim);
        if (damage <= 0) return;
        if (entity != null) {
            if (drops.attack(entity, attacker, eye, damage)) weaponSlots[slot] = terrain.meleeUse(weaponSlots[slot]);
            return;
        }
        if (!pvp) return;
        long now = System.nanoTime();
        if (now < victim.hurtUntil) return;
        StackData[] armorSlots = inventory.get(victim.name);
        weaponSlots[slot] = terrain.meleeUse(weaponSlots[slot]);
        if (!damagePlayer(victim, armorSlots, damage, now)) return;
        float dx = eye.x - victim.pose.x, dz = eye.z - victim.pose.z;
        double distance = Math.hypot(dx, dz);
        victim.direction = (float)Math.toDegrees(Math.atan2(dz, dx)) - victim.pose.yaw;
        if (distance > .00001) {
            victim.vx = victim.vx * .5f - (float)(dx / distance * .4);
            victim.vz = victim.vz * .5f - (float)(dz / distance * .4);
        }
        victim.vy = Math.min(.4f, victim.vy * .5f + .4f);
    }

    private void entityDamage(Player victim, int damage, float direction, float vx, float vy, float vz) {
        if (!damagePlayer(victim, inventory.get(victim.name), damage, System.nanoTime())) return;
        victim.direction = direction;
        victim.vx = vx;
        victim.vy = vy;
        victim.vz = vz;
    }

    private boolean damagePlayer(Player victim, StackData[] armorSlots, int damage, long now) {
        int scaled = damage * (25 - terrain.armorProtection(armorSlots)) + victim.armorRemainder;
        for (int i = StackData.SLOTS; i < armorSlots.length; i++) {
            armorSlots[i] = terrain.damageArmor(armorSlots[i], damage);
        }
        victim.armorRemainder = scaled % 25;
        damage = scaled / 25;
        if (damage == 0) return false;
        victim.health = Math.max(0, victim.health - damage);
        victim.hurtUntil = now + 10 * Wire.TICK_NANOS;
        return true;
    }

    @Override public boolean aimedAtEntity(Object player, Pose eye, int x, int y, int z) {
        if (!canAim(eye)) return false;
        float[] origin = {eye.x, eye.y, eye.z};
        float[] ray = look(eye);
        float block = IndevWorld.rayBox(origin, ray, new float[] {x,y,z}, new float[] {x+1,y+1,z+1}, 4);
        if (block < 0) return false;
        float[] nearest = {block};
        return attackTarget((Player) player, origin, ray, nearest) != null
                || drops != null && drops.aimedEntity(origin, ray, nearest) != null;
    }

    private boolean canAim(Pose eye) {
        return eye != null && Math.abs(eye.x) <= WORLD_LIMIT - 5 && Math.abs(eye.z) <= WORLD_LIMIT - 5
                && eye.y >= -5 && eye.y <= HEIGHT + 8;
    }

    private Player attackTarget(Player attacker, float[] origin, float[] ray, float[] nearest) {
        Player victim = null;
        for (Player player : active.values()) {
            if (player == attacker || player.health <= 0 || player.bounds == null) continue;
            float[] b = player.bounds;
            float hit = IndevWorld.rayBox(origin, ray, new float[] {b[0] - .1f, b[1] - .1f, b[2] - .1f},
                new float[] {b[3] + .1f, b[4] + .1f, b[5] + .1f}, nearest[0]);
            if (hit >= 0 && hit < nearest[0]) {
                victim = player;
                nearest[0] = hit;
            }
        }
        return victim;
    }

    private boolean clearAttackPath(float[] origin, float[] ray, float nearest) {
        int[] low = new int[3], high = new int[3];
        for (int i = 0; i < 3; i++) {
            float end = origin[i] + ray[i] * nearest;
            low[i] = (int)Math.floor(Math.min(origin[i], end));
            high[i] = (int)Math.floor(Math.max(origin[i], end));
        }
        try {
            for (int x = low[0]; x <= high[0]; x++) {
                for (int y = Math.max(0, low[1]); y <= Math.min(HEIGHT - 1, high[1]); y++) {
                    for (int z = low[2]; z <= high[2]; z++) {
                        int block = blockAt(x,y,z);
                        if (block == 0 || block >= 8 && block <= 11) continue;
                        if (IndevWorld.rayBox(origin, ray, new float[] {x,y,z}, new float[] {x+1,y+1,z+1}, nearest) >= 0) return false;
                    }
                }
            }
        } catch (IOException | IndexOutOfBoundsException unavailable) {
            return false;
        }
        return true;
    }

    private static float[] look(Pose eye) {
        double yaw = Math.toRadians(eye.yaw), pitch = Math.toRadians(eye.pitch);
        return new float[] {(float)(-Math.sin(yaw) * Math.cos(pitch)), (float)-Math.sin(pitch),
            (float)(Math.cos(yaw) * Math.cos(pitch))};
    }

    @Override public void writeHurt(Object player, DataOutputStream out) throws IOException {
        Player target = (Player) player;
        out.writeByte(10);
        out.writeFloat(target.direction);
        out.writeFloat(target.vx);
        out.writeFloat(target.vy);
        out.writeFloat(target.vz);
    }

    static final class Player {
        int portalTicks;
        final String name;
        Pose pose;
        float[] bounds;
        float vx, vy, vz, direction;
        long hurtUntil;
        int health = 20, armorRemainder;
        int networkId = -1, selectedSlot;
        Object cart;
        Pose lastFarmPose;
        double walkDistance;
        int nextFarmStep = 1;
        Player(String name, Pose pose) { this.name = name; this.pose = pose; }

        boolean advanceFootstep() {
            Pose previous = lastFarmPose;
            lastFarmPose = health > 0 && bounds != null ? pose : null;
            if (lastFarmPose == null) {
                walkDistance = 0;
                nextFarmStep = 1;
                return false;
            }
            if (previous == null) return false;
            double distance = Math.hypot(pose.x - previous.x, pose.z - previous.z);
            if (distance > 4) {
                walkDistance = 0;
                nextFarmStep = 1;
                return false;
            }
            walkDistance += distance * .6;
            double feet = bounds[1];
            return walkDistance > nextFarmStep && Math.abs(feet - (Math.floor(feet - .2) + 1)) <= .075;
        }
    }

    @Override public synchronized void save() throws IOException {
        if (alpha) drops.finishBlockLight(dirtyNativeChunks);
        try {
            writeCheckpoint(Integer.MAX_VALUE, true);
        } finally {
            if (chunkWriter != null) {
                chunkWriter.shutdown();
                chunkWriter = null;
            }
        }
    }

    @Override public synchronized void checkpoint() throws IOException {
        writeCheckpoint(alpha ? 4 : Integer.MAX_VALUE, false);
    }

    private void writeCheckpoint(int chunkLimit, boolean finalSave) throws IOException {
        if (alpha) saveEntities();
        if (alpha) dirtyNativeChunks.addAll(drops.updateBlockLight());
        java.util.Set<Long> changedChunks = new java.util.LinkedHashSet<>(dirtyFurnaceChunks);
        changedChunks.addAll(dirtyNativeChunks);
        for (long key : changedChunks) {
            if (chunkLimit-- == 0) break;
            int x = (int)(key >> 32), z = (int)key;
            saveWorldChunk(x, z, chunk(x, z));
            dirtyNativeChunks.remove(key);
            dirtyFurnaceChunks.remove(key);
        }
        if (liveContainers()) saveContainers();
        if (chunkWriter != null) collectChunkWrites(finalSave);
        if (dayLength > 0) saveClock();
        Path itemTemp = Files.createTempFile(directory, "inventory-", ".tmp");
        try {
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(itemTemp))) {
                output.writeShort(inventory.size());
                for (Map.Entry<String, StackData[]> entry : inventory.entrySet()) {
                    output.writeUTF(entry.getKey());
                    InfdevItems.write(output, entry.getValue());
                }
                if (!retainedCursors.isEmpty()) {
                    output.writeShort(retainedCursors.size());
                    for (Map.Entry<String, StackData> entry : retainedCursors.entrySet()) {
                        output.writeUTF(entry.getKey());
                        InfdevItems.writeStack(output, entry.getValue());
                    }
                }
            }
            Files.move(itemTemp, directory.resolve("inventory.dat"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(itemTemp);
        }
        Path temp = Files.createTempFile(directory, "players-", ".tmp");
        try {
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(temp))) {
                output.writeShort(positions.size());
                for (Map.Entry<String, Pose> player : positions.entrySet()) {
                    output.writeUTF(player.getKey());
                    player.getValue().write(output);
                }
                for (String name : positions.keySet()) {
                    Player player = active.get(name);
                    output.writeByte(player == null ? health.getOrDefault(name, 20) : player.health);
                }
            }
            Files.move(temp, directory.resolve("players.dat"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void saveEntities() throws IOException {
        java.util.Set<Long> occupied = new java.util.HashSet<>(drops.savedPaintings().keySet());
        occupied.addAll(drops.savedVehicles().keySet());
        for (long key : occupied) chunk((int) (key >> 32), (int) key);

        Map<Long, List<AlphaSave.Painting>> paintings = drops.savedPaintings();
        Map<Long, List<byte[]>> vehicles = drops.savedVehicles();
        java.util.Set<Long> coordinates = new java.util.HashSet<>(savedEntityChunks);
        coordinates.addAll(paintings.keySet());
        coordinates.addAll(vehicles.keySet());
        for (long key : coordinates) {
            int x = (int) (key >> 32), z = (int) key;
            byte[] blocks = chunk(x, z);
            List<AlphaSave.Painting> chunkPaintings = paintings.getOrDefault(key, java.util.Collections.emptyList());
            List<byte[]> chunkVehicles = BuildProfile.REWRITE_VEHICLE_SAVES
                    ? vehicles.getOrDefault(key, java.util.Collections.emptyList()) : null;
            saveWorldChunk(x, z, blocks, metadataCache.get(key), chunkPaintings, chunkVehicles);
        }
        savedEntityChunks.clear();
        savedEntityChunks.addAll(paintings.keySet());
        savedEntityChunks.addAll(vehicles.keySet());
    }

    private void saveClock() throws IOException {
        if (alpha) {
            AlphaSave.updateLevel(worldDirectory, seed, worldTicks, alphaBytesOnDisk, spawn);
            return;
        }
        Path temporary = Files.createTempFile(directory, "time-", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(temporary))) {
                out.writeInt(timeOfDay);
                out.writeInt(dayLength);
            }
            Files.move(temporary, directory.resolve("time.dat"), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}




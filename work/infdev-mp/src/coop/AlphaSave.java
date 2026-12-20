package coop;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Alpha's standalone NBT chunks and level data, as introduced in Infdev 20100327. */
final class AlphaSave {
    private static final int HEIGHT = 128;
    private static final int CHUNK_VOLUME = 16 * 16 * HEIGHT;

    /** Upgrade the configured world's legacy directory before opening the Alpha save. */
    static void migrateOnOpen(Path world, Path serverDirectory, Path originalJar) throws IOException {
        if (Files.exists(world)) return;
        String legacyName = world.getFileName() + ".infdev";
        Path source = world.resolveSibling(legacyName);
        if (!Files.isDirectory(source)) source = serverDirectory.resolve(legacyName);
        if (Files.isDirectory(source)) convert(source, world, null, originalJar);
    }

    static Path chunkPath(Path world, int x, int z) {
        return world.resolve(Integer.toString(x & 63, 36)).resolve(Integer.toString(z & 63, 36))
            .resolve("c." + Integer.toString(x, 36) + "." + Integer.toString(z, 36) + ".dat");
    }

    static byte[] readBlocks(Path world, int x, int z) throws IOException {
        return readBlocks(world, x, z, null);
    }

    static byte[] readBlocks(Path world, int x, int z, byte[] metadata) throws IOException {
        return readBlocks(world, x, z, metadata, null);
    }

    static byte[] readBlocks(Path world, int x, int z, byte[] metadata, byte[] blockLight) throws IOException {
        return readBlocks(world, x, z, metadata, blockLight, null);
    }

    static byte[] readBlocks(Path world, int x, int z, byte[] metadata, byte[] blockLight,
                             List<Painting> paintings) throws IOException {
        return readBlocks(world, x, z, metadata, blockLight, paintings, null);
    }

    static byte[] readBlocks(Path world, int x, int z, byte[] metadata, byte[] blockLight,
                             List<Painting> paintings, List<byte[]> vehicles) throws IOException {
        Path chunk = chunkPath(world, x, z);
        try (FiniteTerrain.Capture source = new FiniteTerrain.Capture(openCompound(chunk, "Level"));
             DataInputStream in = new DataInputStream(source)) {
            byte[] blocks = null;
            Integer foundX = null, foundZ = null;
            for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                String name = in.readUTF();
                if (kind == 3 && name.equals("xPos")) foundX = in.readInt();
                else if (kind == 3 && name.equals("zPos")) foundZ = in.readInt();
                else if (kind == 7 && name.equals("Blocks")) {
                    if (in.readInt() != CHUNK_VOLUME) throw new IOException("Invalid Alpha chunk size in " + chunk);
                    blocks = new byte[CHUNK_VOLUME];
                    in.readFully(blocks);
                } else if (metadata != null && name.equals("Data")) ChunkExtras.readBytes(in, kind, metadata);
                else if (blockLight != null && name.equals("BlockLight")) ChunkExtras.readBytes(in, kind, blockLight);
                else if ((paintings != null || vehicles != null) && name.equals("Entities")) {
                    for (byte[] entity : readEntities(source, in, kind)) {
                        if (paintings != null) {
                            Painting painting = Painting.read(entity);
                            if (painting != null) paintings.add(painting);
                        }
                        if (vehicles != null && vehicleRecord(entity)) vehicles.add(entity);
                    }
                }
                else FiniteTerrain.skipTag(in, kind, 0);
            }
            if (blocks == null || foundX == null || foundX != x || foundZ == null || foundZ != z)
                throw new IOException("Incomplete or misplaced Alpha chunk " + chunk);
            return blocks;
        }
    }

    static final class Level {
        long seed, time, bytesOnDisk;
        int x, y = 64, z;

        Pose spawn() { return new Pose(x + 0.5f, y, z + 0.5f, 0, 0, 0, 0, 0); }
    }

    static Level readLevel(Path world) throws IOException {
        Path file = world.resolve("level.dat");
        Level level = new Level();
        try (DataInputStream in = openCompound(file, "Data")) {
            for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                String name = in.readUTF();
                if (kind == 4 && name.equals("RandomSeed")) level.seed = in.readLong();
                else if (kind == 4 && name.equals("Time")) level.time = in.readLong();
                else if (kind == 4 && name.equals("SizeOnDisk")) level.bytesOnDisk = in.readLong();
                else if (kind == 3 && name.equals("SpawnX")) level.x = in.readInt();
                else if (kind == 3 && name.equals("SpawnY")) level.y = in.readInt();
                else if (kind == 3 && name.equals("SpawnZ")) level.z = in.readInt();
                else FiniteTerrain.skipTag(in, kind, 0);
            }
        }
        return level;
    }

    static void updateLevel(Path world, long seed, long time, long bytesOnDisk, Pose spawn) throws IOException {
        Path path = world.resolve("level.dat");
        if (!Files.isRegularFile(path)) {
            writeLevel(world, seed, time, bytesOnDisk, spawn, null, null);
            return;
        }
        java.io.ByteArrayOutputStream retained = new java.io.ByteArrayOutputStream();
        try (FiniteTerrain.Capture capture = new FiniteTerrain.Capture(openCompound(path, "Data"));
             DataInputStream input = new DataInputStream(capture);
             DataOutputStream tags = new DataOutputStream(retained)) {
            for (int kind; (kind = input.readUnsignedByte()) != 0;) {
                String name = input.readUTF();
                // Retain singleplayer state and any version-specific level tags.
                if (!name.equals("RandomSeed") && !name.equals("Time") && !name.equals("LastPlayed")
                        && !name.equals("SizeOnDisk") && !name.equals("SpawnX") && !name.equals("SpawnY")
                        && !name.equals("SpawnZ")) {
                    tag(tags, kind, name);
                    capture.output = retained;
                    FiniteTerrain.skipTag(input, kind, 0);
                    capture.output = null;
                } else FiniteTerrain.skipTag(input, kind, 0);
            }
        }
        write(path, out -> {
            tag(out, 10, ""); tag(out, 10, "Data");
            number(out, "RandomSeed", seed); number(out, "Time", time);
            number(out, "LastPlayed", System.currentTimeMillis()); number(out, "SizeOnDisk", bytesOnDisk);
            integer(out, "SpawnX", (int)Math.floor(spawn.x));
            integer(out, "SpawnY", (int)Math.floor(spawn.y));
            integer(out, "SpawnZ", (int)Math.floor(spawn.z));
            retained.writeTo(out);
            out.writeByte(0); out.writeByte(0);
        });
    }

    private static DataInputStream openCompound(Path file, String name) throws IOException {
        java.io.InputStream raw = Files.newInputStream(file);
        try {
            DataInputStream in = new DataInputStream(new GZIPInputStream(raw));
            if (in.readUnsignedByte() != 10) throw new IOException("Missing Alpha NBT root in " + file);
            in.readUTF();
            for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                if (in.readUTF().equals(name) && kind == 10) return in;
                FiniteTerrain.skipTag(in, kind, 0);
            }
            throw new IOException("Missing Alpha NBT compound " + name + " in " + file);
        } catch (IOException failure) {
            try {
                raw.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    static void writeChunk(Path world, int x, int z, byte[] blocks, long time,
                           List<FiniteTerrain.Container> containers) throws IOException {
        writeChunk(world, x, z, blocks, time, containers, null);
    }

    static void writeChunk(Path world, int x, int z, byte[] blocks, long time,
                           List<FiniteTerrain.Container> containers, byte[] metadata) throws IOException {
        writeChunk(world, x, z, blocks, time, containers, metadata, null);
    }

    static void writeChunk(Path world, int x, int z, byte[] blocks, long time,
                           List<FiniteTerrain.Container> containers, byte[] metadata, byte[] blockLight) throws IOException {
        writeChunk(world, x, z, blocks, time, containers, metadata, blockLight, null);
    }

    static void writeChunk(Path world, int x, int z, byte[] blocks, long time,
                           List<FiniteTerrain.Container> containers, byte[] metadata, byte[] blockLight,
                           List<Painting> paintings) throws IOException {
        writeChunk(world, x, z, blocks, time, containers, metadata, blockLight, paintings, null);
    }

    static void writeChunk(Path world, int x, int z, byte[] blocks, long time,
                           List<FiniteTerrain.Container> containers, byte[] metadata, byte[] blockLight,
                           List<Painting> paintings, List<byte[]> vehicles) throws IOException {
        if (blocks.length != CHUNK_VOLUME) throw new IOException("Invalid chunk length");
        if (metadata != null && metadata.length != CHUNK_VOLUME / 2) throw new IOException("Invalid chunk metadata length");
        if (blockLight != null && blockLight.length != CHUNK_VOLUME / 2) throw new IOException("Invalid block light length");
        Path path = chunkPath(world, x, z);
        ChunkExtras extras = Files.isRegularFile(path) ? ChunkExtras.read(path, x, z, blocks, paintings != null, vehicles != null) : new ChunkExtras();
        byte[] sky = new byte[CHUNK_VOLUME / 2];
        byte[] heights = new byte[256];
        for (int bx = 0; bx < 16; bx++) {
            for (int bz = 0; bz < 16; bz++) {
                int column = (bx * 16 + bz) * HEIGHT;
                int height = 0, light = 15;
                for (int y = HEIGHT - 1; y >= 0; y--) {
                    int opacity = opacity(blocks[column + y] & 255);
                    if (opacity != 0 && height == 0) height = y + 1;
                    light = Math.max(0, light - opacity);
                    int index = column + y;
                    sky[index >> 1] |= (byte)(light << ((index & 1) * 4));
                }
                heights[bz * 16 + bx] = (byte)height;
            }
        }
        write(path, out -> {
            tag(out, 10, ""); tag(out, 10, "Level");
            integer(out, "xPos", x); integer(out, "zPos", z);
            number(out, "LastUpdate", time);
            bytes(out, "Blocks", blocks);
            bytes(out, "Data", metadata == null ? extras.data : metadata);
            bytes(out, "SkyLight", sky);
            bytes(out, "BlockLight", blockLight == null ? extras.light : blockLight);
            bytes(out, "HeightMap", heights);
            tag(out, 1, "TerrainPopulated"); out.writeByte(1);
            if (paintings != null || vehicles != null) {
                int count = extras.entities.size() + (paintings == null ? 0 : paintings.size())
                        + (vehicles == null ? 0 : vehicles.size());
                list(out, "Entities", 10, count);
                for (byte[] entity : extras.entities) out.write(entity);
                if (paintings != null) for (Painting painting : paintings) painting.write(out);
                if (vehicles != null) for (byte[] vehicle : vehicles) out.write(vehicle);
            } else if (!extras.hasEntities) list(out, "Entities", 10, 0);
            extras.tags.writeTo(out);
            list(out, "TileEntities", 10, containers.size() + extras.tiles.size());
            for (FiniteTerrain.Container container : containers) container.write(out, false);
            for (byte[] tile : extras.tiles) out.write(tile);
            out.writeByte(0); out.writeByte(0);
        });
    }

    private static final class ChunkExtras {
        final byte[] data = new byte[CHUNK_VOLUME / 2], light = new byte[CHUNK_VOLUME / 2];
        final ByteArrayOutputStream tags = new ByteArrayOutputStream();
        final List<byte[]> tiles = new ArrayList<>();
        final List<byte[]> entities = new ArrayList<>();
        boolean hasEntities;

        static ChunkExtras read(Path path, int cx, int cz, byte[] current, boolean replacePaintings, boolean replaceVehicles) throws IOException {
            ChunkExtras extras = new ChunkExtras();
            byte[] previous = new byte[CHUNK_VOLUME];
            List<byte[]> tiles = new ArrayList<>();
            try (FiniteTerrain.Capture source = new FiniteTerrain.Capture(openCompound(path, "Level"));
                 DataInputStream in = new DataInputStream(source);
                 DataOutputStream tags = new DataOutputStream(extras.tags)) {
                for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                    String name = in.readUTF();
                    switch (name) {
                        case "Blocks": readBytes(in, kind, previous); break;
                        case "Data": readBytes(in, kind, extras.data); break;
                        case "BlockLight": readBytes(in, kind, extras.light); break;
                        case "TileEntities":
                            if (kind != 9) throw new IOException("Invalid Alpha tile entity list in " + path);
                            int type = in.readUnsignedByte(), count = in.readInt();
                            if (count < 0 || count > CHUNK_VOLUME || (count > 0 && type != 10))
                                throw new IOException("Invalid Alpha tile entity count in " + path);
                            ByteArrayOutputStream payload = new ByteArrayOutputStream();
                            long retained = 0;
                            for (int i = 0; i < count; i++) {
                                source.output = payload;
                                FiniteTerrain.skipTag(in, 10, 0);
                                source.output = null;
                                retained += payload.size();
                                if (retained > 8 * 1024 * 1024) throw new IOException("Too much Alpha tile entity data");
                                tiles.add(payload.toByteArray());
                                payload.reset();
                            }
                            break;
                        case "xPos": case "zPos": case "LastUpdate": case "SkyLight": case "HeightMap": case "TerrainPopulated":
                            FiniteTerrain.skipTag(in, kind, 0);
                            break;
                        default:
                            if (name.equals("Entities")) {
                                extras.hasEntities = true;
                                if (replacePaintings || replaceVehicles) {
                                    for (byte[] entity : readEntities(source, in, kind)) {
                                        if (replacePaintings && Painting.read(entity) != null) continue;
                                        if (replaceVehicles && vehicleRecord(entity)) continue;
                                        extras.entities.add(entity);
                                    }
                                    break;
                                }
                            }
                            tag(tags, kind, name);
                            source.output = extras.tags;
                            FiniteTerrain.skipTag(in, kind, 0);
                            source.output = null;
                    }
                }
            }
            for (int i = 0; i < current.length; i++) {
                if (current[i] == previous[i]) continue;
                int mask = ~(15 << ((i & 1) * 4));
                boolean furnaceTransition = (previous[i] == 61 || previous[i] == 62)
                    && (current[i] == 61 || current[i] == 62);
                if (!furnaceTransition) extras.data[i >> 1] &= mask;
                extras.light[i >> 1] &= mask;
            }
            for (byte[] tile : tiles) {
                if (retainTile(tile, cx, cz, previous, current)) extras.tiles.add(tile);
            }
            return extras;
        }

        private static void readBytes(DataInputStream in, int kind, byte[] target) throws IOException {
            if (kind != 7 || in.readInt() != target.length) throw new IOException("Invalid Alpha chunk array");
            in.readFully(target);
        }

        private static boolean retainTile(byte[] tile, int cx, int cz, byte[] previous, byte[] current) throws IOException {
            Integer x = null, y = null, z = null;
            try (DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(tile))) {
                for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                    String name = in.readUTF();
                    if (kind == 8 && name.equals("id")) {
                        String id = in.readUTF();
                        if (id.equals("Chest") || id.equals("Furnace")) return false;
                    } else if (kind == 3 && name.equals("x")) x = in.readInt();
                    else if (kind == 3 && name.equals("y")) y = in.readInt();
                    else if (kind == 3 && name.equals("z")) z = in.readInt();
                    else FiniteTerrain.skipTag(in, kind, 0);
                }
            }
            if (x == null || y == null || z == null || x >> 4 != cx || z >> 4 != cz || y < 0 || y >= HEIGHT) return true;
            int index = ((x & 15) * 16 + (z & 15)) * HEIGHT + y;
            return previous[index] == current[index];
        }
    }

    private static List<byte[]> readEntities(FiniteTerrain.Capture source, DataInputStream in, int kind) throws IOException {
        if (kind != 9) throw new IOException("Invalid Alpha entity list");
        int type = in.readUnsignedByte(), count = in.readInt();
        if (count < 0 || count > CHUNK_VOLUME || (count > 0 && type != 10)) throw new IOException("Invalid Alpha entity count");
        List<byte[]> entities = new ArrayList<>();
        long size = 0;
        for (int i = 0; i < count; i++) {
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            source.output = payload;
            FiniteTerrain.skipTag(in, 10, 0);
            source.output = null;
            size += payload.size();
            if (size > 8 * 1024 * 1024) throw new IOException("Too much Alpha entity data");
            entities.add(payload.toByteArray());
        }
        return entities;
    }

    private static boolean vehicleRecord(byte[] record) throws IOException {
        try (DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(record))) {
            for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                String name = in.readUTF();
                if (kind == 8 && name.equals("id")) {
                    String id = in.readUTF();
                    return id.equals("Minecart") || BuildProfile.REWRITE_BOATS && id.equals("Boat");
                }
                FiniteTerrain.skipTag(in, kind, 0);
            }
            return false;
        }
    }

    static final class Painting {
        final int x, y, z, direction;
        final String motive;
        final double px, py, pz;

        Painting(int x, int y, int z, int direction, String motive, double px, double py, double pz) {
            this.x = x; this.y = y; this.z = z; this.direction = direction;
            this.motive = motive; this.px = px; this.py = py; this.pz = pz;
        }

        static Painting read(byte[] record) throws IOException {
            try (DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(record))) {
                int x = 0, y = 0, z = 0, direction = 0;
                String id = "", motive = "";
                for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                    String name = in.readUTF();
                    if (kind == 8 && name.equals("id")) id = in.readUTF();
                    else if (kind == 8 && name.equals("Motive")) motive = in.readUTF();
                    else if (kind == 1 && name.equals("Dir")) direction = in.readUnsignedByte();
                    else if (kind == 3 && name.equals("TileX")) x = in.readInt();
                    else if (kind == 3 && name.equals("TileY")) y = in.readInt();
                    else if (kind == 3 && name.equals("TileZ")) z = in.readInt();
                    else FiniteTerrain.skipTag(in, kind, 0);
                }
                return id.equals("Painting") && direction <= 3 && y >= 0 && y < HEIGHT &&
                        Math.abs((long) x) < 32000000 && Math.abs((long) z) < 32000000
                        ? new Painting(x, y, z, direction, motive, x, y, z) : null;
            }
        }

        void write(DataOutputStream out) throws IOException {
            tag(out, 8, "id"); out.writeUTF("Painting");
            list(out, "Pos", 6, 3); out.writeDouble(px); out.writeDouble(py); out.writeDouble(pz);
            list(out, "Motion", 6, 3); out.writeDouble(0); out.writeDouble(0); out.writeDouble(0);
            list(out, "Rotation", 5, 2); out.writeFloat(direction * 90f); out.writeFloat(0);
            tag(out, 5, "FallDistance"); out.writeFloat(0);
            tag(out, 2, "Fire"); out.writeShort(0);
            tag(out, 2, "Air"); out.writeShort(300);
            tag(out, 1, "OnGround"); out.writeByte(0);
            tag(out, 1, "Dir"); out.writeByte(direction);
            tag(out, 8, "Motive"); out.writeUTF(motive);
            integer(out, "TileX", x); integer(out, "TileY", y); integer(out, "TileZ", z);
            out.writeByte(0);
        }
    }

    private static int opacity(int block) {
        switch (block) {
            case 0: case 6: case 20: case 37: case 38: case 39: case 40:
            case 50: case 51: case 55: case 59: case 63: case 64: case 65:
            case 66: case 68: case 69: case 70: case 71: case 72: case 75:
            case 76: case 77: case 78: case 83: return 0;
            case 18: return 1;
            case 8: case 9: case 79: return 3;
            default: return 15;
        }
    }

    static void writeLevel(Path world, long seed, long time, long bytesOnDisk, Pose spawn, Pose player,
                           StackData[] inventory) throws IOException {
        write(world.resolve("level.dat"), out -> {
            tag(out, 10, ""); tag(out, 10, "Data");
            number(out, "RandomSeed", seed); number(out, "Time", time);
            number(out, "LastPlayed", System.currentTimeMillis()); number(out, "SizeOnDisk", bytesOnDisk);
            integer(out, "SpawnX", (int)Math.floor(spawn.x));
            integer(out, "SpawnY", (int)Math.floor(spawn.y));
            integer(out, "SpawnZ", (int)Math.floor(spawn.z));
            if (player != null || inventory != null) {
                tag(out, 10, "Player");
                Pose position = player == null ? spawn : player;
                list(out, "Pos", 6, 3);
                out.writeDouble(position.x); out.writeDouble(position.y); out.writeDouble(position.z);
                list(out, "Motion", 6, 3);
                out.writeDouble(0); out.writeDouble(0); out.writeDouble(0);
                list(out, "Rotation", 5, 2);
                out.writeFloat(position.yaw); out.writeFloat(position.pitch);
                tag(out, 2, "Health"); out.writeShort(20);
                tag(out, 2, "Air"); out.writeShort(300);
                tag(out, 2, "Fire"); out.writeShort(-20);
                tag(out, 2, "AttackTime"); out.writeShort(0);
                tag(out, 2, "HurtTime"); out.writeShort(0);
                tag(out, 2, "DeathTime"); out.writeShort(0);
                writeInventory(out, inventory);
                out.writeByte(0);
            }
            out.writeByte(0); out.writeByte(0);
        });
    }

    private static void writeInventory(DataOutputStream out, StackData[] items) throws IOException {
        int count = 0;
        if (items != null) for (StackData item : items) if (item != null) count += (item.count + 126) / 127;
        // In this native format Count is a signed byte. Full original stacks remain in the multiplayer inventory.
        List<Integer> slots = new ArrayList<>();
        if (items != null) {
            for (int i = 0; i < StackData.SLOTS; i++) if (items[i] == null) slots.add(i);
        }
        int occupied = 0;
        if (items != null) for (StackData item : items) if (item != null) occupied++;
        list(out, "Inventory", 10, Math.min(count, occupied + slots.size()));
        int extra = 0;
        if (items == null) return;
        for (int i = 0; i < items.length; i++) {
            StackData item = items[i];
            if (item == null) continue;
            int slot = i < StackData.SLOTS ? i : 100 + i - StackData.SLOTS;
            item(out, slot, item, Math.min(127, item.count));
            for (int remaining = item.count - 127; remaining > 0 && extra < slots.size(); remaining -= 127) {
                item(out, slots.get(extra++), item, Math.min(127, remaining));
            }
        }
    }

    private static void item(DataOutputStream out, int slot, StackData item, int count) throws IOException {
        tag(out, 1, "Slot"); out.writeByte(slot);
        tag(out, 2, "id"); out.writeShort(item.id);
        tag(out, 1, "Count"); out.writeByte(count);
        tag(out, 2, "Damage"); out.writeShort(item.metadata);
        out.writeByte(0);
    }

    static void convert(Path source, Path output, String playerName, Path originalJar) throws IOException {
        if (!Files.isDirectory(source.resolve("chunks"))) throw new IOException("Missing InfdevMP chunks directory");
        if (Files.exists(output)) throw new IOException("Choose a new output directory: " + output);
        Path target = output.toAbsolutePath().normalize();
        if (target.startsWith(source.toAbsolutePath().normalize())) throw new IOException("Choose an output outside the source world");
        long seed = Long.parseLong(new String(Files.readAllBytes(source.resolve("seed")), StandardCharsets.UTF_8).trim());
        long time = 0;
        if (Files.isRegularFile(source.resolve("time.dat"))) {
            try (DataInputStream in = new DataInputStream(Files.newInputStream(source.resolve("time.dat")))) {
                time = in.readInt();
                int length = Files.size(source.resolve("time.dat")) == Integer.BYTES ? 12000 : in.readInt();
                if (length <= 0) throw new IOException("Invalid InfdevMP day length");
                time = (long) Math.floorMod(time, length) * 24000 / length;
            }
        }
        Path imports = source.resolve("imports");
        List<Path> sources = new ArrayList<>();
        if (Files.isRegularFile(imports)) {
            for (String line : Files.readAllLines(imports, StandardCharsets.UTF_8)) {
                String name = line.split("\t", 2)[0];
                Path relative = Paths.get(name).normalize();
                if (relative.isAbsolute() || relative.startsWith("..")) throw new IOException("Unsafe imported level path");
                sources.add(relative);
            }
        }
        List<Path> sourceLevels = new ArrayList<>();
        for (Path path : sources) sourceLevels.add(source.resolve(path));
        IndevWorldLayout layout = new IndevWorldLayout(sourceLevels, HEIGHT);
        Map<Long, List<FiniteTerrain.Container>> containers = new HashMap<>();
        Path sidecar = source.resolve("containers.nbt");
        List<FiniteTerrain.Container> saved = Files.isRegularFile(sidecar) ? FiniteTerrain.readContainers(sidecar, false)
            : layout.containers();
        for (FiniteTerrain.Container container : saved) {
            String key = container.x + "." + container.y + "." + container.z;
            if (!Files.exists(source.resolve("removed-containers").resolve(key)))
                containers.computeIfAbsent(key(container.x >> 4, container.z >> 4), ignored -> new ArrayList<>()).add(container);
        }
        Pose player = null;
        StackData[] items = null;
        if (playerName != null && Files.isRegularFile(source.resolve("players.dat"))) {
            try (DataInputStream in = new DataInputStream(Files.newInputStream(source.resolve("players.dat")))) {
                for (int count = in.readUnsignedShort(); count > 0; count--) {
                    String name = in.readUTF();
                    Pose pose = Pose.read(in);
                    if (name.equalsIgnoreCase(playerName)) player = pose;
                }
            }
        }
        if (playerName != null && Files.isRegularFile(source.resolve("inventory.dat"))) {
            try (DataInputStream in = new DataInputStream(Files.newInputStream(source.resolve("inventory.dat")))) {
                for (int count = in.readUnsignedShort(); count > 0; count--) {
                    String name = in.readUTF();
                    StackData[] inventory = InfdevItems.read(in);
                    if (name.equalsIgnoreCase(playerName)) items = inventory;
                }
            }
        }
        if (playerName != null && player == null && items == null) throw new IOException("Unknown saved player " + playerName);
        Files.createDirectories(target.getParent());
        Path staging = Files.createTempDirectory(target.getParent(), ".infdev-alpha-");
        try {
            int count = stageConversion(source, staging, originalJar, seed, time, sources, layout, containers, player, items);
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            System.out.println("Converted " + count + " InfdevMP chunks to " + target);
        } catch (IOException | RuntimeException failure) {
            try (Stream<Path> paths = Files.walk(staging)) {
                for (Path path : (Iterable<Path>) paths.sorted(java.util.Comparator.reverseOrder())::iterator) {
                    Files.deleteIfExists(path);
                }
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static int stageConversion(Path source, Path staging, Path originalJar, long seed, long time,
                                       List<Path> sources, IndevWorldLayout layout,
                                       Map<Long, List<FiniteTerrain.Container>> containers, Pose player,
                                       StackData[] items) throws IOException {
        int floor = 63;
        int count = 0;
        long bytesOnDisk = 0;
        try (Stream<Path> files = Files.walk(source.resolve("chunks"))) {
            java.util.Iterator<Path> iterator = files.iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (!Files.isRegularFile(path) || !path.getFileName().toString().matches("-?[0-9]+\\.-?[0-9]+\\.gz")) continue;
                String[] names = path.getFileName().toString().split("\\.");
                int x = Integer.parseInt(names[0]), z = Integer.parseInt(names[1]);
                if (Files.exists(chunkPath(staging, x, z))) {
                    throw new IOException("Duplicate legacy chunk " + x + "," + z + " at " + path);
                }
                byte[] blocks = InfdevWorld.readChunk(path);
                writeMigratedChunk(staging, x, z, blocks, time, containers);
                bytesOnDisk += Files.size(chunkPath(staging, x, z));
                if (x == 0 && z == 0) {
                    floor = HEIGHT - 1;
                    while (floor > 0 && blocks[(8 * 16 + 8) * HEIGHT + floor] == 0) floor--;
                }
                count++;
            }
        }
        for (String name : new String[]{"seed", "imports", "time.dat", "players.dat", "inventory.dat", "containers.nbt",
                                       "removed-containers"}) {
            copy(source.resolve(name), staging.resolve(".infdevmp").resolve(name));
        }
        for (Path path : sources) copy(source.resolve(path), staging.resolve(".infdevmp").resolve(path));
        try (InfdevTerrain generator = originalJar == null ? null : new InfdevTerrain(originalJar, seed, layout)) {
            for (long coordinate : layout.chunkCoordinates()) {
                int x = (int)(coordinate >> 32), z = (int)coordinate;
                if (Files.isRegularFile(chunkPath(staging, x, z))) continue;
                byte[] blocks;
                if (layout.coversChunk(x, z)) {
                    blocks = new byte[CHUNK_VOLUME];
                    layout.overlay(x, z, blocks);
                } else {
                    if (generator == null) throw new IOException("Supply the original source game JAR to generate terrain at partial tile edges");
                    blocks = generator.chunk(x, z);
                }
                writeMigratedChunk(staging, x, z, blocks, time, containers);
                bytesOnDisk += Files.size(chunkPath(staging, x, z));
                if (x == 0 && z == 0) {
                    floor = HEIGHT - 1;
                    while (floor > 0 && blocks[(8 * 16 + 8) * HEIGHT + floor] == 0) floor--;
                }
                count++;
            }
        }
        writeLevel(staging, seed, time, bytesOnDisk, new Pose(8.5f, floor + 2.7f, 8.5f, 0, 0, 0, 0, 0), player, items);
        return count;
    }

    private static void writeMigratedChunk(Path world, int x, int z, byte[] blocks, long time,
                                           Map<Long, List<FiniteTerrain.Container>> containers) throws IOException {
        List<FiniteTerrain.Container> inChunk = new ArrayList<>(containers.getOrDefault(key(x,z), Collections.emptyList()));
        inChunk.removeIf(tile -> tile.y < 0 || tile.y >= HEIGHT ||
            !tile.matches(blocks[((tile.x & 15) * 16 + (tile.z & 15)) * HEIGHT + tile.y] & 255));
        writeChunk(world, x, z, blocks, time, inChunk);
    }

    private static void copy(Path source, Path target) throws IOException {
        if (Files.isDirectory(source)) {
            try (Stream<Path> entries = Files.list(source)) {
                java.util.Iterator<Path> iterator = entries.iterator();
                while (iterator.hasNext()) {
                    Path child = iterator.next();
                    copy(child, target.resolve(child.getFileName()));
                }
            }
        } else if (Files.isRegularFile(source)) {
            Files.createDirectories(target.getParent());
            Files.copy(source, target);
        }
    }

    private static long key(int x, int z) { return (long)x << 32 | (z & 0xffffffffL); }
    private static void tag(DataOutputStream out, int kind, String name) throws IOException { out.writeByte(kind); out.writeUTF(name); }
    private static void integer(DataOutputStream out, String name, int value) throws IOException { tag(out, 3, name); out.writeInt(value); }
    private static void number(DataOutputStream out, String name, long value) throws IOException { tag(out, 4, name); out.writeLong(value); }
    private static void bytes(DataOutputStream out, String name, byte[] value) throws IOException {
        tag(out, 7, name); out.writeInt(value.length); out.write(value);
    }
    private static void list(DataOutputStream out, String name, int element, int count) throws IOException {
        tag(out, 9, name); out.writeByte(element); out.writeInt(count);
    }

    interface Writer { void write(DataOutputStream out) throws IOException; }

    private static void write(Path path, Writer writer) throws IOException {
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "alpha-save-", ".tmp");
        try {
            try (DataOutputStream stream = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(temp)))) {
                writer.write(stream);
            }
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static void main(String[] arguments) throws IOException {
        if (arguments.length < 2 || arguments.length > 4) throw new IOException("Usage: coop.AlphaSave source.infdev output [player|-] [original-game.jar]");
        convert(Paths.get(arguments[0]), Paths.get(arguments[1]),
            arguments.length >= 3 && !arguments[2].equals("-") ? arguments[2] : null,
            arguments.length == 4 ? Paths.get(arguments[3]) : null);
    }
}

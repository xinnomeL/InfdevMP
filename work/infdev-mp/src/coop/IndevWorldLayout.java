package coop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Places finite worlds into one X/Z coordinate space independently of the native generator. */
final class IndevWorldLayout {
    private static final int CHUNK_WIDTH = 16;
    private final List<Region> regions = new ArrayList<>();
    private final int worldHeight;

    IndevWorldLayout(List<Path> sources, int worldHeight) throws IOException {
        this.worldHeight = worldHeight;
        int east = 0;
        for (Path source : sources) {
            FiniteTerrain terrain = FiniteTerrain.read(source);
            long capacity = (long) terrain.width * terrain.length * worldHeight;
            for (int i = (int) Math.min(terrain.blocks.length, capacity); i < terrain.blocks.length; i++) {
                if (terrain.blocks[i] != 0) {
                    throw new IOException(source + " has blocks above Infdev's height limit of " + worldHeight);
                }
            }
            int x = 0, z = 0;
            switch (regions.size()) {
                case 0: east = terrain.width; break;
                case 1: z = -terrain.length; break;
                case 2: x = -terrain.width; break;
                case 3: x = -terrain.width; z = -terrain.length; break;
                default: x = east; east = Math.addExact(east, terrain.width); break;
            }
            regions.add(new Region(source, terrain, x, z));
        }
    }

    List<FiniteTerrain.Container> containers() throws IOException {
        List<FiniteTerrain.Container> placed = new ArrayList<>();
        for (Region region : regions) {
            FiniteTerrain terrain = region.terrain;
            for (FiniteTerrain.Container container : FiniteTerrain.readContainers(region.source)) {
                int x = container.x, y = container.y, z = container.z;
                if (x >= terrain.width || y >= Math.min(terrain.height, worldHeight) || z >= terrain.length) continue;
                int block = terrain.blocks[(y * terrain.length + z) * terrain.width + x] & 255;
                if (container.matches(block)) placed.add(container.at(region.x + x, y, region.z + z));
            }
        }
        return placed;
    }

    void validatePalette(Object[] registry) throws IOException {
        for (Region region : regions) {
            for (byte block : region.terrain.blocks) {
                int id = block & 255;
                if (id != 0 && (id >= registry.length || registry[id] == null)) {
                    throw new IOException("Imported block ID " + id + " is unavailable in this Infdev build");
                }
            }
        }
    }

    java.util.Set<Long> chunkCoordinates() {
        java.util.Set<Long> keys = new java.util.LinkedHashSet<>();
        for (Region region : regions) {
            for (int x = region.x >> 4; x <= (region.x + region.terrain.width - 1) >> 4; x++) {
                for (int z = region.z >> 4; z <= (region.z + region.terrain.length - 1) >> 4; z++) {
                    keys.add((long)x << 32 | (z & 0xffffffffL));
                }
            }
        }
        return keys;
    }

    boolean coversChunk(int chunkX, int chunkZ) {
        int x = chunkX << 4, z = chunkZ << 4;
        for (Region region : regions) {
            if (x >= region.x && x + 16 <= region.x + region.terrain.width
                    && z >= region.z && z + 16 <= region.z + region.terrain.length) return true;
        }
        return false;
    }

    boolean intersectsFrom(int first, int chunkX, int chunkZ) {
        int x = chunkX * CHUNK_WIDTH, z = chunkZ * CHUNK_WIDTH;
        for (Region region : regions.subList(first, regions.size())) {
            if (x < region.x + region.terrain.width && x + CHUNK_WIDTH > region.x
                    && z < region.z + region.terrain.length && z + CHUNK_WIDTH > region.z) return true;
        }
        return false;
    }

    /** Applies the import to one native column-major chunk, preserving terrain outside imported footprints. */
    void overlay(int chunkX, int chunkZ, byte[] blocks) {
        overlayFrom(0, chunkX, chunkZ, blocks);
    }

    void overlayFrom(int firstRegion, int chunkX, int chunkZ, byte[] blocks) {
        if (blocks.length != CHUNK_WIDTH * CHUNK_WIDTH * worldHeight) {
            throw new IllegalArgumentException("Invalid chunk length");
        }
        int startX = chunkX * CHUNK_WIDTH, startZ = chunkZ * CHUNK_WIDTH;
        for (Region region : regions.subList(firstRegion, regions.size())) {
            FiniteTerrain terrain = region.terrain;
            int minX = Math.max(startX, region.x);
            int minZ = Math.max(startZ, region.z);
            int maxX = Math.min(startX + CHUNK_WIDTH, region.x + terrain.width);
            int maxZ = Math.min(startZ + CHUNK_WIDTH, region.z + terrain.length);
            int copyHeight = Math.min(worldHeight, terrain.height);
            for (int x = minX; x < maxX; x++) {
                for (int z = minZ; z < maxZ; z++) {
                    int input = (z - region.z) * terrain.width + x - region.x;
                    int output = ((x - startX) * CHUNK_WIDTH + z - startZ) * worldHeight;
                    int layer = terrain.width * terrain.length;
                    for (int y = 0; y < copyHeight; y++) blocks[output + y] = terrain.blocks[input + y * layer];
                    java.util.Arrays.fill(blocks, output + copyHeight, output + worldHeight, (byte) 0);
                }
            }
        }
    }

    private static final class Region {
        final FiniteTerrain terrain;
        final Path source;
        final int x, z;

        Region(Path source, FiniteTerrain terrain, int x, int z) {
            this.source = source;
            this.terrain = terrain;
            this.x = x;
            this.z = z;
        }
    }
}

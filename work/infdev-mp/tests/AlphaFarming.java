package coop;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/** Exercises server crop ticks, metadata deltas and AlphaSave persistence. */
public final class AlphaFarming {
    public static void main(String[] args) throws Exception {
        Path game = Paths.get(args[0]);
        Path directory = Files.createTempDirectory(Paths.get("."), "alpha-farming-");
        InfdevWorld world = new InfdevWorld(game, directory, "", true);
        world.save();
        byte[] blocks = new byte[32768], data = new byte[16384];
        int level = 62;
        boolean roofed = args.length > 1;
        boolean darkControl = roofed && args[1].equals("dark-control");
        byte[] blockLight = roofed && !darkControl ? new byte[16384] : null;
        if (roofed) {
            for (int column = 0; column < 256; column++) {
                int roof = column * 128 + level + 5;
                blocks[roof] = 1;
                if (blockLight != null) {
                    blockLight[(roof - 5) >> 1] = (byte) 0xee;
                    blockLight[(roof - 3) >> 1] = (byte) 0xee;
                }
            }
        }
        for (int x = 1; x < 15; x++) for (int z = 1; z < 15; z++) {
            int index = (x * 16 + z) * 128 + level;
            boolean irrigation = x % 4 == 0;
            blocks[index] = (byte) (irrigation ? 9 : 60);
            if (!irrigation) blocks[index + 1] = 59;
        }
        AlphaSave.writeChunk(directory, 0, 0, blocks, 6000, Collections.emptyList(), data, blockLight);
        world = new InfdevWorld(game, directory, "", true);
        world.chunkPacket(0, 0);
        Object player = world.join("farm-test");
        world.position(player, new Pose(8.5f, 66, 8.5f, 0, 0, 0, 0, 0),
                new float[]{8.2f, 64.38f, 8.2f, 8.8f, 66.18f, 8.8f});
        boolean watered = false, grown = false;
        int ticks = darkControl ? 300 : 1000;
        for (int tick = 0; tick < ticks && !(watered && grown); tick++) {
            world.tick();
            for (byte[] frame : world.drainBlockChanges()) {
                try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(frame))) {
                    if (input.readUnsignedByte() != Wire.CHUNK_BLOCK) continue;
                    input.readInt();
                    input.readInt();
                    input.readInt();
                    int block = input.readUnsignedByte();
                    int metadata = input.readUnsignedByte();
                    watered |= block == 60 && metadata == 7;
                    grown |= block == 59 && metadata > 0;
                }
            }
        }
        if (darkControl) {
            if (!watered || grown) throw new AssertionError("Unexpected dark farm behavior");
            System.out.println("PASS crop growth stayed paused without light");
            return;
        }
        if (!watered || !grown) throw new AssertionError("Native farming did not progress: moisture=" + watered + ", crop=" + grown);
        world.save();
        AlphaSave.readBlocks(directory, 0, 0, data);
        boolean soilSaved = false, cropSaved = false;
        for (int i = 0; i < blocks.length; i++) {
            int meta = (data[i >> 1] >>> ((i & 1) * 4)) & 15;
            soilSaved |= blocks[i] == 60 && meta == 7;
            cropSaved |= blocks[i] == 59 && meta > 0;
        }
        if (!soilSaved || !cropSaved) throw new AssertionError("Native farming changes were not persisted");
        boolean trampled = false;
        for (int step = 0; step < 240 && !trampled; step++) {
            float x = 9.5f + step % 2;
            world.position(player, new Pose(x, level + 2.62f, 8.5f, 0, 0, 0, 0, 0),
                    new float[]{x - .3f, level + 1, 8.2f, x + .3f, level + 2.8f, 8.8f});
            world.tick();
            for (byte[] frame : world.drainBlockChanges()) {
                try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(frame))) {
                    if (input.readUnsignedByte() != Wire.CHUNK_BLOCK) continue;
                    int blockX = input.readInt(), blockY = input.readInt(), blockZ = input.readInt();
                    trampled |= (blockX == 9 || blockX == 10) && blockY == level && blockZ == 8
                            && input.readUnsignedByte() == 3;
                }
            }
        }
        if (!trampled) throw new AssertionError("Walking did not trample farmland");
        world.save();
        byte[] saved = AlphaSave.readBlocks(directory, 0, 0);
        if (saved[(9 * 16 + 8) * 128 + level] != 3 && saved[(10 * 16 + 8) * 128 + level] != 3)
            throw new AssertionError("Trampled farmland did not persist");
        if (roofed) System.out.println("PASS crop growth under saved artificial light");
        System.out.println("PASS " + BuildProfile.CURRENT.id + " native crop growth, irrigation and trampling");
    }
}

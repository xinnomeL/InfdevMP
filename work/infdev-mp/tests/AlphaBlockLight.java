package coop;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/** Checks that real block edits update native light across a chunk boundary and on disk. */
public final class AlphaBlockLight {
    public static void main(String[] args) throws Exception {
        Path game = Paths.get(args[0]);
        Path save = Files.createTempDirectory(Paths.get("."), "alpha-blocklight-");
        InfdevWorld world = new InfdevWorld(game, save, "", true);
        world.save();
        AlphaSave.writeChunk(save, 0, 0, new byte[32768], 0, Collections.emptyList());
        AlphaSave.writeChunk(save, 1, 0, new byte[32768], 0, Collections.emptyList());
        world = new InfdevWorld(game, save, "", true);
        edit(world, 0, 50);
        world.drainBlockChanges();
        world.save();
        if (readLight(save) < 9) throw new AssertionError("Torch did not light the neighboring chunk");
        world = new InfdevWorld(game, save, "", true);
        edit(world, 50, 0);
        world.drainBlockChanges();
        world.save();
        if (readLight(save) != 0) throw new AssertionError("Removed torch left light after reopening the world");
        System.out.println("PASS " + BuildProfile.CURRENT.id + " torch placement and removal across a saved chunk boundary");
    }

    private static void edit(InfdevWorld world, int previous, int block) throws Exception {
        world.edit(null, 15, 100, 8, world.editableIndex(15, 100, 8), previous, block, 0, -1);
    }

    private static int readLight(Path save) throws Exception {
        byte[] light = new byte[16384];
        AlphaSave.readBlocks(save, 1, 0, null, light);
        int index = 8 * 128 + 100;
        return light[index >> 1] & 15;
    }
}

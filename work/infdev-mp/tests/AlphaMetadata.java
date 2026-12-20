package coop;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Map;

/** Run with a matching AlphaSave-era server and original game JAR in an empty working directory. */
public final class AlphaMetadata {
    public static void main(String[] args) throws Exception {
        Path game = Paths.get(args[0]);
        Path directory = Files.createTempDirectory(Paths.get("."), "alpha-metadata-");
        InfdevWorld world = new InfdevWorld(game, directory, "", true);
        world.save();
        int x = -8, z = 8, y = 100;
        int index = world.editableIndex(x, y, z);
        byte[] blocks = new byte[32768], metadata = new byte[16384];
        blocks[index] = 60;
        blocks[index + 1] = 59;
        metadata[index >> 1] = 0x57;
        AlphaSave.writeChunk(directory, -1, 0, blocks, 0, Collections.emptyList(), metadata);

        world = new InfdevWorld(game, directory, "", true);
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(world.chunkPacket(-1, 0)))) {
            if (input.readUnsignedByte() != Wire.CHUNK || input.readInt() != -1 || input.readInt() != 0)
                throw new AssertionError("Wrong streamed chunk coordinates");
            byte[] streamed = new byte[49152];
            input.readFully(streamed);
            if (streamed[index] != 60 || streamed[index + 1] != 59
                    || streamed[32768 + (index >> 1)] != 0x57 || input.available() != 0)
                throw new AssertionError("Alpha metadata missing from the streamed chunk");
        }
        Object player = world.join("metadata-test");
        world.position(player, new Pose(x + .5f, y + 2, z + .5f, 0, 0, 0, 0, 0));
        world.give(player, 259, 1, 0);
        world.useItemOnBlock(player, 0, x, y, z, 1); // Project the chunk without replacing the crop.
        Field cacheField = InfdevWorld.class.getDeclaredField("metadataCache");
        cacheField.setAccessible(true);
        Map<?, ?> cache = (Map<?, ?>) cacheField.get(world);
        ((byte[]) cache.get((long) -1 << 32))[index >> 1] = 0x77;
        boolean streamedUpdate = false;
        for (byte[] frame : world.drainBlockChanges()) {
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(frame))) {
                if (in.readUnsignedByte() == Wire.CHUNK_BLOCK && in.readInt() == x && in.readInt() == y + 1
                        && in.readInt() == z && in.readUnsignedByte() == 59 && in.readUnsignedByte() == 7) {
                    streamedUpdate = true;
                }
            }
        }
        world.save();
        AlphaSave.readBlocks(directory, -1, 0, metadata);
        if (!streamedUpdate || metadata[index >> 1] != 0x77)
            throw new AssertionError("Metadata-only change was not sent and saved");
        world.edit(null, x, y + 1, z, index + 1, 59, 0, 0, -1);
        AlphaSave.readBlocks(directory, -1, 0, metadata);
        if (metadata[index >> 1] != 7) throw new AssertionError("Edit cleared the wrong metadata nibble");
        System.out.println("PASS " + BuildProfile.CURRENT.id + " Alpha metadata stream and edit persistence");
    }
}

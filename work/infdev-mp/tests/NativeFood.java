package coop;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

/** Run in an empty working directory with the matching server JAR and original game JAR. */
public final class NativeFood {
    public static void main(String[] args) throws Exception {
        InfdevWorld world = new InfdevWorld(Paths.get(args[0]),
                Files.createTempDirectory(Paths.get("."), "food-"), "", true);
        Object player = world.join("food-test");
        byte[] empty = new byte[InfdevItems.SLOTS * 2];
        Arrays.fill(empty, (byte) -1);
        world.acceptInventory(player, new DataInputStream(new ByteArrayInputStream(empty)));

        world.give(player, 260, 1, 0);
        world.reportDamage(player, 7);
        world.useHeldItem(player, 0);
        expect(world, player, 11, 0);

        world.give(player, 282, 1, 0);
        world.useHeldItem(player, 0);
        expect(world, player, 20, 281);
        world.useHeldItem(player, 0);
        expect(world, player, 20, 281);
        System.out.println("PASS " + BuildProfile.CURRENT.id + " native apple healing and stew bowl");
    }

    private static void expect(InfdevWorld world, Object player, int health, int id) throws Exception {
        byte[] frame = world.inventoryPacket(player);
        try (DataInputStream data = new DataInputStream(new ByteArrayInputStream(frame, 1, frame.length - 1))) {
            StackData stack = InfdevItems.read(data)[0];
            if (world.hitPoints(player) != health
                    || (id == 0 ? stack != null : stack == null || stack.id != id || stack.count != 1)) {
                throw new AssertionError("Expected health " + health + " and held item " + id);
            }
        }
    }
}

package coop;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Field;
import java.nio.file.Paths;
import java.util.List;

/** Exercises the March 16 server adapter with the original game JAR. */
public final class March16ArrowDamage {
    private March16ArrowDamage() {}

    public static void main(String[] args) throws Exception {
        try (InfdevTerrain terrain = new InfdevTerrain(Paths.get(args[0]), 0,
                new IndevWorldLayout(java.util.Collections.emptyList(), 128))) {
            checkHit(terrain, 10, 6);
            checkHit(terrain, 4, 0);
            checkMobAttack(terrain);
        }
        System.out.println("PASS March 16 native arrow damage, hurt and death snapshots, impact sounds, and death cleanup");
    }

    private static void checkHit(InfdevTerrain terrain, int healthBefore, int healthAfter) throws Exception {
        byte[] flat = new byte[32768];
        for (int column = 0; column < 256; column++) flat[column * 128 + 62] = 1;
        MarchDrops simulation = terrain.createDrops((x, z) -> flat, 2);
        Object world = field(MarchDrops.class, "world").get(simulation);
        @SuppressWarnings("unchecked")
        List<Object> entities = (List<Object>) field(MarchDrops.class, "entities").get(simulation);
        if (!simulation.shootBow(new Pose(8.5f, 64f, 8.5f, 0, 0, 0, 0, 0))) {
            throw new AssertionError("Bow did not fire");
        }

        // Add the pig behind the arrow in the tick order so AI cannot dodge the fixture.
        ClassLoader nativeLoader = world.getClass().getClassLoader();
        Class<?> entity = nativeLoader.loadClass("net.minecraft.a.c.b");
        Class<?> pig = nativeLoader.loadClass("net.minecraft.a.c.b.c");
        Object target = pig.getConstructor(world.getClass()).newInstance(world);
        entity.getMethod("b", double.class, double.class, double.class, float.class, float.class)
                .invoke(target, 8.34d, 63.45d, 9.35d, 0f, 0f);
        Field health = pig.getField("W");
        health.setInt(target, healthBefore);
        entities.add(target);

        simulation.tick();
        if (health.getInt(target) != healthAfter) throw new AssertionError(
                "Expected pig health " + healthAfter + ", got " + health.getInt(target));
        for (Object live : entities) {
            if (live.getClass().getName().endsWith(".d.a")) {
                throw new AssertionError("Arrow remained after an accepted entity hit");
            }
        }
        int[] status = pigStatus(simulation.snapshot());
        if (status[0] <= 0 || (healthAfter == 0) != (status[1] > 0)) {
            throw new AssertionError("Missing hurt or death state in the client snapshot");
        }
        List<String> sounds = new java.util.ArrayList<>();
        for (byte[] frame : simulation.drainSounds()) {
            try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(frame))) {
                if (input.readUnsignedByte() == Wire.SOUND) sounds.add(input.readUTF());
            }
        }
        String pigSound = healthAfter == 0 ? "mob.pigdeath" : "mob.pig";
        if (!sounds.contains(pigSound) || !sounds.contains("random.drr")) {
            throw new AssertionError("Missing native damage or arrow impact sound: " + sounds);
        }
        if (healthAfter == 0) {
            for (int i = 0; i < 25; i++) simulation.tick();
            if (entities.contains(target)) throw new AssertionError("Dead pig was not removed");
        }
    }

    private static void checkMobAttack(InfdevTerrain terrain) throws Exception {
        byte[] flat = new byte[32768];
        for (int column = 0; column < 256; column++) flat[column * 128 + 62] = 1;
        MarchDrops simulation = terrain.createDrops((x, z) -> flat, 2);
        Object world = field(MarchDrops.class, "world").get(simulation);
        @SuppressWarnings("unchecked")
        List<Object> entities = (List<Object>) field(MarchDrops.class, "entities").get(simulation);
        ClassLoader loader = world.getClass().getClassLoader();
        Class<?> entity = loader.loadClass("net.minecraft.a.c.b");
        Class<?> zombie = loader.loadClass("net.minecraft.a.c.a.f");
        Object target = zombie.getConstructor(world.getClass()).newInstance(world);
        entity.getMethod("b", double.class, double.class, double.class, float.class, float.class)
                .invoke(target, 8.5d, 64d, 9.5d, 0f, 0f);
        entities.add(target);
        InfdevWorld.Player player = new InfdevWorld.Player("Target",
                new Pose(8.5f, 64.62f, 8.5f, 0, 0, 0, 0, 0));
        player.bounds = new float[] {8.2f, 63f, 8.2f, 8.8f, 64.8f, 8.8f};
        for (int tick = 0; tick < 40 && player.health == 20; tick++) {
            simulation.tick(java.util.Collections.singletonList(player), false,
                    (victim, damage, direction, vx, vy, vz) -> victim.health -= damage);
        }
        if (player.health != 15) throw new AssertionError("Expected native zombie damage with PvP disabled, got " + player.health);
        System.out.println("PASS March 16 zombie damages a player with PvP disabled");
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static int[] pigStatus(byte[] frame) throws Exception {
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(frame))) {
            if (input.readUnsignedByte() != Wire.ENTITIES) throw new AssertionError("Wrong frame");
            int count = input.readUnsignedShort();
            for (int i = 0; i < count; i++) {
                input.readInt();
                int kind = input.readUnsignedByte();
                for (int j = 0; j < 5; j++) input.readFloat();
                input.readInt();
                if (kind == EntityKind.ITEM.ordinal()) {
                    input.readFloat();
                    StackData.read(input);
                } else if (kind == EntityKind.PIG.ordinal()) {
                    for (int j = 0; j < 3; j++) input.readFloat();
                    return new int[] {input.readUnsignedByte(), input.readUnsignedByte()};
                }
            }
        }
        throw new AssertionError("Missing pig from the client snapshot");
    }
}


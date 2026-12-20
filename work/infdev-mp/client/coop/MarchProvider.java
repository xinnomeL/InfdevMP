package coop;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import net.minecraft.unmapped.C_45510667;
import net.minecraft.unmapped.C_64041439;

/** Supplies server chunks to March's chunk and lighting engine. */
final class MarchProvider {
    private static final int COORDINATE_MASK = 0x0fffffff;
    private static final Field PROVIDER;
    private static final Constructor<?> CHUNK;
    private static final Method LIGHT;
    private static final Method DIRTY;

    static {
        try {
            PROVIDER = C_64041439.class.getDeclaredField("f_63390242");
            PROVIDER.setAccessible(true);
            Class<?> type = Class.forName("net.minecraft.unmapped.C_14917579");
            CHUNK = type.getConstructor(C_64041439.class, byte[].class, int.class, int.class);
            LIGHT = type.getMethod("m_55482979");
            DIRTY = BuildProfile.CURRENT.infdevEntities() ? null : type.getMethod("m_74888441");
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    static void install(C_64041439 world, Map<Long, Object> chunks) throws ReflectiveOperationException {
        Class<?> provider = PROVIDER.getType();
        Object empty = CHUNK.newInstance(world, new byte[32768], 0, 0);
        Object online = Proxy.newProxyInstance(provider.getClassLoader(), new Class<?>[] {provider},
                (self, method, args) -> {
                    switch (method.getName()) {
                        case "m_25376265": return chunks.containsKey(key((Integer) args[0], (Integer) args[1]));
                        case "m_63148559": return chunks.getOrDefault(key((Integer) args[0], (Integer) args[1]), empty);
                        case "m_31974134": return null; // The server populates terrain.
                        case "m_24222609": return method.getReturnType() == boolean.class ? true : null;
                        case "m_06909447": return false; // No local chunk work is queued.
                        case "m_97106010": return false; // A streamed world cannot save locally.
                        case "m_46602664": invalidateLighting(chunks); return null;
                        case "hashCode": return System.identityHashCode(self);
                        case "equals": return self == args[0];
                        case "toString": return BuildProfile.CURRENT.multiplayerName() + " streamed chunk provider";
                        default: throw new UnsupportedOperationException(method.getName());
                    }
                });
        PROVIDER.set(world, online);
    }

    static void put(C_64041439 world, Map<Long, Object> chunks, int x, int z, byte[] blocks)
            throws ReflectiveOperationException {
        put(world, chunks, x, z, blocks, null);
    }

    static void put(C_64041439 world, Map<Long, Object> chunks, int x, int z, byte[] blocks, byte[] metadata)
            throws ReflectiveOperationException {
        Object chunk = CHUNK.newInstance(world, blocks, x, z);
        if (metadata != null) System.arraycopy(metadata, 0, metadata(chunk), 0, metadata.length);
        chunks.put(key(x, z), chunk);
        LIGHT.invoke(chunk);
    }

    static final class BlockLighting {
        private static final int[] EMISSION = (int[]) Game.getStatic(
                type("C_81592558"), "f_31279291");
        private static final Object LAYER = Game.getStatic(type("C_92766678"), "f_19924308");

        private static Class<?> type(String name) {
            try {
                return Class.forName("net.minecraft.unmapped." + name, true, MarchProvider.class.getClassLoader());
            } catch (ClassNotFoundException failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }

        static boolean emits(int block) { return EMISSION[block] > 0; }

        static void queue(C_64041439 world, int x, int z, int low, int high) {
            Game.call(world, "m_54335440", LAYER, x << 4, low << 4, z << 4,
                    (x << 4) + 15, (high << 4) - 1, (z << 4) + 15);
        }
    }

    static byte[] metadata(Object chunk) {
        return (byte[]) Game.get(Game.get(chunk, "f_19944900"), "f_94388485");
    }

    static boolean setTime(C_64041439 world, Map<Long, Object> chunks, int time) {
        Game.put(world, "f_67938044", time);
        // Same sky-light calculation as the original March world tick. Apply it even in a pause menu.
        float angle = (Float) Game.call(world, "m_15038091", 1.0f) * (float) Math.PI * 2.0f;
        float darkness = 1.0f - (C_45510667.m_64246150(angle) * 2.0f + 0.5f);
        int light = (int) (Math.max(0.0f, Math.min(1.0f, darkness)) * 13.0f);
        if (Game.integer(world, "f_34526074") != light) {
            Game.put(world, "f_34526074", light);
            try {
                invalidateLighting(chunks);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot refresh Infdev sky lighting", failure);
            }
            return true;
        }
        return false;
    }

    private static void invalidateLighting(Map<Long, Object> chunks) throws ReflectiveOperationException {
        if (DIRTY != null) for (Object chunk : chunks.values()) DIRTY.invoke(chunk);
    }

    static long key(int x, int z) {
        // The game uses an unsigned right shift when it looks up negative world coordinates.
        return ((long) (x & COORDINATE_MASK) << 32) | (z & COORDINATE_MASK);
    }
}


package coop;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.objectweb.asm.Type;

/** Resolves native reflection against late June's renamed classes. */
final class JuneNativeAliases {
    private static final Map<String, String> NAMES = read();

    private JuneNativeAliases() {}

    private static Map<String, String> read() {
        Map<String, String> aliases = new HashMap<>();
        InputStream input = JuneNativeAliases.class.getResourceAsStream("/infdev-native-aliases.tsv");
        if (input == null) return aliases;
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            for (String line; (line = lines.readLine()) != null;) {
                String[] fields = line.split("\t", 3);
                aliases.put(fields[0] + fields[1], fields[2]);
            }
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
        return aliases;
    }

    static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException {
        return loader.loadClass(className(name));
    }

    static String className(String name) {
        return NAMES.getOrDefault("C" + name.replace('.', '/'), name).replace('/', '.');
    }

    static String nativeMethod(String owner, String name, String parameters) {
        return NAMES.getOrDefault("M" + owner.replace('.', '/') + "/" + name + parameters, name);
    }

    static Field field(Class<?> type, String name) throws NoSuchFieldException {
        return type.getField(member("F", type, name, ""));
    }

    static Field intermediaryField(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(NAMES.getOrDefault("I" + name, name));
        field.setAccessible(true);
        return field;
    }

    static Method intermediaryMethod(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getMethod(NAMES.getOrDefault("I" + name, name), parameters);
    }

    static Class<?> optionalIntermediaryClass(ClassLoader loader, String name) throws ClassNotFoundException {
        String mapped = NAMES.get("I" + name);
        return mapped == null ? null : loader.loadClass(mapped.replace('/', '.'));
    }

    static Field declaredField(Class<?> type, String name) throws NoSuchFieldException {
        return type.getDeclaredField(member("F", type, name, ""));
    }

    static Method method(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getMethod(methodName(type, name, parameters), parameters);
    }

    static Method declaredMethod(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getDeclaredMethod(methodName(type, name, parameters), parameters);
    }

    private static String methodName(Class<?> type, String name, Class<?>[] parameters) {
        if (NAMES.isEmpty()) return name;
        StringBuilder descriptor = new StringBuilder("(");
        for (Class<?> parameter : parameters) descriptor.append(Type.getDescriptor(parameter));
        return member("M", type, name, descriptor.append(')').toString());
    }

    private static String member(String kind, Class<?> type, String name, String signature) {
        for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
            String alias = NAMES.get(kind + owner.getName().replace('.', '/') + "/" + name + signature);
            if (alias != null) return alias;
        }
        return name;
    }
}
